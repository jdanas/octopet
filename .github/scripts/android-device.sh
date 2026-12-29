#!/usr/bin/env bash
set -euo pipefail

out="android/build/android-device"
mkdir -p "$out"

FIXTURE=".github/fixtures/old-version.preferences_pb"
FIXTURE_TOKEN="octopet_fixture_not_a_real_token_001"
FIXTURE_DATE="2026-03-04"
FIXTURE_SEED="42"

failures=0
fail() {
  echo "FAIL: $*" >&2
  failures=$((failures + 1))
}

# Suppress system ANR dialogs (e.g. Pixel Launcher on cold CI boots) so they do not cover screenshots.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure anr_show_background 0 || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true

adb install -r android/app/build/outputs/apk/debug/app-debug.apk

# ── Smoke launch ─────────────────────────────────────────────────────────────
launch_rc=0
adb shell am start -W -n com.kadelabs.octopet/com.octopet.app.MainActivity || launch_rc=$?
sleep 5
adb exec-out screencap -p > "$out/launch.png" || true
adb logcat -d -b crash > "$out/crash.log" || true
adb logcat -d > "$out/logcat.log" || true

if [ "$launch_rc" -ne 0 ]; then
  echo "ERROR: am start exited with $launch_rc" >&2
  cat "$out/crash.log" >&2
  exit "$launch_rc"
fi

if ! adb shell pidof com.kadelabs.octopet | grep -q '[0-9]'; then
  echo "ERROR: com.kadelabs.octopet is not running after launch" >&2
  cat "$out/crash.log" >&2
  exit 1
fi

if grep -q "com.kadelabs.octopet" "$out/crash.log"; then
  echo "ERROR: crash log mentions com.kadelabs.octopet" >&2
  cat "$out/crash.log" >&2
  exit 1
fi

# ── Helpers ──────────────────────────────────────────────────────────────────
seed_old_version() {
  adb shell am force-stop com.kadelabs.octopet || true
  adb shell pm clear com.kadelabs.octopet >/dev/null
  local b64
  b64=$(base64 < "$FIXTURE" | tr -d '\n')
  adb shell "run-as com.kadelabs.octopet sh -c 'mkdir -p files/datastore && printf %s \"$b64\" | base64 -d > files/datastore/octopet_prefs.preferences_pb'"
}

wait_for_ui_text() {
  local needle="$1"
  local xml_out="$2"
  local attempts="${3:-15}"
  for _ in $(seq 1 "$attempts"); do
    adb shell uiautomator dump /sdcard/Download/ui-dump.xml >/dev/null 2>&1 || true
    adb exec-out cat /sdcard/Download/ui-dump.xml > "$xml_out" 2>/dev/null || true
    if grep -q "$needle" "$xml_out" 2>/dev/null; then
      return 0
    fi
    sleep 2
  done
  return 1
}

decode_prefs_py() {
  python3 - "$1" <<'PY'
import json, sys, pathlib

buf = pathlib.Path(sys.argv[1]).read_bytes()
def read_varint(b, i):
    shift = 0; val = 0
    while True:
        byte = b[i]; i += 1
        val |= (byte & 0x7f) << shift
        if not (byte & 0x80):
            return val, i
        shift += 7

res = {}
i = 0
while i < len(buf):
    tag, i = read_varint(buf, i)
    if tag != 0x0a:
        raise ValueError(f"unexpected top tag {tag:#x}")
    ln, i = read_varint(buf, i)
    end = i + ln
    k = None; v = None
    while i < end:
        etag, i = read_varint(buf, i)
        if etag == 0x0a:
            klen, i = read_varint(buf, i)
            k = buf[i:i+klen].decode("utf-8"); i += klen
        elif etag == 0x12:
            vlen, i = read_varint(buf, i)
            vend = i + vlen
            while i < vend:
                vtag, i = read_varint(buf, i)
                if vtag == 0x2a:
                    slen, i = read_varint(buf, i)
                    v = buf[i:i+slen].decode("utf-8"); i += slen
                elif vtag == 0x20:
                    v, i = read_varint(buf, i)
                else:
                    raise ValueError(f"unexpected value tag {vtag:#x}")
    res[k] = v
print(json.dumps(res, sort_keys=True))
PY
}

