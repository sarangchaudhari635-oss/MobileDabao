# Feature Status Matrix — MobileDabao (Milestone 1)

| Capability / Feature | Owner | Milestone 1 Status | Planned Milestone | Evidence / Reason |
|---|---|---|---|---|
| Android Project & Compose Navigation (7 screens) | Phone (Android) | `AVAILABLE` (APK built & unit-tested) | Milestone 1 | Compiled via Gradle 8.11.1 (`app-debug.apk`); `FoundationCoreTest` 3/3 passed |
| Room Database & Structured Logging | Phone (Android) | `AVAILABLE` (compiled & schema exported) | Milestone 1 / 8 | `MobileDabaoDatabase` (`audit_records`, `log_events`, `1.json`) + `StructuredLogger` |
| Central Error Handling & Settings | Phone (Android) | `AVAILABLE` (compiled & unit-tested) | Milestone 1 | `ErrorHandler`, `SettingsRepository` (Dark/Light/System theme, timeout) |
| Device Capability Registry & Permission Manager | Phone (Android) | `AVAILABLE` (compiled) | Milestone 1 | Queries real `PackageManager`, `WifiManager`, `BluetoothManager`, `UsbManager` |
| Android USB Host Detection (`UsbManager`) | Android USB Host | `AVAILABLE` (implemented & unit-tested; physical OTG test pending) | Milestone 2B.3 | Dynamic CDC descriptor discovery, Android 16 permission flow, CDC control setup, bulk transport, and request manager implemented |
| Dabao USB CDC-ACM Communication | Dabao Hardware | `NOT_VERIFIED` (physically) / `AVAILABLE` (firmware `mobiledabao-agent` & Android transport built) | Milestone 2 | Both `mobiledabao-agent` (`apps.uf2`) and Android `AndroidUsbCdcTransport` are built and unit-tested; physical Oppo F33 Pro 5G + Dabao OTG round-trip remains unverified |
| Operator Terminal & Live Command History | Phone + Dabao | `NOT_IMPLEMENTED` | Milestone 3 | UI & command execution terminal planned for Milestone 3 |
| Phone Wi-Fi Radio Availability Check | Phone (Android) | `AVAILABLE` / `PERMISSION_REQUIRED` / `UNAVAILABLE` (live OS check) | Milestone 1 | Live system state via `WifiManager` |
| Wi-Fi Security Auditing & Scanning | Phone (Android) | `NOT_IMPLEMENTED` | Milestone 4 | Uses phone Wi-Fi APIs only; Dabao has no Wi-Fi radio |
| Phone BLE Radio Availability Check | Phone (Android) | `AVAILABLE` / `PERMISSION_REQUIRED` / `UNAVAILABLE` (live OS check) | Milestone 1 | Live system state via `BluetoothManager` |
| BLE Scanning & GATT Auditing | Phone (Android) | `NOT_IMPLEMENTED` | Milestone 5 | Uses phone BLE APIs only; Dabao has no BLE radio |
| USB HID / BadUSB Research | Dabao Hardware | `NOT_VERIFIED` / `NOT_IMPLEMENTED` | Milestone 6 | `services/usb-bao1x` declares `NKROBootKeyboard` + `RawFido` in composite descriptor, but HID enumeration/input on Dabao+Android is physically unverified (deferred to Milestone 6) |
| GPIO, BIO, SPI/I2C/UART, Crypto & TRNG Labs | Dabao Hardware | `HARDWARE_REQUIRED` / `NOT_IMPLEMENTED` | Milestone 7 | Requires connected Dabao + `xous-core` driver bindings; 3.3V-only |
| JSON / HTML / PDF Evidence Export | Phone (Android) | `NOT_IMPLEMENTED` | Milestone 8 | Unified audit report exporter planned for Milestone 8 |
| Rust Firmware Workspace (`proto`, `hal`, `cmd`, `agent-core`, `dabao-firmware`) | Dabao Firmware | `AVAILABLE` (17 host unit tests pass; `apps.uf2` built for `riscv32imac-unknown-xous-elf`) | Milestone 1 / 2B.1 / 2B.2 | All crates tested on host & cross-compiled for `riscv32imac-unknown-none-elf` and `riscv32imac-unknown-xous-elf`; physical flashing/runtime execution pending |
