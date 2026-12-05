# Project Architecture — MobileDabao (Milestone 0)

---

## 1. Architectural Separation of Responsibilities

MobileDabao strictly separates **phone-native wireless auditing** from **Dabao hardware/USB research** so that:
1. The Android app remains fully functional for Wi-Fi and BLE auditing even when the Dabao board is disconnected.
2. Dabao never falsely claims wireless radio capabilities (it has no Wi-Fi or BLE hardware).

```
+-----------------------------------------------------------------------+
|             Android App (Oppo F33 Pro 5G, Android 16)                 |
|  Jetpack Compose UI  <->  MVVM ViewModels  <->  Repositories / Room   |
|                                                                       |
|  +------------------+  +------------------+  +---------------------+  |
|  |   Wi-Fi Module   |  |    BLE Module    |  |   Audit & Reports   |  |
|  | (Phone Wi-Fi API)|  | (Phone BLE GATT) |  | (Room/JSON/HTML/PDF)|  |
|  +------------------+  +------------------+  +---------------------+  |
|                                                                       |
|  +-----------------------------------------------------------------+  |
|  |                 USB Host & Protocol Manager                     |  |
|  |   UsbManager (OTG) <-> CDC-ACM Transport <-> Framed RPC Codec   |  |
|  +-----------------------------------------------------------------+  |
|            |                                       |                  |
|            v                                       v                  |
|  +--------------------+                 +--------------------------+  |
|  |   HID Research     |                 |   Hardware Lab Module    |  |
|  | (Capability-Gated) |                 | (GPIO/BIO/Crypto/TRNG)   |  |
|  +--------------------+                 +--------------------------+  |
+-----------------------------------------------------------------------+
                                  ||
                       USB-C OTG (USB 2.0 CDC-ACM)
                                  ||
                                  \/
+-----------------------------------------------------------------------+
|                Baochip-1x Dabao Firmware (Rust)                       |
|                                                                       |
|  +------------------+   +--------------------+   +-----------------+  |
|  | USB CDC Transport|-->| Command Dispatcher |-->| Capability Reg. |  |
|  +------------------+   +--------------------+   +-----------------+  |
|                                  |                                    |
|        +-------------------------+-------------------------+          |
|        v                         v                         v          |
|  +-----------+            +-------------+           +--------------+  |
|  | GPIO/UART |            |  BIO Engine |           | Crypto/TRNG  |  |
|  | SPI / I2C |            | (PicoRV32)  |           | (AES/SHA/RO) |  |
|  +-----------+            +-------------+           +--------------+  |
+-----------------------------------------------------------------------+
```

---

## 2. Android Application Module Structure (Target for Milestone 1)

Clean modular Gradle multi-module (or strictly packaged) Kotlin + Jetpack Compose architecture:

1. **`core`** — Domain models, `AppError` hierarchy, structured logger, version metadata, `FeatureAvailability` state machine (`AVAILABLE`, `UNAVAILABLE`, `PERMISSION_REQUIRED`, `HARDWARE_REQUIRED`, `NOT_VERIFIED`, `ERROR`), `PermissionManager`, `DeviceCapabilityRegistry`, coroutines dispatchers.
2. **`usb`** — Android `UsbManager` host discovery, real VID/PID/interface/endpoint inspection, OTG permission flow, CDC-ACM bulk/control transport, request/response framing, timeout & disconnect recovery, live USB event log.
3. **`wifi`** — Native `WifiManager` / `ConnectivityManager` wrapper, runtime permission gating (`NEARBY_WIFI_DEVICES`, `ACCESS_FINE_LOCATION`), scan throttling awareness, observed vs. inferred security observations.
4. **`ble`** — Native `BluetoothAdapter` / `BluetoothLeScanner` / `BluetoothGatt` wrapper, advertisement vs. connected GATT separation, explicit user authorization before GATT connect/read/write.
5. **`hid`** — Capability-gated USB HID research module; inspects Dabao USB descriptors/capabilities first and reports `VERIFIED` / `PARTIALLY_SUPPORTED` / `NOT_SUPPORTED` / `NOT_TESTED` without fabricating HID support.
6. **`hardware`** — Dabao physical research UI & repositories (GPIO pin conflict guard, BIO lab, SPI/I²C/UART diagnostics, Crypto benchmark separating HW vs. SW fallback, TRNG sample collector + NIST-style statistical health checks).
7. **`audit`** — Unified `AuditRecord` schema, Room SQLite database (`AuditDao`), search/filter, confidence levels (`Confirmed`, `Observed`, `Suspected`, `Not verified`).
8. **`reports`** — Deterministic JSON export, HTML report generator, Android `PdfDocument` generator from stored evidence.
9. **`settings`** — Theme (Dark/Light), protocol timeouts, authorization acknowledgement, diagnostics/log export.

---

## 3. Dabao Firmware Architecture (Rust)

Two candidate firmware execution models exist for Baochip-1x (`bao1x`), to be finalized after inspecting cloned `xous-core` in Milestone 1:

- **Option A — Xous Userland App (`apps-dabao` + `riscv32imac-unknown-xous-elf`):**
  - *Pros:* Uses official `xous-core` microkernel IPC, `bao1x-hal-service`, and `usb` services directly; retains virtual memory isolation.
  - *Cons:* Requires full `xous-core` custom toolchain (`cargo xtask dabao`) and depends on whatever USB device interfaces `xous-core` currently exposes to userland (`apps-dabao` console vs. dedicated CDC endpoint).
- **Option B — Bare-Metal `no_std` Rust (`riscv32imac-unknown-none-elf` + `utralib` / `bao1x-hal` bare-metal):**
  - *Pros:* Toolchain target `riscv32imac-unknown-none-elf` is already installed; gives direct deterministic control over Corigine USB UDC endpoints (critical for framed CDC protocol and Milestone 6 HID descriptor testing), BIO cores, GPIO, and raw TRNG/Crypto registers; builds fast and flashes as a single UF2 via `boot1`.
  - *Cons:* No Xous MMU process isolation; must configure clocks/CRG and Corigine USB driver cleanly (or reuse `bao1x-hal` / `bao1x-boot` USB CDC code).

**Architectural Recommendation:** Design the firmware workspace with a **shared, hardware-independent protocol + command-router crate (`mobiledabao-proto`, `#![no_std]`)** separated from the **`bao1x` hardware adapter crate**, so the protocol and host-side tests run natively on Windows (`cargo test`) while the hardware adapter binds cleanly to verified `bao1x` drivers.

---

## 4. Structured Wire Protocol Design (Preview for Milestone 2)

Every request and response exchanged over USB CDC-ACM will use a deterministic framed packet (e.g., COBS or length-prefixed frame with CRC-16/CRC-32) carrying:
- `protocol_version: u8`
- `request_id: u32`
- `msg_type: enum { Request, Response, Event }`
- `command: u16` (only defined when firmware handler exists)
- `status: u16` (responses: `OK`, `UNSUPPORTED`, `INVALID_PARAM`, `HW_ERROR`, `BUSY`, `DENIED`)
- `payload_len: u16` + `payload: [u8]`
- `error_detail: Option<String / code>`
- `timestamp_ms: u64` (device monotonic tick on firmware, wall-clock UTC on Android)
