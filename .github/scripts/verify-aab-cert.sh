#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 2 ]; then
  echo "usage: $0 <aab-path> <expected-sha256>" >&2
  exit 2
fi

aab="$1"
expected_raw="$2"

if [ ! -f "$aab" ]; then
  echo "ERROR: bundle not found: $aab" >&2
  exit 1
fi

normalize_sha256() {
  printf '%s' "$1" | tr -d ':\r\n[:space:]' | tr '[:lower:]' '[:upper:]'
}

expected=$(normalize_sha256 "$expected_raw")
if ! printf '%s' "$expected" | grep -Eq '^[0-9A-F]{64}$'; then
  echo "ERROR: UPLOAD_CERT_SHA256 must be a 64-hex-character SHA-256 fingerprint." >&2
  exit 1
fi

verify_out=$(LC_ALL=C jarsigner -verify "$aab")
if ! printf '%s\n' "$verify_out" | grep -Fq "jar verified."; then
  echo "ERROR: bundle signature verification failed for $aab" >&2
  printf '%s\n' "$verify_out" >&2
  exit 1
fi

cert_output=$(LC_ALL=C keytool -printcert -jarfile "$aab")
sha256_lines=$(printf '%s\n' "$cert_output" | awk '/^[[:space:]]*SHA256:/ {print $2}')
line_count=$(printf '%s\n' "$sha256_lines" | sed '/^$/d' | wc -l | tr -d ' ')
if [ "$line_count" -ne 1 ]; then
  echo "ERROR: expected 1 signing certificate in $aab, found $line_count" >&2
  exit 1
fi

actual=$(normalize_sha256 "$sha256_lines")
echo "Bundle certificate SHA-256:   $actual"
echo "Expected certificate SHA-256: $expected"

if [ "$actual" != "$expected" ]; then
  echo "ERROR: bundle certificate SHA-256 does not match UPLOAD_CERT_SHA256." >&2
  exit 1
fi

echo "OK: bundle certificate matches UPLOAD_CERT_SHA256."
