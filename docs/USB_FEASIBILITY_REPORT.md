# USB Feasibility Report — MobileDabao (Milestone 0)

> **Purpose:** Assess the feasibility of USB communication between the **Oppo F33 Pro 5G (Android 16, non-rooted, USB Host via OTG)** and the **Baochip-1x Dabao board (USB Device)**, covering CDC Serial, Mass Storage, USB HID, and Host capabilities strictly from verified documentation.

---

## 1. Dabao USB Hardware Architecture

- **Controller IP:** Integrated High-Speed USB 2.0 device controller (Corigine UDC IP) + internal PHY + CRG clock/reset generator.
- **Physical Connector:** USB Type-C receptacle (`J1`, HRO `TYPE-C-31-M-12`), wired for USB 2.0 (`D+`/`D-`, `CC` resistors, `VBUS` to on-board 3.3V LDO).
- **USB Enumeration Quirk (`PC13`):** The internal `bao1x` USB PHY lacks a native hardware mechanism to force an `SE0` (Single-Ended Zero) disconnect state. Dabao uses `PC13` (`PROG`) to pull/short or reset the bus state prior to enumeration; `boot1` toggles `PC13` during bring-up.
- **Known USB Identifiers:**
  - **Vendor ID (VID):** `0x1d50` (Openmoko)
  - **Product IDs (PID):**
    - `0x6196` — Baochip-1x SoC bootloader
    - `0x6197` — Dabao evaluation board
    - *(Reference only: `0x6198` — Baosec security token)*

---

## 2. USB Class Support Analysis

| USB Class / Role | Documented Status on Dabao | Evidence & References | Feasibility for MobileDabao |
|---|---|---|---|
| **USB Mass Storage (MSC) — Bootloader** | **Confirmed** | `bao1x-boot` (`boot1`) enumerates as a UF2 mass storage drive named `BAOCHIP` when `PROG` is held during plug-in (`README-baochip.md`). | Useful for flashing firmware from a PC; **not suitable** as a structured bidirectional RPC channel from Android. |
| **USB CDC-ACM (Serial Console)** | **Confirmed** | `bao1x-boot` and Xous `dabao` targets expose a USB CDC-ACM serial console (`usb_bao1x` / bootloader USB stack). | **Primary feasible transport** for Milestone 2. Android USB Host API (`UsbManager`) can claim CDC Control + Bulk IN/OUT data interfaces without root. |
| **USB HID (Keyboard / Composite)** | **NOT VERIFIED / Unconfirmed** | `betrusted-io/xous-core` tracks advanced USB device personalities (FIDO/HID/CCID) as feature work primarily around `baosec`; CircuitPython for Dabao explicitly strips `usb_hid` to conserve memory. No out-of-the-box `dabao` HID keyboard firmware is documented. | **Defer to Milestone 6 investigation.** Must NOT be assumed or simulated. Requires inspecting Corigine UDC endpoint descriptors in `xous-core` / bare-metal `dabao-sdk` and testing real HID enumeration. |
| **USB Host Mode (on Dabao)** | **Not Practical / Unverified on Dabao** | While `bao1x` silicon mentions host/device controller capability, Dabao is a bus-powered 2-layer breakout board whose `VBUS` feeds a 3.3V LDO; it has no documented 5V VBUS boost/power-switch for powering downstream USB devices. | **Out of scope** for MobileDabao (Android phone is the USB Host). |

---

## 3. Android 16 (Oppo F33 Pro 5G) USB Host Considerations

1. **Android USB Host API (`android.hardware.usb.UsbManager`):**
   - Supported natively without root on devices with USB OTG hardware.
   - Requires `android.hardware.usb.host` `<uses-feature>` declaration (`required="false"` so the app remains installable/usable for Wi-Fi and BLE auditing if OTG is absent or disconnected).
   - Runtime user approval via `PendingIntent` (`FLAG_MUTABLE` or explicit intent targeting in API 34+/36) is mandatory per USB device attach unless the user checks "Always open".
2. **Android 16 (API 36) Manifest & Receiver Rules:**
   - Dynamic/static broadcast receivers for `USB_DEVICE_ATTACHED` / `USB_DEVICE_DETACHED` and custom permission intents must explicitly declare `RECEIVER_EXPORTED` / `RECEIVER_NOT_EXPORTED` and `android:exported`.
3. **Oppo / ColorOS OTG Behavior (Risk to Verify):**
   - Oppo / ColorOS smartphones commonly include an **"OTG Connection"** toggle in System Settings that **automatically turns off after 10 minutes of inactivity**.
   - **Action for Milestone 2:** Verify OTG hardware capability on the Oppo F33 Pro 5G (`PackageManager.FEATURE_USB_HOST`), check `UsbManager.getDeviceList()` with the physical Dabao attached, and surface an explicit UI reminder if no USB devices are detected while OTG may be disabled in ColorOS settings.
4. **CDC-ACM Driver Layer on Android:**
   - Android does **not** expose `/dev/ttyACM*` to unprivileged apps.
   - Communication must occur in user space over `UsbDeviceConnection.bulkTransfer()` (or asynchronous `UsbRequest`) targeting the CDC Data interface's `BULK_IN` and `BULK_OUT` endpoints, plus CDC `SET_LINE_CODING` / `SET_CONTROL_LINE_STATE` (DTR/RTS) control transfers (`requestType = 0x21`) so `usb_bao1x` / TinyUSB / bare-metal CDC recognizes host readiness.
   - Note upstream issue `#919` in `xous-core` regarding `usb_bao1x::serial_send()` stalls when unthrottled: our protocol **must use framed request/response messages with timeouts and flow control** rather than unthrottled streaming.

---

## 4. Feasibility Verdict

- **Android ↔ Dabao Serial Control Channel (USB CDC-ACM):** **HIGH FEASIBILITY** (pending physical OTG verification on Oppo F33 Pro 5G in Milestone 2).
- **USB HID / BadUSB Research Module:** **LOW / UNVERIFIED FEASIBILITY** until `xous-core` UDC driver descriptor support is inspected in Milestone 6. Must report `NOT_VERIFIED` initially and `NOT_SUPPORTED` if custom HID descriptors cannot be registered cleanly on the Corigine UDC.
