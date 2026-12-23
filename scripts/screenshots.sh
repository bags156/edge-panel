#!/usr/bin/env bash
# Run by .github/workflows/screenshots.yml inside a booted emulator. Installs the debug APK, seeds a
# sample layout (debug builds only), and captures the settings screens and the live panel.
set -uo pipefail

PKG=dev.bags156.edgepanel
OUT=shots
mkdir -p "$OUT"

adb shell settings put system screen_off_timeout 1800000 || true
adb shell svc power stayon true || true
adb shell wm dismiss-keyguard || true
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true

shoot() {
  sleep "${2:-3}"
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "captured $1"
}

scroll_down() { adb shell input swipe 540 1900 540 700 600; }

# Opens the panel with a swipe in from the handle (a tap on the handle does nothing).
open_panel() { adb shell input swipe $((W - 6)) $((H / 2)) $((W - 240)) $((H / 2)) 150; }

# Taps the centre of the first on-screen element whose text contains $1, ignoring case (buttons are in capitals).
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > ui.xml
  local point
  point=$(python3 - "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
needle = sys.argv[1].lower()
try:
    nodes = list(ET.parse("ui.xml").iter("node"))
except ET.ParseError:
    nodes = []
exact = [n for n in nodes if needle == (n.get("text") or "").lower() or needle == (n.get("content-desc") or "").lower()]
partial = [n for n in nodes if needle in (n.get("text") or "").lower()]
for node in (exact or partial)[:1]:
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    print((x1 + x2) // 2, (y1 + y2) // 2)
PY
)
  if [ -n "$point" ]; then adb shell input tap $point; else echo "text not found: $1"; fi
}

# Taps the element whose content description is exactly $1 (rows in the app picker).
tap_desc() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > ui.xml
  local point
  point=$(python3 - "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
try:
    nodes = list(ET.parse("ui.xml").iter("node"))
except ET.ParseError:
    nodes = []
for node in nodes:
    if node.get("content-desc") == sys.argv[1]:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
  if [ -n "$point" ]; then adb shell input tap $point; else echo "description not found: $1"; fi
}

saved_layout() { adb shell "run-as $PKG cat shared_prefs/panel.xml" > "$OUT/$1.txt" 2>&1 || true; }

launch() { adb shell am start -W -n "$PKG/.MainActivity" "$@" > /dev/null; }

# Settings with a sample layout.
adb shell am force-stop "$PKG"
launch -a dev.bags156.edgepanel.DEMO
shoot 01-settings-top 5
scroll_down; shoot 02-settings-middle 2
scroll_down; shoot 03-settings-bottom 2

# Look: the pinned live preview and its controls, then a new color.
adb shell am force-stop "$PKG"; launch --es screen look
shoot 04-look 4
tap_text "Lavender"
shoot 05-look-lavender 3
scroll_down; shoot 06-look-controls 2

# A page's editor and the app picker.
adb shell am force-stop "$PKG"; launch --es screen page
shoot 07-page 4
scroll_down; sleep 1
tap_text "Choose from everything installed."
shoot 08-app-picker 3
# Choose two more apps and save: they must be stored and listed on the page.
tap_desc "Google"; sleep 1
tap_desc "Maps"; sleep 1
shoot 08a-picker-chosen 1
tap_text "Save"
shoot 08b-page-after-save 2
saved_layout layout-after-choose

