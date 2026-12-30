"""Actual Android HTTPS API v2 client against disposable HA and a real LAN IPv4 listener."""
import base64
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from uuid import UUID, uuid4
from urllib.parse import urlsplit
from ipaddress import ip_address
import socket
import ssl
from urllib.error import URLError
from synthetic_press_log import read_press_counts
from http.client import HTTPSConnection

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("RAK_ISOLATED_ANDROID") != "1":
    raise RuntimeError("Run only in the dedicated disposable CI job")
root = Path(sys.argv[1]).resolve()
sys.path.insert(0, str(root / "research" / "foundation"))
from test_foundation import (await_startup, create_owner, start, submit, loaded,
                             selection, menu, OPTIONS, expect, ws_call)


local_origin = None
alternate_origin = None
unavailable_origin = None
changed_ip_origin = None

def run(mode, **args):
    if local_origin:
        args.update(local_origin=local_origin, alternate_origin=alternate_origin, unavailable_origin=unavailable_origin, changed_ip_origin=changed_ip_origin)
    command = ["adb", "shell", "am", "instrument", "-w", "-e", "isolated", "1", "-e", "mode", mode]
    for key, value in args.items():
        command.extend(["-e", key, str(value)])
    command.append("ru.rak.ha.test/ru.rak.ha.RakApiProbe")
    response = subprocess.run(command, capture_output=True, text=True, timeout=180 if mode.startswith("dynamic_") else 100)
    fields = {}
    for line in response.stdout.splitlines():
        if line.startswith("INSTRUMENTATION_RESULT: ") and "=" in line:
            key, value = line[len("INSTRUMENTATION_RESULT: "):].split("=", 1)
            fields[key] = value
    if mode == "native_phase_state":
        evidence = fields.get("native_lab_evidence", "unavailable")
        assert len(evidence) < 400 and all(c.isascii() and (c.isalnum() or c in " _=/-") for c in evidence)
        print(f"Native phase lab {args['provider']}/{args['phase_stage']}: {evidence}", flush=True)
    assert response.returncode == 0 and fields.get("probe") == "PASS", (
        "Android probe failed: " + mode + " " + fields.get("probe", "no result"))
    assert "INSTRUMENTATION_CODE: -1" in response.stdout
    print("PASS: " + mode, flush=True)
    return fields


def encoded(qr):
    return base64.urlsafe_b64encode(json.dumps(qr, separators=(",", ":")).encode()).decode().rstrip("=")


def verify_external_proxy(folder, server_id):
    # Independent host-side TLS and server identity check, never disclose the session.
    conn = HTTPSConnection('127.0.0.1', 18443, timeout=40,
                           context=ssl.create_default_context(cafile=str(folder / 'ca.pem')))
    try:
        conn.request('POST', '/api/rak_ha/v2/session', '{}', {'Content-Type': 'application/json'})
        response = conn.getresponse()
        status = response.status
        raw = response.read()
        assert status == 201, ("external session", status)
        data = json.loads(raw)
        assert data["api_version"] == 2
        headers = {'Content-Type': 'application/json', 'X-RAK-Session': data['session']}
        conn.request('POST', '/api/rak_ha/v2/server.info', json.dumps({'id': 1, 'op': 'server.info'}), headers)
        response = conn.getresponse()
        status = response.status
        data = json.loads(response.read())
        assert status == 200 and data['ok'] and data['result']['server_id'] == server_id, ('external identity', status)
        conn.request('POST', '/api/rak_ha/v2/session.close', json.dumps({'id': 2, 'op': 'session.close'}), headers)
        response = conn.getresponse()
        assert response.status == 200, ('external close', response.status)
        response.read()
        print('PASS: independent external TLS proxy identity and close', flush=True)
    finally:
        conn.close()


