"""Focused source contracts; device geometry and recovery UI are exercised by Android probes."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/ru/rak/ha"

def source(name):
    return (JAVA / (name + ".java")).read_text()

class AndroidUxAuditContract(unittest.TestCase):
    def test_nav_grows_for_large_text_and_checks_actual_surface(self):
        nav = source("NavIsland")
        self.assertIn("AppPalette.statusSurface(MainActivity.PANEL,MainActivity.ACCENT", nav)
        self.assertIn("minimumItemHeight", nav)
        pane = source("NavigationPane")
        self.assertIn("navigation.preferredHeight()", pane)
        self.assertIn("navigation.preferredRailHeight()", pane)
        self.assertIn("owner.wide()&&height>=railHeight", pane)
        self.assertIn("navigation.setRail(rail)", pane)

    def test_header_adapts_without_removing_vehicle_actions(self):
        main = source("MainActivity")
        self.assertIn("layoutVehicleHeader", main)
        self.assertIn("getConfiguration().fontScale", main)
        for action in ("serviceButton", "scenarioButton", "extraActionsButton"):
            self.assertIn("titleActions.addView(" + action, main)

    def test_connection_recovery_uses_existing_read_only_and_settings_paths(self):
        cloud = source("CloudScreen")
        recovery = cloud.split("void showConnectionRecovery()", 1)[-1].split("\n void ", 1)[0]
        self.assertIn("Восстановить связь", cloud)
        self.assertIn("manualUpdate()", recovery)
        self.assertIn("OnlineSettings.show(a)", recovery)
        self.assertNotIn("invoke(", recovery)

    def test_empty_dashboard_does_not_rebuild_and_waiting_tint_is_checked(self):
        cloud = source("CloudScreen")
        self.assertNotIn("equals(dashboardLayout)&&!ss.isEmpty()", cloud)
        self.assertIn("append(ss.isEmpty()&&ready)", cloud)
        self.assertIn("AppPalette.statusSurface(MainActivity.PANEL,MainActivity.ACCENT,12)", cloud)

    def test_state_only_ha_cycle_has_one_complete_ui_projection(self):
        dashboard = source("RakDashboard")
        self.assertIn("if(stateAllowed)post(caps,state,locationAllowed?cachedLocation:new JSONObject(),"
                      "stateReply,s.external(),!locationAllowed);", dashboard)
        self.assertIn("if(!stateAllowed||locationAllowed)post(caps,state,location,stateReply,s.external(),true);",
                      dashboard)

    def test_stale_widget_tap_during_read_explains_and_never_retries(self):
        widget = source("WidgetActionActivity")
        self.assertIn("if(reading()){readBusy();return;}", widget)
        busy = widget.split("void readBusy(){",1)[1].split("\n",1)[0]
        self.assertIn("Дождитесь окончания и нажмите ещё раз",busy)
        self.assertIn("finish();",busy)
        self.assertNotIn("dispatch(",busy)

if __name__ == "__main__":
    unittest.main()
