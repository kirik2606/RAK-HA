# RAK HA 5.4.2-rc.11

Owner test prerelease, not stable. Includes all RC10 UX fixes and foreground reconnect, StarLine control catalog, unavailable sensor filtering, clearer partial door telemetry, action reorder contrast. Pandora requests wakeup only for explicitly offline selected alarm on foreground/manual update, at most once per five minutes; then reads actual telemetry. RAK Car Integration 2.0.1-rc.12 provides HA-side wakeup. RAK HA Integration 2.0.4rc6 remains unchanged. Real-car behavior and possible carrier/SMS charges are not verified; no real commands in CI.