# ── Live A: updating from old version ────────────────────────────────────────
echo "=== Live A: updating from old version ==="
seed_old_version
adb shell am start -W -n com.kadelabs.octopet/com.octopet.app.MainActivity >/dev/null
live_a_ui_ok=0
if wait_for_ui_text "GitHub signed you out" "$out/live-a-ui.xml" 20; then
  live_a_ui_ok=1
fi
adb exec-out screencap -p > "$out/live-a.png" || true

if [ "$live_a_ui_ok" -ne 1 ]; then
  fail "Live A: UI did not show 'GitHub signed you out'"
else
  echo "PASS: Live A UI showed 'GitHub signed you out'"
fi

# Check that the made-up token appears in NO file under app's files/ directory.
app_files=$(adb shell "run-as com.kadelabs.octopet find files -type f" | tr -d '\r')
echo "Live A app files:" | tee "$out/live-a-files.txt"
printf '%s\n' "$app_files" | tee -a "$out/live-a-files.txt"
token_leaked=0
while IFS= read -r relpath; do
  [ -z "$relpath" ] && continue
  dump_file="$out/live-a-$(printf '%s' "$relpath" | tr '/.' '__').bin"
  adb exec-out run-as com.kadelabs.octopet cat "$relpath" > "$dump_file"
  if python3 -c "import pathlib, sys; sys.exit(0 if sys.argv[2].encode() in pathlib.Path(sys.argv[1]).read_bytes() else 1)" "$dump_file" "$FIXTURE_TOKEN"; then
    fail "Live A: made-up token found in plaintext in $relpath"
    token_leaked=1
  fi
done <<< "$app_files"
if [ "$token_leaked" -eq 0 ]; then
  echo "PASS: Live A made-up token absent from all files under app files/"
fi

# Check pet date and seed are still in octopet_prefs.
adb exec-out run-as com.kadelabs.octopet cat files/datastore/octopet_prefs.preferences_pb > "$out/live-a-prefs.pb"
live_a_prefs_json=$(decode_prefs_py "$out/live-a-prefs.pb")
echo "Live A octopet_prefs: $live_a_prefs_json" | tee "$out/live-a-prefs.json"
if ! python3 - "$live_a_prefs_json" "$FIXTURE_DATE" "$FIXTURE_SEED" <<'PY'
import json, sys
d = json.loads(sys.argv[1])
assert d.get("pet_signup_date/octo") == sys.argv[2], f"date mismatch: {d}"
assert d.get("pet_variant_seed/octo") == int(sys.argv[3]), f"seed mismatch: {d}"
PY
then
  fail "Live A: pet date/seed missing or changed in octopet_prefs"
else
  echo "PASS: Live A pet date and seed preserved in octopet_prefs"
fi

# ── Live B: signing out ──────────────────────────────────────────────────────
echo "=== Live B: signing out ==="
tap_coords=$(python3 - "$out/live-a-ui.xml" <<'PY' || true
import re, sys, xml.etree.ElementTree as ET
tree = ET.parse(sys.argv[1])
for node in tree.iter("node"):
    if node.attrib.get("text") == "Sign in again":
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print(f"{(x1+x2)//2} {(y1+y2)//2}")
            sys.exit(0)
sys.exit(1)
PY
)
if [ -z "$tap_coords" ]; then
  fail "Live B: could not locate 'Sign in again' button in UI dump"
else
  # shellcheck disable=SC2086
  adb shell input tap $tap_coords
  if wait_for_ui_text "A little companion" "$out/live-b-ui.xml" 10; then
    echo "PASS: Live B intro appeared after tapping Sign in again"
  else
    fail "Live B: intro did not appear after tapping Sign in again"
  fi
  adb exec-out screencap -p > "$out/live-b.png" || true

  adb exec-out run-as com.kadelabs.octopet cat files/datastore/octopet_prefs.preferences_pb > "$out/live-b-prefs.pb"
  live_b_prefs_json=$(decode_prefs_py "$out/live-b-prefs.pb")
  echo "Live B octopet_prefs: $live_b_prefs_json" | tee "$out/live-b-prefs.json"
  if ! python3 - "$live_b_prefs_json" "$FIXTURE_DATE" "$FIXTURE_SEED" <<'PY'
