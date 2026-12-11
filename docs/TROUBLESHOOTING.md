# Fixing a broken panel

## The handle disappeared

1. Open Edge Panel. Check that **Display over other apps** is granted.
2. Tap **Start / restart panel**. A blue handle should appear near the middle of the chosen edge.
3. Check the last error shown at the bottom of Settings.
4. Open **App battery settings** and inspect your manufacturer's background/battery controls.
   Setting names vary by phone. Test a less restrictive setting if the service repeatedly disappears.
5. After a restart or update, the panel comes back only if **Start after a restart or app update** is on and the panel
   was running. On OnePlus/ColorOS, also allow auto launch for Edge Panel in its battery settings. Force stop always
   needs a manual Start.
6. If a "Edge Panel stopped" notification appears, tap it. Android refused a background restart; tapping restarts it
   from the visible app.
7. If **Hide in full-screen apps** or **Hide while the keyboard is open** is on, turn it off to rule it out.
8. If the handle disappears only inside a particular app, that app may intentionally hide overlays.

## The handle is visible but the swipe does not work

- Tap the handle as a fallback.
- Try the other edge. Android's navigation gestures can compete with edge swipes.
- In `OverlayService.java`, `addHandle()` owns the gesture and the `dp(24)` inward-distance threshold.
- Make the handle wider or move it away from the bottom of the screen in **Handle, edges and panel size**.
- Test with both gesture navigation and three-button navigation before changing the gesture code.

## An app will not open

- Edge Panel falls back to the app's current main screen when an update renames the pinned one. If it still fails,
  remove it and add it again.
- Confirm that the app is installed and enabled in the current phone profile.
- Check **Last service error**, then look at `openApp()` in `OverlayService.java`.
- Uninstalled pins are skipped when rendering; they stay in Settings so you can remove them deliberately.

## A quick tool doesn't work

- Home, Back, Recent apps, Screenshot, Lock screen and similar tools need Edge Panel turned on in Accessibility.
  If that switch is greyed out, open Edge Panel's App info, tap the menu, then **Allow restricted settings**.
- Brightness, Auto brightness and Auto-rotate need **Modify system settings** for Edge Panel.
- Wi-Fi, Internet and NFC open Android's small settings panels; phones without them open the full settings page.

## Collect useful evidence

Create a GitHub issue with your phone model, Android version, app version, exact steps, and whether the service notification remained visible.

With Android platform tools on your computer:

```sh
adb shell dumpsys activity services dev.bags156.edgepanel
adb shell appops get dev.bags156.edgepanel SYSTEM_ALERT_WINDOW
adb logcat -v time -s EdgePanel AndroidRuntime
```

Reproduce the problem while Logcat is running. Review logs before attaching them; include the relevant failure rather than a full device log.

## Fix, rebuild, verify

Use **Back up layout** before reinstalling. Restoring that file can recover a layout after uninstalling,
but it does not restore overlay permission or start the service. Regrant permission and tap Start when ready.

1. Reproduce one failure consistently.
2. Change the smallest relevant source file listed in the README.
3. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`.
4. Install the update using the same signing key with `adb install -r`.
5. Run the relevant device checks in `DEVICE_TESTS.md`, including pin persistence and Stop behavior.

Never commit a signing key, passwords, `local.properties`, or a full phone backup.
