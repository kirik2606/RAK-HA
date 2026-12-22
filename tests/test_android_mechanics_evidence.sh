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
if [[ -n "${RAK_AUDIT_DEBUG_DIR:-}" ]]; then
  (cd "$RAK_AUDIT_DEBUG_DIR" && sha256sum --check SHA256SUMS)
  adb install --no-incremental "$RAK_AUDIT_DEBUG_DIR/app-debug.apk"
  adb install --no-incremental "$RAK_AUDIT_DEBUG_DIR/app-debug-androidTest.apk"
else
  adb install --no-incremental app/build/outputs/apk/debug/app-debug.apk
  adb install --no-incremental app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
fi
topics=(ha inbox)
if [[ "${1:-}" == fixed ]]; then topics=(ha_fixed inbox_fixed); fi
failed=0
for topic in "${topics[@]}"; do
  adb shell am force-stop ru.rak.ha
  adb shell pm clear ru.rak.ha
  adb shell wm size 840x1600
  sleep 2
  adb logcat -c
  if ! adb shell am instrument -w -e isolated 1 -e mode mechanics_evidence -e topic "$topic" \
      ru.rak.ha.test/ru.rak.ha.RakApiProbe | tee "$dir/$topic.txt"; then failed=1; fi
  adb logcat -d -s RakMechanics:I >> "$dir/$topic.txt"
  grep -E 'MECHANICS |STAGE |TIMEOUT ' "$dir/$topic.txt" || true
  grep -q '^INSTRUMENTATION_RESULT: probe=PASS' "$dir/$topic.txt" || failed=1
  grep -q '^INSTRUMENTATION_CODE: -1' "$dir/$topic.txt" || failed=1
done
# Report both independent native scenarios, but either failure still fails the job.
test "$failed" -eq 0
if [[ "${1:-}" == fixed ]]; then
  for marker in HA_BACK_ASKS_BEFORE_LEAVING HA_BACK_CANCEL_RETAINS_BOTH_VALUES \
      HA_EXPLICIT_DISCARD_RESTORES_SAVED_VALUES HA_ROTATION_RETAINS_BOTH_VALUES HA_ADDRESSES_NOT_SERIALIZED \
      HA_NAV_ASKS_BEFORE_LEAVING HA_NAV_CANCEL_RETAINS_BOTH_VALUES HA_NAV_DISCARD_ROUTES_TO_SETTINGS \
      HA_DRAFT_DOES_NOT_CROSS_PROFILE; do
    grep -Fq "MECHANICS $marker=true" "$dir/ha_fixed.txt"
  done
  for marker in INBOX_DENIAL_OFFERS_SETTINGS INBOX_HANDOFF_OPENS_ANDROID_SETTINGS \
      INBOX_GRANT_UPDATES_ACTION_AND_SETTINGS_LINK SMS_BANNER_ASKS_BEFORE_LEAVING_FORM \
      SMS_BANNER_CANCEL_RETAINS_DIRTY_FORM SMS_BANNER_DISCARD_ROUTES_TO_INBOX; do
    grep -Fq "MECHANICS $marker=true" "$dir/inbox_fixed.txt"
  done
  exit 0
fi
for marker in HA_BACK_NO_DISCARD_CONFIRMATION HA_BACK_REOPEN_LOST_BOTH_EDITS HA_ROTATION_LOST_BOTH_EDITS; do
  grep -Fq "MECHANICS $marker=true" "$dir/ha.txt"
done
for marker in INBOX_DENIAL_HAS_NO_SETTINGS_HANDOFF INBOX_BUTTON_STILL_ASKS_FOR_GRANTED_PERMISSION SMS_BANNER_ABANDONS_DIRTY_FORM_WITHOUT_PROMPT; do
  grep -Fq "MECHANICS $marker=true" "$dir/inbox.txt"
done