import json, sys
d = json.loads(sys.argv[1])
assert d.get("pet_signup_date/octo") == sys.argv[2], f"date mismatch: {d}"
assert d.get("pet_variant_seed/octo") == int(sys.argv[3]), f"seed mismatch: {d}"
assert "github_token" not in d, f"plain token still in prefs: {d}"
PY
  then
    fail "Live B: octopet_prefs missing pet or still has token after sign-out"
  else
    echo "PASS: Live B pet preserved and no token in octopet_prefs"
  fi

  if adb shell "run-as com.kadelabs.octopet test -f files/datastore/octopet_secrets.preferences_pb"; then
    adb exec-out run-as com.kadelabs.octopet cat files/datastore/octopet_secrets.preferences_pb > "$out/live-b-secrets.pb"
    live_b_secrets_json=$(decode_prefs_py "$out/live-b-secrets.pb")
    echo "Live B octopet_secrets: $live_b_secrets_json" | tee "$out/live-b-secrets.json"
    if [ "$live_b_secrets_json" != "{}" ]; then
      fail "Live B: octopet_secrets still has entries after sign-out: $live_b_secrets_json"
    else
      echo "PASS: Live B octopet_secrets has no token entry"
    fi
  else
    fail "Live B: octopet_secrets.preferences_pb not present after migration"
  fi
fi

# ── Live C: backup exclusion ─────────────────────────────────────────────────
echo "=== Live C: backup exclusion ==="
seed_old_version
adb shell am start -W -n com.kadelabs.octopet/com.octopet.app.MainActivity >/dev/null
wait_for_ui_text "GitHub signed you out" "$out/live-c-ui.xml" 20 || true

adb root >/dev/null 2>&1 || true
adb wait-for-device
transports=$(adb shell bmgr list transports | tr -d '\r')
echo "Available backup transports:" | tee "$out/live-c-transports.txt"
printf '%s\n' "$transports" | tee -a "$out/live-c-transports.txt"

local_transport=$(printf '%s\n' "$transports" | sed 's/^[ *]*//' | grep -i 'LocalTransport' | head -n 1 || true)
if [ -z "$local_transport" ]; then
  fail "Live C: Android local backup transport is not available on this emulator image"
else
  echo "Using local transport: $local_transport"
  adb shell bmgr enable true | tee "$out/live-c-bmgr.log"
  adb shell bmgr transport "$local_transport" | tee -a "$out/live-c-bmgr.log"
  adb shell bmgr init "$local_transport" | tee -a "$out/live-c-bmgr.log" || true
  adb shell bmgr backupnow com.kadelabs.octopet | tee -a "$out/live-c-bmgr.log"

  backup_paths=$(adb shell "find /data /cache -path '*backup*' -o -path '*localtransport*' 2>/dev/null | grep 'com.kadelabs.octopet' || true" | tr -d '\r')
  echo "Backup candidate paths:" | tee "$out/live-c-paths.txt"
  printf '%s\n' "$backup_paths" | tee -a "$out/live-c-paths.txt"

  backup_file=$(printf '%s\n' "$backup_paths" | grep '_full/com.kadelabs.octopet' | head -n 1 || true)
  if [ -z "$backup_file" ]; then
    backup_file=$(printf '%s\n' "$backup_paths" | head -n 1 || true)
  fi

  if [ -z "$backup_file" ]; then
    fail "Live C: could not locate backup file for com.kadelabs.octopet"
  else
    adb exec-out cat "$backup_file" > "$out/live-c-backup.bin"
    if ! python3 - "$out/live-c-backup.bin" "$FIXTURE_TOKEN" "$FIXTURE_DATE" <<'PY' | tee "$out/live-c-inspect.txt"
import io, pathlib, sys, tarfile, zlib

