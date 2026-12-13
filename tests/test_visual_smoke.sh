#!/usr/bin/env bash
# Run only on a fresh isolated CI emulator. Never use a real vehicle.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && -n "${RUNNER_TEMP:-}" ]]
adb install --no-incremental "$RUNNER_TEMP/rak-build/debug/app-debug.apk"
adb install --no-incremental "$RUNNER_TEMP/rak-build/debug/app-debug-androidTest.apk"
font="$(adb shell settings get system font_scale | tr -d '\r')"
cleanup() {
  adb shell wm size reset >/dev/null
  adb shell wm density reset >/dev/null
  if [[ "$font" == null ]]; then adb shell settings delete system font_scale >/dev/null; else adb shell settings put system font_scale "$font" >/dev/null; fi
}
trap cleanup EXIT
# Display overrides are asynchronous. Stop the old Activity before resizing,
# and require three stable framework configuration samples before launch.
# Never retry failed assertions or ignore a failed instrumentation run.
settle_display() {
  local previous="" current="" stable=0
  for attempt in $(seq 1 30); do
    current="$(adb shell am get-config | tr -d '\r' | grep '^config: ')" || return 1
    [[ -n "$current" ]] || return 1
    if [[ "$current" == "$previous" ]]; then
      stable=$((stable+1))
    else
      stable=0
      previous="$current"
    fi
    if (( stable >= 3 )); then
      printf 'PASS: display configuration settled: %s\n' "$current"
      return 0
    fi
    sleep 1
  done
  echo 'Display configuration did not settle' >&2
  return 1
}
probe() {
  local geometry="$1" theme="${2:-system}" result
  adb shell am force-stop ru.rak.ha
  settle_display
  printf 'Offline visual geometry: %s, theme: %s\n' "$geometry" "$theme"
  if ! result="$(adb shell am instrument -w -e isolated 1 -e mode offline_visual -e theme_mode "$theme" ru.rak.ha.test/ru.rak.ha.RakApiProbe)"; then
    printf "%s\n" "$result"
    return 1
  fi
  printf '%s\n' "$result"
  grep -q '^INSTRUMENTATION_RESULT: probe=PASS' <<< "$result"
  grep -q '^INSTRUMENTATION_CODE: -1' <<< "$result"
  ! grep -q 'shortMsg=Process crashed' <<< "$result"
}
probe default
adb shell am force-stop ru.rak.ha
adb shell wm size 720x1280
adb shell wm density 320
adb shell settings put system font_scale 1.30
probe compact-large-font light
adb shell am force-stop ru.rak.ha
adb shell wm size 1600x1000
adb shell wm density 240
probe wide-large-font amoled
probe wide-dark dark
