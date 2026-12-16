# Tecel runtime notes

Classification: maintainer working note. Not a public API specification, not a release announcement, and not a statement of endorsement or partnership. No correspondence, names, or personal details are reproduced here.

## Android subscription mode

- Keep the ordinary `WatchDevice` payload with `device_ids` only.
- Do not send `keep_offline: true` from the Android application. That low-energy mode is intended for Home Assistant and is expected to deliver more discrete status updates.
- Do not add frequent polling or an always-on background connection to compensate for missed/discrete updates. Preserve the existing foreground/pause lifecycle and event-driven status flow.

## Device identity

- Treat numeric `device_id` as the identity key. A system or vehicle name is presentation only and must never be used as a lookup key, deduplication key, or persistent identifier.
- Current setup reads `device_id` from `GetDevices`, displays the name as a label, and persists the selected numeric ID in the vehicle profile. Runtime filtering, event routing, and commands use that ID.
- A system ID shown in the web monitor should only replace a value obtained from `GetDevices` after confirming that it is the same identifier and has the same numeric semantics as `device_id`. The app currently still uses `GetDevices` for account/device discovery and metadata; do not remove that flow or add manual-ID entry based only on a matching-looking value.

## Request and reconnect behavior

- No fixed requests-per-second ceiling was communicated; at most five requests may execute concurrently. Excess work is queued server-side. Avoid bulk fan-out and do not assume unlimited parallelism. If new parallel request classes are added, introduce a shared bounded queue/semaphore rather than increasing concurrency.
- Preserve the existing event-driven status flow and current SignalR keepalive/timeout values. Do not add periodic vehicle-state polling or increase request frequency.
- Preserve the existing bounded reconnect/backoff and authorization-refusal handling. Do not retry policy refusals aggressively or change identifiers to get around them.
- No change to the current mobile subscription mode or connection lifecycle is required by this note.

## Implementation status

- No Android runtime change is required for `keep_offline`; the normal subscription is intentional.
- A repository regression check now protects the existing `device_id`-based selection/persistence and ensures the Android SignalR payload does not acquire `keep_offline`.
- The current client does not add a separate application-side global five-request semaphore; the concurrency limit above is an operational constraint for future parallel work, not a claim that such a limiter is already implemented.
