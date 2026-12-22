# Vehicle connectivity on the Home Assistant dashboard

The HA header describes the authenticated transport only. Its response arrival
and local/remote route are not vehicle observations. The vehicle line identifies
absence of a current sample as «Нет связи с авто» after a bounded wait.

## Evidence decision table

- Native, bound RAK Car observation of ignition, engine, RPM, speed or voltage:
  current only if its original source receipt is within 120 seconds. If a
  separate measurement is present, that measurement must also be valid and
  current and no later than its receipt. A stale, future or malformed
  measurement is not refreshed by substituting the receipt.
- One qualifying field is enough; no assumption about any other field or the
  engine follows from voltage. Optional absence, recent location, GSM, timers,
  settings, identity, `last_update`, HA last-updated time, an API acceptance
  and a repeated snapshot are not liveness evidence.
- A closed native Tecel command/data session alone is not vehicle offline.
  For other native providers, a current explicit connection-off observation
  may invalidate earlier core readings, never a newer observation. A recent
  connection-on flag alone cannot establish that the vehicle reported data.
- Empty and older reads within the same authorized scope do not delete the
  previous still-current vehicle observation or move its timestamp backward.
  Individual sensor and control snapshots are never retained by this logic.
  After expired trusted evidence or newer explicit loss, a bounded opening or
  manual wait is allowed; observations before the loss boundary cannot clear
  «Нет связи с авто». Route renewal hides the badge until the same scope is
  revalidated and does not rearm the initial wait. A new profile/binding or
  access loss clears old scoped proof.
- Older HA bindings without a proven vehicle observation clock use
  «Связь с авто не подтверждена». No-permission and no-HA-connection states
  keep their own messages. An accepted primary sample survives the existing
  optional 503 recovery; protected 429 still follows existing transport
  policy and cannot be diagnosed as vehicle offline.
- For HA, «Всё закрыто» requires current observations from all six distinct
  door/hood/trunk sources. Cached numbers may still be useful, but they do
  not set vehicle connection status. This presentation has no command,
  permission, refresh, wake or verification authority.
