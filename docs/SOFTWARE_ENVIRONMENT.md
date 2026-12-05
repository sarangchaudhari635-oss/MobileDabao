# Software Environment Reconnaissance — MobileDabao (Milestone 0)

> **Inspection Date:** 2026-12-05
> **Workspace Path:** `c:\Users\Sarang Chaudhari\OneDrive\Desktop\hardware+mobile`

---

## 1. Repository & Workspace State

- **Existing Files:** None. The workspace directory is currently empty (`Get-ChildItem -Force` returned 0 entries).
- **Git Repository:** Not initialized in this workspace (`git` binary is available at `git version 2.51.0.windows.2`).
- **Baochip SDK / `xous-core` Checkout:** Not present locally yet.

---

## 2. Rust & Embedded Firmware Toolchain

Inspected via `rustc`, `cargo`, and `rustup`:

| Tool / Component | Observed Status | Details |
|---|---|---|
| `rustc` | **Installed** | `rustc 1.99.1 (58cf8f9c3 2026-10-13)` |
| `cargo` | **Installed** | `cargo 1.99.1 (5f94df478 2026-08-27)` |
| `rustup` | **Installed** | Active toolchain: `stable-x86_64-pc-windows-msvc` |
| `riscv32imac-unknown-none-elf` | **Installed** | Required for bare-metal `bao1x` / `bao1x-boot` / `dabao-sdk` Rust firmware. |
| `riscv32imac-unknown-xous-elf` | **Not in standard rustup** | Xous OS uses a custom target handled by `betrusted-io/xous-core` (`cargo xtask dabao ...` bootstrapping / custom target JSON or Xous toolchain). |
| `xous-core` / `dabao-sdk` | **Not installed locally** | Must be cloned/referenced before firmware compilation in Milestone 1/2. |

### Windows-Specific Rust/Xous Notes
- **Long Paths:** `xous-core` has deep crate dependency paths; Windows `LongPathsEnabled` (or cloning `xous-core` near drive root such as `C:\xous-core`) is recommended if building full Xous images on Windows.
- **Bare-Metal vs. Xous:** Because `riscv32imac-unknown-none-elf` is already installed, bare-metal `no_std` Rust firmware (targeting `bao1x` registers / `bao1x-hal` bare-metal features) can be cross-compiled immediately without custom Xous compiler bootstrapping, whereas full Xous userland apps (`apps-dabao`) require cloning `betrusted-io/xous-core` and running its `cargo xtask` setup.

---

## 3. Android Development Environment

Inspected via environment variables, `PATH`, registry uninstall entries, and filesystem checks:

| Tool / Component | Observed Status | Details |
|---|---|---|
| **Java JDK** | **Installed** | `openjdk version "21.0.12.1" 2026-08-18 LTS` (`JAVA_HOME = C:\Program Files\Microsoft\jdk-21.0.12.101-hotspot\`) |
| **Android SDK (`ANDROID_HOME`)** | **NOT INSTALLED** | Checked `Env:` and `%LOCALAPPDATA%\Android\Sdk` (`Test-Path` returned `False`). |
| **Android Studio** | **NOT INSTALLED** | No `Android Studio` entry found in `Program Files` or Windows Uninstall registry. |
| **`adb` / `sdkmanager`** | **NOT INSTALLED** | Not found on `PATH` or standard SDK locations. |
| **Gradle** | **NOT INSTALLED** | No global `gradle` binary; an Android project should ship a Gradle Wrapper (`gradlew`), which still **requires an Android SDK** (`platforms;android-36`, `build-tools`) to compile an APK. |

---

## 4. Auxiliary Tools

| Tool | Observed Status | Version / Path |
|---|---|---|
| `git` | **Installed** | `2.51.0.windows.2` (`C:\Program Files\Git\`) |
| `python` | **Installed** | `C:\Users\Sarang Chaudhari\AppData\Local\Programs\Python\Python313\python.exe` |
| `node` | **Installed** | `C:\Program Files\nodejs\node.exe` |

---

## 5. Readiness Blockers Before Milestone 1 Build Verification

1. **CRITICAL (Android Build):** Install **Android Studio** (or Android Command-Line Tools + `platform-tools` + `platforms;android-36` + `build-tools;36.0.0`) and set `ANDROID_HOME` so Milestone 1's Gradle project can resolve Android API 36 dependencies, compile APKs, and deploy via `adb` to the Oppo F33 Pro 5G.
2. **HIGH (Dabao Firmware):** Decide and prepare the firmware reference tree before Milestone 2:
   - Clone `https://github.com/betrusted-io/xous-core.git` (with `--tags`) to inspect `libs/bao1x-api`, `libs/bao1x-hal`, `bao1x-boot`, and `apps-dabao` USB/BIO/TRNG/Crypto implementations directly.
   - Verify whether `cargo xtask dabao dabao-console` builds cleanly on this Windows host, or whether bare-metal `riscv32imac-unknown-none-elf` firmware using `bao1x` register definitions is cleaner and faster to iterate on for MobileDabao's dedicated instrumentation firmware.
