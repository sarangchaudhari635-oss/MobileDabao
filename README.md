# MobileDabao

**Portable Android-Controlled Cybersecurity Research & Hardware Auditing Platform**

MobileDabao pairs a non-rooted **Android 16 smartphone (Oppo F33 Pro 5G / `UT56`)** over **USB-C OTG** with a **Baochip-1x Dabao** development board running **`#![no_std]` Rust + Xous** firmware. It enforces strict hardware-truthful reporting: wireless modules execute solely on the phone's own radios, Dabao handles USB/hardware operations over a custom CRC-verified binary CDC-ACM framing protocol, and no component ever fabricates scan results or simulates hardware responses.

---

## Table of Contents

1. [Core Capabilities & Honest Verification Status](#core-capabilities--honest-verification-status)
2. [System Architecture](#system-architecture)
3. [Hardware Baseline & Electrical Constraints](#hardware-baseline--electrical-constraints)
4. [MobileDabao Binary Wire Protocol (v1)](#mobiledabao-binary-wire-protocol-v1)
5. [Repository Structure](#repository-structure)
6. [Build, Test & Flash Workflows](#build-test--flash-workflows)
7. [Firmware Engineering Notes & Upstream Errata](#firmware-engineering-notes--upstream-errata)
8. [Roadmap & Documentation Index](#roadmap--documentation-index)

---

## Core Capabilities & Honest Verification Status

MobileDabao distinguishes between **compiled/unit-tested software**, **physical silicon verification**, **Android OTG integration**, and **future roadmap modules**:

| Capability / Subsystem | Owner | Current Status | Verification Evidence |
|---|---|---|---|
| **Android 7-Screen Compose App & Room Audit DB** | Phone (`android/`) | `AVAILABLE` | Gradle 8.11.1 (`AGP 8.9.1`, `Kotlin 2.1.10`, `compileSdk=36`, `targetSdk=36`, `minSdk=29`); installed on `UT56` (`com.mobiledabao`) |
| **Android USB Host CDC-ACM Transport & Codec** | Phone (`android/`) | `AVAILABLE` (unit-tested) | Dynamic `0x02/0x02` + `0x0A` endpoint discovery, Android 16 `FLAG_MUTABLE` permission flow, `SET_LINE_CODING`/`SET_CONTROL_LINE_STATE`, epoch guard, `UsbRequestManager` |
| **Rust `#![no_std]` Firmware Crates** | Dabao (`firmware/`) | `AVAILABLE` (tested) | `mobiledabao-proto`, `mobiledabao-hal`, `mobiledabao-cmd`, `mobiledabao-agent-core`, `dabao-firmware` pass host tests and `riscv32imac-unknown-none-elf` check |
| **Xous Detached Agent (`mobiledabao-agent`)** | Dabao (`xous-core`) | `AVAILABLE` (built & flashed) | Built via `cargo xtask dabao mobiledabao-agent`; flashed (`loader.uf2`, `xous.uf2`, `apps.uf2`) to Dabao `NNBT1T` (`boot1 v0.10.0-61-g5397e1b48`) |
| **Physical Dabao USB CDC-ACM (`0x1D50:0x6197`)** | Dabao Silicon (`COM9`) | `VERIFIED` (PC host) | Live round-trips on `COM9`: `PING` -> `PONG`, `IDENTIFY` -> `baochip-1x-dabao`, `GET_VERSION` -> `0.1.0`, `GET_CAPABILITIES` -> `0x01` |
| **Android OTG ↔ Dabao Round-Trip** | Phone + Dabao | `NOT_VERIFIED` | `app-debug.apk` installed on `UT56`; live Android USB Host OTG capture & Room DB logs pending |
| **Operator Terminal & Live Command History** | Phone + Dabao | `NOT_IMPLEMENTED` | Planned for Milestone 3 |
| **Wi-Fi Security Auditing** | Phone Radio | `NOT_IMPLEMENTED` | Live `WifiManager` availability check active; scanning/auditing planned for Milestone 4 (Dabao has no Wi-Fi radio) |
| **BLE Scanning & GATT Auditing** | Phone Radio | `NOT_IMPLEMENTED` | Live `BluetoothManager` availability check active; scanning/GATT planned for Milestone 5 (Dabao has no BLE radio) |
| **USB HID / BadUSB Security Research** | Dabao Hardware | `NOT_VERIFIED` / `NOT_IMPLEMENTED` | Composite descriptor exposes `NKROBootKeyboard` + `RawFido` (`0x1D50:0x6197`); controlled HID testing planned for Milestone 6 |
| **Physical Hardware Lab (GPIO / BIO / I2C / SPI / UART / Crypto / TRNG)** | Dabao Hardware | `HARDWARE_REQUIRED` / `NOT_IMPLEMENTED` | Unbound safety-checked HAL traits implemented; concrete driver binding planned for Milestone 7 |
| **Unified Audit & Export Engine (`JSON` / `HTML` / `PDF`)** | Phone (`android/`) | `NOT_IMPLEMENTED` | Room schema (`audit_records`, `log_events`, `1.json`) ready; exporters planned for Milestone 8 |

---

## System Architecture

### Architectural Responsibility Split

```mermaid
flowchart LR
    subgraph PHONE["Android 16 Host — Oppo F33 Pro 5G (com.mobiledabao)"]
        UI["Jetpack Compose UI (7 Screens)"] --> VM["MainViewModel & Repositories"]
        VM --> RF["Native Phone RF APIs (WifiManager / BluetoothManager)"]
        VM --> DB["Room Database (AuditRecordEntity / LogEventEntity)"]
        VM --> USB_CTRL["UsbHostController + CdcDescriptorInspector"]
        USB_CTRL --> CDC_TX["AndroidUsbCdcTransport + UsbRequestManager (MAX_IN_FLIGHT = 1)"]
        CDC_TX --> KCODEC["UsbProtocolCodec + AndroidFrameAccumulator (2084B)"]
    end

    subgraph OTG["USB-C OTG (USB 2.0 HS Composite — VID 0x1D50 / PID 0x6197)"]
        EP["CDC Control (0x02/0x02) + CDC Data (0x0A, 512B Bulk IN/OUT) + HID (Kbd + FIDO)"]
    end

    subgraph DABAO["Baochip-1x Dabao — Xous RTOS (riscv32imac-unknown-xous-elf)"]
        USB_SVC["usb-bao1x Service (SerialHookBinary / SerialSendDataBlocking)"]
        AGENT["mobiledabao-agent (apps.uf2, ConsoleListener DISABLED)"]
        CORE["mobiledabao-agent-core (BinarySerialTransport + AgentRunner)"]
        CMD["mobiledabao-cmd (FirmwareContext::poll_once)"]
        PROTO["mobiledabao-proto (FrameAccumulator + CRC-16/CCITT-FALSE)"]
        HAL["mobiledabao-hal (#![no_std] Safety-Guarded Traits)"]

        USB_SVC <--> AGENT <--> CORE <--> CMD
        CMD <--> PROTO
        CMD <--> HAL
    end

    KCODEC <-->|"MobileDabao v1 Binary Frames (CRC-16)"| EP <--> USB_SVC
```

### Design Invariants

- **Strict Responsibility Separation:** Wi-Fi and BLE research run purely on Android APIs; Dabao never spoofs wireless hardware.
- **No-Fabrication Guarantee:** Every screen state, capability entry, and audit record originates from a real OS query, a real USB response, or an explicit static hardware limitation notice.
- **Zero `ConsoleListener` Conflict:** `mobiledabao-agent` never invokes `serial_console_input_injection()`, preventing `usb-bao1x` from hijacking binary CDC traffic into keystrokes.
- **Epoch-Guarded USB Transport:** `AndroidUsbCdcTransport` tracks an atomic connection epoch across `writeMutex` and `readMutex` so stale USB handles cannot write after OTG disconnect/reconnect.

---

## Hardware Baseline & Electrical Constraints

### Target Devices

- **Host Smartphone:** Oppo F33 Pro 5G (`UT56`), Android 16 (`API 36`), non-rooted, USB Host (`android.hardware.usb.host`). ColorOS requires enabling **Settings -> OTG connection** manually (auto-disables after ~10 minutes idle).
- **Target Board:** Original Baochip-1x Dabao (`dabao_v3c` / `bao2-0`, Stepping `A0`), no external MCUs or external wireless adapters.

### Electrical & Pin Safety Rules

> [!WARNING]
> **Baochip-1x Dabao I/O is strictly 3.3 V.** Pins are **not 5 V tolerant**, there are **no internal pull-downs**, and there is **no user-controllable status LED** on the board.

| Pin / Interface | Assignment | Constraint |
|---|---|---|
| `PC13` | `PROG` button / USB `SE0` control | Reserved; `mobiledabao-hal` rejects GPIO binding (`HalError::ReservedPin`) |
| `PB13` / `PB14` | `UART2` (`RX` / `TX`) | Default debug log console at `1,000,000` baud `8N1` |
| `PB11` / `PB12` | `I2C0` | Default hardware I2C bus |
| USB Bootloader (`boot1`) | `VID 0x1D50 / PID 0x6196` | Presents `128 MiB` virtual FAT32 volume `BAOCHIP` + CDC console |
| USB Xous Runtime | `VID 0x1D50 / PID 0x6197` | Composite device: Raw FIDO (`MI_00`), NKRO Boot Keyboard (`MI_01`), CDC-ACM (`MI_02`) |

---

## MobileDabao Binary Wire Protocol (v1)

Shared identically between Rust (`firmware/crates/mobiledabao-proto`) and Kotlin (`android/.../usb/protocol/UsbProtocolCodec.kt`). All multi-byte fields are **little-endian**.

### Frame Layout (`18` to `1042` bytes)

| Byte Offset | Width | Field | Description |
|---|---:|---|---|
| `0..2` | 2 | `magic` | `0x4D, 0x44` (`"MD"`) |
| `2` | 1 | `version` | `0x01` |
| `3` | 1 | `msg_type` | `1 = Request`, `2 = Response`, `3 = Event` |
| `4..8` | 4 | `request_id` | Unsigned 32-bit correlation ID (LE) |
| `8..10` | 2 | `command_id` | 16-bit command opcode (LE) |
| `10..12` | 2 | `status_or_error` | `0x0000` for requests; `ResponseStatus` for responses |
| `12..14` | 2 | `payload_len` | `N` (`0..=1024`) |
| `14..16` | 2 | `flags` | Reserved (`0x0000`) |
| `16..16+N` | `N` | `payload` | UTF-8 / binary payload |
| `16+N..18+N` | 2 | `crc16` | **CRC-16/CCITT-FALSE** (`poly = 0x1021`, `init = 0xFFFF`) over `0..16+N` (LE) |

### Implemented Commands & Status Codes

| Command | Opcode | Observed Dabao Response Payload |
|---|---:|---|
| `PING` | `0x0001` | `"PONG"` |
| `IDENTIFY` | `0x0002` | `"baochip-1x-dabao"` |
| `GET_VERSION` | `0x0003` | `"0.1.0"` |
| `GET_CAPABILITIES` | `0x0004` | `0x01` (`bit 0 = usb_cdc_bound`; bits `1..5` remain `0` until later milestones) |

- **Response Statuses:** `0x0000 Ok`, `0x0001 UnsupportedCommand`, `0x0002 NotImplemented`, `0x0003 InvalidParam`, `0x0004 Busy`, `0x0005 HardwareError`, `0x0006 DriverNotBound`, `0x0007 PermissionOrSafetyDenied`.
- **Stream Resynchronization:** Both `FrameAccumulator` (Rust) and `AndroidFrameAccumulator` (Kotlin) operate inside a fixed `2084`-byte ring/linear buffer (`2 * MAX_FRAME_BYTES`) with automatic `"MD"` magic resynchronization across split USB transfers, coalesced frames, and corrupted CRC frames.

---

## Repository Structure

```text
hardware+mobile/
├── README.md                                  # Master engineering guide & status
├── .gitignore                                 # Ignores build/target, IDE files, APKs, local.properties
├── android/                                   # Android 16 Jetpack Compose application (Gradle 8.11.1)
│   ├── app/
│   │   ├── build.gradle.kts                   # AGP 8.9.1, Kotlin 2.1.10, KSP, Room 2.7.0, Compose BOM 2025.04.00
│   │   ├── schemas/.../1.json                 # Exported Room database schema
│   │   └── src/
│   │       ├── main/AndroidManifest.xml       # USB Host feature, Android 16 Wi-Fi/BLE/Location permissions
│   │       ├── main/java/com/mobiledabao/
│   │       │   ├── app/                       # AppContainer DI, MainActivity, MainViewModel
│   │       │   ├── audit/                     # MobileDabaoDatabase, AuditRecordEntity, LogEventEntity, AuditRepository
│   │       │   ├── ble/                       # BleRepository (live adapter/permission snapshot)
│   │       │   ├── core/                      # DeviceCapabilityRegistry, PermissionManager, StructuredLogger, ErrorHandler
│   │       │   ├── hardware/                  # HardwareLabRepository (3.3V safety notice & deferred labs)
│   │       │   ├── hid/                       # HidRepository (explicitly NOT_VERIFIED until Milestone 6)
│   │       │   ├── reports/                   # ReportsRepository (JSON/HTML/PDF roadmap)
│   │       │   ├── settings/                  # SettingsRepository (theme & timeout preferences)
│   │       │   ├── ui/                        # 7-screen Material 3 Compose drawer UI & theme
│   │       │   ├── usb/                       # UsbHostController, CdcDescriptorInspector, AndroidUsbCdcTransport, UsbRequestManager, UsbRepository
│   │       │   ├── usb/protocol/              # UsbProtocolCodec & AndroidFrameAccumulator
│   │       │   └── wifi/                      # WifiRepository (live radio/permission snapshot)
│   │       └── test/java/com/mobiledabao/     # 20 JVM unit tests (FoundationCore, UsbProtocolCodec, UsbRequestManager, AndroidUsbCdcTransport)
│   └── gradle/libs.versions.toml              # Centralized dependency catalog
├── firmware/                                  # Rust Cargo workspace (#![no_std])
│   ├── Cargo.toml
│   ├── README.md
│   └── crates/
│       ├── mobiledabao-proto/                 # Framed protocol codec, CRC-16/CCITT-FALSE, FrameAccumulator (7 tests)
│       ├── mobiledabao-hal/                   # Board pin safety constants & hardware abstraction traits (2 tests)
│       ├── mobiledabao-cmd/                   # FirmwareContext::poll_once(), partial-write retry, CommandId dispatch (3 tests)
│       ├── mobiledabao-agent-core/            # BinarySerialBackend, BinarySerialTransport, AgentRunner (5 tests)
│       └── dabao-firmware/                    # Board integration baseline crate
└── docs/                                      # Reconnaissance, architecture, protocol & milestone reports
```

---

## Build, Test & Flash Workflows

### 1. Android Application (`android/`)

Requires **JDK 21** and **Android SDK API 36** (`android/local.properties` pointing to your local SDK).

```powershell
Set-Location .\android
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

- **Unit Tests (`testDebugUnitTest`):** `20` tests (`FoundationCoreTest`: 3, `UsbProtocolCodecTest`: 7, `UsbRequestManagerTest`: 6, `AndroidUsbCdcTransportTest`: 4).
- **APK Output:** `android\app\build\outputs\apk\debug\app-debug.apk`.
- **Install via ADB:**

```powershell
adb devices -l
adb install -r -d .\android\app\build\outputs\apk\debug\app-debug.apk
```

### 2. Rust Firmware Workspace (`firmware/`)

```powershell
Set-Location .\firmware
cargo test --workspace
cargo check --workspace --target riscv32imac-unknown-none-elf
```

- **Host Unit Tests:** `17` tests (`mobiledabao-proto`: 7, `mobiledabao-agent-core`: 5, `mobiledabao-cmd`: 3, `mobiledabao-hal`: 2, `dabao-firmware`: 0).

### 3. Xous Target Firmware Build (`C:\xous-core`)

> [!IMPORTANT]
> **Build Coupling Note:** Producing flashable UF2 images (`loader.uf2`, `xous.uf2`, `apps.uf2`) currently requires the upstream `betrusted-io/xous-core` repository at `C:\xous-core` (`dev` @ `96ea02190b47568068e36793f96078f8274b035a`), where `"apps-dabao/mobiledabao-agent"` is registered in `C:\xous-core\Cargo.toml` and consumes the `firmware/crates/*` crates by path.

```powershell
Set-Location C:\xous-core
cargo xtask dabao mobiledabao-agent
```

Artifacts are emitted to `C:\xous-core\target\riscv32imac-unknown-xous-elf\release\`:
- `loader.uf2`
- `xous.uf2`
- `apps.uf2`

### 4. Flashing & Recovery on Baochip-1x Dabao (`boot1`)

> [!CAUTION]
> **Developer Key & Secret Erasure Notice:** Images produced by `cargo xtask dabao mobiledabao-agent` are signed with `devkey/dev.key` (slot 3). Booting developer-signed firmware sets the irreversible `DEVELOPER_MODE` one-way counter and erases initial factory collateral secrets (and will be rejected if `boot1` `lockdown` was previously executed).

1. **Enter `boot1` UF2 Mode:** Hold `PROG` (closest to USB-C) while plugging Dabao into USB, or hold `PROG` and tap `RESET` (farthest from USB-C). Confirm the `128 MiB` FAT32 volume labeled `BAOCHIP` mounts (`VID 0x1D50 / PID 0x6196`).
2. **Copy All Three Images in Order:**
   1. `loader.uf2`
   2. `xous.uf2`
   3. `apps.uf2`
3. **Eject & Boot:** Safely eject `BAOCHIP`, then press `PROG` once (or send `boot` on the `boot1` serial console) to jump into Xous (`VID 0x1D50 / PID 0x6197`).
4. **Recovery:** `boot0` and `boot1` are never modified by UF2 application flashes. If an image fails signature validation or hangs, hold `PROG` + tap `RESET` to return to `BAOCHIP` and re-copy valid `loader.uf2`, `xous.uf2`, and `apps.uf2`.

---

## Firmware Engineering Notes & Upstream Errata

1. **Upstream `Opcode::SerialFlush` Panic Avoided:** Upstream `C:\xous-core\services\usb-bao1x\src\main.rs:751` calls `buf.d.copy_from_slice(...)` into an empty `Vec` when `BinaryListener` is active with queued `serial_buf` bytes, panicking `usb-bao1x`. `mobiledabao-agent` avoids calling `SerialFlush`, relying on `SerialSendDataBlocking` (`serial_send()`) + `LinkStatus` checks instead.
2. **Xous Detached App Stack Sizing:** Default Xous user stacks reserve `STACK_PAGE_COUNT = 8` (`32 KiB` with only the first `4 KiB` page initially mapped). `mobiledabao-agent-core` avoids large stack buffers (`pull_from_backend` reads directly into `rx_staging`), and `mobiledabao-agent` enables `hal.set_preemption(true)` while running `Box::new(AgentRunner)` inside a `64 KiB`-stack worker thread alongside a `32 KiB`-stack `SerialHookBinary` RX thread.
3. **Physical Verification on Windows `COM9`:** Confirmed bidirectional CDC-ACM protocol framing against `mobiledabao-agent` via Python `pyserial` (`115200` baud, DTR/RTS asserted):
   - `PING` -> `4d440102010000000100000004000000504f4e47f6bb` (`"PONG"`)
   - `IDENTIFY` -> `"baochip-1x-dabao"`
   - `GET_VERSION` -> `"0.1.0"`
   - `GET_CAPABILITIES` -> `0x01`

---

## Roadmap & Documentation Index

| Milestone | Scope | Status |
|---|---|---|
| **M0** | Hardware capability, USB feasibility, environment & limitation reconnaissance | Complete |
| **M1** | Android Gradle/Compose/Room foundation & Rust `#![no_std]` workspace | Complete |
| **M2A** | Upstream `betrusted-io/xous-core` USB CDC-ACM research (`services/usb-bao1x`) | Complete |
| **M2B.1–M2B.2** | `riscv32imac-unknown-xous-elf` toolchain, bounded streaming protocol & `mobiledabao-agent` | Complete |
| **M2B.3** | Android USB Host CDC-ACM transport, descriptor discovery, permission flow & RPC manager | Complete |
| **M2B.4** | Physical UF2 flash, APK install (`UT56`), PC `COM9` CDC verification; **Android OTG test pending** | In Progress |
| **M3–M10** | Operator Terminal, Phone Wi-Fi/BLE Audits, USB HID Research, Hardware Lab, Reports, Final Matrix | Planned |

### Engineering Reports (`docs/`)

- **Baseline & Architecture:** [HARDWARE_CAPABILITY_REPORT.md](docs/HARDWARE_CAPABILITY_REPORT.md) | [USB_FEASIBILITY_REPORT.md](docs/USB_FEASIBILITY_REPORT.md) | [SOFTWARE_ENVIRONMENT.md](docs/SOFTWARE_ENVIRONMENT.md) | [PROJECT_ARCHITECTURE.md](docs/PROJECT_ARCHITECTURE.md) | [KNOWN_LIMITATIONS.md](docs/KNOWN_LIMITATIONS.md)
- **Live Architecture & Specs:** [ARCHITECTURE.md](docs/ARCHITECTURE.md) | [ANDROID_SETUP.md](docs/ANDROID_SETUP.md) | [FIRMWARE_ARCHITECTURE.md](docs/FIRMWARE_ARCHITECTURE.md) | [USB_PROTOCOL.md](docs/USB_PROTOCOL.md) | [FEATURE_STATUS.md](docs/FEATURE_STATUS.md) | [DEVELOPMENT_LOG.md](docs/DEVELOPMENT_LOG.md)
- **Milestone Reports:** [MILESTONE_2A_USB_FEASIBILITY.md](docs/MILESTONE_2A_USB_FEASIBILITY.md) | [MILESTONE_2B1_REPORT.md](docs/MILESTONE_2B1_REPORT.md) | [MILESTONE_2B2_REPORT.md](docs/MILESTONE_2B2_REPORT.md) | [MILESTONE_2B3_REPORT.md](docs/MILESTONE_2B3_REPORT.md) | [MILESTONE_2B4_STAGE_A_REPORT.md](docs/MILESTONE_2B4_STAGE_A_REPORT.md)
