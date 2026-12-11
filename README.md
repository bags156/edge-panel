# Edge Panel

A small, owner-maintained Android app for opening pinned apps from the edge of your screen.
Inspired by the owner's Panels sidebar workflow: a dark, rounded panel with three columns of app icons.
This is an independent implementation; it contains no Panels source code or assets.

## What it does

- Edge handles on the left, right or both edges. Swipe inward or tap to open the panel; it slides in.
- Pages of items, shown as tabs. Each page can hold:
  - **Apps**, opened normally or in a pop-up window (long-press an app to open it the other way).
  - **App pairs** that open two apps side by side (experimental; depends on the phone's split screen).
  - **Contacts** that open the dialer, call right away, or start a text.
  - **Websites and app links**, such as `wa.me/` chat links.
  - **App shortcuts** from apps that still offer them to other apps.
  - **Quick tools**: flashlight, volume, ring/vibrate, Wi-Fi, internet, Bluetooth, NFC, settings, brightness,
    auto brightness, auto-rotate, and (with Accessibility on) Home, Back, Recent apps, notifications, quick settings,
    power menu, screenshot, lock screen and split screen.
  - **Folders** for any of the above, and **widgets** you can use without leaving the panel.
- Handle color, opacity (down to invisible), width, height and position; optional hiding in full-screen apps and
  while the keyboard is open (experimental); vibration on open.
- Panel columns (1–5), icon size and names under icons.
- A tap outside the panel, Back, or Close dismisses it. The outside tap never reaches the app underneath.
- Optional start after a phone restart or app update, if the panel was running.
- Pins keep working when an app update renames its launcher screen; the panel opens the app's current main screen.
- A foreground service with a visible notification and a Stop action. If Android refuses to restart it in the
  background, the app shows a notification you can tap to turn it back on instead of crashing.
- Backups of the whole layout and look (except widgets) to a file you choose, with a preview before restoring.
  Version 1 backups from Edge Panel 0.2 and 0.3 still restore.

**Status:** builds, lint and unit tests pass in CI. See [validation](docs/VALIDATION.md) for checks actually run.
Phone behavior still needs device testing; items marked experimental depend on what the phone allows.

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
8. Optional: turn on **Start after a restart or app update**. On OnePlus/ColorOS phones, also allow auto launch
   for Edge Panel in its battery settings.

Command line, after configuring `ANDROID_HOME` or `local.properties`:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

## Keep the app easy to fix

| Change | File |
| --- | --- |
| Handles, gestures, panel window, opening items, quick tools, widgets | `app/src/main/java/dev/bags156/edgepanel/OverlayService.java` |
| Settings screens, pickers, backup and restore | `app/src/main/java/dev/bags156/edgepanel/MainActivity.java` |
| Saved layout format, limits and validation | `app/src/main/java/dev/bags156/edgepanel/Layout.java` |
| Loading, saving and migrating settings | `app/src/main/java/dev/bags156/edgepanel/PanelPreferences.java` |
| Backup file format | `app/src/main/java/dev/bags156/edgepanel/SettingsBackup.java` |
| Quick tool list | `app/src/main/java/dev/bags156/edgepanel/Tools.java` |
| Drawn icons for contacts, links, tools, folders and pairs | `app/src/main/java/dev/bags156/edgepanel/Icons.java` |
| Which launcher apps can be pinned; renamed-app fallback | `app/src/main/java/dev/bags156/edgepanel/AppCatalog.java` |
| Start after restart or update | `app/src/main/java/dev/bags156/edgepanel/StartReceiver.java` |
| System-button tools (Accessibility) | `app/src/main/java/dev/bags156/edgepanel/PanelAccessibility.java` |
| Android permissions, services and receivers | `app/src/main/AndroidManifest.xml` |
| App version, SDK baseline, Java version | `app/build.gradle` |

The app uses Java and Android's built-in UI toolkit, with no third-party runtime dependencies.
There is no server, account, analytics, or Internet permission.
Optional permissions are only used for the features that need them: Accessibility (system-button tools; it reads
nothing on screen), Modify system settings (brightness and rotation tools), and phone calls (contacts set to call
right away).
Start with [the troubleshooting guide](docs/TROUBLESHOOTING.md) if something stops working.

## Updating your own phone

Tap **Back up layout** in Edge Panel before a reinstall. Save the JSON file somewhere you can find again.
After reinstalling, tap **Restore layout**, choose that file, review the item count and edges, and confirm.
Restore replaces the current layout and leaves the panel stopped until you tap Start. Canceling or choosing an invalid
file keeps the current layout. Uninstalled apps remain in the restored list so you can remove or reinstall them later.
The backup contains your pages, items and look. It doesn't include widgets (their IDs belong to one installation),
grant permissions, or start the service.

Build updates on the **same computer with the same signing key**, then install with `adb install -r`.
This preserves local pins. Back up your signing key before relying on the app long term.

GitHub Actions also builds a debug APK for testing. Hosted runners create temporary debug signing keys,
so APKs from different runs may not update one another or your locally built app.
Do not uninstall your everyday copy just to test an incompatible APK: uninstalling erases its local pins.
Obtainium uses the separate permanent-key-signed release workflow described in `docs/OBTAINIUM.md`.
Its two signing secrets must be configured before the first release. No private key or password is committed here.

## Current limits

- Android or manufacturer battery management can still stop an overlay service. `START_STICKY` requests recovery
  after process reclamation; it is not a guarantee. Force stop always requires a manual Start.
- Some apps deliberately hide overlays. Lock-screen launching is blocked.
- Many apps now give shortcuts only to the default home screen app. Those can't be added; use a link instead
  where the app has one.
- Pop-up windows and app pairs ask Android for a floating or side-by-side window; the phone decides whether to honor it.
- Hiding in full-screen apps and with the keyboard relies on Android reporting system bar and keyboard visibility to
  overlay windows. Test it on your phone.
- After a widget opens an app, the panel stays open; tap outside or press Back.
- Work profiles, notification badges, icon packs and a bottom-edge handle are not implemented.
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
