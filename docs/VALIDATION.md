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

## Panels parity and bug fixes — version 0.4.0

Recorded on December 11, 2026 from GitHub Actions on branch `claude/panels-parity`.

- `:app:testDebugUnitTest` passed all 21 JVM tests: 11 backup tests (including version 1 files restoring in order,
  version 2 round trips and widgets left out of backups) and 10 layout tests (every setting and item type surviving
  a save, defaults, migration order, limits, unsafe links, invalid tools/contacts, and folder nesting rules).
- `:app:assembleDebug` and `:app:lintDebug` passed with no lint errors (13 warnings).
- Five Python release-check tests passed locally.

No local Android SDK was available for this iteration, so builds ran only in CI. No emulator or phone test has
been run. The new device checks in `DEVICE_TESTS.md` cover Back on Android 16, outside taps, background restarts,
auto-start, renamed apps, every item type and each quick tool. Pop-up windows, app pairs, and hiding in full-screen
apps or with the keyboard depend on what ColorOS allows and are marked experimental in the app.

## Message Center style, live preview, apps from a screenshot — version 0.5.0

Recorded on December 11, 2026 from GitHub Actions on branch `claude/panel-redesign`.

- The icon matcher's JVM tests ran locally and in CI: a 12-icon grid in reading order, icons from 26 to 72 px,
  a plain screen (no matches), text and photo-like areas (no false matches), a full 1080 × 2400 screenshot
  shrunk to the working size, white look-alike icons told apart, and a screenshot 13% darker than the icons.
  A local stress check over 40 random screenshots with 150 installed icons found 409 of 410 placed icons, in
  order, with 3 extra matches in total, which the confirmation list lets you uncheck.
- Layout tests cover moving 0.4.0 layouts to the new look only where they still had 0.4.0's defaults.
- `:app:testDebugUnitTest`, `:app:assembleDebug` and `:app:lintDebug` passed in CI.
- The UI screenshots workflow boots an API 34 emulator (gesture navigation) with a sample layout and captures
  settings, the look screen, a page, the app picker and the live panel over the home screen. On it:
  - tapping the handle, a slow edge swipe and a fast (60 ms) edge swipe each opened the panel;
  - tapping Clock in the panel opened Clock and closed the panel;
  - the panel's whites measure 255. Before the fix they measured 224: after a key press (such as Back) Android
    drew its light-theme focus highlight, 12% black, over the whole panel;
  - "Apps from a screenshot", run on the emulator's own panel screenshot, found 11 apps in about 2.6 s: all 8
    apps in the panel, the 3 dock apps not hidden by it, plus the search bar's microphone (Voice Search). It
    left out the dock icon under a badge and the tiny icons inside the folder.

Not yet checked on the OnePlus 15: edge swipes with OxygenOS's own Back gesture, dragging the handle, the panel's
slide animation, and matching against a real Panels screenshot (icon shapes and themed icons can differ from what
Android reports to apps).

## Tap-away, 24 apps, reliable saving — version 0.5.1

Reported on the OnePlus 15 with 0.5.0: icons too big, chosen apps not saving, and tapping beside the panel not
closing it.

- Cause of tap-away: the panel window was focusable and touch-modal, so it took every touch on the screen and the
  backdrop under it never saw one. It is now `FLAG_NOT_TOUCH_MODAL` with `FLAG_WATCH_OUTSIDE_TOUCH`.
- Likely cause of lost saves: settings replaced its layout in memory whenever the screen came back (photo picker,
  another app), while an open sheet still edited the old one. Settings now keeps its layout unless the stored one
  changed elsewhere, and Save confirms the count.
- Layout tests: 0.5.0 layouts at three columns move to four, icons over 44 dp shrink to 44 dp, and later choices
  stay. `:app:testDebugUnitTest`, `:app:assembleDebug` and `:app:lintDebug` passed in CI.
- Emulator (API 34), checked from the stored layout after each step:
  - Choose apps → check Google → Save: Google stored at the end of the page.
  - Choose apps → uncheck Calendar → Save: Calendar removed.
  - Apps from a screenshot on the panel screenshot: found all 9 apps in the panel; Save added Calendar back.
  - A tap beside the open panel closed it. Edge swipes and tapping an app still work.
  - The panel shows four across with 44 dp icons.

Not yet checked on the OnePlus 15: all of the above on ColorOS, and edge swipes with its Back gesture.

## Swipe menu — version 0.6.0

- New layout style 4: page ids and a three-slot swipe menu. Unit tests cover the move from 0.5.1 (Widgets and
  Contacts pages added once, an existing page named "contacts" reused, nothing added on the next load), choices
  following renamed and moved pages, a deleted page's choice falling back, and unknown choices being rejected.