raw = pathlib.Path(sys.argv[1]).read_bytes()
token = sys.argv[2].encode("utf-8")
date = sys.argv[3].encode("utf-8")

print(f"backup_raw_bytes={len(raw)}")
data = raw
try:
    data = zlib.decompress(raw)
    print(f"decompressed_bytes={len(data)} (zlib)")
except zlib.error:
    print("not zlib-compressed; trying raw tar")

members = []
prefs_bytes = None
try:
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:*") as tf:
        for m in tf.getmembers():
            members.append(m.name)
            if m.name.endswith("octopet_prefs.preferences_pb"):
                f = tf.extractfile(m)
                if f is not None:
                    prefs_bytes = f.read()
except tarfile.TarError as e:
    print(f"tar parse error: {e}")

print("members:")
for name in members:
    print(f"  {name}")

errors = []
has_prefs = any("octopet_prefs.preferences_pb" in m for m in members)
has_secrets = any("octopet_secrets" in m for m in members)
if not has_prefs:
    errors.append("backup missing octopet_prefs.preferences_pb")
if prefs_bytes is not None and date not in prefs_bytes:
    errors.append("octopet_prefs in backup missing pet signup date")
if has_secrets:
    errors.append("backup contains octopet_secrets")
if token in raw or token in data:
    errors.append("backup contains made-up token")

if errors:
    for e in errors:
        print(f"BACKUP_CHECK_ERROR: {e}")
    sys.exit(1)
print("PASS: backup contains octopet_prefs and excludes octopet_secrets and token")
PY
    then
      fail "Live C: backup inspection failed (see live-c-inspect.txt)"
    fi
  fi
fi

adb unroot >/dev/null 2>&1 || true
adb wait-for-device
adb shell pm clear com.kadelabs.octopet >/dev/null || true

# ── Live D: onboarding survives rotation to landscape ────────────────────────
echo "=== Live D: onboarding rotation to landscape ==="
adb shell settings put system accelerometer_rotation 0 || true
adb shell settings put system user_rotation 0 || true
adb shell wm user-rotation lock 0 >/dev/null 2>&1 || true
adb shell am force-stop com.kadelabs.octopet || true
adb shell pm clear com.kadelabs.octopet >/dev/null
adb shell am start -W -n com.kadelabs.octopet/com.octopet.app.MainActivity >/dev/null

if ! wait_for_ui_text "Skip intro" "$out/live-d-portrait-ui.xml" 15; then
  adb exec-out screencap -p > "$out/live-d-portrait.png" || true
  fail "Live D: initial onboarding screen did not show 'Skip intro'"
else
  adb exec-out screencap -p > "$out/live-d-portrait.png" || true
  skip_coords=$(python3 - "$out/live-d-portrait-ui.xml" <<'PY' || true
import re, sys, xml.etree.ElementTree as ET
tree = ET.parse(sys.argv[1])
for node in tree.iter("node"):
    if node.attrib.get("text") == "Skip intro":
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print(f"{(x1+x2)//2} {(y1+y2)//2}")
            sys.exit(0)
sys.exit(1)
PY
)
  if [ -z "$skip_coords" ]; then
    fail "Live D: could not locate 'Skip intro' button in portrait UI dump"
  else
    # shellcheck disable=SC2086
    adb shell input tap $skip_coords
    if ! wait_for_ui_text "Connect with GitHub" "$out/live-d-before-rotate-ui.xml" 10; then
      adb exec-out screencap -p > "$out/live-d-before-rotate.png" || true
      fail "Live D: tapping 'Skip intro' did not reach 'Connect with GitHub'"
    else
      adb exec-out screencap -p > "$out/live-d-before-rotate.png" || true
      adb shell settings put system accelerometer_rotation 0 || true
      adb shell settings put system user_rotation 1 || true
      adb shell wm user-rotation lock 1 >/dev/null 2>&1 || true

      rotated=0
      for _ in $(seq 1 15); do
        sleep 1
        adb shell uiautomator dump /sdcard/Download/ui-dump.xml >/dev/null 2>&1 || true
        adb exec-out cat /sdcard/Download/ui-dump.xml > "$out/live-d-landscape-ui.xml" 2>/dev/null || true
        if grep -q 'rotation="1"' "$out/live-d-landscape-ui.xml" 2>/dev/null; then
          rotated=1
          break
        fi
      done
      sleep 1
      adb shell uiautomator dump /sdcard/Download/ui-dump.xml >/dev/null 2>&1 || true
      adb exec-out cat /sdcard/Download/ui-dump.xml > "$out/live-d-landscape-ui.xml" 2>/dev/null || true
      adb exec-out screencap -p > "$out/live-d-landscape.png" || true

      if [ "$rotated" -ne 1 ]; then
        fail "Live D: emulator did not rotate to landscape (rotation=1)"
      elif ! python3 - "$out/live-d-landscape-ui.xml" <<'PY' | tee "$out/live-d-check.txt"
