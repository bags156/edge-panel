# Validation

Recorded on December 10, 2026 for the initial starter.

## Passed

- Android debug APK build: `:app:assembleDebug`.
- Android lint: `:app:lintDebug` completed successfully with no errors.
- APK signature verification using Android SDK `apksigner verify`.
- Android resource compilation and Java source compilation against the API 36 SDK.

Build environment: Linux, Eclipse Temurin JDK 17, Gradle 8.13, Android Gradle Plugin 8.13.2,
Android SDK Platform 36, SDK Build Tools 35.0.0.

Lint reports nonblocking warnings, including hardcoded English text and optional presentation/tooling improvements.
The build also reports Gradle deprecations; this baseline intentionally stays on Gradle 8.13.

## Still required

- Installation and behavior testing on the owner's **OnePlus 15 / ColorOS 17**.
- Long-duration background survival, battery-management behavior, edge-gesture interaction,
  screen lock, rotation, permission revocation, and update persistence.
- The remaining acceptance checks in `DEVICE_TESTS.md`.
- GitHub-hosted workflow verification after upload. Local success does not prove hosted-runner behavior.

No emulator or physical phone test has been performed in this initial session.
There is no automated runtime test suite yet. Build success is not evidence that every Android overlay behavior works on a particular phone.
