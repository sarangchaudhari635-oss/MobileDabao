# Milestone 2B.3 Report: Android USB Host Transport (CDC-ACM)

> **Scope:** Android USB Host discovery, Android 16 permission handling, dynamic CDC-ACM descriptor discovery & initialization, bulk transport, MobileDabao v1 protocol compatibility, request manager, Compose UI integration, and unit tests.
> **Hardware Status:** Dabao was **not** flashed, bootloader was untouched, and **physical USB communication remains `NOT_VERIFIED`** until tested on the actual Oppo F33 Pro 5G and Dabao board.

---

## 1. Files Created & Modified

### Created (`android/app/`)
- `src/main/java/com/mobiledabao/usb/protocol/UsbProtocolCodec.kt` — `UsbProtocolCodec`, `AndroidFrameAccumulator`, `ProtocolFrameHeader`, `ProtocolCommandId`, `ProtocolResponseStatus`, `ProtocolCodecException`.
- `src/main/java/com/mobiledabao/usb/UsbDeviceModels.kt` — `DabaoUsbIds`, `UsbDeviceSnapshot`, `UsbDeviceRole`, `CdcDescriptorInfo`, `UsbPermissionState`, `UsbLifecycleStage`, `DabaoCapabilitiesBitmap`.
- `src/main/java/com/mobiledabao/usb/CdcDescriptorInspector.kt` — Dynamic interface/endpoint inspection (`snapshotFromAndroidDevice`, `inspectCdcDescriptors`).
- `src/main/java/com/mobiledabao/usb/AndroidUsbCdcTransport.kt` — `UsbTransport`, `UsbHardwareSession`, `AndroidUsbHardwareOpener`, `AndroidUsbCdcTransport`.
- `src/main/java/com/mobiledabao/usb/UsbHostController.kt` — `UsbManager` enumeration, `PendingIntent` permissions, attach/detach/permission `BroadcastReceiver`.
- `src/main/java/com/mobiledabao/usb/UsbRequestManager.kt` — Serialized `MAX_IN_FLIGHT = 1` RPC manager (`ping`, `identify`, `getVersion`, `getCapabilities`, `sendCommand`).
- `src/test/java/com/mobiledabao/usb/protocol/UsbProtocolCodecTest.kt` — 7 protocol unit tests.
- `src/test/java/com/mobiledabao/usb/UsbRequestManagerTest.kt` — 6 request manager unit tests.
- `src/test/java/com/mobiledabao/usb/AndroidUsbCdcTransportTest.kt` — 4 transport & descriptor discovery unit tests (isolated test-only fake session).

### Modified (`android/app/` & `docs/`)
- `src/main/java/com/mobiledabao/usb/UsbRepository.kt`
- `src/main/java/com/mobiledabao/app/AppContainer.kt`
- `src/main/java/com/mobiledabao/app/MainViewModel.kt`
- `src/main/java/com/mobiledabao/app/MainActivity.kt`
- `src/main/java/com/mobiledabao/ui/screens/ModuleScreens.kt`
- `docs/ARCHITECTURE.md`, `docs/ANDROID_SETUP.md`, `docs/USB_PROTOCOL.md`, `docs/FEATURE_STATUS.md`, `docs/DEVELOPMENT_LOG.md`

---

## 2. Android USB Architecture

1. **Device Discovery (`UsbHostController` + `CdcDescriptorInspector`):**
   - Enumerates `usbManager.deviceList.values`, distinguishing Dabao runtime (`0x1D50:0x6197`), Baochip-1x bootloader (`0x1D50:0x6196`, explicitly excluded from CDC RPC), and other USB devices.
   - Iterates `device.interfaceCount` and `intf.endpointCount` dynamically to locate CDC Control (`class = 0x02, subclass = 0x02`) and CDC Data (`class = 0x0A`) with both Bulk IN (`USB_DIR_IN`, `USB_ENDPOINT_XFER_BULK`) and Bulk OUT (`USB_DIR_OUT`, `USB_ENDPOINT_XFER_BULK`).
   - Devices lacking those descriptors are marked `UNSUPPORTED_USB_CONFIGURATION` even if VID/PID matches.
2. **Android 16 Permission Flow (`UsbHostController`):**
   - Requests permission via `PendingIntent.getBroadcast(..., Intent(ACTION_USB_PERMISSION).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)`.
   - Registers system `ACTION_USB_DEVICE_ATTACHED`/`DETACHED` with `RECEIVER_EXPORTED` and app-scoped `ACTION_USB_PERMISSION` with `RECEIVER_NOT_EXPORTED`.
   - Tracks `pendingPermissionDeviceKey` to prevent request loops, handles user denial (`PERMISSION_DENIED`), and handles USB detach while pending (`CANCELLED`).
