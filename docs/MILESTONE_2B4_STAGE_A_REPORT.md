# Milestone 2B.4 Stage A Report: Android and Firmware Preparation

> **Stage Decision:** `READY_FOR_USER_APPROVAL`
> **Safety Confirmation:** No firmware has been flashed to Dabao, `boot0`/`boot1` are untouched, no APK was installed, and physical USB communication remains `NOT_VERIFIED` pending Stage B execution after explicit user approval.

---

## 1. Source & Protocol Alignment Inspection (Task A1)

Inspected Android (`android/app/src/main/java/com/mobiledabao/usb/*`), Rust (`firmware/crates/mobiledabao-proto`, `mobiledabao-cmd`, `mobiledabao-agent-core`), Xous agent (`C:\xous-core\apps-dabao\mobiledabao-agent\src\main.rs`), and milestone reports (`MILESTONE_2B2_REPORT.md`, `MILESTONE_2B3_REPORT.md`).

| Protocol Parameter | Android (`UsbProtocolCodec.kt`) | Rust (`mobiledabao-proto/src/lib.rs`) | Status |
|---|---|---|---|
| Magic bytes | `0x4D, 0x44` (`"MD"`) | `[0x4D, 0x44]` (`"MD"`) | **Exact Match** |
| Protocol version | `0x01` | `0x01` | **Exact Match** |
| Message types | `REQUEST=1`, `RESPONSE=2`, `EVENT=3` | `Request=1`, `Response=2`, `Event=3` | **Exact Match** |
| Endianness | `ByteOrder.LITTLE_ENDIAN` | `.to_le_bytes()` / `from_le_bytes()` | **Exact Match** |
| Header size | `16` bytes | `16` bytes | **Exact Match** |
| Max payload | `1024` bytes | `1024` bytes | **Exact Match** |
| Max frame size | `1042` bytes | `1042` bytes | **Exact Match** |
| Checksum | CRC-16/CCITT-FALSE (`0x1021`, init `0xFFFF`) | `crc16_ccitt` (`0x1021`, init `0xFFFF`) | **Exact Match** |

No protocol code modifications were needed.

---

## 2. Firmware Artifact Verification (Task A2)

Inspected `C:\xous-core\target\riscv32imac-unknown-xous-elf\release\`:

| File | Size (Bytes) | Timestamp | SHA-256 |
|---|---:|---|---|
| `loader.uf2` | `242,176` | `2026-12-06 00:26:49` | `739DF78C2A10881520AB6EDE5DE4151A7635B8D8F6E68233CCBE6AC9FAB019BB` |
| `xous.uf2` | `2,369,024` | `2026-12-06 00:26:52` | `114C8B0B57DB2A255135A40BE308075578465A3639A0D56CE3D865B67318C31B` |
| `apps.uf2` | `353,792` | `2026-12-06 00:26:44` | `8A69D8BDEFEBE440E75CAD5CE277CE875772779B4C11E93E0E116E8C5E1932AA` |

Supporting signed/intermediate images verified from the same build (`00:26:42`–`00:26:52`):
- `mobiledabao-agent` ELF: `322,384` bytes (`0FED20A471418EF19CD1293A041ECEF9C86ACAA6D044354F3D7B2AD15A43631B`)
- `apps.img`: `176,896` bytes (`A4B25DBB36F22B66A780C464A31ABD83B517FC626607C0E4C8691CA1D6854986`)
- `xous.img`: `1,184,272` bytes (`72F537910E80228445BFED43530058F86026DE575221BBE458D3F0ACA3960EBA`)
- `loader.bin`: `121,068` bytes (`8EF40B7E3047A3C026A9CDA9CDE20AF7AD0B950BFB53D90DC6FF0AFC1C362910`)

### Embedded Content Verification (UF2 Block Inspection)
- **`apps.uf2`** (`691` UF2 blocks, target range `0x602ffd00..0x6032af00`, family `0xa7d76373`):
  - Contains `mobiledabao-agent`: **True**
  - Contains `baochip-1x-dabao`: **True**
  - Contains `dabao-console`: **False** (no `ConsoleListener` conflict)
- **`xous.uf2`**:
  - Contains all 6 base Dabao services: `usb-bao1x`, `bao1x-hal-service`, `xous-ticktimer`, `xous-names`, `xous-log`, `keystore`.

---

## 3. Firmware Source & Build Reproducibility (Task A3)

- `C:\xous-core` (`dev` @ `96ea02190b47568068e36793f96078f8274b035a`) has `"apps-dabao/mobiledabao-agent"` registered at `C:\xous-core\Cargo.toml:141`.
- `C:\xous-core\apps-dabao\mobiledabao-agent\Cargo.toml` references `mobiledabao-proto`, `mobiledabao-hal`, `mobiledabao-cmd`, and `mobiledabao-agent-core` by path and includes `bao1x` + `board-dabao` features.
- Built via `cargo xtask dabao mobiledabao-agent` (Milestone 2B.2), targeting `riscv32imac-unknown-xous-elf` for OS/app and `riscv32imac-unknown-none-elf` for loader/kernel, packaged into signed `apps.uf2` without modifying `dabao-console` or `boot1`.
- **Coupling Note:** Firmware build is not standalone outside `C:\xous-core` because it relies on `C:\xous-core` workspace registration and `xtask` signing/packaging.

---

## 4. Android APK Verification (Task A4)

Inspected via `aapt2.exe` (`build-tools\36.0.0`) and `Get-FileHash`:

- **File:** `android/app/build/outputs/apk/debug/app-debug.apk` (**Exists**)
- **Size:** `57,949,294` bytes
- **Timestamp:** `2026-12-06 00:36:26`
- **SHA-256:** `43AC2C660D599299AD87F5EDA5D711F709B3597F539C0A32F600B2279DB6F105`
- **Package / Version:** `com.mobiledabao`, `versionCode=1`, `versionName="0.1.0-m1"`
- **SDK Configuration:** `minSdkVersion=29`, `targetSdkVersion=36`, `compileSdkVersion=36` (`Android 16`)
- **USB Host Feature:** `android.hardware.usb.host` declared in compiled `AndroidManifest.xml` (alongside `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `ACCESS_FINE_LOCATION`, `NEARBY_WIFI_DEVICES`, `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`).

