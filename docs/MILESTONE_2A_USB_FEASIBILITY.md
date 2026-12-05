# Milestone 2A: Baochip USB CDC Research and Feasibility Report

> **Phase:** Investigation & Feasibility Only (No USB transport implemented; Dabao bootloader untouched; no physical hardware tests claimed).
> **Inspection Date:** 2026-12-06

---

## 1. Upstream Source Revision & Layout

- **Repository:** `https://github.com/betrusted-io/xous-core.git`
- **Local Clone Path:** `C:\xous-core` (cloned outside OneDrive/MobileDabao repo to preserve workspace cleanly and avoid path-length / cloud-sync issues)
- **Current Branch:** `dev`
- **Commit Hash:** `96ea02190b47568068e36793f96078f8274b035a`
- **Git Describe:** `v0.10.2-229-g96ea02190`
- **Recent Tags Present:** `v0.10.2`, `v0.10.2-rc1`, `swap-boundary-repro`, `v0.10.2-beta1`, `v0.10.1`, `v0.10.0`, `v0.10.0-alpha1`, `bao1x-loader-refactor`, `v0.9.16`
- **Relevant Baochip / Dabao Directories:**
  - `C:\xous-core\services\usb-bao1x` — Xous USB device server (CDC-ACM serial + HID composite)
  - `C:\xous-core\libs\bao1x-hal` — Hardware abstraction (`usb\driver.rs`, `board\dabao.rs`)
  - `C:\xous-core\libs\bao1x-api` — Shared SoC offsets, IOX/pin traits, signatures
  - `C:\xous-core\services\bao1x-hal-service` — Userland HAL arbitrator
  - `C:\xous-core\apps-dabao` — Dabao apps (`dabao-console`, `bio-stream`, `helloworld`)
  - `C:\xous-core\bao1x-boot\boot1` — Stage-1 bootloader (USB MSC UF2 + CDC)
  - `C:\xous-core\baremetal` — Bare-metal `no_std` firmware target (`bao1x-baremetal-dabao`)
  - `C:\xous-core\xtask` — Build orchestrator (`cargo xtask dabao ...`)

---

## 2. Relevant Upstream Source Files & Line References

