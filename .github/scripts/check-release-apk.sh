#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 1 ]; then
  echo "usage: $0 <release-apk>" >&2
  exit 2
fi

apk="$1"
if [ ! -f "$apk" ]; then
  echo "ERROR: release APK not found: $apk" >&2
  exit 1
fi

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk_root" ]; then
  echo "ERROR: ANDROID_HOME or ANDROID_SDK_ROOT must be set." >&2
  exit 1
fi

build_tools=$(ls -d "$sdk_root"/build-tools/* | sort -V | tail -n 1)
aapt2="$build_tools/aapt2"
zipalign="$build_tools/zipalign"

expected_code=$(awk -F= '$1=="appVersionCode"{print $2}' android/gradle.properties | tr -d '\r[:space:]')
expected_version=$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' android/app/build.gradle.kts | head -n 1)
expected_target_sdk=$(sed -nE 's/^[[:space:]]*targetSdk[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' android/gradle/libs.versions.toml | head -n 1)

if [ -z "$expected_code" ] || [ -z "$expected_version" ] || [ -z "$expected_target_sdk" ]; then
  echo "ERROR: could not read expected versionCode, versionName, or targetSdk from project files." >&2
  exit 1
fi

badging=$("$aapt2" dump badging "$apk")
printf '%s\n' "$badging" | grep -E "^(package:|sdkVersion:|targetSdkVersion:|application:|application-icon)"
printf '%s\n' "$badging" | grep -Fq "package: name='com.kadelabs.octopet'"
printf '%s\n' "$badging" | grep -Fq "versionCode='${expected_code}'"
printf '%s\n' "$badging" | grep -Fq "versionName='${expected_version}'"
printf '%s\n' "$badging" | grep -Fq "targetSdkVersion:'${expected_target_sdk}'"

icon_path=$(printf '%s\n' "$badging" | sed -nE "s/^application-icon-[^:]*:'([^']+\.xml)'$/\1/p" | head -n 1)
if [ -z "$icon_path" ]; then
  icon_path=$(printf '%s\n' "$badging" | sed -nE "s/^application:.* icon='([^']+\.xml)'.*/\1/p" | head -n 1)
fi
if [ -z "$icon_path" ]; then
  echo "ERROR: release APK is missing an XML adaptive launcher icon." >&2
  exit 1
fi
icon_xml=$("$aapt2" dump xmltree "$apk" --file "$icon_path")
printf '%s\n' "$icon_xml" | grep -q 'E: adaptive-icon'
printf '%s\n' "$icon_xml" | grep -q 'E: background'
printf '%s\n' "$icon_xml" | grep -q 'E: foreground'
printf '%s\n' "$icon_xml" | grep -q 'E: monochrome'

perms=$("$aapt2" dump permissions "$apk")
printf '%s\n' "$perms"
printf '%s\n' "$perms" | grep -Fxq "package: com.kadelabs.octopet"
printf '%s\n' "$perms" | grep -Fq "uses-permission: name='android.permission.INTERNET'"

"$zipalign" -c -P 16 4 "$apk"
python3 .github/scripts/check-elf-16k.py "$apk"