import re, sys, xml.etree.ElementTree as ET

tree = ET.parse(sys.argv[1])
root = tree.getroot()
rotation = root.attrib.get("rotation", "")
print(f"rotation={rotation}")

screen_w = screen_h = 0
for node in root.iter("node"):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
    if m:
        x1, y1, x2, y2 = map(int, m.groups())
        screen_w = max(screen_w, x2)
        screen_h = max(screen_h, y2)
print(f"screen={screen_w}x{screen_h}")

texts = {}
for node in root.iter("node"):
    raw = node.attrib.get("text", "")
    if not raw:
        continue
    norm = " ".join(raw.split())
    bounds = node.attrib.get("bounds", "")
    print(f"text={norm!r} bounds={bounds}")
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
    if m:
        texts[norm] = tuple(map(int, m.groups()))

errors = []
if rotation != "1":
    errors.append(f"expected rotation='1', got {rotation!r}")

for required in ("Connect GitHub", "Connect with GitHub"):
    b = texts.get(required)
    if b is None:
        errors.append(f"missing {required!r}")
    else:
        x1, y1, x2, y2 = b
        if not (0 <= x1 < x2 <= screen_w and 0 <= y1 < y2 <= screen_h):
            errors.append(f"{required!r} clipped or off-screen: {b} in {screen_w}x{screen_h}")

if errors:
    for e in errors:
        print(f"LIVE_D_ERROR: {e}")
    sys.exit(1)
print("PASS: Live D landscape shows both 'Connect GitHub' and 'Connect with GitHub'")
PY
      then
        fail "Live D: landscape onboarding check failed (see live-d-check.txt)"
      fi
    fi
  fi
fi

# Restore portrait orientation before instrumented tests and launch probe.
adb shell wm user-rotation lock 0 >/dev/null 2>&1 || true
adb shell settings put system user_rotation 0 || true
adb shell wm user-rotation free >/dev/null 2>&1 || true
adb shell settings put system accelerometer_rotation 1 || true
for _ in $(seq 1 10); do
  sleep 1
  adb shell uiautomator dump /sdcard/Download/ui-dump.xml >/dev/null 2>&1 || true
  if adb exec-out cat /sdcard/Download/ui-dump.xml 2>/dev/null | grep -q 'rotation="0"'; then
    break
  fi
done
adb shell pm clear com.kadelabs.octopet >/dev/null || true

# ── Live E: saved pet opens offline in airplane mode ─────────────────────────
echo "=== Live E: saved pet offline in airplane mode ==="
SAVED_FIXTURE=".github/fixtures/saved-pet.preferences_pb"
restore_network() {
  adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1 || true
}
trap restore_network EXIT

adb shell am force-stop com.kadelabs.octopet || true
adb shell pm clear com.kadelabs.octopet >/dev/null
saved_b64=$(base64 < "$SAVED_FIXTURE" | tr -d '\n')
adb shell "run-as com.kadelabs.octopet sh -c 'mkdir -p files/datastore && printf %s \"$saved_b64\" | base64 -d > files/datastore/octopet_prefs.preferences_pb'"

adb shell cmd connectivity airplane-mode enable
sleep 3
echo "airplane_mode=$(adb shell cmd connectivity airplane-mode | tr -d '\r')" | tee "$out/live-e-airplane.txt"

