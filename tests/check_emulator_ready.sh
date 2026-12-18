#!/usr/bin/env bash
# A boot-completed flag is not sufficient when the Android framework restarts.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true ]]
api="$1"
if [[ "$api" == 37.0 ]]; then
  grep -Fxq 'target=android-37.0' "${ANDROID_AVD_HOME:-$HOME/.android/avd}/test.ini"
fi
[[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == "${api%%.*}" ]]
first="$(adb shell pidof surfaceflinger | tr -d '\r')"
system="$(adb shell pidof system_server | tr -d '\r')"
[[ -n "$first" && -n "$system" ]]
for attempt in 1 2 3 4 5; do
  sleep 3
  [[ "$(adb shell pidof surfaceflinger | tr -d '\r')" == "$first" ]]
  [[ "$(adb shell pidof system_server | tr -d '\r')" == "$system" ]]
  adb shell pm path android | grep -q '^package:'
done
# Only disposable GitHub Actions emulators: remove incidental power-saving delays.
adb shell cmd power set-mode 0
adb shell cmd deviceidle disable
[[ "$(adb shell settings get global low_power | tr -d '\r')" != 1 ]]
adb shell df -h /data
echo 'PASS: emulator framework stable'
