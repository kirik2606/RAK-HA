import copy
import json
from pathlib import Path
import unittest
from ci_release_scope import APIS, gateway_matrix

ROOT = Path(__file__).resolve().parents[1]
CURRENT = json.loads((ROOT / "COMPATIBILITY.json").read_text())["releases"]["5.4.22"]
PAIRS = {"2.0.7": "2.0.5", "2.0.8": "2.0.6", "2.0.9": "2.0.6", "2.0.10": "2.0.7",
         "2.0.11": "2.0.8", "2.0.12": "2.0.9", "2.0.13": "2.0.13", "2.0.14": "2.0.14"}
SELECTED = {"2.0.7", "2.0.13", "2.0.14"}


class ReleaseScopeChecks(unittest.TestCase):
    def test_exact_release_and_manual_matrices(self):
        old = {x["version"]: x["revision"] for x in CURRENT["integration"]}
        cars = {x["version"]: x["revision"] for x in CURRENT["rak_car"]}
        for mode, versions in (("release", SELECTED), ("historical", set(PAIRS))):
            matrix = gateway_matrix(CURRENT, mode)
            self.assertEqual(len(matrix), 4 * len(versions))
            self.assertEqual({(str(x["api"]), x["server"]) for x in matrix}, {(api, v) for api in APIS for v in versions})
            for row in matrix:
                self.assertEqual(row["revision"], old[row["server"]])
                self.assertEqual(row["car_version"], PAIRS[row["server"]])
                self.assertEqual(row["car_revision"], cars[row["car_version"]])
                self.assertTrue(row["extra_candidate"])
        self.assertEqual(len(gateway_matrix(CURRENT)), 12)
        self.assertEqual(len(gateway_matrix(CURRENT, "historical")), 32)

    def test_audit_successor_keeps_release_bounded_and_preserves_old_pair(self):
        releases = json.loads((ROOT / "COMPATIBILITY.json").read_text())["releases"]
        current = releases["5.4.23"]
        self.assertEqual(current["integration"][:-1], CURRENT["integration"])
        self.assertEqual(current["rak_car"][:-2], CURRENT["rak_car"])
        self.assertEqual(PAIRS["2.0.14"], "2.0.14")
        selected = gateway_matrix(current)
        self.assertEqual({(v["server"],v["car_version"]) for v in selected},
                         {("2.0.7","2.0.5"),("2.0.14","2.0.16"),("2.0.15","2.0.17")})
        self.assertEqual(len(selected), 12)
        self.assertEqual(len(gateway_matrix(current,"historical")), 36)
        successor = releases["5.4.24"]
        self.assertEqual(successor["integration"][:-1], current["integration"])
        self.assertEqual(successor["rak_car"][:-2], current["rak_car"])
        self.assertEqual({(v["server"],v["car_version"]) for v in gateway_matrix(successor)},
                         {("2.0.7","2.0.5"),("2.0.15","2.0.17"),("2.0.16","2.0.19")})
        self.assertEqual(len(gateway_matrix(successor)), 12)
        self.assertEqual(len(gateway_matrix(successor,"historical")), 40)
        wake = releases["5.4.25"]
        self.assertEqual(wake["integration"][:-1], successor["integration"])
        self.assertEqual(wake["rak_car"][:-1], successor["rak_car"])
        self.assertEqual({(v["server"],v["car_version"]) for v in gateway_matrix(wake)},
                         {("2.0.7","2.0.5"),("2.0.16","2.0.19"),("2.0.17","2.0.20")})
        self.assertEqual(len(gateway_matrix(wake)),12)
        self.assertEqual(len(gateway_matrix(wake,"historical")),44)

    def test_full_fixture_exercises_successor_in_every_modern_lane(self):
        import ast
        current = json.loads((ROOT / "COMPATIBILITY.json").read_text())["releases"]["5.4.25"]
        latest = current["stable_integration"]["version"]
        driver = ast.parse((ROOT / "tests/test_rak_api_android.py").read_text())
        modern = []
        for node in ast.walk(driver):
            if isinstance(node, ast.Tuple):
                values = {x.value for x in node.elts if isinstance(x, ast.Constant) and isinstance(x.value, str)}
                if "2.0.14" in values:
                    modern.append(values)
        self.assertEqual(len(modern), 6)  # admission, extra, cache offers, GPS, refresh, phase
        # These are explicit allowlists for synthetic test routes, not a way
        # of silently treating arbitrary future server versions as compatible.
        exact_versions={latest,"26.12.25.1","26.12.30.1"}
        for values in modern:
            self.assertTrue(exact_versions <= values)
        # Widget-wake integration is a separate single-version branch and
        # must not silently disappear in the calendar-version lane.
        wake=[n for n in ast.walk(driver) if isinstance(n,ast.If) and
              any(isinstance(c,ast.Constant) and c.value=="bind_widget_wake_fixture" for c in ast.walk(n))]
        self.assertTrue(any(exact_versions <= {c.value for c in ast.walk(n.test)
                            if isinstance(c,ast.Constant) and isinstance(c.value,str)} for n in wake))
        native = ROOT / "app/src/androidTest/java/ru/rak/ha"
        for filename, variable in (("RakSensorChecks.java", "expectedServer"), ("RakCarReadProbe.java", "server")):
            source = (native / filename).read_text()
            for v in exact_versions:
                self.assertIn(f'"{v}".equals({variable})', source)

    def test_store_upgrade_probe_matches_exact_candidate_and_predecessor(self):
        # Both invocations must pass the version AND code. The instrumented
        # comparison checks the installed package, not the command-line alone.
        source = (ROOT / "app/src/androidTestNoSms/java/ru/rak/ha/StoreIsolationProbe.java").read_text()
        smoke = (ROOT / "tests/store/device_smoke.sh").read_text()
        self.assertIn('expectedVersion.equals(p.versionName)', source)
        self.assertIn('String.valueOf(p.getLongVersionCode()).equals(expectedCode)', source)
        self.assertIn('expectedVersion != null', source)
        self.assertIn('args.getString("expectedVersion")', source)
        self.assertIn('args.getString("expectedCode")', source)
        self.assertIn('tests/store/smoke_metadata.py', smoke)
        self.assertIn('-e upgrade seed -e expectedVersion "$previous" -e expectedCode "$previous_code"', smoke)
        self.assertIn('-e expectedVersion "$candidate" -e expectedCode "$candidate_code"', smoke)
        self.assertIn('sha256sum -c', smoke)

    def test_calendar_pair_numeric_selection_and_legacy_history(self):
        altered=copy.deepcopy(CURRENT)
        for new in ("26.12.25.2", "26.12.25.10"):
            for key in ("integration","rak_car"):
                altered[key].append(dict(version=new,revision="a"*40))
            altered["release_verification"]["gateway_car_pairs"][new]=new
        altered["stable_integration"]=altered["integration"][-1]
        altered["release_verification"]["gateway_versions"]=["2.0.7","26.12.25.2","26.12.25.10"]
        matrix=gateway_matrix(altered)
        self.assertEqual(len(matrix),12)
        self.assertEqual([row["server"] for row in matrix[::4]],["26.12.25.10","26.12.25.2","2.0.7"])

    def test_fourth_gateway_or_removed_boundary_fails(self):
        for selection in (["2.0.7", "2.0.12", "2.0.13", "2.0.14"], ["2.0.13", "2.0.14"],
                          ["2.0.7", "2.0.12", "2.0.14"], ["2.0.7", "2.0.13", "2.0.13"]):
            altered = copy.deepcopy(CURRENT)
            altered["release_verification"]["gateway_versions"] = selection
            with self.assertRaises(ValueError):
                gateway_matrix(altered)

    def test_fail_closed_malformed_scope(self):
        mutations = [lambda x: x["release_verification"].update(max_gateway_versions=4),
                     lambda x: x["release_verification"].update(historical_audit="automatic"),
                     lambda x: x["release_verification"]["gateway_car_pairs"].pop("2.0.8"),
                     lambda x: x["release_verification"]["gateway_car_pairs"].update({"2.0.13": "9.9.9"}),
                     lambda x: x["integration"][0].update(revision="latest"),
                     lambda x: x["integration"].append(x["integration"][0]),
                     lambda x: x["stable_integration"].update(version="2.0.13"),
                     lambda x: x["android_api"].pop()]
        for change in mutations:
            altered = copy.deepcopy(CURRENT)
            change(altered)
            for mode in ("release", "historical"):
                with self.assertRaises(ValueError):
                    gateway_matrix(altered, mode)
        with self.assertRaises(ValueError):
            gateway_matrix(CURRENT, "all")

    def test_only_approved_manual_event_expands(self):
        workflow = (ROOT / ".github/workflows/data-consistency-verify-v5422.yml").read_text()
        self.assertIn("github.event_name == 'push' || (github.event_name == 'workflow_dispatch' && inputs.audit_historical == true)", workflow)
        self.assertIn("include: ${{ fromJSON(needs.exact-candidate.outputs.gateway_matrix) }}", workflow)
        self.assertIn('if [[ "$GITHUB_EVENT_NAME" == workflow_dispatch ]]; then', workflow)
        self.assertIn('test "$AUDIT_HISTORICAL" = true', workflow)
        self.assertIn("group: rak-data-consistency-v5422-${{ github.ref }}${{ github.event_name == 'workflow_dispatch' && '-historical' || '' }}", workflow)
        self.assertIn('mode=release', workflow)
        self.assertIn('mode=historical', workflow)
        self.assertIn('test "$GITHUB_EVENT_NAME" = push', workflow)
        self.assertIn("audit_historical:\n        description:", workflow)
        self.assertIn("type: boolean\n        default: false", workflow)
        self.assertNotIn("contents: write", workflow)
        self.assertNotIn("secrets.", workflow)


if __name__ == "__main__":
    unittest.main()
