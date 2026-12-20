#!/usr/bin/env bash
# Disposable emulator only. All screenshots and gestures here use the offline demo.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && -n "${RUNNER_TEMP:-}" ]]
kind="$1"; api="$2"; evidence="$RUNNER_TEMP/nav-evidence"
[[ "$kind" == before || "$kind" == after ]]
mkdir -p "$evidence"
debug="${RAK_AUDIT_DEBUG_DIR:-$RUNNER_TEMP/rak-nav-apks/$kind}"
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
  local fixture="$1" size="$2" density="$3" font="$4" rail="$5" resize="${6:-0}"
  local log="$evidence/$fixture.txt" instrumentation_status
  adb shell am force-stop ru.rak.ha
  adb shell wm density "$density"
  adb shell wm size "$size"
  adb shell settings put system font_scale "$font"
  settle
  adb logcat -c
  set +e
  adb shell am instrument -w -e isolated 1 -e mode short_nav -e fixture "$fixture" \
      -e rail "$rail" -e audit_only "$(if [[ "$kind" == before ]]; then echo 1; else echo 0; fi)" -e resize "$resize" \
      ru.rak.ha.test/ru.rak.ha.RakApiProbe | tee "$log"
  instrumentation_status="${PIPESTATUS[0]}"
  set -e
  adb logcat -d -s RakShortNav:I >> "$log"
  grep -E 'NAV_(TAB|CLIPPED|FAILURE|SAFE_FRAME|LIVE_RESIZE|INSPECT|TOUCH|CAPTURED)' "$log" || true
  # Preserve only known synthetic PNG names, including on an assertion failure.
  local screen
  while IFS= read -r screen; do
    if [[ "$screen" =~ ^${fixture}-[a-z-]+\.png$ ]]; then
      adb exec-out run-as ru.rak.ha cat "files/$screen" > "$evidence/$screen"
    fi
  done < <(adb shell run-as ru.rak.ha ls files 2>/dev/null | tr -d '\r')
  grep -F 'NAV_TAB ' "$log" >/dev/null
  if [[ "$kind" == before ]]; then
    ! grep -Fq 'probe=PASS' "$log"
    grep -Fq 'NAV_CLIPPED' "$log"
  else
    test "$instrumentation_status" -eq 0
    grep -q '^INSTRUMENTATION_RESULT: probe=PASS' "$log"
    grep -q '^INSTRUMENTATION_CODE: -1' "$log"
  fi
  local exp=(auto)
  if [[ "$kind" == after ]]; then exp+=(settings controls inbox); fi
  if [[ "$resize" == 1 ]]; then exp+=(expanded-settings returned-settings returned-auto); fi
  for suffix in "${exp[@]}"; do
    python3 - "$evidence/$fixture-$suffix.png" <<'PY'
import pathlib,sys
data=pathlib.Path(sys.argv[1]).read_bytes()
assert data[:8]==b"\x89PNG\r\n\x1a\n" and len(data)>10000
PY
  done
}
if [[ "$kind" == before ]]; then
  probe short-before 1440x640 320 1.0 0
  exit
fi
case "$api" in
  36)
    probe short-after 1440x640 320 1.0 0
    probe short-large 1440x640 320 1.5 0 ;;
  35)
    probe folded-360 720x1560 320 1.0 0
    probe fold-portrait 1546x2048 352 1.0 0
    probe tablet-wide 2200x1600 320 1.3 1 ;;
  37.0)
    probe short-live-resize 1440x640 320 1.5 0 1
    probe fold-large 1546x2048 352 1.5 0 ;;
  *) exit 2 ;;
esac
if [[ "$api" == 35 && "${RAK_SKIP_EXISTING_OFFLINE_SMOKE:-0}" != 1 ]]; then
  mkdir -p "$RUNNER_TEMP/rak-build/debug"
  cp "$debug/"*.apk "$RUNNER_TEMP/rak-build/debug/"
  cleanup
  bash tests/test_visual_smoke.sh | tee "$evidence/existing-offline-smoke.txt"
fi
