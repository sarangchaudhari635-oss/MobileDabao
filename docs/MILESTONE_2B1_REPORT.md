# Milestone 2B.1 Report: Firmware Toolchain and Protocol Preparation

> **Scope:** Toolchain verification on Windows, streaming protocol accumulator, HAL flush trait, and command processor `poll_once` loop. No Dabao flashing, no bootloader changes, no Android USB transport code, and no physical device claims.

---

## 1. Upstream Xous Toolchain Verification (Task 1)

### Source References Inspected (`C:\xous-core`, `dev` @ `96ea02190b47568068e36793f96078f8274b035a`)
- `README.md:56-68` & `README-baochip.md:12` — Documents build command `cargo xtask dabao dabao-console` and output UF2 artifacts (`loader.uf2`, `xous.uf2`, `apps.uf2`).
- `apps-dabao/README.md:5-7` — Notes `cargo xtask dabao dabao-console --no-timestamp --kernel-feature debug-proc`.
- `xtask/src/main.rs:45-49, 257-265, 1007-1046` — Defines `TARGET_TRIPLE_RISCV32 = "riscv32imac-unknown-xous-elf"` (userland/services/apps) and `TARGET_TRIPLE_RISCV32_KERNEL = "riscv32imac-unknown-none-elf"` (kernel/loader/baremetal), plus `install-toolchain` task and `dabao` target service list (`xous-ticktimer`, `keystore`, `xous-log`, `xous-names`, `usb-bao1x`, `bao1x-hal-service`).
- `xtask/src/utils.rs:14, 182-350` — Downloads custom Xous target sysroot matching `rustc` version (`1.99.1`) from `https://api.github.com/repos/betrusted-io/rust/releases`.

### Toolchain & Build Probe Results
1. **Installed Host Tools:** `rustc 1.99.1 (58cf8f9c3 2026-10-13)`, `cargo 1.99.1 (5f94df478 2026-08-27)`, `riscv32imac-unknown-none-elf`.
2. **Xous Toolchain Installation (`cargo xtask install-toolchain`):**
   - **Result:** **PASSED** (exit code `0`, `35s`).
   - Downloaded `https://github.com/betrusted-io/rust/releases/download/1.99.1.1/riscv32imac-unknown-xous_1.99.1.zip` (`27,400,029` bytes) and extracted into `C:\Users\Sarang Chaudhari\.rustup\toolchains\stable-x86_64-pc-windows-msvc`.
   - Verified `riscv32imac-unknown-none-elf` kernel target already present.
3. **Upstream Dabao Build Probe (`cargo xtask dabao dabao-console`):**
   - **Result:** **PASSED** (exit code `0`, `3m49s`).
   - Compiled loader, kernel, core services (`usb-bao1x`, `bao1x-hal-service`, etc.), and detached `dabao-console`, signed images with dev keys, and generated:
     - `C:\xous-core\target\riscv32imac-unknown-xous-elf\release\loader.uf2` (`242,176` bytes)
     - `C:\xous-core\target\riscv32imac-unknown-xous-elf\release\xous.uf2` (`2,369,024` bytes)
     - `C:\xous-core\target\riscv32imac-unknown-xous-elf\release\apps.uf2` (`607,744` bytes)
   - **Windows Compatibility Note:** Builds cleanly natively on Windows with `LongPathsEnabled = 1` and MSVC linker (`Visual Studio 2022`). No WSL or Linux VM required.

---

## 2. Firmware Workspace Code Changes (Tasks 2–4)

1. **`firmware/crates/mobiledabao-proto/src/lib.rs`:**
   - Added fixed-capacity `#![no_std]` `FrameAccumulator` (`ACCUMULATOR_CAPACITY = MAX_FRAME_BYTES * 2 = 2084` bytes, zero heap allocation / bounded memory).
   - Handles partial frames across reads (including `MAGIC` `[0x4D, 0x44]` split across two reads), multiple complete frames in one push, garbage-prefix resynchronization (`InvalidMagic`), protocol version validation (`UnsupportedVersion`), message type validation (`InvalidMessageType`), payload length bounds (`PayloadTooLarge`), and CRC-16/CCITT-FALSE verification (`CrcMismatch`).
   - Added unit tests covering all scenarios (7 total tests in `mobiledabao-proto`).
