# RAK HA 5.4.2 RC20

- Restore the additional-action editor for a discovered vehicle. Recognize Tecel camel-case capability aliases, keep parking search available on native capability objects unless explicitly denied, and require affirmative support for optional trunk actions.
- Prioritize HA vehicle state during a bounded command observation window; read before GPS, retain authorization and request limits, no command replay. Start direct-provider follow-up reads after one second instead of five. Pandora confirmation requires a new provider measurement after dispatch.
- Validate signed upgrades from published 5.4.1 and RC19 across four supported Android API levels. Keep full release history for stable releases and retain the HA compatibility, signing, security and UI gates. Disable power-saving only on disposable CI emulators.
- Paired reference: RAK Car Integration 2.0.1 RC20; HA gateway 2.0.4 RC7 remains compatible. Synthetic testing only; real vehicle behavior requires owner verification.