# The real panel over the home screen: turn it on, go home, and swipe in from the handle as a person would.
launch -a dev.bags156.edgepanel.SHOW_PANEL
sleep 3
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 1
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}
open_panel
shoot 09-panel 3
# Which of our windows is on top, and their alpha, for checking the panel sits above its backdrop.
adb shell dumpsys window windows > "$OUT/windows-full.txt" || true
adb shell dumpsys SurfaceFlinger > "$OUT/surfaceflinger.txt" || true
# Tapping an app in the panel should open it (and close the panel): Clock, the first icon of the second row.
adb shell input tap $((W * 474 / 1000)) $((H * 491 / 1000))
shoot 09b-after-tap 3
adb shell input keyevent KEYCODE_HOME; sleep 2
open_panel; sleep 2
adb shell input keyevent KEYCODE_BACK
shoot 10-handle 3
# Swiping in from the edge, as a person would, should open the panel too (the emulator uses gesture
# navigation, so Android's Back swipe is watching the same edge).
adb shell input swipe $((W - 3)) $((H / 2)) $((W - 330)) $((H / 2 + 10)) 220
shoot 10b-swipe 2
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell input swipe $((W - 3)) $((H / 2)) $((W - 330)) $((H / 2 + 10)) 60
shoot 10c-fast-swipe 2
# A tap on the handle itself opens nothing; only a swipe does.
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell input tap $((W - 12)) $((H / 2)); sleep 2
adb shell dumpsys window windows | grep -E "Window #[0-9]+ Window\{[^}]*Edge Panel" > "$OUT/windows-after-handle-tap.txt" || true
open_panel; sleep 2
# A tap beside the panel closes it.
adb shell input tap $((W / 5)) $((H / 4))
shoot 10d-tap-away 2
adb shell input keyevent KEYCODE_HOME; sleep 2
# Swiping sideways across the panel turns the page: left to Widgets, then right back to Apps.
open_panel; sleep 2
adb shell input swipe $((W * 75 / 100)) $((H * 45 / 100)) $((W * 40 / 100)) $((H * 45 / 100)) 200
shoot 10e-swiped-left 2
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/10e-ui.txt" || true
adb shell input swipe $((W * 45 / 100)) $((H * 45 / 100)) $((W * 80 / 100)) $((H * 45 / 100)) 200
shoot 10f-swiped-right 2
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/10f-ui.txt" || true
# Swiping up on the Apps page shows the most recently installed apps; swiping down goes back.
# (from the second row of icons, which is inside the panel)
adb shell input swipe $((W * 60 / 100)) $((H * 50 / 100)) $((W * 60 / 100)) $((H * 28 / 100)) 220
shoot 10g-recent 2
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/10g-ui.txt" || true
adb shell input swipe $((W * 65 / 100)) $((H * 40 / 100)) $((W * 65 / 100)) $((H * 65 / 100)) 220
shoot 10h-back-from-recent 2
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/10h-ui.txt" || true
adb shell input keyevent KEYCODE_HOME; sleep 2

# A swipe in at an angle opens the panel too, and always at Apps, even when it was last left on Widgets.
open_panel; sleep 2
adb shell input swipe $((W * 75 / 100)) $((H * 45 / 100)) $((W * 40 / 100)) $((H * 45 / 100)) 200; sleep 1
adb shell input tap $((W / 5)) $((H / 4)); sleep 2
adb shell input swipe $((W - 6)) $((H / 2)) $((W - 200)) $((H / 2 - 160)) 120
shoot 14-angled-swipe 2
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/14-ui.txt" || true
adb shell input keyevent KEYCODE_HOME; sleep 2

# The Widgets page: the picker with previews, adding Calendar schedule, and the panel showing it.
adb shell am force-stop "$PKG"; launch --es screen page --ei page 1; sleep 4
shoot 20-widgets-page 0
tap_text "Widget"
shoot 21-widget-picker 4
tap_text "Calendar schedule"; sleep 3
tap_text "Create"; sleep 3
shoot 22-widget-added 1
launch -a dev.bags156.edgepanel.SHOW_PANEL; sleep 3   # force-stop above stopped the handle; this starts it again
adb shell input keyevent KEYCODE_HOME; sleep 2
open_panel; sleep 2
adb shell input swipe $((W * 75 / 100)) $((H * 45 / 100)) $((W * 40 / 100)) $((H * 45 / 100)) 200
shoot 23-panel-widgets 3
adb shell dumpsys appwidget | grep -A3 "hostId=HostId{user:0, app:[0-9]*, hostId:[0-9]*, pkg:$PKG}" > "$OUT/appwidget-panel-open.txt" || true
# Tapping the widget opens its app, and the panel closes as it does for an app icon.
tap_text "$(date +%B)"   # the widget's month heading opens Calendar
shoot 23b-widget-tapped 3
adb shell dumpsys window windows | grep -E "Window #[0-9]+ Window\{[^}]*Edge Panel" > "$OUT/windows-after-widget-tap.txt" || true
adb shell input keyevent KEYCODE_HOME; sleep 2

# With the panel closed, Edge Panel stops hearing widget updates.
adb shell dumpsys appwidget | grep -A3 "hostId=HostId{user:0, app:[0-9]*, hostId:[0-9]*, pkg:$PKG}" > "$OUT/appwidget-panel-closed.txt" || true
adb shell dumpsys appwidget > "$OUT/appwidget-full.txt" || true

# The Quick Settings tile hides the handle for a minute, leaving no window for a browser to object to,
# and a second tap brings it back.
adb shell cmd statusbar add-tile "$PKG/.HandleTile" > /dev/null 2>&1 || true; sleep 1
adb shell cmd statusbar click-tile "$PKG/.HandleTile"; sleep 2
adb shell dumpsys window windows | grep -E "Window #[0-9]+ Window\{[^}]*Edge Panel" > "$OUT/windows-hidden.txt" || true
shoot 24-handle-hidden 0
adb shell cmd statusbar click-tile "$PKG/.HandleTile"; sleep 2
adb shell dumpsys window windows | grep -E "Window #[0-9]+ Window\{[^}]*Edge Panel" > "$OUT/windows-shown-again.txt" || true
adb shell dumpsys notification --noredact | grep -E "android.text=|actions=" | grep -i -A1 "handle" | head -6 > "$OUT/notification.txt" || true