| Area | File & Lines | Observed Implementation |
|---|---|---|
| **Dabao Xous Build Target** | `C:\xous-core\xtask\src\main.rs:1007-1046` | `cargo xtask dabao` sets `board-dabao` and includes `usb-bao1x` in core `bao_rram_pkgs`. |
| **Toolchain Target Triples** | `C:\xous-core\xtask\src\main.rs:45-49`, `utils.rs:14` | Userland uses `riscv32imac-unknown-xous-elf` (fetched from `betrusted-io/rust` releases); kernel/baremetal uses `riscv32imac-unknown-none-elf`. |
| **USB Device Descriptors (Dabao)** | `C:\xous-core\services\usb-bao1x\src\hw.rs:72-108` | `#[cfg(feature = "board-dabao")]` sets `UsbVidPid(0x1d50, 0x6197)`, manufacturer `"Baochip"`, product `"Dabao"`, `max_packet_size_0(64)`, `.composite_with_iads()`. |
| **CDC-ACM SerialPort Instance** | `C:\xous-core\services\usb-bao1x\src\hw.rs:29,51,77-79` | `usbd_serial::SerialPort::new_with_store(&usb_alloc, rx_buf, tx_buf)` with `SERIAL_MAX_PACKET_SIZE = 512` (High-Speed) and `1024`-byte RX/TX stores. |
| **IRQ-Safe CDC Write / Flush** | `C:\xous-core\services\usb-bao1x\src\hw.rs:211-247` | `serial_write_irq_safe()` and `serial_flush_irq_safe()` mask `CORIGINE_IRQ_MASK` around `SerialPort` buffer access. |
| **Xous Serial Binary IPC** | `C:\xous-core\services\usb-bao1x\src\main.rs:595-834`, `lib.rs:236-334` | `SerialHookBinary` (`SERIAL_BINARY_BUFLEN = 3840`) receives raw bytes from `IrqSerialRx`; `SerialSendDataBlocking` (`UsbHid::serial_send()`) writes 512-byte chunks and returns accepted count (`Ok(0)` if unconfigured). |
| **Corigine UDC Driver & PHY** | `C:\xous-core\libs\bao1x-hal\src\usb\driver.rs:1196-1320` | `CorigineUsb::reset()` writes PHY/controller `MAGIC_TABLE` + `USBCMD_SOFT_RESET`; `init()` clears IFRAM1 and configures HS/FS + `EVENTCONFIG`. |
| **Endpoint Allocation & Enable** | `C:\xous-core\libs\bao1x-hal\src\usb\driver.rs:2410-2571` | `UsbBus::alloc_ep` allocates PEI slots (`CRG_EP_NUM = 8`); `set_device_address` enables endpoints *after* `SET_ADDRESS` (hardware quirk). |
| **EP0 `SET_LINE_CODING` Quirk** | `C:\xous-core\libs\bao1x-hal\src\usb\driver.rs:3028-3036` | `SetupPkt` explicitly arms `ep0_receive_bounded(7, 0)` for `0x21 0x20 ... wLength=7` (`SET_LINE_CODING`). |
| **Dabao `PC13` SE0 & IFRAM** | `C:\xous-core\libs\bao1x-hal\src\board\dabao.rs:22-50`, `usb-bao1x/src/main.rs:279-280` | `CRG_IFRAM_PAGES = 23`; `PC13` is `SE0_PIN` released to `IoxDir::Input` after startup to allow USB host enumeration. |
| **Bootloader (`boot1`) USB** | `C:\xous-core\bao1x-boot\boot1\src\platform\bao1x\usb\mod.rs:116-176` | Separate bootloader stack: `VID 0x1d50`, `PID 0x6196`, `"Baochip-1x"`, composite Mass Storage (EP1) + CDC-ACM (`EP2 IN 0x82`, `EP3 OUT 0x03`, `EP3 IN 0x83`). |
| **Baremetal USB Stack** | `C:\xous-core\baremetal\src\platform\bao1x\usb\mod.rs:132-158`, `handlers.rs:92-187` | Direct `CorigineUsb` CDC-ACM (`EP2 IN 0x82`, `EP3 OUT 0x03`, `EP3 IN 0x83`), currently hardcoded to Precursor `VID 0x1209 / PID 0x3613` (`"// this needs to change!"`). |

---

## 3. Confirmed vs. Unverified USB Capabilities

### Confirmed in Upstream Source (`C:\xous-core`)
- **Dabao has a real, active USB CDC-ACM implementation in Xous (`services/usb-bao1x`)**, separate from `boot1` UF2 Mass Storage.
- `usb-bao1x` enumerates Dabao with `VID 0x1d50`, `PID 0x6197` as a USB 2.0 High-Speed Composite IAD device containing CDC-ACM (`usbd-serial`, 512-byte HS bulk endpoints) + HID classes (`NKROBootKeyboard`, `RawFido`).
- `usb-bao1x` exposes binary serial IPC (`SerialHookBinary` / `serial_wait_binary`, `SerialSendDataBlocking` / `serial_send`, `SerialFlush` / `serial_flush`, `LinkStatus` / `status`).
- `boot1` enumerates separately as `VID 0x1d50`, `PID 0x6196` (Mass Storage + CDC-ACM).

### Confirmed in Existing Hardware Reports (`docs/`)
- Oppo F33 Pro 5G is non-rooted Android 16 (API 36) without `/dev/ttyACM*` access; must use `android.hardware.usb.UsbManager`.
- Dabao has no battery (`unplug()` in `usb-bao1x` is gated to `board-baosec`), uses `PC13` for SE0, and is 3.3V-only.

