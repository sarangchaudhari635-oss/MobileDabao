#![no_std]

//! Framed request/response wire protocol for MobileDabao.
//!
//! Frame layout (little-endian):
//! - Bytes 0..2   : Magic (`0x4D, 0x44` = "MD")
//! - Byte  2      : Protocol version (`0x01`)
//! - Byte  3      : MessageType (`1 = Request`, `2 = Response`, `3 = Event`)
//! - Bytes 4..8   : Request ID (`u32`)
//! - Bytes 8..10  : Command ID (`u16`)
//! - Bytes 10..12 : Status / Error Code (`u16`; `0` for requests)
//! - Bytes 12..14 : Payload length `N` (`u16`, `0..=MAX_PAYLOAD_BYTES`)
//! - Bytes 14..16 : Reserved / Flags (`u16`, `0`)
//! - Bytes 16..16+N : Payload (`N` bytes)
//! - Bytes 16+N..18+N : CRC-16/CCITT-FALSE over bytes `0..16+N`

pub const MAGIC: [u8; 2] = [0x4D, 0x44];
pub const PROTOCOL_VERSION: u8 = 0x01;
pub const HEADER_LEN: usize = 16;
pub const CRC_LEN: usize = 2;
pub const MAX_PAYLOAD_BYTES: usize = 1024;
pub const MAX_FRAME_BYTES: usize = HEADER_LEN + MAX_PAYLOAD_BYTES + CRC_LEN;
pub const ACCUMULATOR_CAPACITY: usize = MAX_FRAME_BYTES * 2;
pub const DEFAULT_TIMEOUT_MS: u32 = 2000;
pub const MAX_IN_FLIGHT: usize = 1;

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MessageType {
    Request = 1,
    Response = 2,
    Event = 3,
}

impl MessageType {
    pub fn from_u8(val: u8) -> Result<Self, CodecError> {
        match val {
            1 => Ok(Self::Request),
            2 => Ok(Self::Response),
            3 => Ok(Self::Event),
            _ => Err(CodecError::InvalidMessageType),
        }
    }
}

/// Command identifiers. Only Milestone 2+ handlers will activate these on physical hardware.
#[repr(u16)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CommandId {
    Ping = 0x0001,
    Identify = 0x0002,
    GetVersion = 0x0003,
    GetCapabilities = 0x0004,
}

impl CommandId {
    pub fn from_u16(val: u16) -> Option<Self> {
        match val {
            0x0001 => Some(Self::Ping),
            0x0002 => Some(Self::Identify),
            0x0003 => Some(Self::GetVersion),
            0x0004 => Some(Self::GetCapabilities),
            _ => None,
        }
    }
}

#[repr(u16)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ResponseStatus {
    Ok = 0x0000,
    UnsupportedCommand = 0x0001,
    NotImplemented = 0x0002,
    InvalidParam = 0x0003,
    Busy = 0x0004,
    HardwareError = 0x0005,
    DriverNotBound = 0x0006,
    PermissionOrSafetyDenied = 0x0007,
}