2. **`firmware/crates/mobiledabao-hal/src/usb.rs`:**
   - Added `fn flush(&mut self) -> Result<(), HalError>` to `UsbCdcTransport`, matching `usb-bao1x::UsbHid::serial_flush()` / `Bao1xUsb::serial_flush_irq_safe()`.
   - Kept `UnboundUsbCdc` returning `Err(HalError::DriverNotBound)` across `read_packet`, `write_packet`, and `flush` (`is_configured() == false`).
3. **`firmware/crates/mobiledabao-cmd/src/lib.rs`:**
   - Added `FirmwareContext::poll_once(&mut self, accum: &mut FrameAccumulator) -> PollOutcome` and `write_all_bounded()`.
   - Reads available bytes from `UsbCdcTransport`, feeds `FrameAccumulator`, logs and discards malformed frames while resyncing, dispatches complete `Request` frames via `build_response_frame` (`Ping` -> `"PONG"`, `Identify`, `GetVersion`, `GetCapabilities`), handles partial writes, and flushes after writing responses.
   - Added unit test `poll_once_handles_split_ping_partial_write_and_flush` using an in-memory test harness transport (without fabricating hardware drivers).

---

## 3. Workspace Build & Test Results (Task 5)

| Command | Environment | Result | Details |
|---|---|---|---|
| `cargo test --workspace` (in `firmware/`) | Unsandboxed (MSVC `link.exe` in `VS 2022`) | **PASSED** | **12 passed, 0 failed** (`mobiledabao-proto`: 7, `mobiledabao-cmd`: 3, `mobiledabao-hal`: 2, `dabao-firmware`: 0). |
| `cargo check --workspace --target riscv32imac-unknown-none-elf` | Sandboxed & Unsandboxed | **PASSED** | 0 errors across all 4 `#![no_std]` crates. |
| `cargo xtask install-toolchain` (in `C:\xous-core`) | Unsandboxed (network + `.rustup`) | **PASSED** | Installed `riscv32imac-unknown-xous-elf` (`1.99.1.1`). |
| `cargo xtask dabao dabao-console` (in `C:\xous-core`) | Unsandboxed | **PASSED** | Built & signed `loader.uf2`, `xous.uf2`, `apps.uf2` in `3m49s`. |

### Observed Limitations / Warnings
- **Sandboxed Host Linking:** Inside the restricted sandbox, `cargo test --workspace` fails at the final MSVC link step (`linker link.exe not found`) because Visual Studio 2022 Build Tools reside outside the workspace; running `cargo test --workspace` unsandboxed resolves `link.exe` cleanly.
- **OneDrive Incremental Hard-Link Warnings:** Cargo emits `hard linking files in the incremental compilation cache failed. copying files instead` warnings because the workspace is inside OneDrive (harmless).
- **Physical Capabilities Unchanged:** Dabao USB CDC and HID remain `NOT_VERIFIED` physically; no flashing or phone OTG tests were performed.

---

## 4. Recommended Next Step (Milestone 2B.2)

1. Implement a dedicated Xous `apps-dabao` binary agent (`mobiledabao-agent`, **without** `ConsoleListener`) that wraps `usb-bao1x::UsbHid` (`serial_wait_binary`, `serial_send`, `serial_flush`, `status`) into `mobiledabao_hal::usb::UsbCdcTransport` and runs `FirmwareContext::poll_once()` on Dabao, built via `cargo xtask dabao mobiledabao-agent`.
2. In parallel/sequence, implement the Android `UsbManager` host discovery, permission flow, composite CDC interface/endpoint binding, `SET_LINE_CODING` / `SET_CONTROL_LINE_STATE` control setup, and `UsbProtocolClient` in `com.mobiledabao.usb`, followed by physical `PING` -> `PONG` verification on the Oppo F33 Pro 5G + Dabao board.
