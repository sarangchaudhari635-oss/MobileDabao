#![no_std]

//! Command processor & application coordinator for MobileDabao firmware.
//!
//! Purely separates framed protocol handling from concrete `bao1x` drivers.
//! Until Milestone 2B.2+ binds physical USB/board drivers, `DriverNotBound` /
//! `NotImplemented` is returned honestly instead of fabricating hardware output.

use mobiledabao_hal::bio::BioController;
use mobiledabao_hal::crypto::{CryptoEngine, TrngSource};
use mobiledabao_hal::gpio::GpioController;
use mobiledabao_hal::logging::{FirmwareLogger, FwLogLevel};
use mobiledabao_hal::usb::UsbCdcTransport;
use mobiledabao_hal::{HalError, HardwareCapabilities};
use mobiledabao_proto::{
    decode_frame, encode_frame, CommandId, FrameAccumulator, FrameHeader, MessageType,
    ResponseStatus, MAX_FRAME_BYTES, MAX_PAYLOAD_BYTES, PROTOCOL_VERSION,
};

pub struct FirmwareIdentity {
    pub board: &'static str,
    pub firmware_version: &'static str,
    pub execution_mode: &'static str,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct PollOutcome {
    pub bytes_read: usize,
    pub bytes_written: usize,
    pub frames_processed: usize,
    pub malformed_frames: usize,
    pub flushed: bool,
    pub transport_error: Option<HalError>,
}

pub struct FirmwareContext<U, G, B, C, T, L> {
    pub identity: FirmwareIdentity,
    pub capabilities: HardwareCapabilities,
    pub usb: U,
    pub gpio: G,
    pub bio: B,
    pub crypto: C,
    pub trng: T,
    pub logger: L,
}

