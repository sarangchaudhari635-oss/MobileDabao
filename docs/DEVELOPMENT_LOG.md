# MobileDabao Development Log

## Milestone 0 — Repository & Hardware Reconnaissance (2026-12-05)
- Inspected workspace (`c:\Users\Sarang Chaudhari\OneDrive\Desktop\hardware+mobile`): empty directory, no existing repo/SDK.
- Verified Rust (`rustc 1.99.1`, `cargo 1.99.1`, `riscv32imac-unknown-none-elf`), JDK 21 (`21.0.12.1`), and Git (`2.51.0`).
- Identified missing Android Studio / Android SDK (`ANDROID_HOME` absent, `%LOCALAPPDATA%\Android\Sdk` absent, no `adb`/`gradle`).
- Authored baseline reports: `HARDWARE_CAPABILITY_REPORT.md`, `USB_FEASIBILITY_REPORT.md`, `SOFTWARE_ENVIRONMENT.md`, `PROJECT_ARCHITECTURE.md`, and `KNOWN_LIMITATIONS.md`.

---

## Milestone 1 — Project Foundation & Architecture (2026-12-05)

### Implemented
- **Android Application (`android/`):**
  - Gradle Kotlin DSL project (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 29`, Kotlin `2.1.10`, AGP `8.9.1`, Compose BOM `2025.04.00`, Room `2.7.0` with KSP).
  - Logical modules under `com.mobiledabao.*`: `app`, `core`, `usb`, `wifi`, `ble`, `hid`, `hardware`, `audit`, `reports`, `settings`, `ui`.
  - `DeviceCapabilityRegistry` inspecting real Android `PackageManager`, `WifiManager`, `BluetoothManager`, and `UsbManager` states with all 7 required states (`AVAILABLE`, `UNAVAILABLE`, `PERMISSION_REQUIRED`, `HARDWARE_REQUIRED`, `NOT_VERIFIED`, `NOT_IMPLEMENTED`, `ERROR`).
  - Room database (`MobileDabaoDatabase`) with `AuditRecordEntity` and `LogEventEntity`, wired to `StructuredLogger` and `ErrorHandler`.
  - Material 3 Compose UI with 7 navigation screens (`Dashboard`, `Wi-Fi Audit`, `BLE Audit`, `USB / HID`, `Hardware Lab`, `Audit History`, `Settings`), Dark/Light/System theme support, and zero fake data or non-functional buttons.
- **Rust Firmware Workspace (`firmware/`):**
  - `#![no_std]` workspace separating `mobiledabao-proto`, `mobiledabao-hal`, `mobiledabao-cmd`, and `dabao-firmware`.
  - Framed wire protocol v1 with CRC-16/CCITT-FALSE, request ID, command ID, status codes, timeout/flow-control constants.
  - Honest unbound HAL implementations returning `DriverNotBound` / `ReservedPin(13)` without fabricated drivers.
- **Documentation (`docs/`):**
  - Created `ARCHITECTURE.md`, `ANDROID_SETUP.md`, `FIRMWARE_ARCHITECTURE.md`, `USB_PROTOCOL.md`, `FEATURE_STATUS.md`, and `DEVELOPMENT_LOG.md`.

### Build & Test Verification Results
- **Rust Host Unit Tests (`cargo test --workspace`):** **PASSED** — 6 unit tests passed, 0 failed (`mobiledabao-proto`: 2, `mobiledabao-hal`: 2, `mobiledabao-cmd`: 2). Warning observed: OneDrive filesystem does not support hard linking incremental compilation cache files (`copying files instead`).
- **Rust Target Check (`cargo check --workspace --target riscv32imac-unknown-none-elf`):** **PASSED** — All 4 `#![no_std]` crates compiled/checked cleanly for RV32IMAC (same OneDrive incremental hard-link warning).
- **Android Post-Installation Verification (2026-12-05):**
  - **Android SDK Located:** `C:\Users\Sarang Chaudhari\AppData\Local\Android\Sdk` (with `platforms/android-36`, `platforms/android-37.0`, `build-tools/36.0.0`, `platform-tools/adb.exe`; AGP 8.9.1 also resolved `build-tools/35.0.0`).
  - **Java / Gradle:** OpenJDK `21.0.12.1` (`JAVA_HOME`); Gradle `8.11.1` wrapper generated (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`).
  - **Fix Applied:** Corrected `kotlin-android` plugin ID in `android/gradle/libs.versions.toml` from `org.jetbrains.kotlin` to `org.jetbrains.kotlin.android`; created gitignored `android/local.properties` pointing to `sdk.dir`.
  - **Gradle Build (`.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon`):** **PASSED** (`BUILD SUCCESSFUL in 4m 55s`, 45 actionable tasks).
  - **Unit Tests (`testDebugUnitTest`):** **PASSED** — `com.mobiledabao.core.FoundationCoreTest`: 3 tests passed, 0 skipped, 0 failures, 0 errors.
  - **APK Output:** `android/app/build/outputs/apk/debug/app-debug.apk` generated; Room schema `1.json` exported via KSP.
  - **ADB Detection:** Initial check saw `0123456789ABCDEF unauthorized` (physical device RSA debugging prompt unaccepted); subsequent check saw `emulator-5554 device` (`sdk_gphone64_x86_64`) with no physical Oppo F33 Pro 5G authorized/connected.
  - **Milestone 2 Boundary Check:** Verified `AndroidManifest.xml`, `DeviceCapabilityRegistry.kt`, and `UsbRepository.kt` keep USB CDC `NOT_IMPLEMENTED` / `NOT_VERIFIED` with zero fake device communication or simulated `PONG` responses.

---

## Milestone 2A — Baochip USB CDC Research & Feasibility (2026-12-06)

- **Upstream Clone:** Cloned `https://github.com/betrusted-io/xous-core.git` (with tags) to `C:\xous-core` without touching MobileDabao repo.
  - Branch: `dev`, Commit: `96ea02190b47568068e36793f96078f8274b035a` (`v0.10.2-229-g96ea02190`).
- **Key Upstream Findings:**
  - Confirmed real USB CDC-ACM runtime support for Dabao in `services/usb-bao1x` (`VID 0x1D50`, `PID 0x6197`, `usbd-serial` 512B HS bulk endpoints, `SerialHookBinary` + `SerialSendDataBlocking`) backed by `libs/bao1x-hal/src/usb/driver.rs` (`CorigineUsb` + `CorigineWrapper` + `PC13` SE0 release in `board/dabao.rs`).
  - Separated `boot1` bootloader (`VID 0x1D50`, `PID 0x6196`, UF2 Mass Storage + CDC-ACM) from runtime Xous `apps-dabao` and `baremetal` (`Dabao-Baremetal`, currently using Precursor `0x1209:0x3613`).
  - Documented `CorigineUsb` `SetupPkt` EP0 receive handling for `SET_LINE_CODING` (`0x21, 0x20, wLength=7`) and Android 16 `UsbManager` composite CDC interface/endpoint discovery requirements.
- **Created:** `docs/MILESTONE_2A_USB_FEASIBILITY.md`.
- **Restrictions Honored:** No USB transport code written, no firmware flashed, Dabao bootloader untouched.

---

## Milestone 2B.1 — Firmware Toolchain & Protocol Preparation (2026-12-06)

- **Upstream Xous Toolchain Verification (`C:\xous-core`):**
  - Ran `cargo xtask install-toolchain`: downloaded and extracted `riscv32imac-unknown-xous_1.99.1.zip` (`27,400,029` bytes) from `betrusted-io/rust` release `1.99.1.1`.
  - Ran `cargo xtask dabao dabao-console`: **PASSED** (exit code `0`, `3m49s`), generating `loader.uf2` (`242,176` bytes), `xous.uf2` (`2,369,024` bytes), and `apps.uf2` (`607,744` bytes) under `C:\xous-core\target\riscv32imac-unknown-xous-elf\release\`.
- **Protocol, HAL & Command Processor Upgrades (`firmware/`):**
  - Implemented fixed-capacity `#![no_std]` `FrameAccumulator` (`ACCUMULATOR_CAPACITY = 2084`) in `mobiledabao-proto` with split-magic handling, multi-frame extraction, garbage resync, version/length/CRC validation, and 7 unit tests.
  - Added `UsbCdcTransport::flush(&mut self)` to `mobiledabao-hal` (matching `usb-bao1x::serial_flush` / `serial_flush_irq_safe`); kept `UnboundUsbCdc` returning `Err(HalError::DriverNotBound)`.
  - Added `FirmwareContext::poll_once()` + `PollOutcome` in `mobiledabao-cmd` handling stream reads, frame dispatch, bounded partial writes, and flush, with 3 unit tests.
- **Verification Results:**
  - `cargo test --workspace` (host MSVC linker, unsandboxed): **PASSED** — 12 tests passed (`mobiledabao-proto`: 7, `mobiledabao-cmd`: 3, `mobiledabao-hal`: 2, `dabao-firmware`: 0).
  - `cargo check --workspace --target riscv32imac-unknown-none-elf`: **PASSED** (0 errors).
- **Created:** `docs/MILESTONE_2B1_REPORT.md`; updated `docs/FIRMWARE_ARCHITECTURE.md`, `docs/FEATURE_STATUS.md`, and `docs/DEVELOPMENT_LOG.md`.
- **Restrictions Honored:** Dabao not flashed, bootloader untouched, Android USB transport not started, no `ConsoleListener` enabled, no physical capability marked `AVAILABLE`.

---

## Milestone 2B.2 — Xous Firmware Agent (`mobiledabao-agent`) (2026-12-06)

- **Architecture & Reuse:**
  - Created `#![no_std]` crate `firmware/crates/mobiledabao-agent-core` (`BinarySerialBackend`, bounded `BinarySerialTransport` respecting `UPSTREAM_SERIAL_BINARY_BUFLEN = 3840`, and `AgentRunner`).
  - Created Xous detached app `C:\xous-core\apps-dabao\mobiledabao-agent\` (`Cargo.toml`, `src/main.rs`) and registered `"apps-dabao/mobiledabao-agent"` in `C:\xous-core\Cargo.toml` without modifying `dabao-console`.
  - `mobiledabao-agent` reuses `mobiledabao-proto`, `mobiledabao-hal`, `mobiledabao-cmd`, and `mobiledabao-agent-core` directly by path dependency, never enables `ConsoleListener`, and spawns a dedicated `serial_wait_binary()` RX reader thread feeding a bounded `sync_channel(8)`.
  - Documented and avoided upstream `services/usb-bao1x/src/main.rs:751` `Opcode::SerialFlush` panic bug (`copy_from_slice` on empty `Vec`) while `BinaryListener` is parked.
- **Build & Test Results:**
  - `cargo test --workspace` (in `firmware/`, unsandboxed): **PASSED** — 17 unit tests passed (`mobiledabao-proto`: 7, `mobiledabao-agent-core`: 5, `mobiledabao-cmd`: 3, `mobiledabao-hal`: 2, `dabao-firmware`: 0).
  - `cargo check --workspace --target riscv32imac-unknown-none-elf`: **PASSED** (0 errors).
  - `cargo xtask dabao mobiledabao-agent` (in `C:\xous-core`): **PASSED** (exit code `0`, `45s`), producing `apps.uf2` (`353,792` bytes), `xous.uf2` (`2,369,024` bytes), `loader.uf2` (`242,176` bytes), and `mobiledabao-agent` ELF (`322,384` bytes).
- **Created:** `docs/MILESTONE_2B2_REPORT.md`; updated `FIRMWARE_ARCHITECTURE.md`, `FEATURE_STATUS.md`, and `DEVELOPMENT_LOG.md`.
- **Restrictions Honored:** Dabao not flashed, bootloader untouched, Android USB transport not started, physical capabilities not marked verified.

---

## Milestone 2B.3 — Android USB Host Transport (CDC-ACM) (2026-12-06)

- **Implemented (`android/`):**
  - `com.mobiledabao.usb.protocol.UsbProtocolCodec` & `AndroidFrameAccumulator`: Exact Kotlin mirror of `mobiledabao-proto` (16B little-endian header, CRC-16/CCITT-FALSE, 1024B max payload / 1042B max frame, bounded 2084B streaming accumulator).
  - `com.mobiledabao.usb.CdcDescriptorInspector`: Dynamic interface/endpoint discovery (`0x02/0x02` CDC Control, `0x0A` CDC Data, Bulk IN/OUT) distinguishing runtime (`0x1D50:0x6197`) from bootloader (`0x1D50:0x6196`).
  - `com.mobiledabao.usb.UsbHostController`: `UsbManager` device enumeration, explicit package-scoped `PendingIntent.FLAG_MUTABLE` permission requests, `RECEIVER_EXPORTED` / `RECEIVER_NOT_EXPORTED` attach/detach/permission receivers.
  - `com.mobiledabao.usb.AndroidUsbCdcTransport`: Claims CDC Control & Data interfaces, executes `SET_LINE_CODING` (`0x21/0x20`, 115200 8N1) and `SET_CONTROL_LINE_STATE` (`0x21/0x22`, `0x0003` DTR|RTS), serializes bulk I/O on `Dispatchers.IO` with finite timeouts and epoch-guarded disconnect cleanup.
  - `com.mobiledabao.usb.UsbRequestManager`: Enforces 1 in-flight request, request ID matching, 500–10000 ms timeout (`2000 ms` default), and `PING`, `IDENTIFY`, `GET_VERSION`, `GET_CAPABILITIES`.
  - Updated `UsbRepository`, `AppContainer`, `MainViewModel`, `MainActivity`, and `UsbHidResearchScreen` with live USB status, device list, real firmware telemetry, and action buttons.
- **Verification Results:**
  - `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon`: **PASSED** (`48s`, 45 actionable tasks).
  - Android Unit Tests: **20 passed, 0 skipped, 0 failures, 0 errors** (`FoundationCoreTest`: 3, `UsbProtocolCodecTest`: 7, `UsbRequestManagerTest`: 6, `AndroidUsbCdcTransportTest`: 4).
  - APK Output: `android/app/build/outputs/apk/debug/app-debug.apk` (`57,949,294` bytes).
- **Created:** `docs/MILESTONE_2B3_REPORT.md`; updated `ARCHITECTURE.md`, `ANDROID_SETUP.md`, `USB_PROTOCOL.md`, `FEATURE_STATUS.md`, and `DEVELOPMENT_LOG.md`.
- **Restrictions Honored:** Dabao not flashed, bootloader untouched, `ConsoleListener` not enabled, physical USB communication remains explicitly `NOT_VERIFIED`.
