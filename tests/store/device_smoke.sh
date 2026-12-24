#!/usr/bin/env bash
set -Eeuo pipefail
trap 'rc=$?; echo "Emulator probe failed at line $LINENO (rc=$rc)"; adb devices || true; adb shell logcat -d -t 90 -s StoreIsolationProbe:E AndroidRuntime:E || true; exit "$rc"' ERR
bash tests/check_emulator_ready.sh 35
out="$RUNNER_TEMP/rak-store-evidence"
# Synthetic foreground only. Never log in to a car, import a profile or dispatch a command.
curl -fsSL --retry 3 https://github.com/kirik2606/RAK-HA/releases/download/v5.4.24/RAK-HA-v5.4.24.apk -o "$RUNNER_TEMP/full-public.apk"
echo "21d25a3aa5ae028f687797e0279bb34f1bf1d379c5190b28e02bf888fbdcffb8  $RUNNER_TEMP/full-public.apk" | sha256sum -c
adb install "$RUNNER_TEMP/full-public.apk"
adb install "$RUNNER_TEMP/rak-store-predecessor-debug.apk"
adb install app/build/outputs/apk/androidTest/noSms/debug/*.apk
adb shell am instrument -w -e upgrade seed -e predecessor 5.4.24 ru.rak.ha.se.test/ru.rak.ha.StoreIsolationProbe | tee "$out/predecessor.txt"
grep -q 'PASS: predecessor saved command confirmation preference' "$out/predecessor.txt"
grep -q 'INSTRUMENTATION_CODE: -1' "$out/predecessor.txt"
adb install -r app/build/outputs/apk/noSms/debug/*.apk
adb shell pm path ru.rak.ha | grep -q '^package:'
adb shell pm path ru.rak.ha.se | grep -q '^package:'
# Disposable Android launcher-host permission for a real bound widget, not SMS access.
adb shell appwidget grantbind --package ru.rak.ha.se --user 0
trap 'adb shell appwidget revokebind --package ru.rak.ha.se --user 0 >/dev/null || true' EXIT
adb shell am instrument -w ru.rak.ha.se.test/ru.rak.ha.StoreIsolationProbe | tee "$out/device.txt"
grep -Eq 'PASS: store manifest identity, .*guarded pinned SMS composer widget' "$out/device.txt"
grep -q 'INSTRUMENTATION_CODE: -1' "$out/device.txt"