3. **CDC Control Initialization (`AndroidUsbCdcTransport`):**
   - Claims both CDC Control and CDC Data interfaces; releases and closes immediately if either claim fails.
   - Sends `SET_LINE_CODING` (`0x21`, `0x20`, `wValue=0`, `wIndex=commInterfaceId`, 7 bytes `115200 8N1` little-endian) and verifies `rc == 7`.
   - Sends `SET_CONTROL_LINE_STATE` (`0x21`, `0x22`, `wValue=0x0003` DTR|RTS, `wIndex=commInterfaceId`, 0 bytes) and verifies `rc >= 0`.
4. **Bulk I/O, Epoch Guard & Request Manager:**
   - Runs `bulkTransfer` on `Dispatchers.IO` protected by `writeMutex`/`readMutex` and an `AtomicLong` connection epoch so stale handles cannot write after disconnect/reconnect.
   - Handles partial writes, finite zero-byte retries (`MAX_ZERO_BYTE_RETRIES = 4`), timeouts, and immediate disconnect cleanup.
   - `UsbRequestManager` enforces `MAX_IN_FLIGHT = 1`, matches `requestId` & `MessageType.RESPONSE`, ignores unexpected `EVENT` or mismatched/duplicate frames, clamps timeouts to `500–10000 ms` (`2000 ms` default), and never synthesizes responses.
5. **Protocol Compatibility:**
   - `UsbProtocolCodec` and `AndroidFrameAccumulator` match `firmware/crates/mobiledabao-proto` (16B little-endian header, CRC-16/CCITT-FALSE, 1024B max payload / 1042B max frame, 2084B bounded accumulator). Verified byte-for-byte with an explicit `PING` reference frame vector.

---

## 3. Build & Unit Test Verification

- **Command:** `.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` (in `android/`)
- **Build Result:** **PASSED** (`BUILD SUCCESSFUL in 48s`, 45 actionable tasks).
- **APK Output:** `android/app/build/outputs/apk/debug/app-debug.apk` (`57,949,294` bytes).
- **Unit Test Results (`testDebugUnitTest`):** **20 tests passed, 0 skipped, 0 failures, 0 errors**:
  - `FoundationCoreTest`: `3` passed
  - `UsbProtocolCodecTest`: `7` passed (byte-for-byte `PING` match, LE roundtrip, partial/split-magic assembly, multi-frame extraction, garbage + bad CRC resync, invalid version/length, 1042B max boundary)
  - `UsbRequestManagerTest`: `6` passed (`PING`->`PONG`, event/mismatch filtering, timeout, unsupported command `FirmwareError`, disconnect during request, duplicate response handling)
  - `AndroidUsbCdcTransportTest`: `4` passed (isolated test-only `FakeUsbHardwareSession`: dynamic non-zero interface discovery, `SET_LINE_CODING`/`SET_CONTROL_LINE_STATE`, claim/control failure cleanup, partial writes/zero-byte/timeout/disconnect/reconnect)
- **Rust Workspace:** Unchanged in Milestone 2B.3 (`cargo test --workspace` previously passed 17/17 in Milestone 2B.2).
  - **Firmware Build Coupling Note:** Building the flashable Xous firmware (`mobiledabao-agent` into `apps.uf2`) currently requires the upstream `C:\xous-core` workspace registration (`C:\xous-core\Cargo.toml` and `C:\xous-core\apps-dabao\mobiledabao-agent\`) and its MobileDabao path dependencies; the firmware build is not standalone outside `C:\xous-core`.

---

## 4. Known Limitations & Pending Physical Tests

1. **Physical USB Communication Remains `NOT_VERIFIED`:** Unit tests use an isolated fake `UsbHardwareSession` and mock `UsbTransport`; they prove Android logic and protocol framing only, **not** physical Oppo F33 Pro 5G ↔ Dabao communication.
2. **Physical Verification Required Next:**
   - Flash `loader.uf2`, `xous.uf2`, and `apps.uf2` (from `C:\xous-core\target\riscv32imac-unknown-xous-elf\release\`) to Dabao via `BAOCHIP` `boot1` UF2 mode.
   - Install `app-debug.apk` onto the authorized Oppo F33 Pro 5G (`adb devices` -> `device`) with ColorOS OTG enabled.
   - Verify real `0x1D50:0x6197` enumeration, Android 16 permission grant, CDC initialization, real `PING`->`PONG`, `IDENTIFY`, `GET_VERSION`, `GET_CAPABILITIES`, and mid-session USB unplug/replug recovery.
