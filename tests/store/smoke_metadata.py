"""Resolve expected device-smoke identities from exact source and immutable predecessor metadata."""
import json
from pathlib import Path
import re
import subprocess
import sys
from release_pair import version_from_gradle


def metadata(candidate, previous, revision, digest, registry):
    name, code = version_from_gradle(candidate)
    old, old_code = version_from_gradle(previous)
    row = registry["releases"][name]
    if not (row["channel"] == "stable" and row["version_code"] == code
            and row["previous_apk"] == old and registry["releases"][old]["version_code"] == old_code
            and old_code < code and re.fullmatch(r"[a-f0-9]{40}", revision)
            and row["previous_apk_revision"] == revision and re.fullmatch(r"[a-f0-9]{64}", digest)
            and row["previous_apk_sha256"] == digest):
        raise ValueError("Exact source metadata for SE debug smoke differs from registered predecessor")
    return name, code, old, old_code, digest


if __name__ == "__main__":
    candidate, previous = map(Path, sys.argv[1:])
    registry = json.loads((candidate / "COMPATIBILITY.json").read_text())
    gradle = (candidate / "app/build.gradle").read_text()
    name, _ = version_from_gradle(gradle)
    revision = subprocess.check_output(["git","-C",str(previous),"rev-parse","HEAD"],text=True).strip()
    # Read Gradle metadata directly from the pinned git object, not mutable build outputs.
    old_gradle = subprocess.check_output(["git","-C",str(previous),"show",revision+":app/build.gradle"],text=True)
    print(*metadata(gradle,old_gradle,revision,registry["releases"][name]["previous_apk_sha256"],registry))
