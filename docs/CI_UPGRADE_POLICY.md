# Signed APK upgrade matrix

Prerelease candidates use the newest published stable APK and the newest published prerelease newer than that stable version, with lower versionCode than the candidate. A first RC after stable needs only the stable baseline. Four Android API levels are retained (29, 35, 36, 37.0): normally 8 upgrade jobs, not 64.

The tracked compatibility registry remains authoritative. Set the candidate's previous_apk to the latest published baseline, and pin the published baseline's apk_revision to the exact release-tag commit in COMPATIBILITY.json. Missing pins, stale previous_apk, changed tag revision or invalid APK digest fail closed. For the next RC, RC19 and stable 5.4.1 are already pinned. Unpublished candidates and drafts are excluded.

The stable release history matrix remains unchanged; all HA/API compatibility, UI, offline safety, signing, migration, same-run artifact hashes and exact-head publication gates remain mandatory. Only the prerelease upgrade baseline count and downloads change. No release is published by this policy-only branch.
