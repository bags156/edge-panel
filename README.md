# Edge Panel

A small, owner-maintained Android app for opening pinned apps from the edge of your screen.
Inspired by the owner's Panels sidebar workflow: a dark, rounded panel with three columns of app icons.
This is an independent implementation; it contains no Panels source code or assets.

## What this starter does

- Keeps an edge handle visible over other apps while you enable the panel.
- Opens a three-column pinned-app grid with an inward swipe or a tap on the handle.
- Opens the selected app and closes the panel.
- Saves pins and their order locally; supports moving and removing pins.
- Supports the left or right edge, outside-tap dismissal, and a Close button.
- Runs a foreground service with a visible notification and a Stop action.
- Shows overlay permission, service status, and the last service error in Settings.
- Backs up ordered pins and edge choice to a file you choose; validates and previews a restore before replacing your layout.

**Status:** initial working-source starter. See [validation](docs/VALIDATION.md) for checks actually run.
Phone behavior still needs device testing. This is not yet a complete replacement for Panels.

## Build and try it

For installation and updates through Obtainium, see [Obtainium setup](docs/OBTAINIUM.md).
The **Obtainium release** workflow publishes one permanent-key-signed APK per version after the one-time signing setup.

Requires Android 8.0 or newer (API 26+). This baseline compiles and targets API 36.

1. Install [Android Studio](https://developer.android.com/studio), then open this repository.
2. Install Android SDK Platform 36 and SDK Build Tools 35.0.0 through SDK Manager.
3. Use JDK 17 or newer. Let Gradle sync finish.
4. Connect your phone with USB debugging enabled and press **Run**.
5. In Edge Panel, allow **Display over other apps**, choose your pinned apps, and tap **Start / restart panel**.
6. On Android 13+, allow notifications if you want the persistent notification and its Stop button in the notification shade.
7. Swipe inward on the blue handle. You can also tap it.

Command line, after configuring `ANDROID_HOME` or `local.properties`:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

## Keep the app easy to fix

| Change | File |
| --- | --- |
| Handle size, gesture, panel colors, three-column grid, app launching | `app/src/main/java/dev/bags156/edgepanel/OverlayService.java` |
| Setup screen, app picker, pin ordering | `app/src/main/java/dev/bags156/edgepanel/MainActivity.java` |
| Local settings and ordered pins | `app/src/main/java/dev/bags156/edgepanel/PanelPreferences.java` |
| Which launcher apps can be pinned | `app/src/main/java/dev/bags156/edgepanel/AppCatalog.java` |
| Android permissions and service declaration | `app/src/main/AndroidManifest.xml` |
| App version, SDK baseline, Java version | `app/build.gradle` |

The app uses Java and Android's built-in UI toolkit, with no third-party runtime dependencies.
There is no server, account, analytics, or Internet permission.
Start with [the troubleshooting guide](docs/TROUBLESHOOTING.md) if something stops working.

## Updating your own phone

Tap **Back up pins and edge** in Edge Panel before a reinstall. Save the JSON file somewhere you can find again.
After reinstalling, tap **Restore pins and edge**, choose that file, review the pin count and edge, and confirm.
Restore replaces the current layout and leaves the panel stopped until you tap Start. Canceling or choosing an invalid
file keeps the current layout. Uninstalled apps remain in the restored list so you can remove or reinstall them later.
The backup contains component names and edge choice; it does not grant permissions or start the service.

Build updates on the **same computer with the same signing key**, then install with `adb install -r`.
This preserves local pins. Back up your signing key before relying on the app long term.

GitHub Actions also builds a debug APK for testing. Hosted runners create temporary debug signing keys,
so APKs from different runs may not update one another or your locally built app.
Do not uninstall your everyday copy just to test an incompatible APK: uninstalling erases its local pins.
Obtainium uses the separate permanent-key-signed release workflow described in `docs/OBTAINIUM.md`.
Its two signing secrets must be configured before the first release. No private key or password is committed here.

## Current limits

- After a phone reboot or Force stop, open Edge Panel and tap Start. Automatic startup is not implemented yet.
- Android or manufacturer battery management can still stop an overlay service. `START_STICKY` requests recovery after process reclamation; it is not a guarantee.
- Some apps deliberately hide overlays. Lock-screen launching is blocked.
- Pins cover launcher activities in the current user profile. Work profiles, widgets, notification badges, folders, icon packs, and contact shortcuts are not implemented.
- Handle position and size, panel width, and column count use constants in the source for now.
- Backups are manual files you control. Automatic cloud backup is not implemented.

See [ROADMAP.md](docs/ROADMAP.md) for the next steps and [manual checks](docs/DEVICE_TESTS.md) before daily use.

## Build choices and references

Versions are pinned so a future fix does not silently change the build toolchain:
AGP 8.13.2, Gradle 8.13, Java 17 source compatibility, compile/target SDK 36.
These are an intentional baseline, not a claim to use the latest toolchain.

- [AGP 8.13 compatibility](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
- [Foreground service types, including specialUse](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Overlay permission](https://developer.android.com/reference/android/Manifest.permission#SYSTEM_ALERT_WINDOW)
- [Foreground service background-start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)

The foreground service starts from the visible setup screen after your explicit Start action.
Play Store distribution, if desired later, needs its own release preparation and review.
