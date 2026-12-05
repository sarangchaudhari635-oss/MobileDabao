# Hardware Capability Report — MobileDabao (Milestone 0)

> **Scope & Epistemic Standard:** This report separates **confirmed hardware capabilities** (backed by official Baochip-1x / Dabao documentation, schematics, and `betrusted-io/xous-core` source structure) from **unverified assumptions** and **missing hardware**. No unsupported APIs or unverified features are claimed.

---

## 1. Equipment Under Assessment

| Component | Identity | Key Constraints |
|---|---|---|
| **Mobile Host** | Oppo F33 Pro 5G, Android 16 (API 36), non-rooted | Standard Android SDK permissions apply; no root, no raw 802.11 monitor mode, no kernel USB gadget spoofing; ColorOS OTG toggle may be required. |
| **Target Board** | Original Baochip-1x Dabao evaluation board (`dabao_v3c`) | 2-layer breakout PCB; **3.3V-only I/O (NOT 5V tolerant, ~3.63V abs max)**; no on-board user LEDs; no Wi-Fi/BLE radio; no external microcontroller. |
| **Interconnect** | USB-C OTG cable | Phone acts as USB Host (supplies 5V VBUS); Dabao acts as USB Device (regulates VBUS to 3.3V via on-board LDO). |

---

## 2. Baochip-1x (`bao1x`) & Dabao Capability Matrix

Every hardware capability below includes its **Evidence**, **Documentation Reference**, **Current Implementation Status**, **Physical Board Accessibility**, and **Additional Hardware Requirements**.

### 2.1 Main CPU, Memory & Boot Subsystem
- **Specification:** 350 MHz VexRiscv (RV32IMAC) with Sv39 MMU, 2 MiB SRAM, 4 MiB non-volatile ReRAM (RRAM).
- **Evidence:** Published `bao1x` SoC specs and Xous `riscv32imac-unknown-xous-elf` / bare-metal `riscv32imac-unknown-none-elf` build targets.
- **Documentation Reference:** `baochip.github.io/baochip-1x/`, `betrusted-io/xous-core` (`README-baochip.md`, `bao1x-boot/`).
- **Current Implementation Status:** Confirmed in silicon and upstream Xous (`cargo xtask dabao dabao-console`) as well as bare-metal Rust (`cargo xtask baremetal-bao1x` / `dabao-sdk`). Local workspace contains **0 firmware files** (Milestone 0).
- **Accessible on Physical Board:** Yes (via USB-C UF2 bootloader `boot1` using `PROG` + `RESET`).
- **Needs Additional Hardware:** No for flashing/execution; optional 3.3V USB-to-UART adapter (`PB13`/`PB14` at 1,000,000 baud) is recommended for early-boot/panic diagnostics if USB fails to enumerate.

### 2.2 USB Controller & PHY
- **Specification:** Integrated High-Speed USB 2.0 controller (Corigine UDC IP + internal PHY + CRG clock/reset domain) routed to USB-C receptacle `J1` (`TYPE-C-31-M-12`). `PC13` is used on Dabao (`boot1` / USB driver) to force bus disconnect/re-enumeration due to lack of native PHY SE0 signaling.
- **Evidence:** `dabao_v3c.kicad_sch`, `bao1x-boot` source behavior, Openmoko VID `0x1d50` with PID `0x6196` (bootloader) / `0x6197` (Dabao).
- **Documentation Reference:** `github.com/baochip/dabao` (`dabao_v3c.kicad_sch`), `betrusted-io/xous-core` (`bao1x-boot/`, `libs/bao1x-hal/`).
- **Current Implementation Status:** Bootloader USB Mass Storage (`.uf2` flashing as `BAOCHIP` drive) and USB CDC-ACM serial console are confirmed upstream. Custom application-layer USB protocol and USB HID class support are **NOT IMPLEMENTED / NOT VERIFIED** on Dabao in this workspace.
- **Accessible on Physical Board:** Yes, via the onboard USB-C port (`J1`) acting as a USB Device. (USB Host mode from Dabao is **not supported** cleanly on the bare Dabao board without external VBUS power sourcing and host stack verification.)
- **Needs Additional Hardware:** Only a USB-C OTG cable/adapter connecting Oppo F33 Pro 5G (Host) to Dabao (Device).

