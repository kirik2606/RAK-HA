# Provider lifecycle audit, 2026-12-17

Sources: https://github.com/alryaz/python-pandora-cas/tree/v0.0.16 ; https://developer.starline.ru/ ; https://zont-online.ru/api/docs/ ; RAK Car Integration v2.0.1-rc.12.

- Pandora: HTTP wakeup is already implemented, cooldown enforced, acknowledgement is not actual online. Upstream merges CAN and heater fields; state_utc is distinct from online and command time. Android now uses these fields, rejects missing/stale state for vehicle actions and widget confirmation. Full HTTP snapshots remain until a delta-merge implementation and reconnect/authorization tests are available. No unsupported physical wake command for other vendors.
- StarLine: user_info configured buttons are not the complete catalog. Accept object or array from ctrls_library; preserve device ownership and advertised command constraints. Server parity in RAK Car Integration RC13, exact SHA 33cf4d2372357b0997f920f3b3c41ac178d291c0. OBD and token recovery need dedicated follow-up; respect account-wide rate limits.
- ZONT: reuse documented load_data / ztc_state voltage, batch projected vehicle IDs, no more than one optional history query per five minutes per session, validate delta-time arrays and retain actual sample time. No assumed physical timestamp for legacy IO.
- Test default hidden missing sensors separately from explicitly showing them. No real car contacted. Active and pinned widget confirmations require a newer Pandora state timestamp. Android and HA real-device acceptance still required; no new UI alerts.

## Follow-up: asynchronous commands and push

Android now has a foreground Pandora WebSocket with HTTP bootstrap/recovery and timestamped field merges, auth/rate-limit handling, lifecycle closure and synthetic regression cases. StarLine uses documented v2 asynchronous dispatch and ID/status polling; no automatic replay or legacy fallback. HA RC14 has matching StarLine async transport. No physical commands in CI. A matching recently started command of the same type/value may be indistinguishable from an existing command; telemetry remains independent. Real vehicle acceptance required.
