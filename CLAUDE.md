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
