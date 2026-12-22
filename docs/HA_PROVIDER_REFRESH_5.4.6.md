# HA provider read-through implementation plan

**Goal:** A configured RAK Car vehicle can request one bounded read from its provider when the app is opened, or when the driver explicitly pulls to refresh. The existing last-known view is never blocked by the request. Older or unsupported HA endpoints keep a snapshot-only refresh.

**Wire:** `vehicle_refresh_available` must be a true capability on the current authenticated and exact bound read session. A no-argument `vehicle.refresh` can return `accepted`, `reused`, `deferred` or `unavailable`; none means newly measured telemetry. No direct-provider, wake, vehicle-command or widget changes.

- [ ] Test the foreground/profile admission key, absent capability, accepted/reused coalescing, deadline and verified observation comparison. Use ordinary poll cadence, not request retries.
- [ ] Add the typed no-argument session call and keep its failure in the existing authenticated transport path. Do not retry if the outcome is uncertain; preserve cached presentation where permitted.
- [ ] First commit the baseline snapshot to the same dashboard model, then admit one cold refresh for the foreground + selected profile and binding. A successful empty primary snapshot is a legitimate baseline. No refresh on route, socket, heartbeat, or Activity configuration renewal.
- [ ] Join a manual Pull to a pending cold read; complete the waiter only on a strictly newer field source observation or bounded no-update/deferral feedback. The connection check in settings remains a read-only cached test. Active requests are ended on route/profile/lifecycle cancellation.
- [ ] Exercise the old/current Gateway fixture, wrong/unapproved access, repeated normal polls, foreground reopen, and signed APK upgrades from both published baselines. Pin the exact Car and Gateway candidates before any release decision.
