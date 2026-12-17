# RAK HA 5.4.2-rc.13

Supersedes unpublished RC12; retains all Pandora wakeup and stream reconciliation fixes. The latest published Android upgrade baseline is RC11.

- HA: accelerate read-only state polling while a primary command awaits observation; stop on confirmation/timeout. Publish state before location/diagnostics.
- Direct Tecel: one bounded optional WatchDevice renewal after 5 seconds if fresh confirmation has not arrived, without changing the existing subscription on rejection.
- Direct Pandora, StarLine and ZONT: a bounded post-command observation window (first read after 5s, at most three reads within 20s; provider cooldown respected), including additional commands and StarLine execution ACK. No vehicle-command replay.
- Compatible with RAK HA Integration 2.0.4rc5/rc6; exact RAK Car Integration 2.0.1-rc.15 candidate pin. Stable branches untouched. Physical tests remain owner validation.
