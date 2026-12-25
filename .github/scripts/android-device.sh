#!/usr/bin/env bash
set -euo pipefail

out="android/build/android-device"
mkdir -p "$out"

# Suppress system ANR dialogs (e.g. Pixel Launcher on cold CI boots) so they do not cover screenshots.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure anr_show_background 0 || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true

adb install -r android/app/build/outputs/apk/debug/app-debug.apk

launch_rc=0
adb shell am start -W -n com.octopet.app/.MainActivity || launch_rc=$?
sleep 5
adb exec-out screencap -p > "$out/launch.png" || true
adb logcat -d -b crash > "$out/crash.log" || true
adb logcat -d > "$out/logcat.log" || true

if [ "$launch_rc" -ne 0 ]; then
  echo "ERROR: am start exited with $launch_rc" >&2
  cat "$out/crash.log" >&2
  exit "$launch_rc"
fi

if ! adb shell pidof com.octopet.app | grep -q '[0-9]'; then
  echo "ERROR: com.octopet.app is not running after launch" >&2
  cat "$out/crash.log" >&2
  exit 1
fi

if grep -q "com.octopet.app" "$out/crash.log"; then
  echo "ERROR: crash log mentions com.octopet.app" >&2
  cat "$out/crash.log" >&2
  exit 1
fi

test_rc=0
(cd android && ./gradlew :shared:connectedAndroidDeviceTest) || test_rc=$?

for name in home goals badges profile; do
  adb pull "/sdcard/Download/${name}.png" "$out/${name}.png" || true
done
adb logcat -d -b crash > "$out/crash-after-tests.log" || true

exit "$test_rc"
