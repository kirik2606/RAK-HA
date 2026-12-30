#!/usr/bin/env python3
"""Structural regression: presentation projections are written to a distinct cache key; command admission remains unchanged."""
from pathlib import Path
src=Path(__file__).resolve().parents[2]/'app/src/main/java/ru/rak/ha'
checks={
 'WidgetExternal.java':('putInt(WidgetPresence.PRESENTATION_AUTOSTART,displayStart).putInt("autostart_action",actual)', 'DirectCloudModel.widgetEngineAction('),
 'ProfileWidgetRead.java':('putInt(WidgetPresence.PRESENTATION_AUTOSTART,out.presentationAutostart).putInt("autostart_action",out.autostartAction)', 'out.autostartAction=DirectCloudModel.manualEngineAction(', 'out.autostartAction=RakApiVehicle.autostartAction(', 'DirectCloudModel.widgetEngineAction(', 'RakApiVehicle.widgetAutostartAction('),
 'WidgetTransport.java':('putInt(WidgetPresence.PRESENTATION_AUTOSTART,displayStart)', 'putInt("autostart_action",actual)', 'RakApiVehicle.widgetAutostartAction('),
 'CloudScreen.java':('int cachedEngine=widgetEngineCommand()', 'putInt(WidgetPresence.PRESENTATION_AUTOSTART,presentationStart)', 'putInt("autostart_action",cachedEngine)', 'RakApiVehicle.widgetAutostartAction('),
}
for name,patterns in checks.items():
 text=(src/name).read_text()
 for pattern in patterns:assert pattern in text,(name,pattern)
 for line in text.splitlines():
  if 'widgetEngineAction(' in line or 'widgetAutostartAction(' in line:assert 'preserveOnlyPresenceVeto(' in line,(name,line)
for path in src.glob('*.java'):
 text=path.read_text()
 if 'widgetEngineAction(' in text or 'widgetAutostartAction(' in text:
  assert path.name in checks or path.name in ('DirectCloudModel.java','RakApiVehicle.java'),path.name
 if 'PRESENTATION_AUTOSTART' in text:assert path.name in checks or path.name in ('VehicleWidgets.java','WidgetPresence.java'),path.name
assert 'HaVehicleLink.WidgetCacheAction widgetEngineAction' in (src/'DirectCloudModel.java').read_text()
assert 'HaVehicleLink.WidgetCacheAction widgetAutostartAction' in (src/'RakApiVehicle.java').read_text()
assert 'WidgetPresence.hasScopedLoss(c,presenceRoute)' in (src/'VehicleWidgets.java').read_text()
assert 'WidgetCacheAction.render(shownEngine,displayStart,presence)' in (src/'VehicleWidgets.java').read_text()
for name,exact in {'WidgetExternal.java':'DirectCloudModel.manualEngineAction(before','ProfileWidgetCommand.java':'RakApiVehicle.autostartAction(fields','WidgetCommand.java':'RakApiVehicle.autostartAction(before.fields','RakCommandJob.java':'RakApiVehicle.autostartAction(fields','DirectCloudApi.java':'DirectCloudModel.manualEngineAction(v,'}.items():
 text=(src/name).read_text();assert exact in text,(name,exact)
print('Five widget cache projection call sites write distinct presentation value; actual command preflight preserved: PASS')
