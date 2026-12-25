"""Choose published APK baselines without weakening signing or migration checks."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from release_versions import LEGACY, stable as stable_version

REPO = "kirik2606/RAK-HA"
FULL_HISTORY = ["5.4.2-rc.14", "5.4.1"]


REVISION = re.compile(r"[a-f0-9]{40}")
DIGEST = re.compile(r"sha256:[a-f0-9]{64}")


def upgrade_version(value):
    return stable_version(value) or bool(re.fullmatch(rf"{LEGACY}-rc\.[0-9]+", value))


def select_baselines(registry, candidate, published):
    releases = registry["releases"]
    current = releases[candidate]
    if current["channel"] not in {"prerelease", "stable"} or not upgrade_version(candidate):
        raise ValueError("Upgrade plan requires a registered release version")
    eligible = []
    for release in published:
        tag = release.get("tag_name", "")
        if release.get("draft") or not tag.startswith("v"):
            continue
        version = tag[1:]
        if not upgrade_version(version) or version not in releases:
            continue
        entry = releases[version]
        if entry["version_code"] >= current["version_code"]:
            continue
        channel = "prerelease" if release["prerelease"] else "stable"
        if entry["channel"] != channel:
            raise ValueError("Release channel differs from compatibility registry")
        eligible.append((version, entry, release))
    stable_candidates = [row for row in eligible if row[1]["channel"] == "stable"]
    if not stable_candidates:
        raise ValueError("No previous public stable APK; restore the required signed baseline before CI")
    stable = max(stable_candidates, key=lambda row: row[1]["version_code"])
    recent_rc = [
        row for row in eligible
        if row[1]["channel"] == "prerelease"
        and row[1]["version_code"] > stable[1]["version_code"]
    ]
    selected = [stable]
    if recent_rc:
        selected.append(max(recent_rc, key=lambda row: row[1]["version_code"]))
    if current["previous_apk"] != selected[-1][0]:
        raise ValueError("previous_apk must identify the latest published upgrade baseline")
    plan = []
    for version, entry, release in selected:
        revision = entry.get("apk_revision", "")
        # A successor may attest its exact predecessor without editing a historical release row.
        if version == current["previous_apk"] and "previous_apk_revision" in current:
            pinned = current["previous_apk_revision"]
            if revision and pinned != revision:
                raise ValueError(f"Conflicting predecessor revision for {version}")
            revision = pinned
        if not REVISION.fullmatch(revision):
            raise ValueError(f"Pin published APK tag revision for {version} in COMPATIBILITY.json")
        name = f"RAK-HA-v{version}.apk"
        assets = [asset for asset in release["assets"] if asset["name"] == name]
        if len(assets) != 1 or not DIGEST.fullmatch(assets[0].get("digest") or ""):
            raise ValueError(f"Missing or invalid published APK digest for {version}")
        plan.append({"version": version, "revision": revision, "digest": assets[0]["digest"]})
    return plan


def gh_json(*args):
    return json.loads(subprocess.check_output(["gh", "api", *args], text=True))


def plan():
    full = os.environ.get("RAK_PUBLISH") == "true"
    upgrade = os.environ.get("RAK_UPGRADE") == "true"
    mode = "full" if full else "none"
    versions, baselines = FULL_HISTORY, []
    if upgrade:
        if os.environ["GITHUB_REPOSITORY"] != REPO:
            raise ValueError("Unexpected release repository")
        gradle = Path("app/build.gradle").read_text()
        candidate = re.search(r"versionName '([^']+)'", gradle).group(1)
        pages = gh_json("--paginate", "--slurp", f"repos/{REPO}/releases?per_page=100")
        baselines = select_baselines(
            json.loads(Path("COMPATIBILITY.json").read_text()),
            candidate, [release for page in pages for release in page],
        )
        versions = [row["version"] for row in baselines]
        mode = "full" if full else "candidate"
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        for name, value in (("mode", mode), ("previous", json.dumps(versions)),
                            ("baselines", json.dumps(baselines))):
            out.write(f"{name}={value}\n")
    print(f"Upgrade matrix ({mode}): {', '.join(versions)}")


def stage(directory):
    if os.environ["GITHUB_REPOSITORY"] != REPO:
        raise ValueError("Unexpected release repository")
    baselines = json.loads(os.environ["RAK_UPGRADE_BASELINES"])
    if not 1 <= len(baselines) <= 2 or len({row["version"] for row in baselines}) != len(baselines):
        raise ValueError("Invalid candidate upgrade baseline count")
    for row in baselines:
        version, revision, digest = row["version"], row["revision"], row["digest"]
        if not upgrade_version(version) or not REVISION.fullmatch(revision) or not DIGEST.fullmatch(digest):
            raise ValueError("Invalid APK baseline")
        if gh_json(f"repos/{REPO}/commits/v{version}")["sha"] != revision:
            raise ValueError(f"Published tag revision changed: {version}")
        target = directory / f"previous-{version}.apk"
        url = f"https://github.com/{REPO}/releases/download/v{version}/RAK-HA-v{version}.apk"
        subprocess.run(["curl", "--fail", "--location", "--silent", "--show-error",
                        "--output", str(target), url], check=True)
        with target.open("rb") as apk:
            actual = hashlib.file_digest(apk, "sha256").hexdigest()
        if actual != digest.removeprefix("sha256:"):
            raise ValueError(f"Published APK digest mismatch: {version}")
        (directory / f"previous-{version}.sha256").write_text(f"{actual}  {target.name}\n")


if __name__ == "__main__":
    if sys.argv[1:] == ["plan"]:
        plan()
    elif len(sys.argv) == 3 and sys.argv[1] == "stage":
        stage(Path(sys.argv[2]))
    else:
        raise SystemExit("Expected plan or stage DIRECTORY")
