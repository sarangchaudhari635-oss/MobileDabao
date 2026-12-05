# Android Project Setup Guide — MobileDabao

## 1. Verified Environment Status

- **Installed JDK:** Microsoft OpenJDK `21.0.12.1` (`JAVA_HOME = C:\Program Files\Microsoft\jdk-21.0.12.101-hotspot\`)
- **Installed Android Studio & SDK:**
  - Android Studio installed at `C:\Program Files\Android\Android Studio`
  - Android SDK located at `C:\Users\Sarang Chaudhari\AppData\Local\Android\Sdk` (configured in gitignored `android/local.properties`)
  - Platforms installed: `android-36`, `android-37.0`
  - Build Tools installed: `36.0.0`, `35.0.0`
  - Platform-Tools: `adb.exe` verified at `C:\Users\Sarang Chaudhari\AppData\Local\Android\Sdk\platform-tools\adb.exe`
- **Gradle Wrapper:** Gradle `8.11.1` wrapper generated and verified (`android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/gradle-wrapper.jar`).

---

## 2. Project Configuration (`android/`)

- **Build System:** Gradle Kotlin DSL (`android/build.gradle.kts`, `android/settings.gradle.kts`, `android/gradle/libs.versions.toml`)
- **AGP / Kotlin:** AGP `8.9.1`, Kotlin `2.1.10`, KSP `2.1.10-1.0.31`
- **SDK Targets:** `compileSdk = 36`, `targetSdk = 36`, `minSdk = 29`
- **UI & Persistence:** Jetpack Compose BOM `2025.04.00` (Material 3), Navigation Compose `2.8.9`, Room `2.7.0` (schema export at `android/app/schemas`), Coroutines `1.10.1`

---

## 3. Building, Testing & Phone Preparation

1. Run unit tests and build the debug APK:
   ```powershell
   cd android
   .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
   ```
   Output APK: `android/app/build/outputs/apk/debug/app-debug.apk`.
2. On the **Oppo F33 Pro 5G (Android 16)**:
   - Enable **Developer Options** and **USB Debugging**, and accept the RSA debugging prompt (`adb devices` must show `device`, not `unauthorized`).
   - Before physical USB OTG verification, enable **OTG Connection** in ColorOS System Settings (ColorOS auto-disables OTG after ~10 minutes of inactivity).
