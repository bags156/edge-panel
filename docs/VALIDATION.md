# Validation

Recorded on December 10, 2026 for the initial starter.

## Passed

- Android debug APK build: `:app:assembleDebug`.
- Android lint: `:app:lintDebug` completed successfully with no errors.
- APK signature verification using Android SDK `apksigner verify`.
- Android resource compilation and Java source compilation against the API 36 SDK.
- GitHub Actions workflow run 2 at commit `23e73b9a0e7bf443d6a4250c27c6f45a4f2fe4ec`:
  build and lint passed, and both the debug APK and lint report were uploaded successfully.
  The test APK is available under the repository's **Actions** tab.

Build environment: Linux, Eclipse Temurin JDK 17, Gradle 8.13, Android Gradle Plugin 8.13.2,
Android SDK Platform 36, SDK Build Tools 35.0.0.

The initial starter's lint report had eight nonblocking warnings about text concatenation, explicit physical left/right edges,
backup rules, and newer build-tool availability.
The build also reports Gradle deprecations; this baseline intentionally stays on Gradle 8.13.

## Still required

- Installation and behavior testing on the owner's **OnePlus 15 / ColorOS 17**.
- Long-duration background survival, battery-management behavior, edge-gesture interaction,
  screen lock, rotation, permission revocation, and update persistence.
- The remaining acceptance checks in `DEVICE_TESTS.md`.

No emulator or physical phone test has been performed. Build success is not evidence that every Android overlay behavior works on a particular phone.

## Backup and restore iteration — version 0.2.0

- All nine local JVM backup-format tests passed with zero failures/errors. They cover order and edge preservation,
  duplicate pins, Unicode activity names, empty layouts, unsupported formats/versions, malformed entries,
  trailing content, invalid UTF-8, and size/count limits.
- `:app:assembleDebug` and `:app:lintDebug` passed. Lint reported nine warnings and no errors.
- The resulting APK passed `apksigner verify`.
- No app permission was added. Backup and restore use the system file picker and perform file I/O off the UI thread.

The JVM tests use the reference `org.json` test dependency. The file picker, confirmation UI, actual Android JSON
implementation, and saved-preference behavior still require the device acceptance checks.

## Obtainium release preparation — version 0.3.0

- Five Python release-check tests passed, covering version/tag agreement, certificate validation, a single APK
  signer, and update identity/version compatibility.
- All nine Android JVM backup tests, debug/release APK builds, and debug/release lint checks passed locally.
- Signed release packaging was exercised with a **throwaway test key**, including direct APK output,
  checksum generation, metadata validation, and an increasing-version update fixture.
- Signing setup was run twice with the same test files; it preserved the key and certificate.
- A release build without signing credentials was confirmed to fail instead of producing an unsigned release.

The permanent signing key and repository signing secrets still need one-time setup before the first real
Obtainium release can be published. No APK signed with the throwaway test key is a release.