adb shell am start -W -n com.kadelabs.octopet/com.octopet.app.MainActivity >/dev/null
for _ in $(seq 1 15); do
  adb shell uiautomator dump /sdcard/Download/ui-dump.xml >/dev/null 2>&1 || true
  adb exec-out cat /sdcard/Download/ui-dump.xml > "$out/live-e-offline-ui.xml" 2>/dev/null || true
  if grep -q "Showing your pet from 25 Dec." "$out/live-e-offline-ui.xml" 2>/dev/null || grep -q "Could not fetch data" "$out/live-e-offline-ui.xml" 2>/dev/null; then
    break
  fi
  sleep 2
done
sleep 1
adb shell uiautomator dump /sdcard/Download/ui-dump.xml >/dev/null 2>&1 || true
adb exec-out cat /sdcard/Download/ui-dump.xml > "$out/live-e-offline-ui.xml" 2>/dev/null || true
adb exec-out screencap -p > "$out/live-e-offline.png" || true

restore_network
sleep 3
airplane_after=$(adb shell cmd connectivity airplane-mode | tr -d '\r')
echo "airplane_mode_after=$airplane_after" | tee -a "$out/live-e-airplane.txt"
if [ "$airplane_after" != "disabled" ]; then
  fail "Live E: airplane mode did not turn off afterwards ($airplane_after)"
fi

if ! python3 - "$out/live-e-offline-ui.xml" <<'PY' | tee "$out/live-e-check.txt"
import sys, xml.etree.ElementTree as ET

tree = ET.parse(sys.argv[1])
root = tree.getroot()
texts = []
descs = []
for node in root.iter("node"):
    t = " ".join(node.attrib.get("text", "").split())
    d = " ".join(node.attrib.get("content-desc", "").split())
    if t:
        texts.append(t)
    if d:
        descs.append(d)
print("texts:", texts)
print("descs:", descs)

errors = []
if "Could not fetch data" in texts:
    errors.append("screen showed 'Could not fetch data' instead of saved pet")
if "Hey, Riley" not in texts:
    errors.append("missing owner greeting 'Hey, Riley'")
if "@octo" not in texts:
    errors.append("missing username '@octo'")
if "Your octopet" not in descs:
    errors.append("missing pet content-desc 'Your octopet'")
offline_msg = "Couldn't reach GitHub. Showing your pet from 25 Dec."
if offline_msg not in texts:
    errors.append(f"missing offline message {offline_msg!r}")
if any("Nothing here yet" in t for t in texts):
    errors.append("activity card showed 'Nothing here yet' while offline")

if errors:
    for e in errors:
        print(f"LIVE_E_ERROR: {e}")
    sys.exit(1)
print("PASS: Live E offline shows saved pet, name, and offline message")
PY
then
  fail "Live E: offline saved pet check failed (see live-e-check.txt)"
fi
adb shell pm clear com.kadelabs.octopet >/dev/null || true

# ── Instrumented device tests ────────────────────────────────────────────────
echo "=== Running connectedAndroidDeviceTest ==="
adb logcat -c || true
test_rc=0
(cd android && ./gradlew :shared:connectedAndroidDeviceTest) || test_rc=$?

for name in home goals badges profile sign-out-dialog growth-before growth-during growth-after growth-relaunch; do
  adb pull "/sdcard/Download/${name}.png" "$out/${name}.png" || true
done
for name in growth-celebration.mp4 gfxinfo-baseline.txt gfxinfo-growth.txt; do
  adb pull "/sdcard/Download/${name}" "$out/${name}" || true
done
ls -lh "$out"/growth-* "$out"/gfxinfo-* 2>/dev/null || true
adb logcat -d -s OctopetPerf > "$out/token-perf.log" || true
cat "$out/token-perf.log" || true
adb logcat -d -b crash > "$out/crash-after-tests.log" || true

if [ "$test_rc" -ne 0 ]; then
  fail "connectedAndroidDeviceTest exited with $test_rc"
fi

