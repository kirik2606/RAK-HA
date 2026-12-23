#!/usr/bin/env bash
# Disposable emulator only. All snapshots and screenshots are synthetic.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && -n "${RUNNER_TEMP:-}" ]]
kind="$1"; api="$2"; evidence="$RUNNER_TEMP/fold-evidence"
[[ "$kind" == before || "$kind" == after ]]
mkdir -p "$evidence"
debug="${RAK_AUDIT_DEBUG_DIR:-$RUNNER_TEMP/rak-fold-apks/$kind}"
(cd "$debug" && sha256sum --check SHA256SUMS)
adb install --no-incremental "$debug/app-debug.apk"
adb install --no-incremental "$debug/app-debug-androidTest.apk"
cleanup(){
  adb shell wm density reset >/dev/null
  adb shell wm size reset >/dev/null
  adb shell settings put system font_scale 1.0 >/dev/null
}
trap cleanup EXIT
settle(){
  local value='' prior='' count=0
  for i in $(seq 1 30); do
    value="$(adb shell am get-config | tr -d '\r' | grep '^config: ')"
    if [[ "$value" == "$prior" ]]; then count=$((count+1)); else count=0; prior="$value"; fi
    if ((count>=2)); then return; fi
    sleep 1
  done
  return 1
}
probe(){
  local fixture="$1" size="$2" density="$3" font="$4" center="$5" expanded="$6" audit="$7" resize="${8:-0}"
  local log="$evidence/$fixture.txt"
  adb shell am force-stop ru.rak.ha
  adb shell wm density "$density"
  adb shell wm size "$size"
  adb shell settings put system font_scale "$font"
  settle
  adb logcat -c
  local instrumentation_status
  set +e
  adb shell am instrument -w -e isolated 1 -e mode fold_layout -e fixture "$fixture" \
      -e center "$center" -e expanded_text "$expanded" -e audit_only "$audit" -e resize "$resize" \
      ru.rak.ha.test/ru.rak.ha.RakApiProbe | tee "$log"
  instrumentation_status="${PIPESTATUS[0]}"
  set -e
  if [[ "$fixture" == short-landscape-large ]]; then
    for stage in first-run first-run-blocked consent-target after-consent demo-target; do
      if adb shell run-as ru.rak.ha test -s "files/$fixture-$stage.png"; then
        adb exec-out run-as ru.rak.ha cat "files/$fixture-$stage.png" > "$evidence/$fixture-$stage.png"
      fi
    done
  fi
  adb logcat -d -s RakFoldLayout:I >> "$log"
  grep -E 'FOLD_(LAYOUT|SHORT_ONBOARDING|SHORT_ACTIONS|INLINE_REFRESH)| W RakFoldLayout:' "$log" || true
  grep -Fq 'FOLD_LAYOUT ' "$log"
  if [[ "$kind" == before ]]; then
    ! grep -Fq 'probe=PASS' "$log"
    grep -Fq 'FOLD_PRIMARY_ALIGNMENT car/card' "$log"
  else
    test "$instrumentation_status" -eq 0
    grep -q '^INSTRUMENTATION_RESULT: probe=PASS' "$log"
    grep -q '^INSTRUMENTATION_CODE: -1' "$log"
    ! grep -q 'shortMsg=Process crashed' "$log"
  fi
  local exp=(idle); if [[ "$audit" == 0 ]]; then exp+=(timer stale); fi
  if [[ "$resize" == 1 ]]; then exp+=(resized-landscape); fi
  if [[ "$fixture" == short-landscape* && "$kind" == after ]]; then
    grep -Fq 'FOLD_SHORT_ACTIONS visible-before-scroll' "$log"
    exp+=(primary)
    if [[ "$fixture" == short-landscape-large ]]; then
      grep -Fq 'FOLD_SHORT_ONBOARDING accepted via native touch' "$log"
      exp+=(first-run)
    fi
  fi
  for suffix in "${exp[@]}"; do
    adb exec-out run-as ru.rak.ha cat "files/$fixture-$suffix.png" > "$evidence/$fixture-$suffix.png"
    python3 - "$evidence/$fixture-$suffix.png" <<'PY'
import pathlib,sys
p=pathlib.Path(sys.argv[1])
assert p.read_bytes()[:8]==b"\x89PNG\r\n\x1a\n" and p.stat().st_size>10000, p
PY
  done
}
if [[ "$kind" == before ]]; then
  probe fold-before 1546x2048 352 1.0 1 0 1
  exit
fi
probe fold-after 1546x2048 352 1.0 1 1 0
case "$api" in
  29)
    probe phone-320 640x1280 320 1.5 1 0 0
    probe phone-360 720x1520 320 1.0 1 0 0 ;;
  35)
    probe phone-390 780x1680 320 1.0 1 0 0
    probe phone-430 860x1800 320 1.3 1 0 0
    probe fold-threshold-low 1144x1670 320 1.0 1 0 0
    probe fold-threshold-high 1152x1670 320 1.0 1 1 0
    probe fold-600 1200x1590 320 1.0 1 1 0
    probe fold-606 1212x1600 320 1.0 1 1 0 ;;
  36)
    probe short-landscape 1440x640 320 1.0 1 0 0
    adb shell pm clear ru.rak.ha
    probe short-landscape-large 1440x640 320 1.5 1 0 0
    probe fold-landscape 2048x1546 352 1.0 1 0 0
    probe wide-tablet 2200x1600 320 1.3 1 0 0 ;;
  37.0)
    probe fold-large 1546x2048 352 1.5 1 0 0
    probe fold-resize 1546x2048 352 1.0 1 1 0 1 ;;
  *) exit 2 ;;
esac
# Retain the established full checks for settings, dialogs, nav and real demo control gestures.
if [[ "$api" == 35 && "${RAK_SKIP_EXISTING_OFFLINE_SMOKE:-0}" != 1 ]]; then
  mkdir -p "$RUNNER_TEMP/rak-build/debug"
  cp "$debug/"*.apk "$RUNNER_TEMP/rak-build/debug/"
  cleanup
  bash tests/test_visual_smoke.sh | tee "$evidence/existing-offline-smoke.txt"
fi
