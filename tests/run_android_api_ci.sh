#!/usr/bin/env bash
# The emulator action launches each input line in a separate sh. Keep the
# fixture, readiness check, instrumentation and cleanup in one Bash process.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && -n "${RUNNER_TEMP:-}" ]]
route_pid=""
cleanup() {
  local status=$?
  trap - EXIT
  if [[ -n "$route_pid" ]]; then
    kill "$route_pid" 2>/dev/null || true
    wait "$route_pid" 2>/dev/null || true
  fi
  if (( status != 0 )); then
    echo "Isolated Android API tests failed (exit $status)"
    # Inspect only state/resource counters; no environment, credentials, or HA payloads.
    docker inspect --format 'HA state: {{.State.Status}}, exit={{.State.ExitCode}}, OOM={{.State.OOMKilled}}, restarts={{.RestartCount}}' rak-ha-foundation-lab || true
    docker top rak-ha-foundation-lab -eo pid,comm,etime || true
    docker stats --no-stream --format 'HA resource usage: {{.MemUsage}}; CPU {{.CPUPerc}}' rak-ha-foundation-lab || true
    free -m || true
    adb logcat -b crash -d -v threadtime || true
    adb logcat -d -v threadtime -s RakOfflineVisual:W || true
    if [[ -f "$RUNNER_TEMP/rak-route/fixture.log" ]]; then
      tail -n 100 "$RUNNER_TEMP/rak-route/fixture.log"
    fi
  fi
  exit "$status"
}
trap cleanup EXIT
# Exact bounded release candidate has a separate required visual-smoke job for
# every API with the same same-run APKs, emulator image/settings and four
# geometries. Only that explicit workflow opts out of redundant offline demos;
# install precisely the same APKs and still run every API/HA/permission probe.
if [[ "${RAK_OFFLINE_VISUAL_DEDICATED:-}" == 1 ]]; then
  adb install --no-incremental "$RUNNER_TEMP/rak-build/debug/app-debug.apk"
  adb install --no-incremental "$RUNNER_TEMP/rak-build/debug/app-debug-androidTest.apk"
else
  # Other workflows retain the offline smoke path on the same emulator.
  bash tests/test_visual_smoke.sh
fi
if [[ "${RAK_SERVER_VERSION:-}" == 2.0.6rc1 || "${RAK_SERVER_VERSION:-}" == 2.0.6 ]]; then
  result="$(adb shell am instrument -w -e isolated 1 -e mode telemetry_audit ru.rak.ha.test/ru.rak.ha.RakApiProbe)"
  grep -q '^INSTRUMENTATION_RESULT: probe=PASS' <<< "$result"
  grep -q '^INSTRUMENTATION_CODE: -1' <<< "$result"
  echo "PASS: telemetry_audit"
fi
adb shell am force-stop ru.rak.ha
adb shell pm clear ru.rak.ha | grep -Fxq Success
# Bind the disposable provider for the native host interaction probe.
adb shell appwidget grantbind --package ru.rak.ha --user 0
adb shell input keyevent 82
if [[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 37 ]]; then
  adb shell pm revoke ru.rak.ha android.permission.ACCESS_LOCAL_NETWORK
  for mode in lan_permission_denied lan_permission_granted; do
    if [[ "$mode" == lan_permission_granted ]]; then
      adb shell pm grant ru.rak.ha android.permission.ACCESS_LOCAL_NETWORK
    fi
    result="$(adb shell am instrument -w -e isolated 1 -e mode "$mode" ru.rak.ha.test/ru.rak.ha.RakApiProbe)"
    grep -q '^INSTRUMENTATION_RESULT: probe=PASS' <<< "$result"
    grep -q '^INSTRUMENTATION_CODE: -1' <<< "$result"
    echo "PASS: $mode"
  done
fi
# Start HA only after the emulator and offline probes are ready. HA 2026.12
# stages YAML HTTP settings as a five-minute trial until explicitly promoted.
[[ -n "${RAK_HA_CONFIG_DIR:-}" && -f "$RAK_HA_CONFIG_DIR/configuration.yaml" ]]
docker run -d --name rak-ha-foundation-lab --network host \
  -v "$RAK_HA_CONFIG_DIR:/config" ghcr.io/home-assistant/home-assistant:2026.12.0
# The emulator reaches the disposable HTTPS fixtures through its 10.0.2.2 host alias.
# Only the supplemental changed-address check uses adb reverse; the primary local route
# must be reached by the actual non-loopback Integration IPv4 address.
rm -f "$RUNNER_TEMP/rak-route/local-origin" "$RUNNER_TEMP/rak-route/alternate-port"
python -u tests/android_route_fixture.py "$RUNNER_TEMP/rak-route" >"$RUNNER_TEMP/rak-route/fixture.log" 2>&1 &
route_pid=$!
# Readiness checks only the disposable TLS status fixture (no HA admission).
ready=0
for attempt in $(seq 1 30); do
  kill -0 "$route_pid"
  if [[ "$(curl --noproxy '*' --silent --cacert "$RUNNER_TEMP/rak-route/ca.pem" --max-time 1 --output /dev/null --write-out '%{http_code}' https://127.0.0.1:18444/)" == 503 ]]; then
    ready=1
    break
  fi
  sleep 1
done
[[ "$ready" == 1 ]]
echo 'Disposable route fixture ready'
RAK_ISOLATED_ANDROID=1 timeout --signal=TERM --kill-after=15s 22m python -u tests/test_rak_api_android.py isolated-integration