# Hide in chosen apps: with Accessibility on and Chrome chosen, the handle steps aside while Chrome is in
# front (its input window is NOT_VISIBLE, so it can't count as covering Chrome) and is back at home.
adb shell settings put secure enabled_accessibility_services "$PKG/.PanelAccessibility"
adb shell settings put secure accessibility_enabled 1; sleep 3
launch; sleep 3
for _ in 1 2 3 4 5 6 7 8; do
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml | grep -q 'text="Hide in these apps"' && break
  scroll_down; sleep 1
done
tap_text "Hide in these apps"; sleep 2
tap_text "Chrome"; sleep 1
tap_text "Save"; sleep 2
shoot 26-hide-in-apps 1
adb shell monkey -p com.android.chrome -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 5
shoot 26b-in-chrome 0
adb shell dumpsys input | grep -o "Edge Panel handle', id=[0-9]*, displayId=[0-9]*, inputConfig=[A-Z_ |]*" > "$OUT/input-in-chrome.txt" || true
adb shell dumpsys window windows | grep -A30 "Edge Panel handle}" | grep -o "mViewVisibility=0x[0-9a-f]*\\|isOnScreen=[a-z]*\\|isVisible=[a-z]*" | sort -u >> "$OUT/input-in-chrome.txt" || true
adb shell input keyevent KEYCODE_HOME; sleep 3
shoot 26c-back-home 0
adb shell dumpsys input | grep -o "Edge Panel handle', id=[0-9]*, displayId=[0-9]*, inputConfig=[A-Z_ |]*" > "$OUT/input-at-home.txt" || true
adb shell dumpsys window windows | grep -A30 "Edge Panel handle}" | grep -o "mViewVisibility=0x[0-9a-f]*\\|isOnScreen=[a-z]*\\|isVisible=[a-z]*" | sort -u >> "$OUT/input-at-home.txt" || true
adb shell dumpsys input | grep -B2 -A8 "Edge Panel handle" | head -40 > "$OUT/input-raw.txt" || true

# Staying on: if Android kills Edge Panel's process, the handle comes back (a sticky restart).
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
OLD=$(adb shell pidof "$PKG" | tr -d '\r')
adb shell "kill -9 $OLD" || true
sleep 12
NEW=$(adb shell pidof "$PKG" | tr -d '\r')
{ echo "before: $OLD"; echo "after: $NEW"; adb shell dumpsys window windows | grep -E "Window #[0-9]+ Window\{[^}]*Edge Panel"; } > "$OUT/after-kill.txt" 2>&1 || true
shoot 27-after-kill 0

# The preview's Tools page and a folder, in the new color.
adb shell am force-stop "$PKG"; launch; sleep 3
tap_text "Tools"
shoot 11-preview-tools 2
adb shell am force-stop "$PKG"; launch; sleep 3
tap_text "More"
shoot 12-preview-folder 2

# "Apps from a screenshot", run on the panel screenshot taken above (debug builds read it from files/shot.png).
adb push "$OUT/09-panel.png" /data/local/tmp/shot.png > /dev/null
adb shell "run-as $PKG mkdir -p files"
adb shell "cat /data/local/tmp/shot.png | run-as $PKG sh -c 'cat > files/shot.png'"
adb shell "run-as $PKG ls -l files" || true
adb shell am force-stop "$PKG"
# Take Calendar off the page first, so saving what the screenshot finds has something to add back.
adb shell am force-stop "$PKG"; launch --es screen page; sleep 4
scroll_down; sleep 1
tap_text "Choose from everything installed."; sleep 3
tap_desc "Calendar, chosen"; sleep 1
tap_text "Save"; sleep 2
saved_layout layout-before-import
launch -a dev.bags156.edgepanel.TEST_IMPORT
# Wait for matching to finish and the list of found apps to open.
for _ in $(seq 1 30); do
  sleep 2
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml | grep -q 'text="Save"' && break
done
shoot 13-import-found 1
tap_text "Save"
shoot 13b-import-saved 2
saved_layout layout-after-import
mkdir -p "$OUT/icons"
for f in $(adb shell run-as "$PKG" ls files/icons 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as "$PKG" cat "files/icons/$f" > "$OUT/icons/$f"
done

adb shell dumpsys activity services "$PKG" | head -40 > "$OUT/service.txt" || true
adb logcat -d -s EdgePanel AndroidRuntime > "$OUT/logcat.txt" || true