- `SwipeMathTest` covers picking straight in, up and down by direction, drift, empty slots, waiting until the finger
  has gone far enough, and cancelling back at the edge.
- `:app:testDebugUnitTest`, `:app:assembleDebug` and `:app:lintDebug` passed in CI.
- Emulator (API 34, gesture navigation), driven with real touch events (down, moves, up):
  - holding mid-swipe shows the three bubbles with the one under the finger lit;
  - letting go on Up opened Widgets, on Down opened Contacts, straight in opened Apps;
  - dragging out and back to the edge left only the handle on screen;
  - tapping the handle, slow and quick plain swipes, tapping an app and tapping beside the panel still work.

Not yet checked on the OnePlus 15: the bubbles with ColorOS's Back gesture, and haptic ticks.

## Notch menu and widget picker — version 0.6.1

- `SwipeMathTest` adds the menu's sections (covering the half circle, split where picking switches, empty slots
  merged into their neighbours) and the outline stretching toward the finger only.
- `:app:testDebugUnitTest`, `:app:assembleDebug` and `:app:lintDebug` passed in CI.
- Emulator (API 34):
  - mid-swipe, the notch shows as one shape in three sections, stretched toward the finger, with the section under
    it lit (up and down both checked), and letting go opens that page;
  - Add → Widget on the Widgets page lists widgets by app with previews and sizes; choosing Calendar schedule asked
    Android once, added it, and the panel opened through the menu's Up shows the live widget on a wider card.

Not yet checked on the OnePlus 15: the notch with ColorOS's Back gesture, and swapping an app for its widget.

## Curved band and contact photos — version 0.6.2

- `SwipeMathTest` covers the band: thirds along its length, picking by position along it, empty slots giving their
  third to a neighbour, bowing toward the finger only, and the ends coming back to the edge.
- Layout tests still pass; contact items may now carry a photo (optional Base64, validated like shortcut icons).
- `:app:testDebugUnitTest`, `:app:assembleDebug` and `:app:lintDebug` passed in CI.
- Emulator (API 34): the band mid-swipe with Up and with Down lit; letting go opens Widgets and Contacts; the demo
  contact's photo shows cropped to a circle in the panel.

Not yet checked on the OnePlus 15: looking up real contact photos after allowing Contacts.

## Band polish — version 0.6.3

- The band keeps its shape (no stretch toward the finger); the chosen section lifts 8 dp, grows 6 dp and fills with
  the accent. Sections are solid, separated by 4 dp gaps, with rounded corners and a brighter edge.
- `SwipeMathTest` (picking, sections, ends) and the other unit tests, `:app:assembleDebug` and `:app:lintDebug`
  passed in CI. Emulator screenshots show the band mid-swipe with Up and with Down chosen.
- Found on the emulator: Android draws another app's untouchable overlay at no more than 80% opacity, so the band
  let the screen behind show through even with solid colors (measured: a white pixel behind came out 85, not 42).
  The menu's window is now only as big as the band and touchable, so it draws fully opaque; the swipe stays with the
  handle that it started on.

## Aimed swipes — version 0.6.4

- A swipe now picks by the direction it heads from where it began: more than 30 degrees up or down picks up or down.
  The handle starts the menu for swipes up to about 70 degrees off straight. The band's section borders are placed
  where those directions cross it, so what's under the finger is what opens.
- `SwipeMathTest`: straight with drift, 45-degree and steep aimed swipes, each section's middle, borders on the band
  matching the directions, sliding along the edge not counting, cancelling back at the start, empty slots. Ran
  locally and in CI with the other unit tests, assemble and lint.
- Emulator: quick 90 ms flicks up-and-in and down-and-in open Widgets and Contacts.

## Whimsy — version 0.7.0

- The menu's motion runs on springs: sections unfurl in turn with a bounce, the chosen one springs out with an accent
  glow and a hopping, wobbling icon while the others lean back, the band sways after the finger, and letting go pops
  the choice with a ring and sparks (and a confirm buzz) as the rest tuck away. Soft shadows replace the gray rim. The
  panel slides in with a slight overshoot.
- Picking is unchanged (`SwipeMathTest`). Unit tests, assemble and lint passed in CI; the emulator checks for aimed and
  held swipes, cancel, and opening choices still pass, with screenshots of the band mid-swipe.

## Menu graphics — version 0.7.1