if ! python3 - <<'PY'
import pathlib, sys, xml.etree.ElementTree as ET
xml_files = list(pathlib.Path("android/shared/build/outputs/androidTest-results").rglob("*.xml"))
total = 0
for f in xml_files:
    root = ET.parse(f).getroot()
    for case in root.iter("testcase"):
        total += 1
        for failure in case.findall("failure"):
            print(f"FAILED {case.get('classname')}.{case.get('name')}")
            print("\n".join((failure.text or "").splitlines()[:15]))
print(f"device_tests_executed={total}")
if total == 0:
    print("ERROR: 0 device tests executed")
    sys.exit(1)
PY
then
  fail "connectedAndroidDeviceTest ran 0 tests"
fi

# ── Release build: code shrinking can break what the debug build does fine ───
echo "=== Release build ==="
adb uninstall com.kadelabs.octopet >/dev/null
adb install android/app/build/outputs/apk/release/app-release.apk
adb logcat -b crash -c || true
adb shell am start -W -n com.kadelabs.octopet/com.octopet.app.MainActivity >/dev/null

tap_text() {
  local xml="$out/release-ui.xml" at
  wait_for_ui_text "text=\"$1\"" "$xml" 10 || { fail "Release: '$1' is not on screen"; return; }
  at=$(python3 - "$xml" "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
node = next(n for n in ET.parse(sys.argv[1]).iter("node") if n.get("text") == sys.argv[2])
x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
print((x1 + x2) // 2, (y1 + y2) // 2)
PY
)
  # shellcheck disable=SC2086
  adb shell input tap $at
}

expect_text() {
  if wait_for_ui_text "$1" "$out/release-ui.xml" 10; then echo "PASS: Release shows '$1'"; else fail "Release: no '$1'"; fi
}

tap_text "Skip intro"
tap_text "Try the demo"
expect_text "Hey, Riley"
adb exec-out screencap -p > "$out/release-demo.png" || true
for page in "Goals:Your targets" "Badges:Century Club" "Profile:@demo"; do
  tap_text "${page%%:*}"
  expect_text "${page#*:}"
done
tap_text "Connect GitHub"
tap_text "Connect with GitHub"
expect_text "Enter this code at:"
adb exec-out screencap -p > "$out/release-sign-in.png" || true
adb logcat -d -b crash > "$out/release-crash.log" || true
if grep -q "com.kadelabs.octopet" "$out/release-crash.log"; then
  fail "Release build crashed"
  cat "$out/release-crash.log" >&2
fi
adb uninstall com.kadelabs.octopet >/dev/null
adb install android/app/build/outputs/apk/debug/app-debug.apk

# ── Launch probe (9 cold starts after emulator post-boot services settle) ────
echo "=== Launch probe (9 cold starts) ==="
adb shell pm clear com.kadelabs.octopet >/dev/null
: > "$out/launch-probe.txt"
for i in 1 2 3 4 5 6 7 8 9; do
  adb shell am force-stop com.kadelabs.octopet
  sleep 1
  start_out=$(adb shell am start -W -n com.kadelabs.octopet/com.octopet.app.MainActivity)
  total_ms=$(printf '%s\n' "$start_out" | awk -F': ' '/TotalTime:/ {gsub(/\r/, "", $2); print $2}')
  if [ -z "$total_ms" ]; then
    fail "Launch probe run $i missing TotalTime"
  else
    echo "run=$i TotalTime=$total_ms" | tee -a "$out/launch-probe.txt"
  fi
done
python3 - "$out/launch-probe.txt" <<'PY' | tee -a "$out/launch-probe.txt"
import statistics, sys, pathlib
vals = []
for line in pathlib.Path(sys.argv[1]).read_text().splitlines():
    if "TotalTime=" in line:
        vals.append(int(line.split("TotalTime=")[1]))
med = statistics.median(vals)
spread_pct = ((max(vals) - min(vals)) / med * 100.0) if med else 0.0
print(f"launch_probe samples={len(vals)} min_ms={min(vals)} median_ms={med} max_ms={max(vals)} spread_pct={spread_pct:.1f}")
PY

echo "=== Summary: failures=$failures ==="
if [ "$failures" -ne 0 ]; then
  exit 1
fi
