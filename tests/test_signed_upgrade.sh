#!/usr/bin/env bash
# No network, server, car, or real credential is used by this probe.
set -euo pipefail
stage=install_previous
diagnose() {
  local status=$?
  if (( status != 0 )); then
    echo "Signed upgrade failed in stage: $stage (exit $status)"
    adb logcat -b crash -d -v threadtime || true
    adb logcat -d -v threadtime -s AndroidRuntime ActivityManager PackageManager art System.err || true
  fi
}
trap diagnose EXIT
adb logcat -c
adb install --no-incremental "$RUNNER_TEMP/rak-previous.apk"
adb install --no-incremental "$RUNNER_TEMP/rak-probe.apk"
candidate_version="$(grep -o "versionName '[^']*'" app/build.gradle | cut -d"'" -f2)"
candidate_code="$(grep -o "versionCode [0-9]*" app/build.gradle | awk '{print $2}')"
previous_code="$(python3 -c 'import json,sys; print(json.load(open("COMPATIBILITY.json"))["releases"][sys.argv[1]]["version_code"])' "${RAK_PREVIOUS_VERSION:-5.4.0}")"
test -n "$candidate_version" && test -n "$candidate_code"
probe() {
  local result
  stage="$1"
  result="$(adb shell am instrument -w -e mode "$1" -e disposable_signer "${RAK_DISPOSABLE_SIGNER:-0}" -e previous "${RAK_PREVIOUS_VERSION:-5.4.0}" -e previous_code "$previous_code" -e candidate_version "$candidate_version" -e candidate_code "$candidate_code" ru.rak.ha.test/ru.rak.ha.RakUpgradeProbe)"
  printf '%s\n' "$result"
  grep -q '^INSTRUMENTATION_RESULT: probe=PASS' <<< "$result"
  ! grep -q 'shortMsg=Process crashed' <<< "$result"
  if [[ "$1" == verify && "${RAK_DISPOSABLE_SIGNER:-0}" == 1 ]]; then
    grep -q '^INSTRUMENTATION_RESULT: legacy_verifier=disposable_signer_not_distribution' <<< "$result"
  fi
}
probe seed
adb push "$RUNNER_TEMP/rak-candidate.apk" /sdcard/Android/data/ru.rak.ha/files/rak-candidate.apk
probe verify
stage=install_candidate
adb shell am force-stop ru.rak.ha
adb install --no-incremental -r "$RUNNER_TEMP/rak-candidate.apk"
# Assert the actual target version, without terminating adb early under pipefail.
package_info="$(adb shell dumpsys package ru.rak.ha)"
grep -Eq "versionCode=${candidate_code}([[:space:]]|$)" <<< "$package_info"
# Start the new target in a cold process; do not clear application data.
adb shell am force-stop ru.rak.ha
probe after
stage=cold_launch
launch="$(adb shell am start -W -S -n ru.rak.ha/.MainActivity)"
printf '%s\n' "$launch"
grep -q '^Status: ok' <<< "$launch"
pid=""
for attempt in $(seq 1 15); do
  pid="$(adb shell pidof ru.rak.ha | tr -d '\r' || true)"
  if [[ -n "$pid" ]]; then break; fi
  sleep 1
done
[[ -n "$pid" ]]
sleep 2
[[ "$(adb shell pidof ru.rak.ha | tr -d '\r')" == "$pid" ]]
# Any fatal exception in the target/test processes still fails the test,
# including one emitted by MY_PACKAGE_REPLACED before the cold launch.
crashes="$(adb logcat -b crash -d -v threadtime)"
if grep -Eq 'Process: ru\.rak\.ha(\.test)?, PID:' <<< "$crashes"; then
  printf '%s\n' "$crashes"
  exit 1
fi
