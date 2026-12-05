# MobileDabao System Architecture (Updated Milestone 2B.3)

## 1. Overview

MobileDabao splits responsibilities cleanly between the **Oppo F33 Pro 5G (Android 16, non-rooted)** host application and the **Baochip-1x Dabao** Rust firmware:

- **Wireless modules (Wi-Fi & BLE)** execute exclusively via native Android system APIs using the smartphone's own radios. Dabao has zero Wi-Fi/BLE hardware and never claims RF capabilities.
- **Hardware & USB research modules** communicate over USB-C OTG (Android as USB Host, Dabao as USB CDC-ACM Device) using the MobileDabao v1 framed request/response protocol.
- **Truthful capability gating** enforces that every feature reports `AVAILABLE`, `UNAVAILABLE`, `PERMISSION_REQUIRED`, `HARDWARE_REQUIRED`, `NOT_VERIFIED`, `NOT_IMPLEMENTED`, or `ERROR` based on actual OS checks or real hardware responses.

---

## 2. Android Application Architecture (`android/`)

A single Android Gradle module (`:app`) organized into clean logical packages under `com.mobiledabao.*` using MVVM + Repository + Room + Jetpack Compose:

| Logical Module | Package | Responsibility |
|---|---|---|
| `app` | `com.mobiledabao.app`, `com.mobiledabao.ui.*` | `MobileDabaoApplication`, `AppContainer` DI, `MainViewModel`, `MainActivity` (USB lifecycle hook), Material 3 theme, 7-screen Compose navigation |
| `core` | `com.mobiledabao.core.*` | `FeatureAvailabilityState`, `CapabilityEntry`, `DeviceCapabilityRegistry`, `PermissionManager`, `AppError` & `ErrorHandler`, `StructuredLogger`, `AppConfig` |
| `usb` | `com.mobiledabao.usb`, `com.mobiledabao.usb.protocol` | `UsbHostController` (enumeration, Android 16 explicit `PendingIntent.FLAG_MUTABLE` permission, attach/detach receivers), `CdcDescriptorInspector` (dynamic `0x02/0x02` + `0x0A` bulk discovery), `AndroidUsbCdcTransport` (`SET_LINE_CODING`, `SET_CONTROL_LINE_STATE`, serialized bulk I/O, epoch guard), `UsbProtocolCodec` & `AndroidFrameAccumulator`, `UsbRequestManager` (1 in-flight RPC), `UsbRepository` |
| `wifi` | `com.mobiledabao.wifi` | `WifiSystemSnapshot`, `WifiRepository` (real `WifiManager.isWifiEnabled` + permission snapshot; auditing planned for Milestone 4) |
| `ble` | `com.mobiledabao.ble` | `BleSystemSnapshot`, `BleRepository` (real `BluetoothAdapter.isEnabled` + permission snapshot; GATT auditing planned for Milestone 5) |
| `hid` | `com.mobiledabao.hid` | `HidModuleState`, `HidRepository` (explicitly `NOT_VERIFIED` & `NOT_IMPLEMENTED` until Milestone 6) |
| `hardware` | `com.mobiledabao.hardware` | `HardwareLabState`, `HardwareLabRepository` (3.3V safety notice, GPIO/BIO/SPI/I2C/Crypto/TRNG baseline; Milestone 7) |
| `audit` | `com.mobiledabao.audit` | `MobileDabaoDatabase` (Room), `AuditRecordEntity`, `LogEventEntity`, `AuditDao`, `LogEventDao`, `AuditRepository` |
| `reports` | `com.mobiledabao.reports` | `ReportsRepository`, `ReportExportFormat` (`JSON`, `HTML`, `PDF` planned for Milestone 8) |
| `settings` | `com.mobiledabao.settings` | `AppSettings`, `ThemePreference`, `SettingsRepository` (`SharedPreferences`-backed Flow) |

---

## 3. Firmware Build Coupling Note

While reusable `#![no_std]` protocol, HAL, command, and agent-core crates live in `firmware/`, building the flashable Xous Dabao firmware (`mobiledabao-agent` into `apps.uf2`) currently requires the upstream `C:\xous-core` workspace registration (`C:\xous-core\Cargo.toml` and `C:\xous-core\apps-dabao\mobiledabao-agent\`) referencing those MobileDabao path dependencies. The firmware build is not standalone outside `xous-core`.
