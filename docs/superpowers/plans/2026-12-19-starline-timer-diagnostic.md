# Read-only StarLine timer diagnostic plan

- Reuse the stock selected-provider v3 detail reply with its current ten-minute per-session limit; parse and cache only strict raw scalar values for a matching device. Keep OBD paths unchanged.
- Gate foreground access and copying on a still-current direct StarLine session. Show missing, stale or observed data; annotate rate limits; do not make explicit diagnostic network requests or persist samples.
- Exercise parsing, time bounds, missing/zero, invalid values and vehicle/profile separation with synthetic/local tests. Keep all existing compat/visual/safety gates. Run signed replacement of the published 5.4.5 without wiping preferences on all designated API upgrade lanes.
- Publish the exact tested APK as a prerelease only, with unchanged stable Latest, repository base, permanent release signer and exact CI provenance.
