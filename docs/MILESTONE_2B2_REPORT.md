# Milestone 2B.2 Report: Xous Firmware Agent (`mobiledabao-agent`)

> **Scope:** Implementation and build verification of the Xous-side Dabao USB CDC-ACM binary serial agent (`mobiledabao-agent`). Dabao was **not** flashed, bootloader was untouched, Android USB transport was **not** started, and physical USB communication remains unverified until Milestone 2B.3 / hardware testing.

---

## 1. Upstream Source Files & Exact References Inspected (`C:\xous-core`, `dev` @ `96ea02190b47568068e36793f96078f8274b035a`)

- `C:\xous-core\Cargo.toml:136-142` — Workspace `apps-dabao/*` member declarations.
- `C:\xous-core\xtask\src\main.rs:1007-1046, 1274` — `dabao` target configuration (`board-dabao`, 6 core OS services including `usb-bao1x`, detached apps via CLI positional `get_cratespecs()`).
- `C:\xous-core\xtask\src\builder.rs:921-934, 1172-1183, 1530-1598` — Detached `apps-dabao` compilation (`riscv32imac-unknown-xous-elf`), `xous-create-detached-app`, `xous-sign-image`, and `apps.uf2` generation.
- `C:\xous-core\apps-dabao\bio-stream\Cargo.toml` & `src/main.rs` — Reference `apps-dabao` dependency pattern (`usb-bao1x`, `ticktimer`, `log-server`, `xous`, `bao1x-hal`, `utralib`).
- `C:\xous-core\apps-dabao\dabao-console\src\main.rs:23-24` — Activates `usb.serial_console_input_injection()` (`ConsoleListener`).
- `C:\xous-core\services\usb-bao1x\src\api.rs:171, 178-194` — `SERIAL_BINARY_BUFLEN = 3840`, `UsbSerialBinary`, `UsbSerialSend`.
- `C:\xous-core\services\usb-bao1x\src\lib.rs:239-253, 312-334` — `UsbHid::serial_wait_binary()`, `serial_flush()`, `serial_send()`, `status() -> UsbDeviceState`.
- `C:\xous-core\services\usb-bao1x\src\main.rs:288-291, 654-758, 798-834` — `SerialListenMode::BinaryListener`, `Opcode::SerialHookBinary`, `Opcode::SerialSendDataBlocking`, and `Opcode::SerialFlush` (`line 751` bug noted below).

---

## 2. Xous Application & Crate Architecture

All protocol and transport-staging logic remains inside the MobileDabao repository (`firmware/crates/*`, `#![no_std]`, zero duplication):

1. **`firmware/crates/mobiledabao-agent-core` (New `#![no_std]` crate):**
   - `BinarySerialBackend` trait + `BinarySerialTransport<B>` implementing `mobiledabao_hal::usb::UsbCdcTransport`.
   - `AgentRunner` wrapping `FirmwareContext` + `FrameAccumulator`, managing connect/disconnect state transitions and clearing partial frames on USB disconnect.
2. **`C:\xous-core\apps-dabao\mobiledabao-agent\` (Thin Xous `std` entry point):**
   - `Cargo.toml` imports `mobiledabao-proto`, `mobiledabao-hal`, `mobiledabao-cmd`, and `mobiledabao-agent-core` directly via local path dependencies (all 4 `#![no_std]` crates compile cleanly under `riscv32imac-unknown-xous-elf`).
   - `src/main.rs` initializes `log_server`, `ticktimer`, `UsbHid`, `XousLogBridge`, `XousUsbBackend`, and runs `AgentRunner::step()` in a bounded `10 ms`-idle-sleep loop.

---

## 3. USB IPC Integration & Binary Serial Handling

- **Dedicated RX Reader Thread (`spawn_binary_rx_reader`):**
  - Opens a separate `UsbHid::new()` client connection and invokes `rx_usb.serial_wait_binary()` (`Opcode::SerialHookBinary`). Because `usb-bao1x` parks `serial_listener` and returns to its `reply_and_receive_next` loop (`main.rs:686-689`), the main thread's `status()` and `serial_send()` calls never deadlock against the parked RX listener.
  - Sends received chunks through a bounded `std::sync::mpsc::sync_channel::<Vec<u8>>(8)` so unbounded heap growth cannot occur.
- **IPC Limits & Staging (`BinarySerialTransport`):**
  - Enforces `UPSTREAM_SERIAL_BINARY_BUFLEN = 3840` bytes (`services/usb-bao1x/src/api.rs:171`). Any chunk `> 3840` bytes is rejected with `HalError::InvalidParameter` and counted in `oversized_drops`.
  - Stages incoming chunks inside a fixed `[u8; 4096]` buffer and feeds `FrameAccumulator` via `FirmwareContext::poll_once()`, supporting partial frames across IPC reads and multiple frames within a single chunk.
- **Partial Writes & Upstream `SerialFlush` Safety:**
  - `XousUsbBackend::send_chunk()` calls `usb.serial_send(&data[..max_len])` (`SerialSendDataBlocking`) and returns the accepted byte count; `FirmwareContext::write_all_bounded()` retries partial writes cleanly.
  - `XousUsbBackend::flush_tx()` checks `is_usb_configured()` and avoids calling `Opcode::SerialFlush` while `SerialHookBinary` is parked because upstream `C:\xous-core\services\usb-bao1x\src\main.rs:751` calls `buf.d.copy_from_slice(...)` into an empty `Vec`, which would panic `usb-bao1x` if `serial_buf` has queued bytes.

---

## 4. `ConsoleListener` Conflict Prevention