### 2.3 GPIO Subsystem
- **Specification:** Subset of Baochip-1x `PB` and `PC` banks routed to Dabao dual-row headers (`PB1`–`PB5`, `PB11`–`PB14`, `PC0`–`PC3`, `PC7`–`PC13`). Internal pull-ups are supported; **internal pull-downs are NOT supported** in hardware cells. **Strictly 3.3V; applying 5V destroys the chip.**
- **Evidence:** `baochip/dabao` schematic (`dabao_v3c.kicad_sch`) and interactive pinout map; `libs/bao1x-api` / `libs/bao1x-hal` / `services/bao1x-hal-service`.
- **Documentation Reference:** `baochip.github.io/dabao/pinout/`, `github.com/baochip/dabao`, `betrusted-io/xous-core` (`libs/bao1x-api/`).
- **Current Implementation Status:** Upstream HAL/service support exists in `xous-core` and bare-metal SDKs (`dabao-sdk`). MobileDabao firmware is **not yet implemented**. Note: Dabao has **no on-board user LED**, so visual GPIO output requires a multimeter, logic analyzer, oscilloscope, or external 3.3V LED + resistor.
- **Accessible on Physical Board:** Yes, on header pins (avoiding `PC13` for general GPIO because `PC13` is tied to `PROG` / USB re-enumeration, and noting `PB13`/`PB14` default to `boot1` UART2 console).
- **Needs Additional Hardware:** Optional for loopback/digital readback tests (`GPIO_A` -> `GPIO_B` with jumper wire); external 3.3V-safe LED/resistor or logic probe required for external signal observation.

### 2.4 BIO (Bao I/O) Programmable Co-Processor
- **Specification:** Quad-core 700 MHz PicoRV32 (RV32E + compressed + multiplier) co-processor cluster with 4 KiB RAM per core and register-mapped hardware FIFOs/queues (`r16`–`r31`), mapped across BIO channels (`BIO1`–`BIO5`, `BIO11`–`BIO14`, `BIO16`–`BIO19`, `BIO23`–`BIO29` on exposed Dabao pins).
- **Evidence:** Baochip-1x technical documentation, `bio-sim` / `bio-loader` / `bio-surfer` tooling, and `libs/bao1x-api/src/bio.rs`.
- **Documentation Reference:** `baochip.github.io/baochip-1x/`, `baochip.github.io/dabao/pinout/`, `betrusted-io/xous-core` (`libs/bao1x-api/src/bio.rs`).
- **Current Implementation Status:** Silicon and upstream Xous/HAL APIs confirmed. MobileDabao BIO lab experiments are **not yet implemented**.
- **Accessible on Physical Board:** Yes, on header pins mapped to `BIO` channels.
- **Needs Additional Hardware:** None for internal/loopback BIO timing & FIFO tests; external target/probe needed to interact with external circuits.

### 2.5 Hardware Peripheral Buses (UART, SPI, I²C, PWM, ADC)
- **Specification:**
  - `UART2`: `PB13` (RX), `PB14` (TX), used by `boot1` console at 1,000,000 baud.
  - `I2C0`: `PB11` (SCL), `PB12` (SDA) — note shared alternate functions with `SPI2_CS0`/`SPI2_CS1`.
  - `SPI2`: `PC0` (CLK), `PC1` (D0), `PC2` (D1), `PC3` (CS0).
  - `PWM`: `PWM1` (`PB1`–`PB3`), `PWM2` (`PC0`–`PC3`).
  - `ADC0` / `QSPI1` / `SDIO`: `PC9` (`ADC0`), `PC7`–`PC13` (`SDD0`–`SDD3`, `SDCLK`, `SDCMD`, `QSPI1_CS1`).
- **Evidence:** `baochip.github.io/dabao/pinout/` and `dabao_v3c` schematic; `bao1x-api`/`bao1x-hal` UDMA and peripheral abstractions.
- **Documentation Reference:** `baochip.github.io/dabao/pinout/`, `github.com/baochip/dabao`, `betrusted-io/xous-core`.
- **Current Implementation Status:** Documented in silicon/SDK; **not yet implemented** in MobileDabao.
- **Accessible on Physical Board:** Yes, via Dabao header pins (with careful pin-mux conflict management).
- **Needs Additional Hardware:** None for UART/SPI loopback; **requires external target device** (e.g., I²C EEPROM/sensor, SPI flash, 3.3V UART-USB adapter) for real peripheral bus experiments.

### 2.6 Hardware Cryptographic Accelerators (AES, SHA, PKE)
- **Specification:** Dedicated security subsystem (175 MHz) containing hardware AES (ECB/CBC/CTR, 128–256 bit), SHA-256 / SHA-512 hash engine, Public Key Cryptography Accelerator (PKE), secure key slots, one-way counters, glitch sensors, and security mesh.
- **Evidence:** Baochip-1x SoC reference docs, `utralib` (`bao1x` register definitions), and `bao1x-hal` / Xous crypto service architecture.
- **Documentation Reference:** `baochip.github.io/baochip-1x/`, `betrusted-io/xous-core` (`utralib`, `libs/bao1x-hal/`).
- **Current Implementation Status:** Silicon blocks confirmed in official documentation; exact safe Rust driver surface in `bao1x-hal` vs `utralib` must be verified directly against cloned `xous-core` source before Milestone 7 implementation.
- **Accessible on Physical Board:** Yes (internal SoC peripherals).
- **Needs Additional Hardware:** No.

