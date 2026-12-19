#!/usr/bin/env python3
"""The StarLine diagnostic never adds a request or becomes command evidence."""
from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/ru/rak/ha"
api = (src / "DirectCloudApi.java").read_text()
ui = (src / "StarLineTimerDiagnostics.java").read_text()
cloud = (src / "CloudScreen.java").read_text()
payload = (src / "StarLineTimerSnapshot.java").read_text()
method = api.split(" void updateStarlineObd(", 1)[1].split("\n void updateZontVoltage(", 1)[0]
assert len(re.findall(r"\bv3/device/", method)) == 1
assert "nextStarlineObd=elapsed+600000" in method
assert "starLineTimerSample(response,id)" in method and "DirectCloudModel.starlineObd(response,id" in method
assert "v.starLineTimer=starlineTimerCache.get(id)" in method and "starlineTimerCache.keySet().retainAll(candidates)" in method
assert 'device.equals(DirectCloudModel.id(data.opt("device_id")))' in api
for forbidden in (".refresh(", ".read(", ".send(", ".command(", ".request(", "addPreferences", ".prefs.edit(", ".getMessage(", "Log."):
    assert forbidden not in ui, forbidden
for sensitive in ("cipher", "credential", "account", "position", "device_id", "token", "longitude", "latitude"):
    assert sensitive not in payload, sensitive
assert "DirectCloudApi.cooldown(DirectCloudModel.STARLINE)>0" in ui
assert "session.current()" in ui and "c.blocked" in ui
assert '"starline".equals(OnlineSettings.source(c.p))' in ui
assert "SecureStorage.deviceLocked(c.a)" in ui
assert "void detach(){resetWaitingVisual();closeStarLineTimer();" in cloud
assert "void pause(){resetWaitingVisual();closeStarLineTimer();" in cloud
assert "void disconnect(String m){closeStarLineTimer();" in cloud
assert "IS_SENSITIVE" in ui
print("PASS: direct StarLine only; no new requests; explicit lifecycle and sanitized copy")
