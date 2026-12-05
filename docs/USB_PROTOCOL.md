# USB Communication Protocol Specification — MobileDabao (v1)

> **Status:** Defined and unit-tested in Rust (`mobiledabao-proto`, `mobiledabao-agent-core`) and mirrored byte-for-byte in Android (`com.mobiledabao.usb.protocol.UsbProtocolCodec` & `AndroidFrameAccumulator`). Both implementations are built and unit-tested; **physical end-to-end USB execution on Oppo F33 Pro 5G + Dabao remains NOT VERIFIED until hardware testing**.

---

## 1. Design Goals

1. **Framed Request/Response:** Avoids unthrottled serial streaming (mitigating upstream `usb_bao1x::serial_send` stall risks).
2. **Deterministic Error Reporting:** Every request receives an explicit `Response` frame with a `ResponseStatus` code or triggers a bounded host timeout.
3. **Strict Parity:** Commands are defined only for handlers that exist in firmware.

---

## 2. Wire Frame Layout (Little-Endian)

| Offset | Size | Field | Description |
|---|---|---|---|
| `0` | 2 bytes | `magic` | Fixed `0x4D, 0x44` (`"MD"`) |
| `2` | 1 byte | `version` | Protocol version (`0x01`) |
| `3` | 1 byte | `msg_type` | `1 = Request`, `2 = Response`, `3 = Event` |
| `4` | 4 bytes | `request_id` | Monotonic `u32` assigned by Android host (`0` for unsolicited events) |
| `8` | 2 bytes | `command` | `CommandId` (`u16`) |
| `10` | 2 bytes | `status_or_error` | `0x0000` in requests; `ResponseStatus` (`u16`) in responses |
| `12` | 2 bytes | `payload_len` | Byte count `N` (`0 <= N <= 1024`) |
| `14` | 2 bytes | `flags` | Reserved (`0x0000`) |
| `16` | `N` bytes | `payload` | Command/response binary or UTF-8 payload |
| `16 + N` | 2 bytes | `crc16` | CRC-16/CCITT-FALSE (`poly=0x1021`, `init=0xFFFF`) over bytes `0..(16 + N)` |

Maximum frame size: `16 + 1024 + 2 = 1042` bytes.

---

## 3. Initial Command Set (Milestone 1 Baseline / Milestone 2 Target)

| Command ID | Name | Request Payload | Success Response Payload |
|---|---|---|---|
| `0x0001` | `Ping` | Empty or echo tag | `"PONG"` |
| `0x0002` | `Identify` | Empty | Board identifier string (e.g., `"baochip-1x-dabao"`) |
| `0x0003` | `GetVersion` | Empty | Firmware semantic version string |
| `0x0004` | `GetCapabilities` | Empty | 1-byte (extensible) capability bitmask (`bit0=CDC`, `bit1=HID`, `bit2=GPIO`, `bit3=BIO`, `bit4=CryptoHW`, `bit5=TRNG_HW`) |

---

## 4. Response Status Codes

- `0x0000` — `Ok`
- `0x0001` — `UnsupportedCommand`
- `0x0002` — `NotImplemented`
- `0x0003` — `InvalidParam`
- `0x0004` — `Busy`
- `0x0005` — `HardwareError`
- `0x0006` — `DriverNotBound` (returned when physical HAL/USB driver is not bound)
- `0x0007` — `PermissionOrSafetyDenied` (e.g., reserved pin `PC13` access attempt)

---

## 5. Timeout & Flow Control Policy

- **In-flight Window:** `MAX_IN_FLIGHT = 1` (strict half-duplex request/response until Milestone 2 benchmarks CDC bulk transfer throughput).
- **Host Request Timeout:** Default `2000 ms` (configurable in Android Settings from `500 ms` to `10000 ms`).
- **Recovery:** On timeout or CRC mismatch, Android marks the in-flight request failed, logs `AppError.UsbTransport`, and avoids firing back-to-back unacknowledged writes. On `USB_DEVICE_DETACHED`, connection state transitions immediately to `DISCONNECTED`.
