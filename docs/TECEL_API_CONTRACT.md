# Tecel service contract — provider guidance, 2026-12-16

Status: technical guidance communicated by the provider to the project owner. This is not a complete API specification, a claim of partnership, a production validation result or authorization to bypass access restrictions. The original correspondence and personal details are not reproduced here.

## Confirmed for the next release candidate

- Passport base: `https://services.tecel.ru/prod/passport` (instead of Monitoring's `/passport`).
- Resource hub base: `https://services.tecel.ru/prod/das` (instead of Monitoring's `/api/Control`); use SignalR.
- Numeric `Type`: Android **2695318341** (Java long), Home Assistant **23752416**. Never reuse the old Monitoring identity, vary Type on refusal, or use another client's Type.
- Optional `ClientData`: `AppName` (own application name), `AppVersion` (actual installed build), `UniqueId` (random persistent installation identifier, not account/vehicle/hardware ID), `OsVersion` (actual OS name and version). No impersonation of Monitoring Web or a Windows browser. Do not send installation identifiers in logs or diagnostics. Do not rotate on refusal. Omit undocumented optional metadata unless required by confirmed contract.
- Provider recommends the official SignalR library: https://learn.microsoft.com/en-us/aspnet/core/signalr/java-client?view=aspnetcore-11.0
- Persistent background connections can increase vehicle battery drain and SIM data use. Do not introduce increased polling, always-on Android connection, parallel sessions or automatic command retries.

## Unconfirmed — verify rather than infer

- Full Passport paths (candidate suffixes `/api` and `/version_data`), need for version discovery and legacy `x-vtoken` fields, token form/lifetime, header/query authorization on the hub; keep old observed behavior explicitly provisional, not an official contract.
- SignalR methods and payloads: GetDevices, WatchDevice, EventObject, four existing control commands, GetEvents2 (Android history), response/result/error semantics, field types/units, partial updates, limits, and subscription teardown.
- Whether energy cost is caused by the hub session, subscription or requests to the vehicle; recommended HA continuous monitoring or economical alternative, safe frequency and concurrency. Keep existing HA push behavior for controlled testing only; no increased load or change of automation semantics without clarification.
- Ask provider for Python SignalR recommendation; the Java recommendation is not evidence that a Microsoft Python client exists.

## Release gates

Work from published releases, not stale default branches. No stable release or merge to main during this pilot. The next candidate is an immutable prerelease with distinct tag/version; subsequent corrections use a new RC, never overwrite a published asset. Keep other providers, SMS, registry/device/profile identities, credentials, signing and existing HA wire contract unchanged. Preserve TLS/hostname validation, no redirect/downgrade, 401/403/429 distinctions and Retry-After, bounded cancellation, one command attempt only; acknowledgement is not proof of physical execution. Do not erase policy refusal or rotate identifiers to reconnect. Use offline synthetic fixtures and existing full CI gates before publication; only owner performs explicitly authorized live tests, preferably read-only first. Record actual test evidence and remaining unknowns; no stable until provider clarification, owner testing and separate approval.

RAK HA Integration (gateway) has no direct Tecel connection. No code change or compatibility expansion there unless a later confirmed semantic change requires it.

## Android implementation plan

Base: v5.4.1. First review candidate: 5.4.2-rc.1, with independent stable upgrade check. `TecelClient.java`: replace addresses and numeric identity; reuse existing persisted installation ID in `tecel_transport`; use actual package version and Android release. Migrated to Microsoft's official Java SignalR client 11.0.1 with WebSockets-only transport, strict HTTPS host/path checks, redirects disabled, 30-second keepalive and 90-second server timeout. The Passport login/token exchange remains the existing observed implementation pending provider clarification. Check setup, dashboard, history, profile commands, widgets, pause/resume and network changes. Update dependency licenses/SBOM, test API29/35/36/37 and signed upgrade from current APK. Do not change HA compatibility pins without owner approval. Direct mode only; keep HA and other cloud routes independent.

## 2026-12-16 route clarification

The DAS base needs the `/Control` hub suffix. Owner browser comparison shows Connection ID required and GET negotiate HTTP 405 at the complete path, matching the old Monitoring hub. The Android official SignalR client uses https://services.tecel.ru/prod/das/Control. Authenticated owner validation remains necessary.