### Requires Physical Testing
- Whether Oppo F33 Pro 5G OTG cleanly enumerates `0x1d50:0x6197` (and/or `0x6196` in bootloader) at High-Speed (`512`-byte bulk MPS) vs Full-Speed (`64`-byte).
- Whether `usbd-serial` on Corigine UDC requires `SET_CONTROL_LINE_STATE` (DTR=1) and `SET_LINE_CODING` from Android before transmitting/receiving bulk packets.
- Actual round-trip reliability of `PING` → `PONG` over Android `bulkTransfer` without hitting `usb_bao1x` double-lock (`hw.rs:293`) or unthrottled RX buffering.

### Unsupported / Missing / Unknown
- **Xous Rust Compiler on Windows Host:** `riscv32imac-unknown-xous-elf` is not installed yet; `xtask` fetches it from `betrusted-io/rust` releases. Whether `cargo xtask dabao` builds cleanly on this Windows host has not yet been tested.
- **USB HID Keyboard Functionality on Android/Dabao:** Present in `Bao1xUsb` composite descriptors, but **unverified** on physical hardware (deferred to Milestone 6).
- **Host-mode USB on Dabao:** Out of scope / unsupported on bus-powered Dabao hardware.

---

## 4. MobileDabao Firmware Crate Audit & Required Changes (Milestone 2B)

| Crate | Current State (Milestone 1) | Comparison vs. Upstream `xous-core` | Required Milestone 2B Additions |
|---|---|---|---|
| `mobiledabao-proto` | `#![no_std]` framed codec (`MD` magic, v1, `Ping`/`Identify`/`GetVersion`/`GetCapabilities`, CRC-16/CCITT, `MAX_PAYLOAD_BYTES = 1024`). | Fits comfortably inside `usb-bao1x`'s `SERIAL_BINARY_BUFLEN = 3840` and `1024`-byte `SerialPort` stores. | Add a streaming **`FrameAccumulator`** (magic resync + partial-chunk reassembly) because CDC bulk reads can split or coalesce frames. |
| `mobiledabao-hal` | `UsbCdcTransport` trait (`is_configured`, `read_packet`, `write_packet`) with `UnboundUsbCdc`. | `usb-bao1x` has `status() == Configured`, `serial_wait_binary()`, `serial_send()` (returns accepted prefix length), and `serial_flush()`. | Add `flush(&mut self) -> Result<(), HalError>` to `UsbCdcTransport` so adapters can flush `usbd-serial` explicitly after writing a response frame. |
| `mobiledabao-cmd` | `FirmwareContext::process_request_frame()` handles single complete frame; returns `DriverNotBound` if `!usb.is_configured()`. | Matches desired Milestone 2 `PING` -> `PONG` handler once `UsbCdcTransport` reports configured. | Add a `poll_once()` / `step()` method that pulls bytes via `UsbCdcTransport`, feeds `FrameAccumulator`, dispatches `process_request_frame`, writes response, and calls `flush()`. |
| `dabao-firmware` | Unbound `#![no_std]` skeleton. | Upstream Dabao Xous apps run as `apps-dabao` (`std`, Xous IPC to `usb-bao1x`) or `baremetal` (`no_std`, direct `CorigineUsb`). | **Recommended:** Create a dedicated Xous `apps-dabao` app (`mobiledabao-agent`, disabling `ConsoleListener`) wrapping `usb-bao1x::UsbHid` into `UsbCdcTransport` and running `mobiledabao-cmd`. Fallback if Xous toolchain fails on Windows: bind `baremetal` `CorigineUsb` with proper Dabao VID/PID `0x1d50:0x6197`. |

---

## 5. Communication Protocol Design (Milestone 2 Scope)

Retaining `docs/USB_PROTOCOL.md` v1 (`mobiledabao-proto`), verified sufficient for Milestone 2:

