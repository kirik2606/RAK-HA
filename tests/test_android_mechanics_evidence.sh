#!/usr/bin/env bash
# Exact stable product build in disposable Android CI. No vehicle credentials or SMS sends.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && -n "${RUNNER_TEMP:-}" ]]
dir="$RUNNER_TEMP/rak-mechanics-evidence"
mkdir -p "$dir"
adb shell svc wifi disable
adb shell svc data disable
adb shell wm density 320
adb shell wm size 840x1600
adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
adb install --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
for topic in ha inbox; do
  adb shell am force-stop ru.rak.ha
  adb shell pm clear ru.rak.ha
  adb shell wm size 840x1600
  sleep 2
  adb logcat -c
  adb shell am instrument -w -e isolated 1 -e mode mechanics_evidence -e topic "$topic" \
      ru.rak.ha.test/ru.rak.ha.RakApiProbe | tee "$dir/$topic.txt"
  adb logcat -d -s RakMechanics:I >> "$dir/$topic.txt"
  grep -F 'MECHANICS ' "$dir/$topic.txt"
  grep -q '^INSTRUMENTATION_RESULT: probe=PASS' "$dir/$topic.txt"
  grep -q '^INSTRUMENTATION_CODE: -1' "$dir/$topic.txt"
done
for marker in HA_BACK_NO_DISCARD_CONFIRMATION HA_BACK_REOPEN_LOST_BOTH_EDITS HA_ROTATION_LOST_BOTH_EDITS; do
  grep -Fq "MECHANICS $marker=true" "$dir/ha.txt"
done
for marker in INBOX_DENIAL_HAS_NO_SETTINGS_HANDOFF INBOX_BUTTON_STILL_ASKS_FOR_GRANTED_PERMISSION SMS_BANNER_ABANDONS_DIRTY_FORM_WITHOUT_PROMPT; do
  grep -Fq "MECHANICS $marker=true" "$dir/inbox.txt"
done
