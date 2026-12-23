#!/usr/bin/env bash
set -euo pipefail
out="$RUNNER_TEMP/rak-store-evidence"
# Synthetic foreground only. Never log in to a car, import a profile or dispatch a command.
curl -fsSL --retry 3 https://github.com/kirik2606/RAK-HA/releases/download/v5.4.21/RAK-HA-v5.4.21.apk -o "$RUNNER_TEMP/full-public.apk"
echo "47d1a3e1e32f427bd3f31418a4f69ab15ab869e5b752d4603c3f1bf712ab6fdb  $RUNNER_TEMP/full-public.apk" | sha256sum -c
adb install "$RUNNER_TEMP/full-public.apk"
adb install "$RUNNER_TEMP/rak-store-predecessor-debug.apk"
adb install app/build/outputs/apk/androidTest/noSms/debug/*.apk
adb shell am instrument -w -e upgrade seed ru.rak.ha.nosms.test/ru.rak.ha.StoreIsolationProbe | tee "$out/predecessor.txt"
grep -q 'PASS: predecessor saved command confirmation preference' "$out/predecessor.txt"
grep -q 'INSTRUMENTATION_CODE: -1' "$out/predecessor.txt"
adb install -r app/build/outputs/apk/noSms/debug/*.apk
adb shell pm path ru.rak.ha | grep -q '^package:'
adb shell pm path ru.rak.ha.nosms | grep -q '^package:'
adb shell am instrument -w ru.rak.ha.nosms.test/ru.rak.ha.StoreIsolationProbe | tee "$out/device.txt"
grep -q 'PASS: store manifest identity' "$out/device.txt"
grep -q 'INSTRUMENTATION_CODE: -1' "$out/device.txt"