impl<U, G, B, C, T, L> FirmwareContext<U, G, B, C, T, L>
where
    U: UsbCdcTransport,
    G: GpioController,
    B: BioController,
    C: CryptoEngine,
    T: TrngSource,
    L: FirmwareLogger,
{
    fn build_response_frame(
        &self,
        req_hdr: &FrameHeader,
        _req_payload: &[u8],
        out_frame: &mut [u8],
    ) -> Option<usize> {
        if req_hdr.msg_type != MessageType::Request {
            return None;
        }

        let (status, resp_payload_buf, resp_len) = match CommandId::from_u16(req_hdr.command_raw) {
            None => (ResponseStatus::UnsupportedCommand, [0u8; 64], 0usize),
            Some(_cmd) if !self.usb.is_configured() => {
                // Safety invariant: never pretend transport/board commands
                // are active on physical hardware when USB is unbound/unconfigured.
                (ResponseStatus::DriverNotBound, [0u8; 64], 0usize)
            }
            Some(CommandId::Ping) => {
                let mut buf = [0u8; 64];
                buf[..4].copy_from_slice(b"PONG");
                (ResponseStatus::Ok, buf, 4)
            }
            Some(CommandId::Identify) => {
                let mut buf = [0u8; 64];
                let bytes = self.identity.board.as_bytes();
                let len = bytes.len().min(buf.len());
                buf[..len].copy_from_slice(&bytes[..len]);
                (ResponseStatus::Ok, buf, len)
            }
            Some(CommandId::GetVersion) => {
                let mut buf = [0u8; 64];
                let bytes = self.identity.firmware_version.as_bytes();
                let len = bytes.len().min(buf.len());
                buf[..len].copy_from_slice(&bytes[..len]);
                (ResponseStatus::Ok, buf, len)
            }
            Some(CommandId::GetCapabilities) => {
                let mut buf = [0u8; 64];
                let mut flags: u8 = 0;
                if self.capabilities.usb_cdc_bound {
                    flags |= 1 << 0;
                }
                if self.capabilities.usb_hid_supported {
                    flags |= 1 << 1;
                }
                if self.capabilities.gpio_bound {
                    flags |= 1 << 2;
                }
                if self.capabilities.bio_bound {
                    flags |= 1 << 3;
                }
                if self.capabilities.crypto_hw_bound {
                    flags |= 1 << 4;
                }
                if self.capabilities.trng_hw_bound {
                    flags |= 1 << 5;
                }
                buf[0] = flags;
                (ResponseStatus::Ok, buf, 1)
            }
        };

        let resp_hdr = FrameHeader {
            version: PROTOCOL_VERSION,
            msg_type: MessageType::Response,
            request_id: req_hdr.request_id,
            command_raw: req_hdr.command_raw,
            status_or_error: status as u16,
            payload_len: resp_len as u16,
            flags: 0,
        };

        encode_frame(&resp_hdr, &resp_payload_buf[..resp_len], out_frame).ok()
    }

    /// Processes a single framed request byte slice and writes the encoded response frame.
    /// Does NOT claim USB/hardware readiness if the underlying transport driver is unbound.
    pub fn process_request_frame(&mut self, in_frame: &[u8], out_frame: &mut [u8]) -> Option<usize> {
        let (req_hdr, req_payload) = match decode_frame(in_frame) {
            Ok(parsed) => parsed,
            Err(_) => {
                self.logger
                    .log(FwLogLevel::Warn, "CMD", "Dropped malformed protocol frame");
                return None;
            }
        };
        self.build_response_frame(&req_hdr, req_payload, out_frame)
    }

    /// Reads available bytes from `UsbCdcTransport`, feeds `FrameAccumulator`, dispatches
    /// complete requests, writes responses (handling partial writes), and flushes when supported.
    pub fn poll_once(&mut self, accum: &mut FrameAccumulator) -> PollOutcome {
        let mut outcome = PollOutcome::default();
        let mut rx_buf = [0u8; 512];

        let read_len = match self.usb.read_packet(&mut rx_buf) {
            Ok(n) => n,
            Err(HalError::WouldBlock) => 0,
            Err(err) => {
                outcome.transport_error = Some(err);
                return outcome;
            }
        };
        outcome.bytes_read = read_len;

        let mut fed = 0usize;
        while fed < read_len || (read_len == 0 && accum.buffered_len() > 0) {
            if fed < read_len {
                let accepted = accum.push_bytes(&rx_buf[fed..read_len]);
                fed += accepted;
                if accepted == 0 && accum.buffered_len() == 0 {
                    break;
                }
            }

            if !self.drain_accumulator(accum, &mut outcome) {
                break;
            }

            if fed >= read_len {
                break;
            }
        }

        if outcome.bytes_written > 0 {
            match self.usb.flush() {
                Ok(()) => outcome.flushed = true,
                Err(err) => {
                    outcome.transport_error = Some(err);
                }
            }
        }

        outcome
    }

    fn drain_accumulator(&mut self, accum: &mut FrameAccumulator, outcome: &mut PollOutcome) -> bool {
        let mut payload_buf = [0u8; MAX_PAYLOAD_BYTES];
        let mut out_frame_buf = [0u8; MAX_FRAME_BYTES];

        loop {
            match accum.pop_frame(&mut payload_buf) {
                Ok(None) => return true,
                Err(_) => {
                    outcome.malformed_frames += 1;
                    self.logger
                        .log(FwLogLevel::Warn, "CMD", "Discarded malformed frame from stream");
                }
                Ok(Some((req_hdr, plen))) => {
                    if let Some(resp_len) =
                        self.build_response_frame(&req_hdr, &payload_buf[..plen], &mut out_frame_buf)
                    {
                        if let Err(err) = self.write_all_bounded(&out_frame_buf[..resp_len], outcome) {
                            outcome.transport_error = Some(err);
                            return false;
                        }
                        outcome.frames_processed += 1;
                    }
                }
            }
        }
    }

    fn write_all_bounded(&mut self, data: &[u8], outcome: &mut PollOutcome) -> Result<(), HalError> {
        let mut offset = 0usize;
        let mut zero_retries = 0usize;
        const MAX_ZERO_RETRIES: usize = 16;

        while offset < data.len() {
            match self.usb.write_packet(&data[offset..]) {
                Ok(0) => {
                    zero_retries += 1;
                    if zero_retries >= MAX_ZERO_RETRIES {
                        return Err(HalError::WouldBlock);
                    }
                }
                Ok(n) => {
                    offset += n;
                    outcome.bytes_written += n;
                    zero_retries = 0;
                }
                Err(err) => return Err(err),
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use mobiledabao_hal::bio::UnboundBio;
    use mobiledabao_hal::crypto::{UnboundCrypto, UnboundTrng};
    use mobiledabao_hal::gpio::UnboundGpio;
    use mobiledabao_hal::logging::NoopLogger;
    use mobiledabao_hal::usb::UnboundUsbCdc;

    struct InMemoryTestTransport {
        configured: bool,
        rx_chunks: [[u8; 64]; 2],
        rx_lens: [usize; 2],
        rx_idx: usize,
        tx_buf: [u8; 256],
        tx_len: usize,
        max_write_chunk: usize,
        flush_calls: usize,
    }

    impl UsbCdcTransport for InMemoryTestTransport {
        fn is_configured(&self) -> bool {
            self.configured
        }

        fn read_packet(&mut self, buf: &mut [u8]) -> Result<usize, HalError> {
            if self.rx_idx >= self.rx_chunks.len() {
                return Err(HalError::WouldBlock);
            }
            let idx = self.rx_idx;
            self.rx_idx += 1;
            let chunk_len = self.rx_lens[idx];
            let n = chunk_len.min(buf.len());
            buf[..n].copy_from_slice(&self.rx_chunks[idx][..n]);
            Ok(n)
        }

        fn write_packet(&mut self, data: &[u8]) -> Result<usize, HalError> {
            let n = data.len().min(self.max_write_chunk).min(self.tx_buf.len() - self.tx_len);
            self.tx_buf[self.tx_len..self.tx_len + n].copy_from_slice(&data[..n]);
            self.tx_len += n;
            Ok(n)
        }

        fn flush(&mut self) -> Result<(), HalError> {
            self.flush_calls += 1;
            Ok(())
        }
    }

    #[test]
    fn unbound_usb_reports_driver_not_bound() {
        let mut ctx = FirmwareContext {
            identity: FirmwareIdentity {
                board: "baochip-1x-dabao",
                firmware_version: "0.1.0-m1",
                execution_mode: "unbound-skeleton",
            },
            capabilities: HardwareCapabilities::unbound_milestone1(),
            usb: UnboundUsbCdc,
            gpio: UnboundGpio,
            bio: UnboundBio,
            crypto: UnboundCrypto,
            trng: UnboundTrng,
            logger: NoopLogger,
        };

        let mut accum = FrameAccumulator::new();
        let outcome = ctx.poll_once(&mut accum);
        assert_eq!(outcome.transport_error, Some(HalError::DriverNotBound));
        assert_eq!(outcome.frames_processed, 0);
    }

    #[test]
    fn poll_once_handles_split_ping_partial_write_and_flush() {
        let req_hdr = FrameHeader {
            version: PROTOCOL_VERSION,
            msg_type: MessageType::Request,
            request_id: 12,
            command_raw: CommandId::Ping as u16,
            status_or_error: 0,
            payload_len: 4,
            flags: 0,
        };
        let mut full_req = [0u8; 64];
        let full_len = encode_frame(&req_hdr, b"PING", &mut full_req).unwrap();
        let mut chunk_a = [0u8; 64];
        chunk_a[..7].copy_from_slice(&full_req[..7]);
        let mut chunk_b = [0u8; 64];
        let rem = full_len - 7;
        chunk_b[..rem].copy_from_slice(&full_req[7..full_len]);

        let transport = InMemoryTestTransport {
            configured: true,
            rx_chunks: [chunk_a, chunk_b],
            rx_lens: [7, rem],
            rx_idx: 0,
            tx_buf: [0u8; 256],
            tx_len: 0,
            max_write_chunk: 5, // force partial writes
            flush_calls: 0,
        };

        let mut ctx = FirmwareContext {
            identity: FirmwareIdentity {
                board: "baochip-1x-dabao",
                firmware_version: "0.1.0-m2",
                execution_mode: "test-harness",
            },
            capabilities: HardwareCapabilities::unbound_milestone1(),
            usb: transport,
            gpio: UnboundGpio,
            bio: UnboundBio,
            crypto: UnboundCrypto,
            trng: UnboundTrng,
            logger: NoopLogger,
        };

        let mut accum = FrameAccumulator::new();
        let o1 = ctx.poll_once(&mut accum);
        assert_eq!(o1.frames_processed, 0);
        assert_eq!(o1.bytes_read, 7);

        let o2 = ctx.poll_once(&mut accum);
        assert_eq!(o2.frames_processed, 1);
        assert!(o2.flushed);
        assert_eq!(ctx.usb.flush_calls, 1);

        let (resp_hdr, resp_payload) = decode_frame(&ctx.usb.tx_buf[..ctx.usb.tx_len]).unwrap();
        assert_eq!(resp_hdr.request_id, 12);
        assert_eq!(
            ResponseStatus::from_u16(resp_hdr.status_or_error),
            ResponseStatus::Ok
        );
        assert_eq!(resp_payload, b"PONG");
    }

    #[test]
    fn unknown_command_reports_unsupported() {
        let mut ctx = FirmwareContext {
            identity: FirmwareIdentity {
                board: "baochip-1x-dabao",
                firmware_version: "0.1.0-m1",
                execution_mode: "unbound-skeleton",
            },
            capabilities: HardwareCapabilities::unbound_milestone1(),
            usb: UnboundUsbCdc,
            gpio: UnboundGpio,
            bio: UnboundBio,
            crypto: UnboundCrypto,
            trng: UnboundTrng,
            logger: NoopLogger,
        };

        let req_hdr = FrameHeader {
            version: PROTOCOL_VERSION,
            msg_type: MessageType::Request,
            request_id: 99,
            command_raw: 0x9999,
            status_or_error: 0,
            payload_len: 0,
            flags: 0,
        };
        let mut req_buf = [0u8; 64];
        let req_len = encode_frame(&req_hdr, &[], &mut req_buf).unwrap();

        let mut resp_buf = [0u8; 128];
        let resp_len = ctx
            .process_request_frame(&req_buf[..req_len], &mut resp_buf)
            .unwrap();

        let (resp_hdr, _) = decode_frame(&resp_buf[..resp_len]).unwrap();
        assert_eq!(
            ResponseStatus::from_u16(resp_hdr.status_or_error),
            ResponseStatus::UnsupportedCommand
        );
    }
}
