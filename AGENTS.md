# Working on Edge Panel

This is a small native Android app using Java 17 and built-in Android views.
The owner's initial target is a OnePlus 15 running ColorOS 17.

- Read `README.md` and `docs/TROUBLESHOOTING.md` before changing service behavior.
- Keep pinned component names and their order intact across updates. Migrate settings explicitly if their format changes.
- Preserve the application ID and signing identity when preparing updates for the owner's phone.
- Obtainium tracks GitHub Releases. Releases publish when the version in `app/build.gradle` rises on `main`. Every build is signed with the public key in `signing/`; never replace it.
- Increment versionCode and versionName for releases, and run `python3 -m unittest discover -s tools -p 'test_*.py'` for release checks.
- Do not add a backend or third-party runtime dependencies unless the feature needs them.
- Start the foreground service from a visible activity after an explicit user action. Review Android version restrictions before adding boot startup.
- Run `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` after code changes.
- Use `docs/DEVICE_TESTS.md` for real device verification. Report build checks and device tests separately.
- The only key in Git is the deliberately public `signing/public-release.p12`. Keep any other keys, credentials, device logs, and personal screenshots out of Git.
