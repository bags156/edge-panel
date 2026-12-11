# Device acceptance checks

These are manual tests to run on the owner's phone, not claims of tests already passed.

Record phone model, Android version, navigation mode, battery mode, and app commit.

Initial target: **OnePlus 15, ColorOS 17**, supplied by the owner. The underlying Android/API
version and the exact original Panels failure symptoms are still to be confirmed.

| Scenario | Expected result |
| --- | --- |
| First launch before overlay permission | No overlay; Start explains the missing permission |
| Grant overlay permission and Start | One blue handle; service status reports running |
| Deny notification permission on Android 13+ | Start still works; Android may show the service only in active-app controls |
| Pin 24 apps | Three columns; list scrolls; icons and labels remain usable |
| Move pins up/down, close and reopen Settings | Chosen order persists |
| Restart service several times | One handle, with no duplicate windows |
| Swipe inward on left and right edges | Panel opens without launching an underlying app |
| Tap handle, tap Close, tap outside | Opens and dismisses predictably |
| Open an app from the panel | Correct app opens; panel closes |
| Uninstall one pinned app | Other pins still work; missing pin can be removed in Settings |
| Rotate while handle/panel is visible | Overlay stays usable and fits the new orientation |
| Lock and unlock while panel is open | Panel closes on screen-off; no apps launch over lock screen |
| Screen off for 30 minutes | Test whether the service survives the phone's battery management |
| Tap Stop in Settings or notification | Handle disappears and stays stopped |
| Revoke overlay permission while running | No crash loop; regrant and Start recovers |
| Swipe Settings out of recents | Test that foreground service remains available on this phone |
| Reboot or Force stop | Manual Start is required in this version; pins remain saved |
| Update with same signing key | Pins persist without uninstalling |
| Back up, change pins/edge, restore | Preview shows saved count/edge; confirmed restore returns original order and leaves panel stopped |
| Cancel the file picker or restore confirmation | Current layout and running service remain unchanged |
| Import an unrelated, damaged, future-version, oversized, or invalid UTF-8 file | Error is shown; current layout remains intact |
| Rotate while the export picker is open | Returned file contains the layout captured when Back up was tapped |

Repeat relevant checks after every service or gesture fix.
