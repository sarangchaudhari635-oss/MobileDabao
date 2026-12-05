#![no_std]

//! Reusable `#![no_std]` transport adapter and agent coordinator bridging
//! Xous `usb-bao1x` binary serial IPC to `mobiledabao-hal::usb::UsbCdcTransport`
//! and `mobiledabao-cmd::FirmwareContext`.

use mobiledabao_cmd::{FirmwareContext, FirmwareIdentity, PollOutcome};
use mobiledabao_hal::bio::BioController;
use mobiledabao_hal::crypto::{CryptoEngine, TrngSource};
use mobiledabao_hal::gpio::GpioController;
use mobiledabao_hal::logging::{FirmwareLogger, FwLogLevel};
use mobiledabao_hal::usb::UsbCdcTransport;
use mobiledabao_hal::{HalError, HardwareCapabilities};
use mobiledabao_proto::FrameAccumulator;

/// Exact upstream `usb_bao1x::api::SERIAL_BINARY_BUFLEN` constant (3840 bytes).
pub const UPSTREAM_SERIAL_BINARY_BUFLEN: usize = 3840;
/// Bounded staging buffer capacity inside `BinarySerialTransport`.
pub const RX_STAGING_CAPACITY: usize = 4096;

/// Minimal backend trait implemented by the Xous `usb-bao1x` IPC client (or unit test mocks).
pub trait BinarySerialBackend {
    fn is_usb_configured(&self) -> bool;

    /// Non-blocking pull of the next binary IPC chunk (up to `out.len()` bytes).
    /// Returns `Ok(None)` when no chunk is currently queued.
    fn try_recv_chunk(&mut self, out: &mut [u8]) -> Result<Option<usize>, HalError>;

    /// Submits a slice for USB CDC TX and returns the accepted prefix byte count.
    fn send_chunk(&mut self, data: &[u8]) -> Result<usize, HalError>;

    /// Flushes TX if supported safely by the backend.
    fn flush_tx(&mut self) -> Result<(), HalError>;
}

/// Bounded `UsbCdcTransport` adapter over `BinarySerialBackend`.
pub struct BinarySerialTransport<B> {
    backend: B,
    rx_staging: [u8; RX_STAGING_CAPACITY],
    rx_len: usize,
    oversized_drops: usize,
}

impl<B: BinarySerialBackend> BinarySerialTransport<B> {
    pub const fn new(backend: B) -> Self {
        Self {
            backend,
            rx_staging: [0u8; RX_STAGING_CAPACITY],
            rx_len: 0,
            oversized_drops: 0,
        }
    }

    pub fn backend(&self) -> &B {
        &self.backend
    }

    pub fn backend_mut(&mut self) -> &mut B {
        &mut self.backend
    }

    pub fn oversized_drop_count(&self) -> usize {
        self.oversized_drops
    }

    pub fn clear_rx_staging(&mut self) {
        self.rx_len = 0;
    }

    fn pull_from_backend(&mut self) -> Result<(), HalError> {
        let free = RX_STAGING_CAPACITY - self.rx_len;
        if free < UPSTREAM_SERIAL_BINARY_BUFLEN {
            return Ok(());
        }
        match self.backend.try_recv_chunk(&mut self.rx_staging[self.rx_len..])? {
            None => Ok(()),
            Some(0) => Ok(()),
            Some(n) if n > UPSTREAM_SERIAL_BINARY_BUFLEN || n > free => {
                self.oversized_drops += 1;
                Err(HalError::InvalidParameter)
            }
            Some(n) => {
                self.rx_len += n;
                Ok(())
            }
        }
    }
}

impl<B: BinarySerialBackend> UsbCdcTransport for BinarySerialTransport<B> {
    fn is_configured(&self) -> bool {
        self.backend.is_usb_configured()
    }

    fn read_packet(&mut self, buf: &mut [u8]) -> Result<usize, HalError> {
        if !self.backend.is_usb_configured() {
            self.rx_len = 0;
            return Err(HalError::WouldBlock);
        }

        if self.rx_len == 0 {
            self.pull_from_backend()?;
        } else {
            // Best-effort top-up if staging still has plenty of room.
            if RX_STAGING_CAPACITY - self.rx_len >= UPSTREAM_SERIAL_BINARY_BUFLEN {
                let _ = self.pull_from_backend();
            }
        }

        if self.rx_len == 0 {
            return Err(HalError::WouldBlock);
        }

        let to_copy = self.rx_len.min(buf.len());
        buf[..to_copy].copy_from_slice(&self.rx_staging[..to_copy]);
        if to_copy < self.rx_len {
            self.rx_staging.copy_within(to_copy..self.rx_len, 0);
        }
        self.rx_len -= to_copy;
        Ok(to_copy)
    }