def confirm_http_configuration(admin):
    # HA 2026.12 migrates YAML HTTP settings into a pending trial. If the
    # already-verified reverse proxy is not confirmed, HA restarts after
    # five minutes and restores defaults (plain HTTP 400 on forwarded traffic).
    response = ws_call(admin, type="http/config")
    assert response["success"], "HTTP config query failed"
    config = response["result"]
    def correct(settings):
        return (settings is not None
                and settings.get("server_host") == ["127.0.0.1"]
                and settings.get("server_port") == 8123
                and settings.get("use_x_forwarded_for") is True
                and settings.get("trusted_proxies") == ["127.0.0.2/32"])
    if config["active_config_type"] == "pending":
        assert correct(config["pending"]), "Unexpected pending test proxy configuration"
        assert ws_call(admin, type="http/config/promote")["success"], "HTTP promotion failed"
    response = ws_call(admin, type="http/config")
    assert response["success"]
    config = response["result"]
    assert config["active_config_type"] == "stable" and correct(config["stable"])
    assert config["pending"] is None and config["revert_at"] is None
    print("PASS: verified HTTP proxy settings promoted; auto-revert disabled", flush=True)


def assert_press_counts(expected, stage):
    # Read the independent append-only synthetic ledger on the runner. Do not
    # reset, rebaseline, or accept a lower counter after HA process recovery.
    actual = read_press_counts(os.environ["RAK_SYNTHETIC_PRESS_LOG"])
    if actual != expected:
        raise AssertionError(f"Unexpected synthetic command count at {stage}: expected={expected!r}, observed={actual!r}")
    print("PASS: durable synthetic command counter " + stage, flush=True)


def await_ha_ready(admin):
    # Wait only for authenticated read-only readiness after a pause or UI probe.
    # No Android command, scenario mutation, or failed test is repeated.
    deadline = time.monotonic() + 90
    stable = 0
    while True:
        try:
            config = expect("GET", "/api/config", 200, token=admin)
            assert config["version"] == "2026.12.0"
            if config.get("state") in (None, "RUNNING"):
                # The local listener may not yet be restored after HA recovery.
                if local_origin:
                    endpoint = urlsplit(local_origin)
                    with socket.create_connection((endpoint.hostname, endpoint.port), timeout=2):
                        pass
                stable += 1
                if stable >= 3:
                    return
            else:
                stable = 0
        except (URLError, TimeoutError, OSError):
            stable = 0
        if time.monotonic() >= deadline:
            raise AssertionError("Disposable HA and local listener did not become stable")
        time.sleep(1)


