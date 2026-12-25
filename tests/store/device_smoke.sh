#!/usr/bin/env bash
set -Eeuo pipefail
trap 'rc=$?; echo "Emulator probe failed at line $LINENO (rc=$rc)"; adb devices || true; adb shell logcat -d -t 90 -s StoreIsolationProbe:E AndroidRuntime:E || true; exit "$rc"' ERR
bash tests/check_emulator_ready.sh 35
out="$RUNNER_TEMP/rak-store-evidence"
# Synthetic foreground only. Never log in to a car, import a profile or dispatch a command.
# Candidate and seed identities come from the exact source checkouts and the
# recorded Full predecessor digest, never from the APK being tested.
metadata="$(python3 -B tests/store/smoke_metadata.py "$GITHUB_WORKSPACE" "$RUNNER_TEMP/rak-store-predecessor")"
read -r candidate candidate_code previous previous_code previous_digest <<< "$metadata"
curl -fsSL --retry 3 "https://github.com/kirik2606/RAK-HA/releases/download/v${previous}/RAK-HA-v${previous}.apk" -o "$RUNNER_TEMP/full-public.apk"
echo "$previous_digest  $RUNNER_TEMP/full-public.apk" | sha256sum -c
adb install "$RUNNER_TEMP/full-public.apk"
adb install "$RUNNER_TEMP/rak-store-predecessor-debug.apk"
adb install app/build/outputs/apk/androidTest/noSms/debug/*.apk
adb shell am instrument -w -e upgrade seed -e expectedVersion "$previous" -e expectedCode "$previous_code" ru.rak.ha.se.test/ru.rak.ha.StoreIsolationProbe | tee "$out/predecessor.txt"
grep -q 'PASS: predecessor saved command confirmation preference' "$out/predecessor.txt"
grep -q 'INSTRUMENTATION_CODE: -1' "$out/predecessor.txt"
adb install -r app/build/outputs/apk/noSms/debug/*.apk
adb shell pm path ru.rak.ha | grep -q '^package:'
adb shell pm path ru.rak.ha.se | grep -q '^package:'
# Disposable Android launcher-host permission for a real bound widget, not SMS access.
adb shell appwidget grantbind --package ru.rak.ha.se --user 0
trap 'adb shell appwidget revokebind --package ru.rak.ha.se --user 0 >/dev/null || true' EXIT
adb shell am instrument -w -e expectedVersion "$candidate" -e expectedCode "$candidate_code" ru.rak.ha.se.test/ru.rak.ha.StoreIsolationProbe | tee "$out/device.txt"
grep -Eq 'PASS: store manifest identity, .*guarded pinned SMS composer widget' "$out/device.txt"
grep -q 'INSTRUMENTATION_CODE: -1' "$out/device.txt"