    fn write_packet(&mut self, data: &[u8]) -> Result<usize, HalError> {
        if !self.backend.is_usb_configured() {
            return Err(HalError::WouldBlock);
        }
        let max_len = data.len().min(UPSTREAM_SERIAL_BINARY_BUFLEN);
        self.backend.send_chunk(&data[..max_len])
    }

    fn flush(&mut self) -> Result<(), HalError> {
        if !self.backend.is_usb_configured() {
            return Err(HalError::WouldBlock);
        }
        self.backend.flush_tx()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct AgentStepReport {
    pub usb_configured: bool,
    pub state_changed: bool,
    pub poll: PollOutcome,
}

/// Stateful Dabao agent runner managing connect/disconnect resets and protocol polling.
pub struct AgentRunner<B, G, Bio, C, T, L> {
    pub ctx: FirmwareContext<BinarySerialTransport<B>, G, Bio, C, T, L>,
    pub accum: FrameAccumulator,
    was_configured: bool,
}

impl<B, G, Bio, C, T, L> AgentRunner<B, G, Bio, C, T, L>
where
    B: BinarySerialBackend,
    G: GpioController,
    Bio: BioController,
    C: CryptoEngine,
    T: TrngSource,
    L: FirmwareLogger,
{
    pub fn new(
        identity: FirmwareIdentity,
        backend: B,
        gpio: G,
        bio: Bio,
        crypto: C,
        trng: T,
        logger: L,
    ) -> Self {
        // Honest capabilities for Milestone 2B.2: only USB CDC-ACM binary serial
        // is implemented and active; HID/GPIO/BIO/Crypto/TRNG remain false/unverified.
        let capabilities = HardwareCapabilities {
            has_wifi_radio: false,
            has_ble_radio: false,
            usb_cdc_bound: true,
            usb_hid_supported: false,
            gpio_bound: false,
            bio_bound: false,
            crypto_hw_bound: false,
            trng_hw_bound: false,
        };

        Self {
            ctx: FirmwareContext {
                identity,
                capabilities,
                usb: BinarySerialTransport::new(backend),
                gpio,
                bio,
                crypto,
                trng,
                logger,
            },
            accum: FrameAccumulator::new(),
            was_configured: false,
        }
    }

    pub fn step(&mut self) -> AgentStepReport {
        let configured = self.ctx.usb.is_configured();
        let state_changed = configured != self.was_configured;

        if state_changed {
            if configured {
                self.ctx
                    .logger
                    .log(FwLogLevel::Info, "USB", "USB device entered Configured state");
            } else {
                self.ctx.logger.log(
                    FwLogLevel::Warn,
                    "USB",
                    "USB disconnected/unconfigured; clearing frame accumulator",
                );
                self.accum.clear();
                self.ctx.usb.clear_rx_staging();
            }
            self.was_configured = configured;
        }

        if !configured {
            return AgentStepReport {
                usb_configured: false,
                state_changed,
                poll: PollOutcome::default(),
            };
        }

        let poll = self.ctx.poll_once(&mut self.accum);
        AgentStepReport {
            usb_configured: true,
            state_changed,
            poll,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use mobiledabao_hal::bio::UnboundBio;
    use mobiledabao_hal::crypto::{UnboundCrypto, UnboundTrng};
    use mobiledabao_hal::gpio::UnboundGpio;
    use mobiledabao_hal::logging::NoopLogger;
    use mobiledabao_proto::{
        decode_frame, encode_frame, CommandId, FrameHeader, MessageType, ResponseStatus,
        MAX_FRAME_BYTES, PROTOCOL_VERSION,
    };

    struct MockBackend {
        configured: bool,
        rx_queue: [[u8; 4096]; 4],
        rx_lens: [usize; 4],
        rx_head: usize,
        rx_tail: usize,
        tx_buf: [u8; 4096],
        tx_len: usize,
        max_write_chunk: usize,
        flush_count: usize,
    }

    impl MockBackend {
        fn new(configured: bool, max_write_chunk: usize) -> Self {
            Self {
                configured,
                rx_queue: [[0u8; 4096]; 4],
                rx_lens: [0; 4],
                rx_head: 0,
                rx_tail: 0,
                tx_buf: [0u8; 4096],
                tx_len: 0,
                max_write_chunk,
                flush_count: 0,
            }
        }

        fn push_rx(&mut self, bytes: &[u8]) {
            let idx = self.rx_tail;
            self.rx_queue[idx][..bytes.len()].copy_from_slice(bytes);
            self.rx_lens[idx] = bytes.len();
            self.rx_tail += 1;
        }
    }

    impl BinarySerialBackend for MockBackend {
        fn is_usb_configured(&self) -> bool {
            self.configured
        }

        fn try_recv_chunk(&mut self, out: &mut [u8]) -> Result<Option<usize>, HalError> {
            if self.rx_head >= self.rx_tail {
                return Ok(None);
            }
            let len = self.rx_lens[self.rx_head];
            self.rx_head += 1;
            let copy_len = len.min(out.len());
            out[..copy_len].copy_from_slice(&self.rx_queue[self.rx_head - 1][..copy_len]);
            Ok(Some(len))
        }

        fn send_chunk(&mut self, data: &[u8]) -> Result<usize, HalError> {
            let n = data
                .len()
                .min(self.max_write_chunk)
                .min(self.tx_buf.len() - self.tx_len);
            self.tx_buf[self.tx_len..self.tx_len + n].copy_from_slice(&data[..n]);
            self.tx_len += n;
            Ok(n)
        }

        fn flush_tx(&mut self) -> Result<(), HalError> {
            self.flush_count += 1;
            Ok(())
        }
    }

    fn make_runner(backend: MockBackend) -> AgentRunner<MockBackend, UnboundGpio, UnboundBio, UnboundCrypto, UnboundTrng, NoopLogger> {
        AgentRunner::new(
            FirmwareIdentity {
                board: "baochip-1x-dabao",
                firmware_version: "0.1.0",
                execution_mode: "xous-apps-dabao",
            },
            backend,
            UnboundGpio,
            UnboundBio,
            UnboundCrypto,
            UnboundTrng,
            NoopLogger,
        )
    }

    fn encode_req(id: u32, cmd: u16, payload: &[u8]) -> ([u8; MAX_FRAME_BYTES], usize) {
        let hdr = FrameHeader {
            version: PROTOCOL_VERSION,
            msg_type: MessageType::Request,
            request_id: id,
            command_raw: cmd,
            status_or_error: 0,
            payload_len: payload.len() as u16,
            flags: 0,
        };
        let mut buf = [0u8; MAX_FRAME_BYTES];
        let len = encode_frame(&hdr, payload, &mut buf).unwrap();
        (buf, len)
    }

    #[test]
    fn handles_chunk_splitting_ping_pong_and_partial_writes() {
        let (req, len) = encode_req(77, CommandId::Ping as u16, b"PING");
        let mut backend = MockBackend::new(true, 4);
        backend.push_rx(&req[..5]);
        backend.push_rx(&req[5..len]);

        let mut runner = make_runner(backend);
        let r1 = runner.step();
        assert!(r1.usb_configured);
        assert!(r1.state_changed);
        assert_eq!(r1.poll.frames_processed, 0);

        let r2 = runner.step();
        assert_eq!(r2.poll.frames_processed, 1);
        assert!(r2.poll.flushed);
        assert_eq!(runner.ctx.usb.backend().flush_count, 1);

        let tx_len = runner.ctx.usb.backend().tx_len;
        let (hdr, payload) = decode_frame(&runner.ctx.usb.backend().tx_buf[..tx_len]).unwrap();
        assert_eq!(hdr.request_id, 77);
        assert_eq!(ResponseStatus::from_u16(hdr.status_or_error), ResponseStatus::Ok);
        assert_eq!(payload, b"PONG");
    }

    #[test]
    fn handles_multiple_frames_and_all_supported_commands_plus_unsupported() {
        let (f1, l1) = encode_req(10, CommandId::Identify as u16, &[]);
        let (f2, l2) = encode_req(11, CommandId::GetVersion as u16, &[]);
        let (f3, l3) = encode_req(12, CommandId::GetCapabilities as u16, &[]);
        let (f4, l4) = encode_req(13, 0xBEEF, &[]);

        let mut combined = [0u8; 256];
        let mut off = 0;
        for (src, l) in [(&f1[..], l1), (&f2[..], l2), (&f3[..], l3), (&f4[..], l4)] {
            combined[off..off + l].copy_from_slice(&src[..l]);
            off += l;
        }

        let mut backend = MockBackend::new(true, 512);
        backend.push_rx(&combined[..off]);

        let mut runner = make_runner(backend);
        let r = runner.step();
        assert_eq!(r.poll.frames_processed, 4);

        let tx = &runner.ctx.usb.backend().tx_buf[..runner.ctx.usb.backend().tx_len];
        let mut pos = 0usize;

        let (h1, p1) = decode_frame(&tx[pos..]).unwrap();
        assert_eq!(h1.request_id, 10);
        assert_eq!(p1, b"baochip-1x-dabao");
        pos += mobiledabao_proto::HEADER_LEN + p1.len() + mobiledabao_proto::CRC_LEN;

        let (h2, p2) = decode_frame(&tx[pos..]).unwrap();
        assert_eq!(h2.request_id, 11);
        assert_eq!(p2, b"0.1.0");
        pos += mobiledabao_proto::HEADER_LEN + p2.len() + mobiledabao_proto::CRC_LEN;

        let (h3, p3) = decode_frame(&tx[pos..]).unwrap();
        assert_eq!(h3.request_id, 12);
        assert_eq!(p3, &[0x01]); // only bit0 (usb_cdc_bound) set
        pos += mobiledabao_proto::HEADER_LEN + p3.len() + mobiledabao_proto::CRC_LEN;

        let (h4, p4) = decode_frame(&tx[pos..]).unwrap();
        assert_eq!(h4.request_id, 13);
        assert_eq!(
            ResponseStatus::from_u16(h4.status_or_error),
            ResponseStatus::UnsupportedCommand
        );
        assert!(p4.is_empty());
    }

    #[test]
    fn invalid_crc_does_not_corrupt_subsequent_frame() {
        let (mut bad, bl) = encode_req(20, CommandId::Ping as u16, b"PING");
        bad[4] ^= 0xFF;
        let (good, gl) = encode_req(21, CommandId::Ping as u16, b"PING");

        let mut backend = MockBackend::new(true, 512);
        let mut combined = [0u8; 128];
        combined[..bl].copy_from_slice(&bad[..bl]);
        combined[bl..bl + gl].copy_from_slice(&good[..gl]);
        backend.push_rx(&combined[..bl + gl]);

        let mut runner = make_runner(backend);
        let r = runner.step();
        assert!(r.poll.malformed_frames >= 1);
        assert_eq!(r.poll.frames_processed, 1);

        let tx_len = runner.ctx.usb.backend().tx_len;
        let (hdr, payload) = decode_frame(&runner.ctx.usb.backend().tx_buf[..tx_len]).unwrap();
        assert_eq!(hdr.request_id, 21);
        assert_eq!(payload, b"PONG");
    }

    #[test]
    fn disconnect_clears_partial_frame_before_reconnect() {
        let (partial, _) = encode_req(30, CommandId::Identify as u16, &[]);
        let (fresh, fl) = encode_req(31, CommandId::Ping as u16, b"PING");

        let mut backend = MockBackend::new(true, 512);
        backend.push_rx(&partial[..6]);

        let mut runner = make_runner(backend);
        let r1 = runner.step();
        assert_eq!(r1.poll.frames_processed, 0);
        assert_eq!(runner.accum.buffered_len(), 6);

        // Simulate USB disconnect
        runner.ctx.usb.backend_mut().configured = false;
        let r_disc = runner.step();
        assert!(!r_disc.usb_configured);
        assert!(r_disc.state_changed);
        assert_eq!(runner.accum.buffered_len(), 0);

        // Reconnect and send fresh PING
        runner.ctx.usb.backend_mut().configured = true;
        runner.ctx.usb.backend_mut().push_rx(&fresh[..fl]);
        let r_reconn = runner.step();
        assert!(r_reconn.usb_configured);
        assert_eq!(r_reconn.poll.frames_processed, 1);

        let tx_len = runner.ctx.usb.backend().tx_len;
        let (hdr, payload) = decode_frame(&runner.ctx.usb.backend().tx_buf[..tx_len]).unwrap();
        assert_eq!(hdr.request_id, 31);
        assert_eq!(payload, b"PONG");
    }

    #[test]
    fn oversized_ipc_chunk_is_rejected_without_panic() {
        let mut backend = MockBackend::new(true, 512);
        let oversized = [0xAAu8; UPSTREAM_SERIAL_BINARY_BUFLEN + 10];
        backend.push_rx(&oversized);

        let mut runner = make_runner(backend);
        let r = runner.step();
        assert_eq!(r.poll.transport_error, Some(HalError::InvalidParameter));
        assert_eq!(runner.ctx.usb.oversized_drop_count(), 1);
        assert_eq!(r.poll.frames_processed, 0);
    }
}