---

## 5. Phone / ADB Preparation Status (Task A5)

- **ADB Binary:** Installed (`Android Debug Bridge version 1.0.41`, `Version 37.0.3-16887417`, `C:\Users\Sarang Chaudhari\AppData\Local\Android\Sdk\platform-tools\adb.exe`).
- **`adb devices -l` Output:** `List of devices attached` (empty — **no physical Oppo F33 Pro 5G currently connected**).
- **Phone Readiness Action Required for Stage B:** Connect the Oppo F33 Pro 5G via USB, enable **USB Debugging**, accept the RSA prompt so `adb devices` reports `device` (not `unauthorized` or `offline`), and manually enable **OTG Connection** in ColorOS Settings before attaching Dabao.

---

## 6. Verified Physical Recovery & Flashing Procedure (Task A6)

Derived directly from `C:\xous-core\README-baochip.md`, `C:\xous-core\bao1x-boot\boot1\src\main.rs`, `bao1x-boot\boot1\src\secboot.rs`, and `bao1x-boot\boot1\src\platform\bao1x\usb\fat32_base.rs`:

1. **Entering Bootloader (`boot1`) UF2 Mode:**
   - Default Dabao boards enter `boot1` on USB power-up unless `bootwait` was disabled (`README-baochip.md:37`).
   - Otherwise, **hold down the `PROG` button (closest to the USB-C connector) while plugging into USB** (or hold `PROG`, tap `RESET` farthest from USB-C, hold ~1s, and release).
2. **Identifying & Verifying the `BAOCHIP` USB Drive:**
   - `boot1` enumerates as USB `VID 0x1D50 / PID 0x6196` (`"Baochip"` / `"Baochip-1x"`), presenting a **128 MiB FAT32** USB Mass Storage volume labeled **`BAOCHIP`** (`README-baochip.md:68`, `fat32_base.rs:1-4`) alongside a USB CDC serial console (and `UART2` on `PB13`/`PB14` at `1,000,000` baud 8N1).
   - Confirm the mounted drive label is **`BAOCHIP`** and size/template matches the UF2 bootloader volume before copying any files.
3. **Flashing Order (`README-baochip.md:12`):**
   - Because `loader.uf2`, `xous.uf2`, and `apps.uf2` must match revision, copy all three artifacts to the `BAOCHIP` drive in order:
     1. `loader.uf2`
     2. `xous.uf2`
     3. `apps.uf2`
   - Wait for Windows write buffering to finish and **safely eject / unmount** `BAOCHIP` (or wait for idle) before pressing `PROG` (or `RESET`) to leave `boot1` and boot Xous (`README-baochip.md:8,14`).
4. **Recognizing Failed / Incomplete Flash & Recovering:**
   - `boot1` verifies signatures via `validate_image()` (`secboot.rs:69-74`). On an incomplete write, corrupt image, or signature mismatch, `boot1` refuses to jump and remains in (or returns to) `boot1` update mode; diagnostic messages appear on `UART2` (`PB13`/`PB14` at 1 Mbaud) and `boot1` USB CDC.
   - Because `loader.uf2`, `xous.uf2`, and `apps.uf2` do **not** overwrite `boot0` or `boot1`, **recovery uses the intact `boot1` bootloader**: hold `PROG` while plugging in (or `PROG` + `RESET`), confirm `BAOCHIP` mounts, and re-copy the complete trio of known-good `loader.uf2`, `xous.uf2`, and `apps.uf2` (or upstream `dabao-console` / `ci.betrusted.io/releases/latest/baochip/`).
5. **Required Pre-Flash Knowledge & Warning:**
   - **Developer Key Erasure Warning (`README-baochip.md:113`, `secboot.rs:110-115`):** `loader.uf2`, `xous.uf2`, and `apps.uf2` are signed with `devkey/dev.key` (slot 3). Booting a developer-signed image erases initial factory secrets and sets the `DEVELOPER_MODE` one-way counter. If the board previously had `lockdown` executed in `boot1`, developer-signed images will be rejected.

---

## 7. Outstanding Risks & Stage A Decision

- **Risks:**
  1. Booting dev-signed images sets `DEVELOPER_MODE` and erases factory initial secrets (irreversible one-way counter if not already a dev board).
  2. Oppo F33 Pro 5G is not currently connected/authorized on `adb` and ColorOS OTG auto-disables after ~10 minutes idle.
  3. Physical `0x1D50:0x6197` runtime enumeration, HS bulk transfers, and `SET_LINE_CODING` / `SET_CONTROL_LINE_STATE` behavior on Android 16 have never been executed on real hardware yet.
- **Stage A Status:** **`READY_FOR_USER_APPROVAL`**
  - **Stopping here after Stage A.** Stage B (flashing, APK install, and physical CDC-ACM verification) will begin only after explicit user approval of flashing and connection of the physical Dabao board (`BAOCHIP` drive) and Oppo F33 Pro 5G (`adb`).
