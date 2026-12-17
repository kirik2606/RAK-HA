# RAK HA 5.4.2-rc.12

Owner-approved Android prerelease, not stable.

- Direct Pandora: retain a foreground/manual wake intent when submission is blocked or skipped; do not mark a skipped request as sent.
- Separate accepted, rejected and uncertain wake responses. Keep the five-minute per-profile/device cooldown for accepted or potentially delivered requests; release provisional reservations on explicit refusal or known non-send. No automatic replay of ambiguous POSTs.
- Read actual telemetry after wakeup; no fabricated online state. HTTP recovery cannot overwrite newer WebSocket connection observations; preserve measured field timestamps.
- Existing provider/command policies and HA integration pins (RAK HA Integration 2.0.4rc6, RAK Car Integration 2.0.1-rc.14) retained.
- Full synthetic CI and signed upgrades including RC11 required. Real vehicle wakeup and carrier costs remain owner validation.
