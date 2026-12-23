# Nikon Cam Easy

Personal Android app (Kotlin + Jetpack Compose) replacing Nikon SnapBridge for a Nikon D5600:
connect to the camera's Wi-Fi AP, talk PTP/IP (192.168.1.1:15740), browse and download photos.
Full spec: `docs/plan_app_nikon_d5600.md` (original plan; Rust parts were dropped — everything is Kotlin).

## Rules
- Priority: speed and functionality. **No unit tests.** Keep it simple.
- UI text in Spanish. minSdk 33 (Android 13), arm64 only.
- Logs live in a dedicated "Diagnóstico" screen (opened from Ajustes), never floating in the main UI.
- Work on the `claude/...` branch; GitHub Actions builds the APK on every push (artifact).

## Layout
- `ptp/` — pure Kotlin/JVM PTP/IP client (no Android deps). Used by the app.
- `ptp-cli/` — local-only CLI to exercise `ptp` against the mock (included only when no Android SDK).
- `tools/mock_camera.py` — small PTP/IP camera simulator for diagnosis without the real camera.
- `app/` — Android app (included only when an Android SDK is present, e.g. in CI).

## Local check (cloud sandbox has no Android SDK; Google Maven is blocked)
```
python3 tools/mock_camera.py &      # listens on 127.0.0.1:15740
./gradlew :ptp-cli:run --args="127.0.0.1 15740 tools/out"
```
The app module is only compiled in CI (`.github/workflows/android-build.yml`).

## Local Android build (Windows PC)
The SDK lives in `%LOCALAPPDATA%/Android/Sdk` (path in the git-ignored `local.properties`). Use JDK 24:
Android Studio's bundled JDK 25 is too new for this Gradle version. Set `GITHUB_RUN_NUMBER` to at least the last
CI build number, otherwise the phone rejects the APK as a downgrade.
```
JAVA_HOME="C:/Program Files/Java/jdk-24" GITHUB_RUN_NUMBER=<n> ./gradlew :app:assembleDebug
```

## Design
Single fixed theme (navy + yellow). Colors and shared components are in `ui/DesignKit.kt`; the hero camera is
`ui/Camera3D.kt` (one Canvas, no 3D library). Downloads shows the phone's `NikonD5600` folder via `LocalLibrary`.