def exercise_native_phase(admin, counts, provider, widget_id):
    from datetime import datetime, timedelta, timezone
    import importlib.util
    car = Path(os.environ["RAK_CAR_ROOT"]) / "custom_components" / "rak_car"

    def load_model(name):
        module_name = "rak_lab_native_" + name
        spec = importlib.util.spec_from_file_location(module_name, car / (name + ".py"))
        module = importlib.util.module_from_spec(spec)
        sys.modules[module_name] = module
        spec.loader.exec_module(module)
        return module

    tecel = None if provider == "zont" else load_model("state_model").TecelAutostartObservation()
    zont = None if tecel else load_model("provider_model")
    source = "rak-tecel-only" if provider == "prizrak" else "rak-zont-only"
    object_id = source.replace("-", "_")
    assert start(admin, "rak_car")["type"] == "create_entry"
    source_path = f"/api/states/sensor.rak_car_{object_id}_remote_start_phase"
    for _ in range(60):
        try:
            expect("GET", source_path, 200, token=admin)
            break
        except AssertionError:
            time.sleep(0.5)
    else:
        raise AssertionError("Native fixture source did not load")
    previous = {entry["entry_id"] for entry in loaded(admin, "rak_ha")}
    flow = start(admin, "rak_ha")
    choice = next(row for row in selection(flow) if row["label"] == source + " · RAK Car Integration")
    assert submit(admin, flow, {"vehicle": choice["value"], "external_url": ""})["type"] == "create_entry"
    deadline = time.monotonic() + 30
    while True:
        candidates = [entry for entry in loaded(admin, "rak_ha") if entry["entry_id"] not in previous]
        if len(candidates) == 1:
            break
        assert time.monotonic() < deadline, "Native fixture gateway binding did not load"
        time.sleep(0.5)
    native_entry = candidates[0]["entry_id"]
    form = menu(admin, native_entry, "pair")
    native_qr = json.loads(next(f for f in form["data_schema"] if f["name"] == "qr")["selector"]["qr_code"]["data"])
    paired = run("rak_car_pair", qr=encoded(native_qr))
    assert submit(admin, form, {"code": paired["code"]}, OPTIONS)["reason"] == "pairing_complete"
    phone = submit(admin, menu(admin, native_entry, "phones"), {"client": paired["client_id"]}, OPTIONS)
    assert submit(admin, phone, {"permissions": ["vehicle_read"], "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"

    def snapshot(stage, requested):
        # A newly read provider sample is already a few seconds old when both clocks
        # and transports see it. Use both actual lab clocks, not host-now (which can
        # still be future-dated in the emulator). Keep a narrow bounded setup clock skew.
        guest_raw = subprocess.check_output(["adb", "shell", "date", "+%s"], text=True, timeout=15).strip()
        guest_now = datetime.fromtimestamp(int(guest_raw), tz=timezone.utc)
        now = datetime.now(timezone.utc)
        skew = (now - guest_now).total_seconds()
        assert abs(skew) <= 15, f"Disposable HA/Android clock skew {skew:.1f}s"
        print(f"Native lab {provider}/{stage} host minus emulator ~{skew:.1f}s", flush=True)
        if stage == "future":
            sample_at = max(now, guest_now) + timedelta(seconds=30)
        else:
            sample_at = min(now, guest_now) - timedelta(seconds=130 if stage == "stale" else 3)
        stamp = sample_at.isoformat()
        if tecel is not None:
            raw = {"off": "EnabledNormalStop", "starting": "EnabledStarting", "on": "EnabledStarted"}[requested]
            assert tecel.observe(raw, now, now, time.monotonic()), "Exact Car rejected a current native Tecel sample"
            phase, session = tecel.phase, {"off": False, "on": True}.get(tecel.phase)
            state = {"engine_running": phase == "on", "ignition_switch": "EngineOn" if phase != "off" else "EngineOff"}
        else:
            raw = {"off": "disabled", "starting": "enabling", "on": "enabled"}[requested]
            # Model a 520-second offer that is never in the future of either
            # lab clock; Android still validates an exact upstream deadline.
            deadline_at = min(now, guest_now)
            auto = {"available": stage != "disabled", "state": raw,
                    "current_mode": {"engine": requested != "off"}, "until": int(deadline_at.timestamp())+520}
            if stage == "blocked":
                auto["configuration"] = {"engine": False}
            state = zont.zont_state({"io": {"auto-ignition": auto, "engine-state": requested == "on",
                                           "ignition-state": requested != "off"}}, True)
            phase, session = state.get("remote_start_phase"), state.get("remote_start")
        if stage == "conflict":
            session = False  # Intentional negative cross-field injection, not a provider payload.
        fields = [
            ("sensor", "remote_start_phase", phase or "unknown"),
            ("binary_sensor", "remote_start", "on" if session is True else "off" if session is False else "unknown"),
            ("binary_sensor", "engine_running", "on" if state["engine_running"] else "off"),
            ("binary_sensor", "ignition", "on" if state.get("ignition_switch") == "EngineOn" else "off"),
            ("sensor", "rpm", "1200" if phase == "on" else "0"),
        ]
        if tecel is not None:
            fields.append(("sensor", "remote_start_remaining_minutes", "19" if phase == "on" else "unknown"))
        else:
            until = state.get("remote_start_until")
            fields.extend([
                ("sensor", "remote_start_until", until.isoformat() if until else "unknown"),
                ("sensor", "remote_start_readiness", state.get("remote_start_readiness", "unknown")),
                ("sensor", "remote_start_reason", state.get("remote_start_reason", "unknown")),
            ])
        for domain, key, value in fields:
            if stage == "empty_physics" and key in ("engine_running", "rpm"):
                value = "unknown"
            path = f"/api/states/{domain}.rak_car_{object_id}_{key}"
            row = expect("GET", path, 200, token=admin)
            expect("POST", path, 200, token=admin, body={
                "state": value, "attributes": {**row["attributes"], "quality": "unverified",
                                               "last_known": False, "field_observed_at": stamp,
                                               "vehicle_measured_at": stamp if key in ("engine_running", "ignition", "rpm")
                                               and value not in ("unknown", "unavailable") else None},
            })
        run("native_phase_state", provider=provider, phase_stage=stage)

    snapshot("off", "off")
    if provider == "prizrak" and os.environ["RAK_SERVER_VERSION"] in ("2.0.17", "26.12.25.1", "26.12.30.1"):
        widget_id = int(run("bind_widget_wake_fixture")["widget_id"])
        assert widget_id > 0
        expect("POST", "/api/states/sensor.rak_lab_widget_wake_enabled", 201, token=admin, body={"state":"on"})
        run("widget_wake_cycle", widget_id=widget_id)
        expected = {**counts, "rak-tecel-only:widget_wake": counts.get("rak-tecel-only:widget_wake",0)+3}
        deadline = time.monotonic()+30
        while time.monotonic()<deadline and read_press_counts(os.environ["RAK_SYNTHETIC_PRESS_LOG"])!=expected:
            time.sleep(.2)
        assert_press_counts(expected, "widget_auto_and_two_manual_wakes")
        counts.update(expected)
        expect("POST", "/api/states/sensor.rak_lab_widget_wake_enabled", 200, token=admin, body={"state":"off"})
        run("delete_widget_wake_fixture", widget_id=widget_id)
    if provider == "zont":
        snapshot("blocked", "off")
        snapshot("disabled", "off")
    snapshot("starting", "starting")
    snapshot("on", "on")
    snapshot("conflict", "on")
    snapshot("stale", "on")
    snapshot("future", "on")
    if provider == "prizrak":
        # Native lab fixture may prepare this offer, but its send callback
        # deliberately raises if any test ever executes it.
        phone = submit(admin, menu(admin, native_entry, "phones"), {"client": paired["client_id"]}, OPTIONS)
        assert submit(admin, phone, {"permissions": ["vehicle_read", "command_start"], "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
        snapshot("empty_physics", "off")
        snapshot("recovery_offer", "off")
        if os.environ["RAK_SERVER_VERSION"] in ("2.0.9", "2.0.10", "2.0.11", "2.0.12", "2.0.13", "2.0.14", "2.0.15", "2.0.16", "2.0.17", "26.12.25.1", "26.12.30.1"):
            snapshot("native_cached_offer", "off")
            phone = submit(admin, menu(admin, native_entry, "phones"), {"client": paired["client_id"]}, OPTIONS)
            assert submit(admin, phone, {"permissions": ["vehicle_read", "command_stop"], "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
            snapshot("native_cached_stop_offer", "on")
    assert_press_counts(counts, "native_phase_" + provider)


def main():
    global local_origin, alternate_origin, unavailable_origin, changed_ip_origin
    server = os.environ["RAK_SERVER_VERSION"]
    assert server in ("2.0.10", "2.0.11", "2.0.12", "2.0.13", "2.0.14", "2.0.15", "2.0.16", "2.0.17", "26.12.25.1", "26.12.30.1", "2.0.9", "2.0.8", "2.0.7", "2.0.6", "2.0.6rc1", "2.0.5", "2.0.4", "2.0.4rc5", "2.0.4rc6", "2.0.4rc7"), "Unexpected gateway version for Android compatibility matrix"
    assert (os.environ.get("RAK_EXTRA_ACTION_CANDIDATE") == "1") == (server in ("2.0.10", "2.0.11", "2.0.12", "2.0.13", "2.0.14", "2.0.15", "2.0.16", "2.0.17", "26.12.25.1", "26.12.30.1", "2.0.9", "2.0.8", "2.0.7", "2.0.6", "2.0.6rc1", "2.0.5", "2.0.4", "2.0.4rc6", "2.0.4rc7"))
    # Ledger must be newly created and empty before any synthetic operation.
    assert_press_counts({}, "initial")
    # A real installed widget before a profile exists cannot enqueue a provider read.
    widget_id = int(run("bind_widget_fixture")["widget_id"])
    assert widget_id > 0, "No system AppWidget ID allocated"
    # await_startup explicitly refuses an already-onboarded HA.
    await_startup()
    admin = create_owner()["access_token"]
    assert expect("GET", "/api/config", 200, token=admin)["version"] == "2026.12.0"
    assert start(admin, "prizrak")["type"] == "create_entry"
    loaded(admin, "prizrak")
    flow = start(admin, "rak_ha")
    choices = selection(flow)
    # rc2 explicitly disambiguates supported source domains; never select by position.
    suffix = " · Prizrak Monitoring"
    expected_labels = {"synthetic-a" + suffix, "synthetic-b" + suffix}
    assert len(choices) == 2 and {row["label"] for row in choices} == expected_labels, "Unexpected synthetic source choices"
    selected = next(row for row in choices if row["label"] == "synthetic-a" + suffix)
    assert submit(admin, flow, {"vehicle": selected["value"], "external_url": ""})["type"] == "create_entry"
    entry = loaded(admin, "rak_ha")[0]["entry_id"]
    pair = menu(admin, entry, "pair")
    permissions = ["vehicle_read", "vehicle_history", "vehicle_location", "vehicle_events", "command_start",
                   "scenario_read", "scenario_create", "scenario_delete", "scenario_control"]
    form = pair
    qr = json.loads(next(f for f in form["data_schema"] if f["name"] == "qr")["selector"]["qr_code"]["data"])
    assert qr["pairing_version"] == 2 and qr["external_url"] == ""
    local_origin = qr["local_url"]
    origin = urlsplit(local_origin)
    host = ip_address(origin.hostname)
    assert origin.scheme == "https" and origin.port and host.version == 4 and host.is_private and not host.is_loopback and not host.is_link_local
    # The Android emulator must actually reach the listener at this non-loopback IPv4.
    # The alternate route is a TCP passthrough on the same host/IP, with a different port.
    folder = Path(os.environ["RUNNER_TEMP"]) / "rak-route"
    (folder / "local-origin").write_text(local_origin)
    for _ in range(30):
        if (folder / "alternate-port").is_file():
            break
        time.sleep(1)
    alternate_origin = f"https://{host}:{int((folder / 'alternate-port').read_text())}"
    with socket.socket() as sock:
        sock.bind((str(host), 0))
        unavailable_origin = f"https://{host}:{sock.getsockname()[1]}"
    print("Confirmed non-loopback IPv4 fixture selected (no adb reverse on local listener)", flush=True)
    # Supplemental IP change to the listener's certified loopback SAN. Primary real IPv4 test remains mandatory.
    subprocess.run(['adb', 'reverse', 'tcp:18451', f'tcp:{origin.port}'], check=True, capture_output=True)
    changed_ip_origin = 'https://127.0.0.1:18451'
    verify_external_proxy(folder, qr['server_id'])
    confirm_http_configuration(admin)
    verify_external_proxy(folder, qr['server_id'])
    wrong = ec.generate_private_key(ec.SECP256R1()).public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    run("diagnostics")
    run("reject_old_qr", qr=encoded({**qr, "pairing_version": 1}))
    run("wrong_pin", qr=encoded({**qr, "server_public_key": base64.urlsafe_b64encode(wrong).decode().rstrip("=")}))
    run("wrong_server", qr=encoded({**qr, "server_id": str(uuid4())}))
    proof = run("pair", qr=encoded(qr))
    run("approval_ui", code=proof["code"])
    run("before_approval")
    assert submit(admin, form, {"code": proof["code"]}, OPTIONS)["reason"] == "pairing_complete"
    phone = submit(admin, menu(admin, entry, "phones"), {"client": proof["client_id"]}, OPTIONS)
    assert submit(admin, phone, {"permissions": permissions, "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
    run("sensor_types")
    if os.environ.get("RAK_ZONT_WIRE_REQUIRED") == "1" and server in ("2.0.13", "2.0.14", "2.0.15", "2.0.16", "2.0.17", "26.12.25.1", "26.12.30.1"):
        fix = os.environ.get("RAK_ZONT_WIRE_FIXTURE", "")
        assert 0 < len(fix) < 12000 and all(c.isascii() and (c.isalnum() or c in "=+/") for c in fix)
        run("zont_gps_bridge", fixture=fix)
    run("read", speed=0)
    run("sensor_contract", server=server)
    run("schema_mode")
    # Separate the earlier pairing/read suite from the gateway per-peer 24/minute admission window.
    time.sleep(61)
    await_ha_ready(admin)
    migration_qr = json.loads(next(f for f in menu(admin, entry, "pair")["data_schema"] if f["name"] == "qr")["selector"]["qr_code"]["data"])
    run("migrate_profile", qr=encoded(migration_qr))
    await_ha_ready(admin)
    run("routes_prepare")
    # Two anonymous probes per selected connection: keep the disposable fixture
    # within the unchanged server admission window, without relaxing real limits.
    time.sleep(61)
    await_ha_ready(admin)
    run("routes_external")
    run("routes_restore")
    # Address checks now validate both origins. Separate the remaining suite from route admission.
    time.sleep(61)
    await_ha_ready(admin)
    # Re-observe the stopped engine in the isolated native legacy fixture.
    # Earlier pairing intentionally spans admission windows; a cached 0 RPM must not enable Start.
    from datetime import datetime, timezone
    for fixture_path in ("/api/states/sensor.synthetic_a_rpm", "/api/states/binary_sensor.synthetic_a_connection"):
        synthetic = expect("GET", fixture_path, 200, token=admin)
        expect("POST", fixture_path, 200, token=admin, body={
            "state": synthetic["state"], "attributes": {**synthetic["attributes"],
            "synthetic_observation": datetime.now(timezone.utc).isoformat()},
        })
    run("presentation", widget_id=widget_id)
    assert_press_counts({}, "presentation")
    # UI probes can leave asynchronous session cleanup in progress. Drain only the
    # disposable target and wait a full gateway admission window, never retry commands.
    subprocess.run(["adb", "shell", "am", "force-stop", "ru.rak.ha"], check=True)
    time.sleep(61)
    await_ha_ready(admin)
    verify_external_proxy(folder, qr["server_id"])
    run("command")
    assert_press_counts({"synthetic-a:autolaunch_on": 1}, "command")
    # HA accepts the second explicit synthetic command, but the external proxy loses its successful response.
    await_ha_ready(admin)
    verify_external_proxy(folder, qr["server_id"])
    (folder / "uncertain-mode").touch()
    try:
        run("uncertain_command")
    finally:
        (folder / "uncertain-mode").unlink(missing_ok=True)
    assert (folder / "uncertain-attempts").read_text() == "1", "POST was retried"
    counts = {"synthetic-a:autolaunch_on": 2}
    assert_press_counts(counts, "uncertain_command")
    run("scenarios")
    assert_press_counts(counts, "scenarios")
    # Inspect the actual disabled HA automation created from Android's stop spec.
    # User OR must be separate from the mandatory server-side AND; no autonomous
    # grant or actual trigger is issued by this disposable test.
    # Grant stop only for the dynamic stop rule; never grant autonomous execution.
    phone = submit(admin, menu(admin, entry, "phones"), {"client": proof["client_id"]}, OPTIONS)
    assert submit(admin, phone, {"permissions": permissions + ["command_stop"], "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
    seed = run("native_stop_seed")
    scenario_id = seed["scenario_id"]
    assert str(UUID(scenario_id)) == scenario_id
    path = "/api/config/automation/config/rak_ha_" + scenario_id
    native = expect("GET", path, 200, token=admin)
    assert native["actions"][0]["data"]["operation"] == "stop"
    mandatory, user_conditions = native["conditions"]
    assert mandatory["condition"] == "and" and user_conditions["condition"] == "or"
    rpm, lock, guard, speed = mandatory["conditions"]
    assert rpm["condition"] == "numeric_state" and rpm["above"] == 0
    assert rpm["entity_id"] == "sensor.synthetic_a_rpm"
    assert lock["condition"] == "state" and lock["state"] == "off"
    assert lock["entity_id"] == "binary_sensor.synthetic_a_central_lock"
    assert guard["condition"] == "state" and guard["state"] == "on"
    assert guard["entity_id"] == "binary_sensor.synthetic_a_guard"
    assert speed["condition"] == "template" and "sensor.synthetic_a_speed" in speed["value_template"]
    assert "float(default=none) == 0" in speed["value_template"]
    # Modify only ordinary editable fields through the actual HA admin path.
    # Android must re-read the server's edit without maintaining its own rules.
    native["alias"] = "Synthetic HA edit"
    native["triggers"][0]["at"] = "13:45:00"
    native.pop("initial_state", None)
    expect("POST", path, 200, token=admin, body=native)
    run("native_stop_edited", scenario_id=scenario_id)
    assert_press_counts(counts, "native_stop_edited")
    phones = menu(admin, entry, "phones")
    phone = submit(admin, phones, {"client": proof["client_id"]}, OPTIONS)
    restricted = [p for p in permissions if p not in ("vehicle_location", "vehicle_events")]
    assert submit(admin, phone, {"permissions": restricted, "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
    run("restricted_presentation")
    assert_press_counts(counts, "restricted_presentation")
    # The unmodified HA gateway permits only 24 connection starts per peer per 60 seconds.
    # The preceding suite already consumes most of that budget. Separate the
    # additional dynamic suite by a complete admission window; no retries, no
    # server patch, no change to the client or the assertions.
    subprocess.run(["adb", "shell", "am", "force-stop", "ru.rak.ha"], check=True)
    print("Isolated dynamic suite: separate gateway admission window", flush=True)
    time.sleep(61)
    await_ha_ready(admin)
    assert_press_counts(counts, "before_dynamic")
    run("dynamic_restricted")
    assert_press_counts(counts, "dynamic_restricted")
    phone = submit(admin, menu(admin, entry, "phones"), {"client": proof["client_id"]}, OPTIONS)
    full = permissions + ["command_guard_on", "command_guard_off", "command_stop"]
    assert submit(admin, phone, {"permissions": full, "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
    run("dynamic_wire")
    assert_press_counts(counts, "dynamic_wire")
    run("dynamic_ui")
    assert_press_counts(counts, "dynamic_ui")
    phones = menu(admin, entry, "phones")
    phone = submit(admin, phones, {"client": proof["client_id"]}, OPTIONS)
    assert submit(admin, phone, {"permissions": [], "revoke": True, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
    run("revoked")
    assert_press_counts(counts, "revoked")
    # Separate read-only RAK Car end-to-end pass. No real cloud, commands or autonomous grant.
    subprocess.run(["adb", "shell", "am", "force-stop", "ru.rak.ha"], check=True)
    time.sleep(61)
    await_ha_ready(admin)
    assert start(admin, "rak_car")["type"] == "create_entry"
    loaded(admin, "rak_car")
    flow = start(admin, "rak_ha")
    choice = next(row for row in selection(flow) if row["label"] == "rak-only · RAK Car Integration")
    assert submit(admin, flow, {"vehicle": choice["value"], "external_url": ""})["type"] == "create_entry"
    for _ in range(60):
        car_entries = [e for e in loaded(admin, "rak_ha") if e["entry_id"] != entry]
        if car_entries:
            entry_car = car_entries[0]["entry_id"]
            break
        time.sleep(0.5)
    else:
        raise AssertionError("RAK Car gateway entry did not load")
    form_car = menu(admin, entry_car, "pair")
    qr_car = json.loads(next(f for f in form_car["data_schema"] if f["name"] == "qr")["selector"]["qr_code"]["data"])
    proof_car = run("rak_car_pair", qr=encoded(qr_car))
    assert submit(admin, form_car, {"code": proof_car["code"]}, OPTIONS)["reason"] == "pairing_complete"
    phone_car = submit(admin, menu(admin, entry_car, "phones"), {"client": proof_car["client_id"]}, OPTIONS)
    assert submit(admin, phone_car, {"permissions": ["vehicle_read", "vehicle_location"], "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
    from datetime import datetime, timedelta, timezone
    # Refresh the synthetic per-field timestamps just before reading; never age by HA poll time.
    for domain, key in (("sensor", "battery_voltage"), ("sensor", "future_metric"), ("sensor", "speed"), ("sensor", "rpm"), ("binary_sensor", "connection")):
        fixture_path = f"/api/states/{domain}.rak_car_rak_only_{key}"
        row = expect("GET", fixture_path, 200, token=admin)
        expect("POST", fixture_path, 200, token=admin, body={"state": row["state"], "attributes": {**row["attributes"], "quality": "unverified", "last_known": False, "field_observed_at": datetime.now(timezone.utc).isoformat()}})
    before_refresh = ws_call(admin, type="rak_ha_foundation_lab/press_counts")["result"]
    run("rak_car_fresh", server=server)
    after_refresh = ws_call(admin, type="rak_ha_foundation_lab/press_counts")["result"]
    if server in ("2.0.7", "2.0.8", "2.0.9", "2.0.10", "2.0.11", "2.0.12", "2.0.13", "2.0.14", "2.0.15", "2.0.16", "2.0.17", "26.12.25.1", "26.12.30.1"):
        assert after_refresh == {**before_refresh, "rak-only:telemetry_refresh": before_refresh.get("rak-only:telemetry_refresh", 0) + 2}, ("expected cold + explicit provider reads, no repeat", before_refresh, after_refresh)
    else:
        assert after_refresh == before_refresh, "legacy Gateway received a provider refresh"
    subprocess.run(["adb", "shell", "am", "force-stop", "ru.rak.ha"], check=True)
    # Simulate a long parked car and aged connection/command fields.
    for domain, key in (("sensor", "battery_voltage"), ("sensor", "future_metric"), ("sensor", "speed"), ("sensor", "rpm"), ("binary_sensor", "connection"), ("binary_sensor", "guard")):
        path = f"/api/states/{domain}.rak_car_rak_only_{key}"
        old = expect("GET", path, 200, token=admin)
        expect("POST", path, 200, token=admin, body={"state": old["state"], "attributes": {**old["attributes"], "quality": "stale", "last_known": True, "field_observed_at": (datetime.now(timezone.utc)-timedelta(hours=24)).isoformat()}})
    run("rak_car_stale", server=server)
    assert_press_counts(counts, "rak_car_read_only")
    if os.environ.get("RAK_EXTRA_ACTION_CANDIDATE") == "1":
        phone_car = submit(admin, menu(admin, entry_car, "phones"), {"client": proof_car["client_id"]}, OPTIONS)
        assert submit(admin, phone_car, {"permissions": ["vehicle_read", "command_autolaunch_extend", "command_trunk_open"], "revoke": False, "confirm": True}, OPTIONS)["reason"] == "phone_saved"
        before_extra = ws_call(admin, type="rak_ha_foundation_lab/press_counts")["result"]
        run("rak_car_extra")
        after_extra = ws_call(admin, type="rak_ha_foundation_lab/press_counts")["result"]
        assert after_extra == {**before_extra, "rak-only:trunk_open": 1}
        assert_press_counts(counts, "rak_car_extra_bound_source_only")
    if server in ("2.0.8", "2.0.9", "2.0.10", "2.0.11", "2.0.12", "2.0.13", "2.0.14", "2.0.15", "2.0.16", "2.0.17", "26.12.25.1", "26.12.30.1"):
        subprocess.run(["adb", "shell", "am", "force-stop", "ru.rak.ha"], check=True)
        time.sleep(61)
        await_ha_ready(admin)
        exercise_native_phase(admin, counts, "prizrak", widget_id)
        # A separate admission window and pairing ensure no source/vehicle mixing.
        time.sleep(61)
        await_ha_ready(admin)
        exercise_native_phase(admin, counts, "zont", widget_id)


if __name__ == "__main__":
    main()
