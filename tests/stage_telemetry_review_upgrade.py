"""Stage the exact Actions-only 5.4.5-rc.1 for signed upgrade verification."""
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import zipfile

REPO = "kirik2606/RAK-HA"
REVIEW = "5.4.5-rc.1"
BRANCH = "rc/" + REVIEW
REF = "dbf1fbc69c2128801ac15848763714eaf1e01bc8"
RUN_ID = 50391158310
ARTIFACT_ID = 17270384181
ARTIFACT_NAME = "rak-signed-telemetry-review-" + REVIEW
WRAPPER_SHA = "775bea1f2a601711d7653e9bdbd4a4fce3129c111ccea1c9f786e7f73fe7e474"
APK_SHA = "c28e8545ab52e0fa32d6766cb400a8bd7db7f8e45c32fe9b580b3dcb31180c26"
ARTIFACT_SIZE = 3891065
APK = f"RAK-HA-v{REVIEW}.apk"


def gh(path):
    return subprocess.check_output(["gh", "api", f"repos/{REPO}/{path}"])


def check_run_and_artifact(run, artifact):
    if (run.get("id"), run.get("head_branch"), run.get("head_sha"), run.get("conclusion")) != (
        RUN_ID, BRANCH, REF, "success"
    ):
        raise ValueError("Wrong or unsuccessful signed review run")
    if (artifact.get("id"), artifact.get("name"), artifact.get("expired"),
        artifact.get("digest"), artifact.get("size_in_bytes")) != (
        ARTIFACT_ID, ARTIFACT_NAME, False, f"sha256:{WRAPPER_SHA}", ARTIFACT_SIZE
    ):
        raise ValueError("Wrong, changed or unavailable signed review artifact")
    meta = artifact.get("workflow_run", {})
    if (meta.get("id"), meta.get("head_sha"), meta.get("head_branch")) != (RUN_ID, REF, BRANCH):
        raise ValueError("Artifact is not from the exact signed review")


def extract_apk(wrapper, wrapper_sha=WRAPPER_SHA, apk_sha=APK_SHA):
    if hashlib.sha256(wrapper).hexdigest() != wrapper_sha:
        raise ValueError("Signed review wrapper checksum mismatch")
    with zipfile.ZipFile(io.BytesIO(wrapper)) as archive:
        if archive.namelist().count(APK) != 1:
            raise ValueError("Expected exactly one review APK")
        apk = archive.read(APK)
    if hashlib.sha256(apk).hexdigest() != apk_sha:
        raise ValueError("Signed review APK checksum mismatch")
    return apk


def stage(directory):
    if os.environ.get("GITHUB_REPOSITORY") != REPO or os.environ.get("GITHUB_REF") != "refs/heads/rc/5.4.5":
        raise ValueError("Review artifact is staged only on the exact stable release branch")
    run = json.loads(gh(f"actions/runs/{RUN_ID}"))
    artifact = json.loads(gh(f"actions/artifacts/{ARTIFACT_ID}"))
    check_run_and_artifact(run, artifact)
    wrapper = gh(f"actions/artifacts/{ARTIFACT_ID}/zip")
    if len(wrapper) != ARTIFACT_SIZE:
        raise ValueError("Signed review wrapper size mismatch")
    target = directory / f"previous-{REVIEW}.apk"
    target.write_bytes(extract_apk(wrapper))
    (directory / f"previous-{REVIEW}.sha256").write_text(f"{APK_SHA}  {target.name}\n")
    print(f"Verified the signed review artifact for the {REVIEW} upgrade baseline")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Expected upgrade staging directory")
    stage(Path(sys.argv[1]))