- **Frame Structure:** `Magic ("MD", 2B)` | `Version (0x01, 1B)` | `MsgType (1=Req, 2=Resp, 3=Event, 1B)` | `RequestId (u32 LE, 4B)` | `CommandId (u16 LE, 2B)` | `Status (u16 LE, 2B)` | `PayloadLen (u16 LE, 2B)` | `Flags (u16 LE, 2B)` | `Payload (0..1024B)` | `CRC-16/CCITT-FALSE (2B)`.
- **Maximum Frame Size:** `1042` bytes (`16 + 1024 + 2`).
- **Initial Commands (only commands with real firmware handlers):**
  - `0x0001` `Ping` → Firmware responds `ResponseStatus::Ok` with payload `"PONG"` (strictly originated on Dabao; never generated locally on Android).
  - `0x0002` `Identify` → `"baochip-1x-dabao"`
  - `0x0003` `GetVersion` → Firmware crate version + build tag
  - `0x0004` `GetCapabilities` → Live capability bitmask (`bit0 = USB CDC bound`, others `0` until later milestones)
- **Flow Control & Timeout:**
  - `MAX_IN_FLIGHT = 1` (half-duplex: Android waits for matching `request_id` response or timeout before issuing the next request).
  - Default request timeout: `2000 ms` (configurable `500–10000 ms`).
  - Partial/corrupted frames: firmware drops malformed frame and logs warning without crashing; Android treats timeout or CRC mismatch as `AppError.UsbTransport`.

---

## 6. Android 16 USB Host Implementation Requirements

1. **Device Enumeration (`UsbManager`):**
   - Query `usbManager.deviceList.values` and display **real** attached USB devices (`deviceName`, `vendorId`, `productId`, `manufacturerName`, `productName`, `interfaceCount`).
   - Identify `VID 0x1D50 / PID 0x6197` as Dabao Runtime (Xous) and `VID 0x1D50 / PID 0x6196` as Baochip-1x Bootloader (read-only identification; do not attempt RPC against `0x6196` bootloader drive).
2. **Android 16 (`API 36`) Permission & Broadcast Handling:**
   - Request device permission using `PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERMISSION).setPackage(context.packageName), PendingIntent.FLAG_MUTABLE)` (explicit package required when using `FLAG_MUTABLE` on API 34+/36).
   - Register internal permission receiver with `ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)` and system `ACTION_USB_DEVICE_ATTACHED` / `ACTION_USB_DEVICE_DETACHED` with `RECEIVER_EXPORTED`.
3. **Dynamic CDC-ACM Interface & Endpoint Discovery (Composite Device Safe):**
   - Because `Bao1xUsb` is a **composite** device (HID Keyboard + FIDO + CDC Comm + CDC Data), **do not hardcode interface indices**.
   - Scan `0 until device.interfaceCount` for:
     - **CDC Control Interface:** `interfaceClass == UsbConstants.USB_CLASS_COMM` (`2`) and `interfaceSubclass == 2` (`ACM`).
     - **CDC Data Interface:** `interfaceClass == UsbConstants.USB_CLASS_CDC_DATA` (`10`), containing `USB_ENDPOINT_XFER_BULK` `USB_DIR_IN` and `USB_DIR_OUT` endpoints (expected 512B HS or 64B FS `maxPacketSize`).
   - Claim **both** Control and Data interfaces with `claimInterface(intf, force = true)`.
4. **Mandatory CDC Control Transfers:**
   - Send `SET_LINE_CODING` (`bmRequestType = 0x21`, `bRequest = 0x20`, `wValue = 0`, `wIndex = commInterface.id`, 7 bytes `115200 8N1`). Verified supported by `CorigineUsb` (`driver.rs:3031`).
   - Send `SET_CONTROL_LINE_STATE` (`bmRequestType = 0x21`, `bRequest = 0x22`, `wValue = 0x0003` [DTR=1, RTS=1], `wIndex = commInterface.id`, `null`, `0`).
5. **Bulk I/O, Disconnects & Timeouts:**
   - Run all `bulkTransfer` calls on `Dispatchers.IO` protected by a `Mutex` (`MAX_IN_FLIGHT = 1`).
   - Accumulate `bulkTransfer(epIn, ...)` chunks until `MD` frame header + `payload_len` + CRC16 are received or deadline expires.
   - Immediately close `UsbDeviceConnection`, release interfaces, and transition `DabaoConnectionState` to `DISCONNECTED` on `ACTION_USB_DEVICE_DETACHED` or negative transfer error (`< 0` when disconnected).

