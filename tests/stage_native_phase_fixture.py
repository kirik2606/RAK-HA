"""Disposable provider-scoped reads and one offer-only Start probe. Never send a vehicle command."""
import os
from pathlib import Path
import sys

if os.environ.get("GITHUB_ACTIONS") != "true" or len(sys.argv) != 2:
    raise RuntimeError("Run only in disposable Android CI")
folder = Path(sys.argv[1])
init_path = folder / "__init__.py"
flow_path = folder / "config_flow.py"
src = init_path.read_text()
flow = flow_path.read_text()
if not src.startswith('"""Synthetic public HA entity contract') or "Synthetic RAK Car source" not in flow:
    raise RuntimeError("Expected the pinned synthetic fixture, not a production source")
if 'async def async_setup_entry(hass, entry):\n' not in src:
    raise RuntimeError("Pinned fixture setup changed")
src = src.replace('async def async_setup_entry(hass, entry):\n',
                  'async def async_setup_entry(hass, entry):\n'
                  '    if entry.data.get("rak_test_provider") in ("prizrak", "zont"):\n'
                  '        return setup_native_phase_fixture(hass, entry)\n', 1)
src = src.replace('async def async_unload_entry(hass, entry):\n',
                  'async def async_unload_entry(hass, entry):\n'
                  '    if entry.data.get("rak_test_provider") in ("prizrak", "zont"):\n'
                  '        hass.data.get("rak_car", {}).pop(entry.entry_id, None)\n'
                  '        return True\n', 1)
src += '''

def setup_native_phase_fixture(hass, entry):
    provider = entry.data["rak_test_provider"]
    tecel = provider == "prizrak"
    value = "rak-tecel-only" if tecel else "rak-zont-only"
    registry, entities = dr.async_get(hass), er.async_get(hass)
    device = registry.async_get_or_create(
        config_entry_id=entry.entry_id,
        identifiers={("rak_car", value)}, name=value)
    fields = [
        ("binary_sensor", "connection", "off" if tecel else "on", None),
        ("binary_sensor", "engine_running", "off", None),
        ("binary_sensor", "ignition", "off", None),
        ("sensor", "rpm", "0", "RPM"),
        ("binary_sensor", "remote_start", "off", None),
        ("sensor", "remote_start_phase", "off", None),
    ]
    if tecel:
        fields.extend([
            ("sensor", "remote_start_remaining_minutes", "unknown", "min"),
            ("button", "autolaunch_on", "unknown", None),
            ("button", "autolaunch_off", "unknown", None),
        ])
    else:
        fields.extend([
            ("sensor", "remote_start_until", "unknown", None),
            ("sensor", "remote_start_readiness", "unknown", None),
            ("sensor", "remote_start_reason", "unknown", None),
        ])
    stamp = datetime.now(timezone.utc).isoformat()
    for domain, key, raw, unit in fields:
        entity = entities.async_get_or_create(
            domain, "rak_car", f"rak_car_{value}_{key}", config_entry=entry,
            device_id=device.id, suggested_object_id=f"rak_car_{value.replace('-', '_')}_{key}")
        attrs = {"quality": "unverified", "last_known": False,
                 "field_observed_at": stamp, "vehicle_measured_at": None}
        if unit is not None:
            attrs["unit_of_measurement"] = unit
        hass.states.async_set(entity.entity_id, raw, attrs)
    async def denied(*_args, **_kwargs):
        raise AssertionError("Read-only laboratory fixture must never dispatch a command")
    def widget_wake_enabled():
        row = hass.states.get("sensor.rak_lab_widget_wake_enabled")
        return tecel and row is not None and row.state == "on"
    async def fixture_refresh(source, authorize):
        if str(source) != value or not widget_wake_enabled() or authorize() is not True:
            return "unavailable"
        import asyncio
        await asyncio.sleep(.5)
        if authorize() is not True:
            return "unavailable"
        from custom_components.prizrak.synthetic_press_log import NAME, append_press
        await hass.async_add_executor_job(append_press, hass.config.path(NAME), "rak-tecel-only:widget_wake")
        # A wake ACK is returned before the synthetic vehicle reports online.
        async def late_packet():
            await asyncio.sleep(3)
            if not widget_wake_enabled():
                return
            row = hass.states.get("binary_sensor.rak_car_rak_tecel_only_connection")
            if row is not None:
                attrs = dict(row.attributes)
                attrs["field_observed_at"] = datetime.now(timezone.utc).isoformat()
                hass.states.async_set(row.entity_id, "on", attrs)
        hass.async_create_task(late_packet())
        return "accepted"
    client = SimpleNamespace(provider=provider, command_session_independent=tecel,
                             tecel_autostart_phase_supported=tecel, vehicle_refresh_resets_idle=tecel,
                             manual_command_available=lambda device, command: (
                                 tecel and device == value and command in ("AutolaunchOn", "AutolaunchOff")
                             ),
                             send_manual_command=denied)
    hass.data.setdefault("rak_car", {})[entry.entry_id] = SimpleNamespace(
        client=client, catalog=[{"device_id": value}],
        vehicle_refresh_supported=lambda source: str(source)==value and widget_wake_enabled(),
        async_request_vehicle_refresh=fixture_refresh,
        tecel_minutes_verified=lambda source: tecel and str(source) == value)
    return True
'''
flow = flow.replace('    async def async_step_user(self, user_input=None):\n',
                    '    async def async_step_user(self, user_input=None):\n'
                    '        entries = self.hass.config_entries.async_entries("rak_car")\n'
                    '        if entries:\n'
                    '            used = {entry.data.get("rak_test_provider") for entry in entries}\n'
                    '            for provider in ("prizrak", "zont"):\n'
                    '                if provider not in used:\n'
                    '                    return self.async_create_entry(title="Synthetic native phase fixture",\n'
                    '                        data={"rak_test_provider": provider},\n'
                    '                        options={"tecel_remote_start_minutes_vehicles": ["rak-tecel-only"]} if provider == "prizrak" else {})\n'
                    '            return self.async_abort(reason="already_configured")\n',
                    1)
if "rak_test_provider" not in flow:
    raise RuntimeError("Pinned fixture flow changed")
compile(src, str(init_path), "exec")
compile(flow, str(flow_path), "exec")
init_path.write_text(src)
flow_path.write_text(flow)
