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
| Short, quick swipe in from the handle with gesture navigation on | Panel opens and stays open; the app underneath doesn't go back |
| Swipe in at an angle, up-and-in or down-and-in | Panel opens at Apps |
| Swipe left, then right, across the panel | Moves to Widgets, then back to Apps; a tick on each turn |
| Leave the panel on Widgets, close it, swipe in again | Opens at Apps |
| On Apps, swipe up across the icons | "Recently installed" shows your newest apps first; tapping one opens it and closes the panel |
| In Recently installed, swipe down at the top; open it again and press Back | Back to Apps both times |
| On the Widgets page, tap Calendar and choose Use its widget instead | Calendar's widgets with previews; the chosen one replaces the Calendar icon |
| Tap the handle | Nothing opens |
| Swipe in, then tap outside; swipe in, then Back | Opens and dismisses predictably |
| Tap a widget's heading or an event in it | Its app opens and the panel closes |
| Tap a widget's own button (play, a checkbox) | The widget updates and the panel stays open |
| Tick a task done in a tasks widget (Google Tasks, To Do) | The task is ticked and the panel stays open; tapping the task's name opens the app and closes it |
| In Brave or Chrome, a site asks for a permission and says to close overlays; tap the Edge Panel tile, then Try again | The handle disappears and the prompt works (if no other app's overlay is showing) |
| Wait a minute after hiding | The handle comes back; the notification says so |
| Open settings, then swipe Edge Panel away in recent apps | The handle stays, or comes back within a few seconds |
| Clear all in recents | The handle stays, or comes back within a few seconds |
| Tap Keep running in settings, set Battery to Unrestricted | Back in settings, the row says Allowed |
| Choose Brave in Hide in these apps (Accessibility on), open Brave | The handle disappears; a site's permission prompt works if no other overlay shows |
| Pull down the notification shade in Brave, then go home | Still hidden in the shade; back on the home screen |
| Open an app from the panel | Correct app opens; panel closes |
| Uninstall one pinned app | Other pins still work; missing pin can be removed in Settings |
| Rotate while handle/panel is visible | Overlay stays usable and fits the new orientation |
| Lock and unlock while panel is open | Panel closes on screen-off; no apps launch over lock screen |
| Screen off for 30 minutes | Test whether the service survives the phone's battery management |
| Tap Stop in Settings or notification | Handle disappears and stays stopped |
| Revoke overlay permission while running | No crash loop; regrant and Start recovers |
| Swipe Settings out of recents | Test that foreground service remains available on this phone |
| Reboot with "Start after a restart or app update" on | Handle returns after unlock (allow auto launch on ColorOS) |
| Reboot with it off, or after Force stop | Handle stays off until Start; layout remains saved |
| Update the app while the panel runs, auto-start on | Handle returns after the update |
| Press Back (gesture and 3-button) with the panel open | Panel closes; inside a folder, Back returns to the page first |
| Tap outside the panel over a button in another app | Panel closes; the other app's button is not pressed |
| Kill the app process (`adb shell am kill dev.bags156.edgepanel`) while running | Handle returns, or an "Edge Panel stopped" notification restarts it in one tap; no crash |
| Pin an app, then update it to a version with a renamed launcher activity | Pin still opens the app |
| Both edges; handle color, opacity 0%, width, height and position changes | Handles update right away and still open the panel |
| Hide in full-screen apps: play a full-screen video | Handles hide, and return when leaving full screen |
| Hide while keyboard is open: type in any app | Handles hide while typing |
| Columns 1–5, icon sizes, names off | Grid and panel width follow; nothing is cut off |
| Two pages | Tabs switch pages; the last page is remembered |
| Folder with apps and tools | Opens inside the panel; Back or the header returns |
| Contact: dialer, text | Each opens as chosen; a contact once set to call right away opens the dialer |
| Link (for example `wa.me/…`) | Opens the browser or the linked app |
| App shortcut from an app that offers one | Opens the shortcut's screen |
| Each quick tool | Works, or explains which permission it needs |
| Widget | Shows live content; its buttons work; Change height applies |
| Long-press an app; app pair | Pop-up window or split screen if ColorOS supports it; otherwise opens normally |
| Hold the handle, then drag it up or down | It follows your finger and stays where you let go |
| Change color, thickness, length, columns, icon size | The preview follows while dragging; the real handle and panel update after letting go |
| Show the panel | The panel slides out over settings, beside the handle |
| Apps from a screenshot of the Panels app | Its apps are checked in the same order; mistakes can be unchecked before saving |
| Apps from a home screen screenshot with themed (monochrome) icons | Few or no matches; choosing by hand still works |
| Update with same signing key | Pins persist without uninstalling |
| Back up, change pages/items/look, restore | Preview shows saved count/edge; confirmed restore returns original order and leaves panel stopped |
| Cancel the file picker or restore confirmation | Current layout and running service remain unchanged |
| Import an unrelated, damaged, future-version, oversized, or invalid UTF-8 file | Error is shown; current layout remains intact |
| Rotate while the export picker is open | Returned file contains the layout captured when Back up was tapped |
| Restore a version 1 backup from Edge Panel 0.2 or 0.3 | Same apps in the same order on the same edge |
| First start after updating from 0.3 | Existing pins appear on the first page in the same order |

Repeat relevant checks after every service or gesture fix.