---

## 7. Risks & Blockers

1. **Physical Hardware Authorization (`adb` & OTG):** Oppo F33 Pro 5G showed `unauthorized` on ADB earlier and must have USB Debugging authorized + ColorOS "OTG Connection" enabled during physical tests.
2. **Xous Toolchain Download on Windows:** `cargo xtask dabao` requires downloading `riscv32imac-unknown-xous-elf` from `betrusted-io/rust`. If Windows toolchain download or build fails, fallback to bare-metal `riscv32imac-unknown-none-elf` (`CorigineUsb`) is available.
3. **Upstream `usb-bao1x` Concurrency / Buffering:** `hw.rs:293` documents a rare `double_lock` condition in `composite_handler`, and `SerialListenMode::BinaryListener` buffers unboundedly if no reader is attached (`main.rs:26-28`). Keeping `MAX_IN_FLIGHT = 1` and framing strictly half-duplex mitigates buffer buildup.
4. **Bootloader vs. Application Mode Confusion:** Dabao boots into `boot1` (`PID 0x6196`) by default unless `bootwait` is cleared or `PROG` is pressed (`README-baochip.md:37`). Milestone 2B testing must verify the board transitions out of `boot1` into Xous (`PID 0x6197`).

---

## 8. Recommended Implementation Sequence (Milestone 2B)

1. **Firmware Toolchain Probe:** Test building `cargo xtask dabao dabao-console` in `C:\xous-core` to confirm `riscv32imac-unknown-xous-elf` works on this Windows laptop (or confirm bare-metal fallback).
2. **Protocol & HAL Polish:** Add `FrameAccumulator` to `mobiledabao-proto`, `flush()` to `mobiledabao-hal::UsbCdcTransport`, and `poll_once()` to `mobiledabao-cmd` (verified by `cargo test`).
3. **Dabao Agent Firmware:** Build `mobiledabao-agent` (Xous `apps-dabao` app hooking `SerialHookBinary` + `SerialSendDataBlocking` without `ConsoleListener`) and flash `.uf2` onto Dabao.
4. **Android USB Host Implementation:** Implement `UsbDeviceDiscovery`, `UsbPermissionController`, `CdcAcmTransport`, and `UsbProtocolClient` in `com.mobiledabao.usb`, plus a clean USB discovery/ping panel on the USB/HID screen.
5. **Physical Verification on Oppo F33 Pro 5G + Dabao:** Execute the test matrix below and capture real logs in `docs/USB_TEST_RESULTS.md`.

---

## 9. Exact Physical Tests Required for Milestone 2B Sign-Off

1. **ADB & App Launch:** Deploy debug APK to authorized Oppo F33 Pro 5G; verify launch with Dabao unplugged shows `DISCONNECTED`.
2. **USB Bootloader Detection:** Plug Dabao in `boot1` mode via USB-C OTG; verify Android lists real device `VID 0x1D50 / PID 0x6196` and identifies it as bootloader (not runtime RPC target).
3. **USB Runtime Enumeration:** Boot Dabao into `mobiledabao-agent`; verify Android discovers `VID 0x1D50 / PID 0x6197`, requests USB permission via Android 16 prompt, and inspects real CDC Control (`0x02/0x02`) + CDC Data (`0x0A`) interfaces and Bulk IN/OUT endpoints.
4. **Real `PING` → `PONG` Exchange:** Send framed `PING` (`request_id = 1`); verify Dabao receives, processes, and returns `ResponseStatus::Ok` with `"PONG"` payload (verified by disconnecting Dabao to confirm timeout/error rather than fake response).
5. **Identity, Version & Capabilities:** Execute `Identify`, `GetVersion`, and `GetCapabilities`; verify real board string and bitmask (`CDC = true`, `HID/GPIO/BIO/Crypto/TRNG = false`).
6. **Disconnect & Timeout Recovery:** Unplug USB-C OTG mid-session; verify immediate transition to `DISCONNECTED`, clean resource release, and successful reconnect without app restart.