impl ResponseStatus {
    pub fn from_u16(val: u16) -> Self {
        match val {
            0x0000 => Self::Ok,
            0x0001 => Self::UnsupportedCommand,
            0x0002 => Self::NotImplemented,
            0x0003 => Self::InvalidParam,
            0x0004 => Self::Busy,
            0x0005 => Self::HardwareError,
            0x0006 => Self::DriverNotBound,
            0x0007 => Self::PermissionOrSafetyDenied,
            _ => Self::HardwareError,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FrameHeader {
    pub version: u8,
    pub msg_type: MessageType,
    pub request_id: u32,
    pub command_raw: u16,
    pub status_or_error: u16,
    pub payload_len: u16,
    pub flags: u16,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CodecError {
    BufferTooSmall,
    IncompleteFrame,
    InvalidMagic,
    UnsupportedVersion(u8),
    InvalidMessageType,
    PayloadTooLarge(u16),
    CrcMismatch { expected: u16, actual: u16 },
}

/// Computes CRC-16/CCITT-FALSE (poly 0x1021, init 0xFFFF).
pub fn crc16_ccitt(data: &[u8]) -> u16 {
    let mut crc: u16 = 0xFFFF;
    for &byte in data {
        crc ^= (byte as u16) << 8;
        for _ in 0..8 {
            if (crc & 0x8000) != 0 {
                crc = (crc << 1) ^ 0x1021;
            } else {
                crc <<= 1;
            }
        }
    }
    crc
}

pub fn encode_frame(
    header: &FrameHeader,
    payload: &[u8],
    out_buf: &mut [u8],
) -> Result<usize, CodecError> {
    if payload.len() > MAX_PAYLOAD_BYTES {
        return Err(CodecError::PayloadTooLarge(payload.len() as u16));
    }
    let total_len = HEADER_LEN + payload.len() + CRC_LEN;
    if out_buf.len() < total_len {
        return Err(CodecError::BufferTooSmall);
    }

    out_buf[0] = MAGIC[0];
    out_buf[1] = MAGIC[1];
    out_buf[2] = header.version;
    out_buf[3] = header.msg_type as u8;
    out_buf[4..8].copy_from_slice(&header.request_id.to_le_bytes());
    out_buf[8..10].copy_from_slice(&header.command_raw.to_le_bytes());
    out_buf[10..12].copy_from_slice(&header.status_or_error.to_le_bytes());
    out_buf[12..14].copy_from_slice(&(payload.len() as u16).to_le_bytes());
    out_buf[14..16].copy_from_slice(&header.flags.to_le_bytes());
    out_buf[HEADER_LEN..HEADER_LEN + payload.len()].copy_from_slice(payload);

    let crc = crc16_ccitt(&out_buf[..HEADER_LEN + payload.len()]);
    out_buf[HEADER_LEN + payload.len()..total_len].copy_from_slice(&crc.to_le_bytes());
    Ok(total_len)
}

pub fn decode_frame(input: &[u8]) -> Result<(FrameHeader, &[u8]), CodecError> {
    if input.len() < HEADER_LEN + CRC_LEN {
        return Err(CodecError::IncompleteFrame);
    }
    if input[0..2] != MAGIC {
        return Err(CodecError::InvalidMagic);
    }
    let version = input[2];
    if version != PROTOCOL_VERSION {
        return Err(CodecError::UnsupportedVersion(version));
    }
    let msg_type = MessageType::from_u8(input[3])?;
    let request_id = u32::from_le_bytes([input[4], input[5], input[6], input[7]]);
    let command_raw = u16::from_le_bytes([input[8], input[9]]);
    let status_or_error = u16::from_le_bytes([input[10], input[11]]);
    let payload_len = u16::from_le_bytes([input[12], input[13]]);
    let flags = u16::from_le_bytes([input[14], input[15]]);

    if (payload_len as usize) > MAX_PAYLOAD_BYTES {
        return Err(CodecError::PayloadTooLarge(payload_len));
    }
    let expected_total = HEADER_LEN + (payload_len as usize) + CRC_LEN;
    if input.len() < expected_total {
        return Err(CodecError::IncompleteFrame);
    }

    let crc_offset = HEADER_LEN + (payload_len as usize);
    let expected_crc = crc16_ccitt(&input[..crc_offset]);
    let actual_crc = u16::from_le_bytes([input[crc_offset], input[crc_offset + 1]]);
    if expected_crc != actual_crc {
        return Err(CodecError::CrcMismatch {
            expected: expected_crc,
            actual: actual_crc,
        });
    }

    let header = FrameHeader {
        version,
        msg_type,
        request_id,
        command_raw,
        status_or_error,
        payload_len,
        flags,
    };
    let payload = &input[HEADER_LEN..crc_offset];
    Ok((header, payload))
}

/// Fixed-capacity streaming frame reassembler and magic-resync decoder (`#![no_std]`).
pub struct FrameAccumulator {
    buf: [u8; ACCUMULATOR_CAPACITY],
    len: usize,
}

impl Default for FrameAccumulator {
    fn default() -> Self {
        Self::new()
    }
}

impl FrameAccumulator {
    pub const fn new() -> Self {
        Self {
            buf: [0u8; ACCUMULATOR_CAPACITY],
            len: 0,
        }
    }

    pub fn buffered_len(&self) -> usize {
        self.len
    }

    pub fn free_capacity(&self) -> usize {
        ACCUMULATOR_CAPACITY - self.len
    }

    pub fn clear(&mut self) {
        self.len = 0;
    }

    /// Appends as many bytes as fit into the bounded buffer and returns the accepted byte count.
    pub fn push_bytes(&mut self, data: &[u8]) -> usize {
        let to_copy = data.len().min(self.free_capacity());
        if to_copy > 0 {
            self.buf[self.len..self.len + to_copy].copy_from_slice(&data[..to_copy]);
            self.len += to_copy;
        }
        to_copy
    }

    /// Discards `count` bytes from the front of the buffer.
    fn consume(&mut self, count: usize) {
        let n = count.min(self.len);
        if n == 0 {
            return;
        }
        if n < self.len {
            self.buf.copy_within(n..self.len, 0);
        }
        self.len -= n;
    }

    /// Attempts to extract the next complete valid frame from the buffer.
    ///
    /// - Returns `Ok(None)` when more bytes are needed.
    /// - Returns `Ok(Some((header, payload_len)))` and writes payload into `payload_out`.
    /// - Returns `Err(CodecError)` on invalid/corrupted input after advancing past bad bytes
    ///   so subsequent calls automatically resynchronize on the next valid `MAGIC`.
    pub fn pop_frame(&mut self, payload_out: &mut [u8]) -> Result<Option<(FrameHeader, usize)>, CodecError> {
        if self.len == 0 {
            return Ok(None);
        }

        // Handle 1-byte buffer edge case: keep partial MAGIC[0], drop anything else.
        if self.len == 1 {
            if self.buf[0] == MAGIC[0] {
                return Ok(None);
            }
            self.consume(1);
            return Err(CodecError::InvalidMagic);
        }

        // Resynchronize to MAGIC if buffer does not currently start with MAGIC.
        if self.buf[0..2] != MAGIC {
            let mut sync_idx = self.len;
            let mut i = 1usize;
            while i < self.len {
                if self.buf[i] == MAGIC[0] {
                    if i + 1 == self.len || self.buf[i + 1] == MAGIC[1] {
                        sync_idx = i;
                        break;
                    }
                }
                i += 1;
            }
            self.consume(sync_idx);
            return Err(CodecError::InvalidMagic);
        }

        // At this point self.buf[0..2] == MAGIC and self.len >= 2.
        if self.len < HEADER_LEN + CRC_LEN {
            return Ok(None);
        }

        let version = self.buf[2];
        if version != PROTOCOL_VERSION {
            self.consume(2);
            return Err(CodecError::UnsupportedVersion(version));
        }

        if let Err(err) = MessageType::from_u8(self.buf[3]) {
            self.consume(2);
            return Err(err);
        }

        let payload_len = u16::from_le_bytes([self.buf[12], self.buf[13]]);
        if (payload_len as usize) > MAX_PAYLOAD_BYTES {
            self.consume(2);
            return Err(CodecError::PayloadTooLarge(payload_len));
        }

        let total_len = HEADER_LEN + (payload_len as usize) + CRC_LEN;
        if self.len < total_len {
            return Ok(None);
        }

        match decode_frame(&self.buf[..total_len]) {
            Ok((header, payload)) => {
                if payload_out.len() < payload.len() {
                    return Err(CodecError::BufferTooSmall);
                }
                let plen = payload.len();
                payload_out[..plen].copy_from_slice(payload);
                self.consume(total_len);
                Ok(Some((header, plen)))
            }
            Err(err) => {
                // Advance past the false/corrupted magic so the next call can resync.
                self.consume(2);
                Err(err)
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn make_req(id: u32, cmd: CommandId, payload: &[u8]) -> ([u8; MAX_FRAME_BYTES], usize) {
        let hdr = FrameHeader {
            version: PROTOCOL_VERSION,
            msg_type: MessageType::Request,
            request_id: id,
            command_raw: cmd as u16,
            status_or_error: 0,
            payload_len: payload.len() as u16,
            flags: 0,
        };
        let mut buf = [0u8; MAX_FRAME_BYTES];
        let len = encode_frame(&hdr, payload, &mut buf).unwrap();
        (buf, len)
    }

    #[test]
    fn roundtrip_encode_decode() {
        let (buf, written) = make_req(42, CommandId::Ping, b"PING");
        let (decoded_hdr, decoded_payload) = decode_frame(&buf[..written]).unwrap();
        assert_eq!(decoded_hdr.request_id, 42);
        assert_eq!(decoded_hdr.command_raw, CommandId::Ping as u16);
        assert_eq!(decoded_payload, b"PING");
    }

    #[test]
    fn detects_corrupted_crc() {
        let (mut buf, written) = make_req(7, CommandId::Identify, &[]);
        buf[5] ^= 0xFF;
        let err = decode_frame(&buf[..written]).unwrap_err();
        assert!(matches!(err, CodecError::CrcMismatch { .. }));
    }

    #[test]
    fn accumulator_handles_partial_and_split_magic_frames() {
        let (buf, len) = make_req(101, CommandId::Ping, b"PING");
        let mut accum = FrameAccumulator::new();
        let mut out = [0u8; MAX_PAYLOAD_BYTES];

        // Split right in the middle of MAGIC ([0x4D] then [0x44, ...])
        assert_eq!(accum.push_bytes(&buf[..1]), 1);
        assert_eq!(accum.pop_frame(&mut out), Ok(None));

        assert_eq!(accum.push_bytes(&buf[1..10]), 9);
        assert_eq!(accum.pop_frame(&mut out), Ok(None));

        assert_eq!(accum.push_bytes(&buf[10..len]), len - 10);
        let (hdr, plen) = accum.pop_frame(&mut out).unwrap().unwrap();
        assert_eq!(hdr.request_id, 101);
        assert_eq!(&out[..plen], b"PING");
        assert_eq!(accum.buffered_len(), 0);
    }

    #[test]
    fn accumulator_handles_multiple_frames_in_one_push() {
        let (f1, l1) = make_req(1, CommandId::Ping, b"PING");
        let (f2, l2) = make_req(2, CommandId::GetVersion, &[]);

        let mut combined = [0u8; 128];
        combined[..l1].copy_from_slice(&f1[..l1]);
        combined[l1..l1 + l2].copy_from_slice(&f2[..l2]);

        let mut accum = FrameAccumulator::new();
        let mut out = [0u8; MAX_PAYLOAD_BYTES];
        assert_eq!(accum.push_bytes(&combined[..l1 + l2]), l1 + l2);

        let (h1, p1) = accum.pop_frame(&mut out).unwrap().unwrap();
        assert_eq!(h1.request_id, 1);
        assert_eq!(&out[..p1], b"PING");

        let (h2, p2) = accum.pop_frame(&mut out).unwrap().unwrap();
        assert_eq!(h2.request_id, 2);
        assert_eq!(h2.command_raw, CommandId::GetVersion as u16);
        assert_eq!(p2, 0);
        assert_eq!(accum.pop_frame(&mut out), Ok(None));
    }

    #[test]
    fn accumulator_resyncs_after_garbage_and_corrupted_frames() {
        let (valid, valid_len) = make_req(55, CommandId::Ping, b"PING");
        let (mut bad_crc, bad_len) = make_req(54, CommandId::Identify, b"BAD");
        bad_crc[16] ^= 0xAA;

        let mut accum = FrameAccumulator::new();
        let mut out = [0u8; MAX_PAYLOAD_BYTES];

        assert_eq!(accum.push_bytes(&[0x00, 0xFF, 0x13]), 3);
        assert_eq!(accum.push_bytes(&bad_crc[..bad_len]), bad_len);
        assert_eq!(accum.push_bytes(&valid[..valid_len]), valid_len);

        // 1. Discards leading garbage prefix
        assert_eq!(accum.pop_frame(&mut out), Err(CodecError::InvalidMagic));
        // 2. Rejects bad CRC frame and advances past bad magic
        assert!(matches!(
            accum.pop_frame(&mut out),
            Err(CodecError::CrcMismatch { .. })
        ));
        // 3. Discards remaining bytes of bad frame until next valid MAGIC
        assert_eq!(accum.pop_frame(&mut out), Err(CodecError::InvalidMagic));
        // 4. Decodes the clean valid frame cleanly
        let (hdr, plen) = accum.pop_frame(&mut out).unwrap().unwrap();
        assert_eq!(hdr.request_id, 55);
        assert_eq!(&out[..plen], b"PING");
    }

    #[test]
    fn accumulator_rejects_invalid_version_and_invalid_length() {
        let (mut bad_ver, ver_len) = make_req(10, CommandId::Ping, &[]);
        bad_ver[2] = 0x99;

        let (mut bad_len_hdr, bl_len) = make_req(11, CommandId::Ping, &[]);
        bad_len_hdr[12..14].copy_from_slice(&((MAX_PAYLOAD_BYTES as u16) + 1).to_le_bytes());

        let mut accum = FrameAccumulator::new();
        let mut out = [0u8; MAX_PAYLOAD_BYTES];

        accum.push_bytes(&bad_ver[..ver_len]);
        assert_eq!(
            accum.pop_frame(&mut out),
            Err(CodecError::UnsupportedVersion(0x99))
        );

        accum.clear();
        accum.push_bytes(&bad_len_hdr[..bl_len]);
        assert_eq!(
            accum.pop_frame(&mut out),
            Err(CodecError::PayloadTooLarge((MAX_PAYLOAD_BYTES as u16) + 1))
        );
    }

    #[test]
    fn accumulator_bounds_capacity_without_growth() {
        let mut accum = FrameAccumulator::new();
        let oversized = [0xAAu8; ACCUMULATOR_CAPACITY + 256];
        let accepted = accum.push_bytes(&oversized);
        assert_eq!(accepted, ACCUMULATOR_CAPACITY);
        assert_eq!(accum.free_capacity(), 0);
    }
}
