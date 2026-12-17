# RAK HA 5.4.2-rc.11

Owner test prerelease, not stable. Includes all RC10 UX fixes and foreground reconnect, StarLine control catalog, unavailable sensor filtering, clearer partial door telemetry, action reorder contrast. Pandora requests wakeup only for explicitly offline selected alarm on foreground/manual update, at most once per five minutes; then reads actual telemetry. RAK Car Integration 2.0.1-rc.14 provides HA-side wakeup. RAK HA Integration 2.0.4rc6 remains unchanged. Real-car behavior and possible carrier/SMS charges are not verified; no real commands in CI.

Provider parity: Pandora sample time separated from HTTP reception and applied to active/pinned widget confirmation. ZONT voltage history and unknown remote-run state aligned with HA. StarLine full command catalog parsed consistently. Server RC13 exact pin. CI does not contact a real alarm.

Pandora foreground WebSocket uses authenticated API v4 with per-field timestamp merge, bounded HTTP recovery and lifecycle cleanup. StarLine uses v2 async POST once and polls validated command ID, device/type/value; status 2 confirms execution, never fabricates telemetry. Direct UI, active and pinned widgets use the same transport. Integration RC14 is the corresponding HA implementation. Live vehicle validation remains required.
