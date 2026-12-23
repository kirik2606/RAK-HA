#!/usr/bin/env bash
# Explicit unsigned release build only. Use existing same-source Full APK if the
# normal Full CI already built it; no duplicate assembly or broad tests.
set -euo pipefail
[[ $# == 1 || $# == 2 ]] || { echo 'Usage: build_release_pair.sh OUT [EXACT_UNSIGNED_FULL_APK]' >&2; exit 2; }
root="$(cd "$(dirname "$0")/../.." && pwd)"
out="$(python3 -B -c 'from pathlib import Path; import sys; print(Path(sys.argv[1]).resolve())' "$1")"
[[ "$out" != "$root" && "$out" != "$root/"* ]] || { echo 'Use an output directory outside the source checkout' >&2; exit 2; }
full="${2:-}"
if [[ -n "$full" ]]; then full="$(python3 -B -c 'from pathlib import Path; import sys; print(Path(sys.argv[1]).resolve())' "$full")"; fi
cd "$root"
info="$(python3 -B tests/store/release_pair.py --checkout "$root" source)"
version="$(python3 -B -c 'import json,sys; print(json.load(sys.stdin)["version"])' <<< "$info")"
mkdir -p "$out"
[[ -z "$(ls -A "$out")" ]] || { echo 'Use a new empty output directory' >&2; exit 2; }
if [[ -z "$full" ]]; then
  gradle --no-daemon --console plain :app:assembleRelease
  mapfile -t fulls < <(find app/build/outputs/apk/release -maxdepth 1 -name '*unsigned.apk' -type f)
  [[ ${#fulls[@]} == 1 ]]; full="${fulls[0]}"
fi
cp "$full" "$out/RAK-HA-v$version-unsigned.apk"
gradle --no-daemon --console plain -PrakStoreEdition=true :app:assembleNoSmsRelease :app:bundleNoSmsRelease
mapfile -t se_apks < <(find app/build/outputs/apk/noSms/release -maxdepth 1 -name '*unsigned.apk' -type f)
mapfile -t se_aabs < <(find app/build/outputs/bundle/noSmsRelease -maxdepth 1 -name '*.aab' -type f)
[[ ${#se_apks[@]} == 1 && ${#se_aabs[@]} == 1 ]]
cp "${se_apks[0]}" "$out/RAK-HA-SE-$version-unsigned.apk"
cp "${se_aabs[0]}" "$out/RAK-HA-SE-$version-unsigned.aab"
python3 -B tests/store/release_pair.py --checkout "$root" precheck --full-apk "$out/RAK-HA-v$version-unsigned.apk" \
  --se-apk "$out/RAK-HA-SE-$version-unsigned.apk" --se-aab "$out/RAK-HA-SE-$version-unsigned.aab"
