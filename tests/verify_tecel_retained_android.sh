#!/usr/bin/env bash
# Run synthetic UI and command contract probes, never a real vehicle.
set -euo pipefail
bash tests/check_emulator_ready.sh 35
bash tests/test_visual_smoke.sh
for mode in sensor_types telemetry_audit; do
  probe="$(adb shell am instrument -w -e isolated 1 -e mode "$mode" ru.rak.ha.test/ru.rak.ha.RakApiProbe)"
  printf '%s\n' "$probe"
  grep -q '^INSTRUMENTATION_RESULT: probe=PASS' <<< "$probe"
  grep -q '^INSTRUMENTATION_CODE: -1' <<< "$probe"
done
