# Edge Panel

A small, owner-maintained Android app for opening pinned apps from the edge of your screen.
Inspired by the owner's Panels sidebar workflow: a dark, rounded panel with three columns of app icons.
This is an independent implementation; it contains no Panels source code or assets.

## What it does

- A slim handle on the left, right or both edges, in the style of Message Center's side panel. Swipe in to open
  the panel at Apps (a tap does nothing, so brushing the edge won't open it); hold the handle and drag to move it.
- A floating black card that slides out beside the handle, with page tabs, a pencil to edit it, and your items.
  Swipe left or right across a page to move to the next or previous one, or tap its tab. Swipe up on a page of
  apps to see the apps you installed most recently, newest first; swipe down or press Back to go back.
  A tap outside or Back dismisses it, and so does opening anything from it, widgets included; the outside tap
  never reaches the app underneath.
- Hide for a minute: Chrome, Brave and some banking apps won't take a tap while another app's window is on screen.
  The Edge Panel Quick Settings tile (or the notification) hides the handle for a minute; tap again to bring it back.
- Hide in these apps: pick apps (Brave, say) and the handle steps aside whenever one is in front. Uses the optional
  accessibility service, which then hears only which app is in front.
- One accent color you choose (nine presets or any hex color) for the handle, the chosen tab and the button.
- Pages, each holding:
  - **Apps**, opened normally or in a pop-up window (long-press an app to open it the other way).
  - **App pairs** that open two apps side by side (experimental; depends on the phone's split screen).
  - **Contacts** that open the dialer with their number or start a text, with their photos once Contacts is allowed.
  - **Websites and app links**, such as `wa.me/` chat links.
  - **App shortcuts** from apps that still offer them to other apps.
  - **Quick tools**: flashlight, volume, ring/vibrate, Wi-Fi, internet, Bluetooth, NFC, settings, brightness,
    auto brightness, auto-rotate, and (with Accessibility on) Home, Back, Recent apps, notifications, quick settings,
    power menu, screenshot, lock screen and split screen.
  - **Folders** for any of the above, and **widgets** you can use without leaving the panel.
- **Apps from a screenshot**: pick a screenshot (of the Panels app, a home screen, anything with app icons) and
  Edge Panel matches the icons against your installed apps on the phone, then shows them checked, in screenshot
  order, for you to confirm.
- Settings with a **live preview** that follows every change, and **Show the panel** to open the real thing.
- Handle thickness, length, opacity (down to invisible) and position; columns (1–5), icon size, names, and a black
  or dark gray background; optional hiding in full-screen apps and while typing (experimental); vibration on open.
- Optional start after a phone restart or app update, if the panel was on.
- Pins keep working when an app update renames its launcher screen.
- Backups of the whole layout and look (except widgets) to a file you choose. Older backups still restore.

**Status:** builds, lint and unit tests pass in CI. See [validation](docs/VALIDATION.md) for checks actually run.
Phone behavior still needs device testing; items marked experimental depend on what the phone allows.

## Build and try it

For installation and updates through Obtainium, see [Obtainium setup](docs/OBTAINIUM.md).
The **Obtainium release** workflow publishes one signed APK each time the version in `app/build.gradle` goes up on `main`.

Requires Android 8.0 or newer (API 26+). This baseline compiles and targets API 36.

1. Install [Android Studio](https://developer.android.com/studio), then open this repository.
2. Install Android SDK Platform 36 and SDK Build Tools 35.0.0 through SDK Manager.
3. Use JDK 17 or newer. Let Gradle sync finish.
4. Connect your phone with USB debugging enabled and press **Run**.
5. In Edge Panel, allow **Display over other apps**, choose your pinned apps, and tap **Start / restart panel**.
6. On Android 13+, allow notifications if you want the persistent notification and its Stop button in the notification shade.
7. Swipe inward on the handle. Tap **Show the panel** in settings to open it right away.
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
| Handles, gestures, panel windows, opening items, quick tools, widgets | `app/src/main/java/dev/bags156/edgepanel/OverlayService.java` |
| The panel card and handle's look (shared by the overlay and the preview) | `app/src/main/java/dev/bags156/edgepanel/PanelView.java` |
| Colors and shapes | `app/src/main/java/dev/bags156/edgepanel/Style.java` |
| Finding app icons in a screenshot | `app/src/main/java/dev/bags156/edgepanel/IconMatcher.java` |
| Settings screens, live preview, sheets, pickers, backup and restore | `app/src/main/java/dev/bags156/edgepanel/MainActivity.java` |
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

Every build, local, CI or release, is signed with the public key in `signing/`, so any build installs over any
other with `adb install -r` or Obtainium and keeps your layout. Anyone can sign with that key too, so only install
APKs from this repository's Releases or builds you made; see `signing/README.md`.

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