### 2.7 Hardware TRNG (True Random Number Generator)
- **Specification:** On-chip ring-oscillator-based TRNG inside the Baochip-1x security subsystem.
- **Evidence:** Official Baochip-1x silicon documentation and Xous `bao1x` peripheral register map (`utralib`). (Note: `baosec` adds a *supplemental* external/secondary TRNG, whereas Dabao relies on the on-chip Baochip-1x TRNG.)
- **Documentation Reference:** `baochip.github.io/baochip-1x/`, `betrusted-io/xous-core`.
- **Current Implementation Status:** Silicon block confirmed; exact `bao1x-hal` / Xous TRNG API and raw vs conditioned sample access must be inspected in `xous-core` before Milestone 7.
- **Accessible on Physical Board:** Yes (internal SoC peripheral).
- **Needs Additional Hardware:** No.

### 2.8 Wireless Radios (Wi-Fi & BLE)
- **Specification on Dabao:** **ABSENT.** Baochip-1x and Dabao have zero RF/Wi-Fi/BLE hardware.
- **Specification on Oppo F33 Pro 5G (Android 16):** Built-in Wi-Fi and Bluetooth 5.x/LE radios managed by Android OS (`WifiManager`, `BluetoothAdapter`, `BluetoothLeScanner`, `BluetoothGatt`).
- **Evidence:** Dabao schematic/BOM (`baochip/dabao`) confirms no RF transceivers; Android 16 SDK defines standard Wi-Fi and BLE APIs.
- **Documentation Reference:** `github.com/baochip/dabao`, Android Developers API 36 (`WifiManager`, `android.bluetooth.le`).
- **Current Implementation Status:** Dabao wireless = permanently **UNAVAILABLE** (by hardware design). Phone wireless = **AVAILABLE** via Android APIs once Android project is created (Milestones 4–5), subject to Android 16 runtime permissions and scan throttling.
- **Accessible on Physical Board:** Dabao: **No.** Phone: **Yes.**
- **Needs Additional Hardware:** Dabao would require external SPI/UART Wi-Fi/BLE modules (explicitly out of scope). Phone requires none.

---

## 3. Confirmed Capabilities vs. Assumptions Requiring Verification

| Item | Classification | Notes |
|---|---|---|
| Bao1x CPU (350 MHz RV32IMAC + MMU), 2 MiB SRAM, 4 MiB ReRAM | **Confirmed** | Documented in silicon spec & `xous-core`. |
| Dabao 3.3V-only I/O (not 5V tolerant) & no internal pull-downs | **Confirmed** | Explicit hardware warning in `baochip/dabao` docs. |
| Dabao `boot1` USB Mass Storage (UF2) + USB CDC-ACM Serial | **Confirmed** | Documented in `README-baochip.md` (`VID 0x1d50`, `PID 0x6196/0x6197`). |
| Dabao `PC13` (PROG/USB SE0 workaround) & `PB13`/`PB14` (UART2 console) | **Confirmed** | Documented in `dabao_v3c` schematic & `baochip/dabao/pinout`. |
| Bao1x BIO (4× 700 MHz PicoRV32), Crypto (AES/SHA/PKE), TRNG | **Confirmed in Silicon** | Exact Rust crate APIs in `xous-core` must be inspected from cloned source before coding. |
| Dabao USB HID Keyboard / BadUSB emulation | **Unverified Assumption** | Silicon has USB 2.0 device controller, but neither `xous-core` (`dabao`) nor CircuitPython-Dabao provides verified out-of-the-box USB HID keyboard support. |
| Oppo F33 Pro 5G USB-C OTG host compatibility with Dabao CDC-ACM | **Unverified Assumption** | Must be physically tested in Milestone 2 (ColorOS often disables OTG after 10 min inactivity unless enabled in Settings). |
| Android 16 (`API 36`) Wi-Fi scan throttling & SSID/BSSID visibility | **Confirmed OS Constraint** | Foreground throttling (4 scans per 2 min) & `ACCESS_FINE_LOCATION` / `NEARBY_WIFI_DEVICES` rules apply; non-rooted phone cannot enter monitor mode. |
