# Known Limitations & Constraints — MobileDabao (Milestone 0)

---

## 1. Dabao Hardware Limitations

1. **No Wireless Radios:** Baochip-1x / Dabao has no Wi-Fi, Bluetooth, BLE, or Sub-GHz radio. All RF auditing is performed exclusively by the Oppo F33 Pro 5G smartphone.
2. **Strict 3.3V I/O (Not 5V Tolerant):** Maximum pin voltage is ~3.63V. Connecting 5V UART adapters, 5V Arduino logic, or 5V target rails directly to Dabao GPIOs will permanently damage the 22nm SoC.
3. **No Internal Pull-Down Resistors:** GPIO cells support internal pull-ups only; external pull-down resistors are required when testing active-high inputs that must idle low.
4. **No On-Board User LED:** Dabao has no user-controllable LED for blinking diagnostics; GPIO verification requires internal loopback, multimeter, or external 3.3V LED + series resistor.
5. **Reserved / Conflicting Pins:**
   - `PC13` is tied to `PROG` and used by `boot1` / USB PHY disconnect logic; it must be excluded from general GPIO labs.
   - `PB13` / `PB14` default to `boot1` `UART2` console (1,000,000 baud); using them for other functions disables early-boot UART output.
   - `I2C0` (`PB11`, `PB12`) shares pins with `SPI2_CS0`/`SPI2_CS1`.
6. **USB HID Status Unverified:** Out-of-the-box Dabao firmware exposes USB Mass Storage (bootloader) and USB CDC-ACM serial. Native USB HID keyboard enumeration is **not verified** and may require custom Corigine UDC descriptor work or prove unsupported under stock Xous `usb` services.
7. **USB Host Mode on Dabao:** Out of scope / unsupported on the bare bus-powered Dabao board (no 5V VBUS source circuitry).

---

## 2. Oppo F33 Pro 5G & Android 16 (Non-Rooted) Limitations

1. **No Raw Wi-Fi Monitor Mode / Packet Injection:** Non-rooted Android devices cannot capture raw 802.11 management/data frames, perform deauthentication, or inject packets.
2. **Wi-Fi Scan Throttling:** Android enforces foreground scan throttling (typically 4 scans per 2 minutes) and stricter background quotas on API 36.
3. **Restricted Wi-Fi Identity Access:** On Android 16, reading SSID/BSSID requires runtime `ACCESS_FINE_LOCATION` and/or `NEARBY_WIFI_DEVICES`, plus system Location services enabled; BSSIDs/MACs in scans or AP info may still be redacted or randomized depending on OS privacy policy.
4. **BLE Constraints:** Android randomizes its own BLE MAC, restricts passive background scanning, and blocks bypassing bonding/pairing/GATT authentication.
5. **ColorOS / Oppo OTG Auto-Off:** Oppo devices frequently require enabling "OTG Connection" in Settings and disable it automatically after ~10 minutes without an active USB device.
6. **No `/dev/ttyACM*` Access:** Unprivileged Android apps must speak USB CDC-ACM through `android.hardware.usb.UsbManager` bulk/control transfers.

---

## 3. Local Development Environment Limitations (Observed Today)

1. **No Android SDK / Android Studio Installed:** Android project compilation (`./gradlew assembleDebug`) and `adb` deployment cannot execute on this machine until Android Studio or Android SDK Command-Line Tools (API 36) are installed.
2. **No Local `xous-core` / `dabao-sdk` Source Tree Yet:** Exact register/HAL driver source (`libs/bao1x-hal`, `bao1x-boot`, Corigine UDC) must be cloned and inspected before writing hardware-specific Rust code in Milestone 1/2.
3. **No Physical Hardware Attached During Milestone 0:** Neither the Oppo F33 Pro 5G nor the Dabao board was enumerated via USB during Milestone 0 reconnaissance.
