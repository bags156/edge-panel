# Fixing a broken panel

## The handle disappeared

1. Open Edge Panel. Check that **Display over other apps** is granted.
2. Tap **Start / restart panel**. A blue handle should appear near the middle of the chosen edge.
3. Check the last error shown at the bottom of Settings.
4. Open **App battery settings** and inspect your manufacturer's background/battery controls.
   Setting names vary by phone. Test a less restrictive setting if the service repeatedly disappears.
5. If you restarted the phone or used Force stop, manually start the panel again. This version does not auto-start at boot.
6. If the handle disappears only inside a particular app, that app may intentionally hide overlays.

## The handle is visible but the swipe does not work

- Tap the handle as a fallback.
- Try the other edge. Android's navigation gestures can compete with edge swipes.
- In `OverlayService.java`, `showHandle()` owns the gesture and the `dp(24)` inward-distance threshold.
- Test with both gesture navigation and three-button navigation before changing the gesture code.

## An app will not open

- Remove it from the pinned list, then add it again. App updates can change a launcher activity's component name.
- Confirm that the app is installed and enabled in the current phone profile.
- Check **Last service error**, then look at `launch()` in `OverlayService.java`.
- Uninstalled pins are skipped when rendering; they stay in Settings so you can remove them deliberately.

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

Use **Back up pins and edge** before reinstalling. Restoring that file can recover a layout after uninstalling,
but it does not restore overlay permission or start the service. Regrant permission and tap Start when ready.

1. Reproduce one failure consistently.
2. Change the smallest relevant source file listed in the README.
3. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`.
4. Install the update using the same signing key with `adb install -r`.
5. Run the relevant device checks in `DEVICE_TESTS.md`, including pin persistence and Stop behavior.

Never commit a signing key, passwords, `local.properties`, or a full phone backup.