- The menu is three rounded pills along the "(" (60 dp thick, the band's ends reaching the edge), each with a soft
  shadow (or an accent glow when chosen), a top-to-bottom gradient and a light top edge. Each shows a preview of what
  it opens: up to four app icons, up to three contact faces, widget apps' icons, an app's or tool's own icon, or a
  symbol for an empty page. Springs and picking are unchanged.
- `SwipeMathTest` (8 tests) ran locally and in CI with the other unit tests, assemble and lint.

## Pure black minimal — version 0.8.0

- Chosen by Will: pure black minimal, with the menu sections showing just their names.
- Swipe menu pills: black, 1 dp outline, the name in small capitals along the curve; the chosen pill's outline and
  name in the accent; a single thin ring on release. Panel: thin outline, small-caps title and tabs, accent outline on
  the showing tab, outlined Edit panel. Settings: outlined black cards, monochrome line icons, small-caps headings,
  outlined primary buttons and fields, outlined preview.
- Unit tests, assemble and lint passed in CI; emulator screenshots of settings, the panel and the menu mid-swipe.

## Icons with a name tag — version 0.8.1

- Chosen by Will from three mockups: each pill shows a thin line icon (or an app's or tool's own); only the chosen one
  shows its name, in accent small capitals on a black tag beside the pill. Pills are 56 dp. The menu window is wider so
  the tag fits.
- `SwipeMathTest` (8) ran locally and in CI with the other unit tests, assemble and lint.

## Polish — version 0.8.2

- Panel header: a pencil (content description "Edit panel") beside close replaces the bottom Edit panel row. Tabs are
  measured against the room left; they tighten (10 sp, less padding) when they don't fit, and past that the row fades
  at its edges and scrolls the showing tab into view.
- Swipe menu: `SwipeMath.bandSections` shares the band equally between the choices in use (borders at the middle of
  each gap); picking still goes by direction. `thePillsAreAllTheSameLength` replaces the border-at-direction test.
- Settings preview: no outlined box; the panel at real size (scaled only to fit the width), centred with its handle,
  the stage fitted to it up to 340/290/280 dp, with a fade when cut off.
- App icon: adaptive icon (black background, three-pill foreground, monochrome layer) replacing `ic_panel`.
- `SwipeMathTest` (8) ran locally; the full unit tests, assemble and lint ran in CI.

## Swiping between pages — version 0.9.0

- `PanelView.Card` intercepts a sideways drag that starts on the page (below the header): more than the touch slop
  and at least 1.5 times as sideways as up or down. The page follows the finger (resisting at the first and last
  page); let go past 56 dp or flicked, it turns, otherwise it springs back. Tab taps and turns set `State.slide`, and
  the new page slides in from that side. Off in folders, the A to Z list and with the brightness slider open.
- Emulator: `10e-swiped-left` and `10f-swiped-right`, with UI dumps `10e-ui.txt` and `10f-ui.txt` showing which tab is
  "showing".

## Swipe menu removed — version 0.10.0

- Will asked for a plain swipe-out to Apps, with the other pages a tab or a sideways swipe away. Removed `SwipeMenu`,
  `SwipeMath` and `SwipeMathTest`, the Swipe menu settings group and its choice sheets, `Layout.Choice`, its slots,
  `menuChoices` and `repairMenu`, and the All apps (A to Z) view that only a menu choice could open.
- A tap or swipe on the handle opens the panel at the first page. If the panel opened and Android then takes the rest
  of the swipe for Back (a cancel), that Back is skipped, as the menu did before.
- Saved layouts: still style 4. A `menu` object saved by 0.6 to 0.9 is ignored on load and dropped on the next save;
  `aSavedSwipeMenuIsLeftBehind` covers it. Style 3 and older layouts still gain Widgets and Contacts pages once.
- Emulator: `14-angled-swipe` (opens at Apps after the panel was left on Widgets, with `14-ui.txt`), plus the sideways
  page checks and `23-panel-widgets` reached by swiping.

## Lighter header, widget taps close the panel — version 0.10.1

- Header: tabs are plain 14 sp medium words (12.5 sp when they'd otherwise not fit), white for the showing page with a
  2.5 dp accent `Underline` under its text and gray for the others, all the same weight so nothing shifts. A 19 dp
  pencil in a 40 dp target; the close button, its `Host.close` and the divider are gone. The folder and single-page
  titles use the same 14 sp style.
- Widgets: shown in a `WidgetContext`. Android's widget code sends a tapped widget's PendingIntent with the view's
  context's `startIntentSender`, so that context sends it unchanged, then closes the panel if it opens an activity
  (`PendingIntent.isActivity`, Android 12 and newer, reading the IntentSender as a PendingIntent through a Parcel;
  older Android closes after any widget tap). `setInteractionHandler` would have been cleaner, but it isn't in the
  public SDK. Emulator: `23b-widget-tapped` and `windows-after-widget-tap.txt` (no "Edge Panel"
  panel window after tapping the Calendar widget's month heading).

## Hide for a minute — version 0.11.0

- Why: Android marks a touch as obscured when any visible window from another app is on screen and isn't fully
  transparent and untouchable. Chrome-based browsers then refuse permission prompts ("This site can't ask for your
  permission"). The handle is visible and touchable, so it counts. The 1 px probe is transparent and untouchable, so it doesn't.
- `OverlayService.HIDE` removes the handle windows (and the probe) for 60 s; `SHOW`, opening the panel from settings,
  or the minute ending puts them back. `showHandles` stays quiet while hidden, so a rebuild doesn't bring them back early.
- Entry points: a Quick Settings tile (`HandleTile`; settings row "Hide for a minute" asks Android 13+ to add it) and a
  "Hide for a minute" / "Show now" action on the running notification.
- Emulator: `cmd statusbar click-tile` twice; `windows-hidden.txt` has no Edge Panel windows, `windows-shown-again.txt`
  has the handle.

## Hide in these apps — version 0.12.0

- `Layout.hideIn` (component names, up to 60, under `handle.hideIn`; missing in older layouts means none) and
  `hidesIn(package)`. `appsToHideInAreSavedAndMatchedByPackage` covers saving, matching and refusing bad entries.
- `PanelAccessibility` switches its event types at run time: `TYPE_WINDOW_STATE_CHANGED` only while the list has
  apps, none otherwise. It still can't retrieve window content. An event counts only if its class is an activity of
  that package (cached), so dialogs, the keyboard and the notification shade don't change what's "in front".
- `OverlayService.inFront` stores the package; `updateHandles` makes the handle INVISIBLE while a chosen app is in
  front. An invisible window's input is NOT_VISIBLE, which Android doesn't count as covering another app.
- Emulator: Chrome chosen, Accessibility on via `settings`. `input-in-chrome.txt` and `input-at-home.txt` give the
  handle window's inputConfig in each state.
- Going home has to count as leaving: the launcher usually has no Launcher-category entry, so without a `<queries>`
  entry for the HOME category its activity couldn't be looked up and the handle stayed hidden on the home screen.
  The manifest now queries HOME. (The emulator run before that fix showed exactly this.)
- The screenshot script's `tap_text` now ignores case: buttons have been in capitals since 0.8.0, so "Save" stopped
  matching and the choose and import saves hadn't been exercised since.

## Widgets listen only while open — version 0.12.1

- `AppWidgetHost.startListening` moved from service start to `openPanel`, and `stopListening` to `closePanel` (and
  `onDestroy`). `createView` fetches each widget's current RemoteViews whether or not the host is listening, so an
  opened panel isn't stale; updates while it's open still arrive.
- Emulator: the Calendar widget still renders (`23-panel-widgets`); `appwidget-panel-open.txt` and
  `appwidget-panel-closed.txt` show the host's state with the panel open and closed.

## Ticking a task keeps the panel open — version 0.12.2

- Will: marking a task complete on the Widgets page closed the panel. Collection widgets share one PendingIntent
  template per list, so a "done" tick often goes through the same activity (a trampoline) as opening the task, and
  `isActivity` can't tell them apart.
- Widgets are now made by a `WidgetHost` whose views note the innermost tappable view under each touch. A tap keeps the
  panel open if the fill-in intent carries `RemoteViews.EXTRA_CHECKED` (a real switch or checkbox), the view is a
  `CompoundButton`, or it's at most 56 × 56 dp and inside an `AdapterView` (a small button in the widget's list).
  Anything else that opens an activity still closes the panel.
- Emulator: the Calendar widget still renders, and tapping its month heading still closes the panel
  (`windows-after-widget-tap.txt`). There's no tasks widget on the test image, so the tick itself is a device test.

## Staying on — version 0.13.0

- Will: closing the app closed the panel. On OnePlus, removing an app from recents closes it, and Edge Panel never
  asked for the battery-optimization exemption Message Center has.
- `onTaskRemoved` schedules a restart in 1.5 s. Every start also schedules a 30-minute check. Both use one exact alarm
  (`USE_EXACT_ALARM`; `SCHEDULE_EXACT_ALARM` below Android 13) whose `PendingIntent.getForegroundService` sends
  `RESTART`. An exact alarm is allowed to start a foreground service from the background. `RESTART` while running is
  a no-op that keeps the foreground promise. When the panel is off, the alarm is cancelled, and a stray one starts
  foreground before stopping.
- Settings: a "Keep running" row (battery-optimization exemption, offered once automatically), and `MainActivity` is
  `excludeFromRecents`, so it leaves the recents list once another app is used.
- Not fixable by an app: a force stop cancels alarms and blocks restarts until the app is opened again.
- Emulator: `alarms.txt` shows the restart alarm. `after-kill.txt` has the process id before and after `kill -9` and
  the Edge Panel windows afterwards (the handle should be back), with `27-after-kill`.

## Play Protect — version 0.13.1

- Google Play Protect blocked the 0.13.0 update on Will's phone as a "Harmful app". 0.13.0 added an exact restart
  alarm, the battery-optimization request and `excludeFromRecents` to an app that already had an accessibility
  service and overlays. Hiding from recents is the change most like malware (and the least useful), so it's reverted.
  Message Center uses the exact alarm and battery permissions without being flagged.
- Play Protect gives no reason beyond "More details", so this is the most likely cause, not a confirmed one.

## Fewer permissions for Play Protect — version 0.13.2

- Will asked to make Edge Panel not harmful. The manifest is back to 0.12.2's permissions, which Play Protect accepted,
  minus `CALL_PHONE`: no `USE_EXACT_ALARM`/`SCHEDULE_EXACT_ALARM`, no `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- Removed the restart alarm (`onTaskRemoved`, the 30-minute check, `RESTART`); a sticky restart still brings the panel
  back after its process is killed. "Keep running" opens App info instead of the exemption prompt, and the
  automatic prompt is gone. Contacts dial instead of calling; saved "call" contacts dial.
- Play Protect gives no reasons, so this lowers the risk without guaranteeing it. If it's still flagged, Google takes
  appeals for a sideloaded app's classification.
- Emulator: the kill test still shows the handle coming back after `kill -9` (`after-kill.txt`).

## A tap on the handle opens nothing — version 0.13.3

- Will didn't want a tap on the handle to open the panel. The handle's touch listener no longer turns a tap into a
  click; only the swipe opens it. The click listener stays for TalkBack's double tap.
- The screenshot script opens the panel with `open_panel` (a swipe in from the handle) everywhere it used to tap.
  `windows-after-handle-tap.txt` lists the Edge Panel windows after a plain tap on the handle: just the handle.

## Swipe up for recently installed apps — version 0.14.0

- Will asked to swipe up on the Apps page to see his apps sorted by most recently installed. Swiping up on a page of
  apps (apps or folders, no widgets) shows **Recently installed**: the 48 newest launchable apps, newest first, by
  when each was first installed, so an app update doesn't move it up. Swiping down at the top of that list, the back
  arrow, or Back returns to the page; switching pages or closing the panel leaves it too. The swipes up and down work
  from the header as well as the icons (sideways page swipes still start below the tabs, which scroll sideways).
- On a page that scrolls, the swipe up only counts once the page is at its bottom, so scrolling still works. Pages with
  widgets don't take the swipe, since widgets are scrolled up and down themselves.
- The install times come from the package manager; no new permission is needed (Edge Panel can already see launchable
  apps through its launcher `<queries>` entry).
- Unit test: `swipingUpForRecentAppsWorksOnlyOnPagesOfApps`.
- Emulator: `10g-recent.png` and `10g-ui.txt` after swiping up on Apps, `10h-back-from-recent.png` and `10h-ui.txt`
  after swiping back down.

## Recently installed without the stall — version 0.14.1

- Will found that swiping up froze the panel for a moment. Building the list looked up the name of every launchable
  app (each one loads that app's resources), asked for each app's install time, and loaded 48 icons, all on the main
  thread, during the swipe.
- `RecentApps` now gathers the list on a low-priority background thread: one query for launchable apps, their install
  times, then names and icons for only the 48 that show. It runs when the service starts and when the panel opens,
  and again only after an app is installed, removed or changed. A swipe up shows the ready list straight away; if it
  isn't ready yet, the view says "Finding your newest apps…" and fills in when it is.
- Its icons go into the panel's icon cache, so they aren't loaded twice. When a refreshed list turns out the same as
  the one showing, the panel isn't redrawn.
- Emulator timings (a slow CI emulator, 18 apps): gathering took 13–1039 ms off the main thread; showing Recently
  installed took 199 ms, about the same as turning a page (98–213 ms). Before, the gathering ran inside the swipe.
- The log records how long gathering took (`Gathered N recent apps in X ms`) and each rebuild of the panel
  (`Recently installed built in X ms`, `Page built in X ms`). The emulator run keeps these in `logcat.txt`.
