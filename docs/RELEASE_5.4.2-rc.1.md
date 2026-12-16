# RAK HA 5.4.2-rc.1

Status: signed review candidate for owner testing. This is not a stable release.

## Tecel changes
- Uses the provider-confirmed Passport and resource-server base URLs.
- Uses the Android-assigned client Type and application ClientData.
- Uses a persistent random installation identifier and the installed app/Android versions.
- Replaces the handwritten SignalR framing, negotiate and WebSocket transport with Microsoft's official SignalR Java client.
- Restricts hub traffic to HTTPS on services.tecel.ru and the assigned /prod/das paths; disables HTTP redirects and transport fallback.
- Keeps the existing Passport login/token flow pending the provider's full contract response.

## Review limitations
Passport suffixes, legacy token fields, hub authorization details, method payloads, result semantics and event schemas remain provisional. No live account validation or vehicle commands were performed. The Home Assistant integration's Python transport remains separate pending provider guidance for Python.

## Testing
The APK is built unsigned, checked by the full Android CI suite, and gated on signed-upgrade emulator tests from stable 5.4.1, 5.4.0 and 5.3.0 across the supported API matrix. It is then signed with the established app signing identity only for this prerelease. The GitHub prerelease contains the APK, SHA-256 checksum, SBOM and dependency license inventory. Install over the stable app to preserve its existing application data, but back up important settings before testing.

Do not distribute this candidate as a stable release.