- `mobiledabao-agent` **never** calls `usb.serial_console_input_injection()`.
- `C:\xous-core\apps-dabao\dabao-console` was **not** modified.
- Building with `cargo xtask dabao mobiledabao-agent` places **only** `mobiledabao-agent` into `apps.uf2` while `xous.uf2` runs only the 6 base services (`xous-ticktimer`, `keystore`, `xous-log`, `xous-names`, `usb-bao1x`, `bao1x-hal-service`), leaving `usb-bao1x` in `NoListener` until `mobiledabao-agent` hooks `SerialHookBinary`.

---

## 5. Commands Implemented

| Command ID | Command | Firmware Handler Response |
|---|---|---|
| `0x0001` | `Ping` | `ResponseStatus::Ok`, payload `"PONG"` (generated by `mobiledabao-cmd`) |
| `0x0002` | `Identify` | `ResponseStatus::Ok`, payload `"baochip-1x-dabao"` |
| `0x0003` | `GetVersion` | `ResponseStatus::Ok`, payload `"0.1.0"` (`CARGO_PKG_VERSION`) |
| `0x0004` | `GetCapabilities` | `ResponseStatus::Ok`, 1-byte bitmask `0x01` (`usb_cdc_bound = true` only; Wi-Fi/BLE/HID/GPIO/BIO/Crypto/TRNG all `false`) |
| Any other | Unknown | `ResponseStatus::UnsupportedCommand` |

---

## 6. Build Configuration Changes

- Added `crates/mobiledabao-agent-core` to `firmware/Cargo.toml`.
- Added `"apps-dabao/mobiledabao-agent"` to `C:\xous-core\Cargo.toml` workspace members.
- Created `C:\xous-core\apps-dabao\mobiledabao-agent\Cargo.toml` and `src\main.rs`.

---

## 7. Exact Build & Test Results

### Host & Bare-Metal Workspace Checks (`firmware/`)
- **`cargo test --workspace` (unsandboxed, MSVC `VS 2022`):** **PASSED — 17 passed, 0 failed, 0 ignored**:
  - `mobiledabao-proto`: **7 passed** (roundtrip, corrupted CRC, split magic/partial frames, multi-frame chunk, garbage + bad CRC resync, invalid version/length, bounded capacity)
  - `mobiledabao-agent-core`: **5 passed** (chunk splitting + `PING`->`PONG` + partial writes + flush, multiple frames + `Identify`/`GetVersion`/`GetCapabilities`/unsupported, invalid CRC recovery, disconnect/reconnect partial-frame clear, oversized `> 3840`B IPC input rejection)
  - `mobiledabao-cmd`: **3 passed** (`poll_once` split ping + partial write + flush, unbound USB `DriverNotBound`, unsupported command)
  - `mobiledabao-hal`: **2 passed** (`PC13` reserved pin rejection, out-of-range BIO core)
  - `dabao-firmware`: **0 tests**
- **`cargo check --workspace --target riscv32imac-unknown-none-elf`:** **PASSED** (`0` errors).

### Upstream Xous Target Build (`C:\xous-core`)
- **Command:** `cargo xtask dabao mobiledabao-agent`
- **Result:** **PASSED** (exit code `0`, `45s`, targeting `riscv32imac-unknown-xous-elf` for userland/app and `riscv32imac-unknown-none-elf` for kernel/loader).

### Generated Firmware Artifacts (`C:\xous-core\target\riscv32imac-unknown-xous-elf\release\`)
- `mobiledabao-agent` (ELF): `322,384` bytes
- `app-presign.img`: `176,128` bytes
- `apps.img` (signed): `176,896` bytes
- `apps.uf2`: `353,792` bytes
- `xous.img` (signed): `1,184,272` bytes
- `xous.uf2`: `2,369,024` bytes
- `loader.bin` (signed): `121,068` bytes
- `loader.uf2`: `242,176` bytes

---

## 8. Host Tests vs. Physical Hardware Tests

- **Executed & Passed (Host Unit Tests / Mock Backend):** All 17 unit tests in `firmware/` ran on `x86_64-pc-windows-msvc` using `MockBackend` / `InMemoryTestTransport` to exercise framing, chunk splitting, partial writes, disconnect/reconnect resets, and command responses.
- **NOT EXECUTED (Require Physical Dabao + Android USB Host):**
  1. Flashing `loader.uf2`, `xous.uf2`, and `apps.uf2` onto physical Baochip-1x Dabao via `BAOCHIP` `boot1` UF2 drive.
  2. Verifying `VID 0x1D50 / PID 0x6197` runtime USB enumeration after `boot1` exits to Xous.
  3. Verifying `usb-bao1x` `SerialHookBinary` + `serial_send` round-trip over real Corigine UDC endpoints with Android `UsbManager` (Milestone 2B.3).
  4. Verifying physical USB cable unplug/replug recovery in `mobiledabao-agent`.

---

## 9. Remaining Limitations

1. Android USB CDC-ACM host transport is not implemented yet (Milestone 2B.3).
2. `mobiledabao-agent` has been compiled and packaged into `apps.uf2`, not yet flashed or executed on physical silicon.
3. Upstream `usb-bao1x` `Opcode::SerialFlush` panics if called while `BinaryListener` is parked and `serial_buf` is non-empty (`main.rs:751`); mitigated by avoiding `SerialFlush` in `XousUsbBackend::flush_tx()`.
4. `mobiledabao-agent` currently depends on `C:\xous-core` workspace registration (`C:\xous-core\apps-dabao\mobiledabao-agent\`) referencing MobileDabao crates via absolute path.
