#!/usr/bin/env bash
set -euo pipefail

apk="${1:-android/app/build/outputs/apk/release/app-release.apk}"
out="android/build/store-screenshots"
tmp="android/build/store-screenshots-tmp"
pkg="com.kadelabs.octopet"
activity="com.kadelabs.octopet/com.octopet.app.MainActivity"
mkdir -p "$out" "$tmp"

if [ ! -f "$apk" ]; then
  echo "ERROR: release APK not found: $apk" >&2
  exit 1
fi

# Suppress system ANR and immersive confirmation dialogs so they never cover screenshots.
adb shell settings put global hide_error_dialogs 1 </dev/null || true
adb shell settings put secure anr_show_background 0 </dev/null || true
adb shell settings put secure immersive_mode_confirmations confirmed </dev/null || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS </dev/null || true

# Lock portrait orientation at 1080x1920 @ 420 dpi (standard 9:16 Google Play phone screenshot).
adb shell settings put system accelerometer_rotation 0 </dev/null || true
adb shell settings put system user_rotation 0 </dev/null || true
adb shell wm user-rotation lock 0 </dev/null >/dev/null 2>&1 || true
adb shell wm size 1080x1920 </dev/null
adb shell wm density 420 </dev/null || true
adb shell wm size </dev/null

adb install -r "$apk" </dev/null
adb shell pm clear "$pkg" </dev/null >/dev/null
adb logcat -b crash -c </dev/null || true

adb shell am start -W -n "$activity" </dev/null

wait_for_ui_text() {
  local needle="$1"
  local xml_out="$2"
  local attempts="${3:-20}"
  for _ in $(seq 1 "$attempts"); do
    adb shell uiautomator dump /sdcard/Download/store-ui-dump.xml </dev/null >/dev/null 2>&1 || true
    adb exec-out cat /sdcard/Download/store-ui-dump.xml </dev/null > "$xml_out" 2>/dev/null || true
    if grep -q "$needle" "$xml_out" 2>/dev/null; then
      return 0
    fi
    sleep 1
  done
  echo "ERROR: timed out waiting for UI text: $needle" >&2
  return 1
}

tap_text() {
  local label="$1"
  local xml="$tmp/ui-dump.xml"
  wait_for_ui_text "text=\"$label\"" "$xml" 20
  local coords
  coords=$(python3 - "$xml" "$label" <<'PY'
import re, sys, xml.etree.ElementTree as ET
tree = ET.parse(sys.argv[1])
label = sys.argv[2]
for node in tree.iter("node"):
    if node.attrib.get("text") == label:
        nums = list(map(int, re.findall(r"\d+", node.attrib.get("bounds", ""))))
        if len(nums) == 4:
            x1, y1, x2, y2 = nums
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)
PY
)
  if [ -z "$coords" ]; then
    echo "ERROR: could not find bounds for text: $label" >&2
    exit 1
  fi
  # shellcheck disable=SC2086
  adb shell input tap $coords </dev/null
}

capture_shot() {
  local name="$1"
  local wait_sec="$2"
  sleep "$wait_sec"

  if ! adb shell pidof "$pkg" </dev/null | grep -q '[0-9]'; then
    echo "ERROR: $pkg is not running during $name" >&2
    adb logcat -d -b crash </dev/null >&2 || true
    exit 1
  fi

  local png_file="$out/${name}.png"
  adb exec-out screencap -p </dev/null > "$png_file"
  python3 tools/png-to-rgb24.py --expect-size 1080x1920 "$png_file"
}

# 1) Connect GitHub / Try the demo screen
tap_text "Skip intro"
wait_for_ui_text "Try the demo" "$tmp/01-connect.xml" 20
capture_shot "01-connect" 1

# 2) Home screen in demo mode (hatched Moss pet, XP, stats)
tap_text "Try the demo"
wait_for_ui_text "Hey, Riley" "$tmp/02-home.xml" 20
capture_shot "02-home" 2

# 3) Goals screen in demo mode
tap_text "Goals"
wait_for_ui_text "Your targets" "$tmp/03-goals.xml" 20
capture_shot "03-goals" 1

# 4) Badges screen in demo mode
tap_text "Badges"
wait_for_ui_text "Achievements" "$tmp/04-badges.xml" 20
capture_shot "04-badges" 1

# 5) Profile screen in demo mode
tap_text "Profile"
wait_for_ui_text "@demo" "$tmp/05-profile.xml" 20
capture_shot "05-profile" 1

adb logcat -d -b crash </dev/null > "$tmp/crash.log" || true
if grep -q "$pkg" "$tmp/crash.log"; then
  echo "ERROR: crash log mentions $pkg" >&2
  cat "$tmp/crash.log" >&2
  exit 1
fi

echo "OK: captured all 5 1080x1920 24-bit RGB PNG Android Play Store screenshots in demo mode."
