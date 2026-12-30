# Vehicle connectivity on the Home Assistant dashboard

The HA header describes the authenticated transport only. Its response arrival
and local/remote route are not vehicle observations. The vehicle line separates «Последние данные» / «Связь с авто не подтверждена» from definite «Автомобиль не в сети».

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
  Only an explicit native `connection.vehicle_presence` report with original
  scoped clock can establish offline. Legacy HA connection state is not such
  a report. StarLine has separate activity ordering; matching repeated reports
  never renew the clock, older activity cannot displace newer, ties prefer
  explicit false. A newer physical observation or valid explicit online clears
  the earlier loss; positive status is not a physical sample.
- Empty and older reads within the same authorized scope do not delete the
  previous still-current vehicle observation or move its timestamp backward.
  Individual sensor and control snapshots are never retained by this logic.
  After expired trusted evidence or newer explicit loss, a bounded opening or
  manual wait is allowed; observations before the loss boundary cannot clear
  «Автомобиль не в сети». Route renewal hides the badge until the same scope is
  revalidated and does not rearm the initial wait. A new profile/binding or
  access loss clears old scoped proof.
- Older HA bindings without a proven vehicle observation clock use
  «Связь с авто не подтверждена». No-permission and no-HA-connection states
  keep their own messages. An accepted primary sample survives the existing
  optional 503 recovery; protected 429 still follows existing transport
  policy and cannot be diagnosed as vehicle offline.
- For HA, «Всё закрыто» requires current observations from all six distinct
  door/hood/trunk sources. Cached numbers may still be useful, but they do
  not set vehicle connection status. This presentation has only the conservative current explicit-offline START veto; it grants no command, permission, refresh, wake, verification or transport authority.
