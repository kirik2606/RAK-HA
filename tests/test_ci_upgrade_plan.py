import json
from pathlib import Path
import unittest

from ci_upgrade_plan import FULL_HISTORY, select_baselines


def entry(code, channel, previous=None):
    return {"version_code": code, "channel": channel, "previous_apk": previous,
            "apk_revision": "a" * 40}


def release(version, draft=False):
    return {"tag_name": "v" + version, "draft": draft, "prerelease": "-rc." in version,
            "assets": [{"name": f"RAK-HA-v{version}.apk", "digest": "sha256:" + "b" * 64}]}


class UpgradePlanChecks(unittest.TestCase):
    def setUp(self):
        self.registry = {"releases": {
            "5.3.0": entry(1, "stable"),
            "5.4.1": entry(2, "stable"),
            "5.4.2-rc.1": entry(3, "prerelease", "5.4.1"),
            "5.4.2-rc.14": entry(4, "prerelease", "5.4.2-rc.1"),
            "5.4.2-rc.19": entry(5, "prerelease", "5.4.2-rc.14"),
            "5.4.2-rc.20": entry(6, "prerelease", "5.4.2-rc.19"),
            "5.4.2": entry(7, "stable", "5.4.2-rc.20"),
        }}
        self.published = [release(v) for v in self.registry["releases"]]

    def versions(self, candidate, releases=None):
        return [r["version"] for r in select_baselines(
            self.registry, candidate, self.published if releases is None else releases)]

    def test_successor_can_pin_exact_public_apk_without_rewriting_history(self):
        registry = json.loads((Path(__file__).resolve().parents[1] / "COMPATIBILITY.json").read_text())
        r = registry["releases"]
        signed = "1ecedb227a47cae34ea07180084c13bf8af77953"
        baseline = [release("5.4.22")]
        self.assertEqual(select_baselines(registry, "5.4.23", baseline)[0]["revision"], signed)
        r["5.4.22"]["apk_revision"] = "b" * 40
        with self.assertRaises(ValueError):
            select_baselines(registry, "5.4.23", baseline)
        successor = select_baselines(registry, "5.4.24", [release("5.4.23")])
        self.assertEqual(successor[0]["revision"], "6f9a4a9dad5eaaab793117db3e7967ac994430bb")
        wake = select_baselines(registry, "5.4.25", [release("5.4.24")])
        self.assertEqual(wake[0]["revision"], "ae0201c48514947adf6be3ea980dca7c2dbfd52f")

    def test_calendar_candidate_and_signed_predecessor(self):
        last = "5.4.26"
        rows = {last:entry(166,"stable")}
        for code, new in enumerate(("26.12.25.1","26.12.25.2","26.12.25.10","27.01.01.1"),167):
            rows[new] = entry(code,"stable",last)
            selected = select_baselines({"releases":rows},new,[release(v) for v in rows])
            self.assertEqual([x["version"] for x in selected],[last])
            last = new

    def test_only_latest_stable_and_rc(self):
        self.assertEqual(self.versions("5.4.2-rc.20"), ["5.4.1", "5.4.2-rc.19"])
        self.assertEqual(self.versions("5.4.2-rc.19"), ["5.4.1", "5.4.2-rc.14"])

    def test_stable_release_uses_latest_stable_and_rc20(self):
        self.assertEqual(self.versions("5.4.2"), ["5.4.1", "5.4.2-rc.20"])

    def test_first_candidate_has_one_baseline(self):
        self.assertEqual(self.versions("5.4.2-rc.1"), ["5.4.1"])

    def test_draft_is_not_a_published_baseline(self):
        self.registry["releases"]["5.4.2-rc.20"]["previous_apk"] = "5.4.2-rc.14"
        published = [r for r in self.published if r["tag_name"] != "v5.4.2-rc.19"]
        published.append(release("5.4.2-rc.19", draft=True))
        self.assertEqual(self.versions("5.4.2-rc.20", published), ["5.4.1", "5.4.2-rc.14"])

    def test_fail_closed_on_stale_registry_or_unpinned_apk(self):
        self.registry["releases"]["5.4.2-rc.20"]["previous_apk"] = "5.4.2-rc.14"
        with self.assertRaises(ValueError):
            self.versions("5.4.2-rc.20")
        self.registry["releases"]["5.4.2-rc.20"]["previous_apk"] = "5.4.2-rc.19"
        del self.registry["releases"]["5.4.2-rc.19"]["apk_revision"]
        with self.assertRaises(ValueError):
            self.versions("5.4.2-rc.20")

    def test_fail_closed_on_invalid_digest(self):
        for r in self.published:
            if r["tag_name"] == "v5.4.2-rc.19":
                r["assets"][0]["digest"] = None
        with self.assertRaises(ValueError):
            self.versions("5.4.2-rc.20")

    def test_trimmed_real_stable_catalog(self):
        registry = json.loads((Path(__file__).resolve().parents[1] / "COMPATIBILITY.json").read_text())
        kept = ["5.4.18", "5.4.17", "5.4.16"]
        public = [release(v) for v in kept]
        # Private recovery drafts and the current version are not install baselines.
        public.append(release("5.4.15", draft=True))
        for candidate, previous in zip(kept, kept[1:]):
            plan = select_baselines(registry, candidate, public)
            self.assertEqual([r["version"] for r in plan], [previous])
            self.assertEqual(plan[0]["revision"], registry["releases"][previous]["apk_revision"])
        # A future synthetic candidate must still use the real signed .18 tag.
        registry["releases"]["5.4.19"] = entry(159, "stable", "5.4.18")
        forward = select_baselines(registry, "5.4.19", public)
        self.assertEqual([(r["version"], r["revision"]) for r in forward],
                         [("5.4.18", "c044215d33cc86ec4f9f6fa9a755549acb5eb2a2")])
        # Never pass an older version off as the promised migration path.
        with self.assertRaisesRegex(ValueError, "previous_apk"):
            select_baselines(registry, "5.4.18", [release("5.4.16")])
        with self.assertRaisesRegex(ValueError, "No previous public stable APK"):
            select_baselines(registry, "5.4.16", public)

    def test_stable_history_unchanged(self):
        self.assertEqual(FULL_HISTORY, ["5.4.2-rc.14", "5.4.1"])
        self.assertEqual(len(set(FULL_HISTORY)), len(FULL_HISTORY))


if __name__ == "__main__":
    unittest.main()
