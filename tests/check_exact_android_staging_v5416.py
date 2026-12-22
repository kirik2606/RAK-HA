#!/usr/bin/env python3
"""Read-only trust gate for the isolated v5.4.16 production-staging workflow."""
from collections import Counter
from datetime import datetime
from hashlib import sha256
from pathlib import Path
import argparse
import json
import os
import re
import subprocess

OWNER = "kirik2606"
REPO = OWNER + "/RAK-HA"
P = os.environ
APIS = ("29", "35", "36", "37.0")
SERVERS = ("2.0.7", "2.0.8", "2.0.9", "2.0.10", "2.0.11", "2.0.12")
COMMON = ("exact-candidate", "safety-and-lint", "history-secrets", "dependency-review")
TIME_FIELDS = ("created_at", "run_started_at", "updated_at")
JOB_FIELDS = (
    "id", "name", "run_id", "run_attempt", "head_sha", "head_branch", "workflow_name",
    "created_at", "started_at", "completed_at", "status", "conclusion", "steps",
)
HISTORICAL = {
    "sha": "6f1e20f8e4c0b818e548bda336a6a4a70264a246", "branch": "fix/ha-manual-refresh-inline-20261221",
    "run": 50891937269, "workflow_id": 462229507, "attempt": 1, "check_suite_id": 137501278197,
    "workflow_path": ".github/workflows/tecel-manual-start-verify-v5415.yml",
    "summary_clock": ("2026-12-21T20:28:38Z", "2026-12-21T20:28:38Z", "2026-12-21T21:09:06Z"),
    "attempt_clock": ("2026-12-21T20:28:38Z", "2026-12-21T20:28:38Z", "2026-12-21T21:09:06Z"),
    "job_proof_sha256": "c571d7f6fdaa15ff0b93856b724e301d618bc4fdfdb140f12ee6d36062a7b88a",
    "names": [*COMMON, "native-mechanics",
              *(f"android-api-v2 (API {api}, Integration {v})" for api in APIS for v in SERVERS),
              *(f"{name} ({api})" for api in APIS for name in ("visual-smoke", "native-fold")),
              *(f"native-rail ({api})" for api in APIS[1:]),
              *(f"disposable-signed-migration ({api}, 5.4.14)" for api in ("29", "37.0"))],
}
# Independently checked on the public API after the exact successor completed.
SUCCESSOR = {
    "sha": P["CANDIDATE_SHA"], "branch": P["CANDIDATE_BRANCH"],
    "run": int(P["CANDIDATE_RUN"]), "workflow_id": int(P["CANDIDATE_WORKFLOW"]),
    "attempt": int(P["CANDIDATE_ATTEMPT"]), "check_suite_id": 137724888617,
    "workflow_path": ".github/workflows/ha-inline-verify-v5416.yml",
    "summary_clock": ("2026-12-22T04:59:12Z", "2026-12-22T04:59:12Z", "2026-12-22T05:20:43Z"),
    "attempt_clock": ("2026-12-22T04:59:12Z", "2026-12-22T04:59:12Z", "2026-12-22T05:20:43Z"),
    "job_proof_sha256": "1e0215a6436f4e6621677af43c31e220a0f17202fda7b5e1d955ef93dabaefaf",
    "names": [*COMMON, *(f"android-api-v2 (API {api}, Integration 2.0.12)" for api in APIS),
              *(f"native-fold ({api})" for api in APIS), "visual-smoke (35)",
              *(f"disposable-signed-migration ({api}, 5.4.15)" for api in ("29", "37.0"))],
}


def require(ok, label):
    if not ok:
        raise SystemExit(label)


def api(repo, suffix):
    return json.loads(subprocess.check_output(
        ["gh", "api", f"repos/{repo}/{suffix}"], text=True
    ))


def instant(stamp):
    try:
        dt = datetime.fromisoformat(stamp)
        if dt.tzinfo is None:
            raise ValueError
        return dt
    except (ValueError, TypeError):
        raise SystemExit("missing, malformed or unzoned Actions timestamp") from None


def projection(job):
    require(all(key in job for key in JOB_FIELDS) and isinstance(job["steps"], list) and bool(job["steps"]),
            "required job is missing provenance fields or step timeline")
    return {key: job[key] for key in JOB_FIELDS}


def fingerprint(doc):
    return sha256(json.dumps(doc, sort_keys=True, separators=(",", ":"), ensure_ascii=True).encode()).hexdigest()


def proof_fingerprint(jobs):
    return fingerprint([projection(job) for job in sorted(jobs, key=lambda row: row["id"])])


def run_metadata(repo, endpoint, pin, clock):
    data = api(repo, endpoint)
    expect = dict(id=pin["run"], workflow_id=pin["workflow_id"], run_attempt=pin["attempt"],
                  head_sha=pin["sha"], head_branch=pin["branch"], path=pin["workflow_path"],
                  event="push", status="completed", conclusion="success", check_suite_id=pin["check_suite_id"])
    require(all(data.get(key) == value for key, value in expect.items())
            and data.get("head_repository", {}).get("full_name") == repo,
            f"did not match source/repository/branch/workflow/attempt/status for {endpoint}")
    stamps = tuple(data.get(k) for k in TIME_FIELDS)
    require(stamps == pin[clock], f"unreviewed execution dates for {endpoint}")
    require(instant(stamps[0]) <= instant(stamps[2]) and instant(stamps[1]) <= instant(stamps[2]),
            f"invalid creation/scheduling/completion times for {endpoint}")
    return data


def job_rows(repo, endpoint, names):
    page = api(repo, endpoint + ("&" if "?" in endpoint else "?") + "per_page=100")
    jobs = page.get("jobs", [])
    require(page.get("total_count") == len(names) == len(jobs)
            and Counter(j.get("name") for j in jobs) == Counter(names)
            and len({j.get("id") for j in jobs}) == len(jobs),
            f"missing/extra/duplicate jobs in {endpoint}")
    return jobs


def verify_review(repo, pin, total):
    require(pin["attempt"] == 1 and pin["run"] > 0 and pin["workflow_id"] > 0 and pin["check_suite_id"] > 0
            and re.fullmatch(r"[a-f0-9]{40}", pin["sha"])
            and re.fullmatch(r"[a-f0-9]{64}", pin["job_proof_sha256"])
            and len(pin["names"]) == len(set(pin["names"])) == total,
            "review pins incomplete; no staging permitted")
    run = f"actions/runs/{pin['run']}"
    meta = run_metadata(repo, run, pin, "summary_clock")
    attempt = run_metadata(repo, run+"/attempts/1", pin, "attempt_clock")
    require(meta.get("name") == attempt.get("name"), f"unexpected workflow name for {run}")
    rows = job_rows(repo, run+"/attempts/1/jobs", pin["names"])
    latest = job_rows(repo, run+"/jobs?filter=latest", pin["names"])
    history = job_rows(repo, run+"/jobs?filter=all", pin["names"])
    require(proof_fingerprint(rows) == proof_fingerprint(latest) == proof_fingerprint(history) == pin["job_proof_sha256"],
            f"unreviewed or inconsistent complete job identity/timeline for {run}")
    for j in rows:
        require(type(j["id"]) is int and j["id"] > 0 and j["run_id"] == pin["run"]
                and j["run_attempt"] == pin["attempt"] and j["head_sha"] == pin["sha"]
                and j["head_branch"] == pin["branch"] and j["workflow_name"] == meta.get("name")
                and j["status"] == "completed" and j["conclusion"] == "success",
                f"job is not an exact completed success: {j['name']}")
        require(instant(attempt["run_started_at"]) <= instant(j["created_at"])
                <= instant(j["started_at"]) <= instant(j["completed_at"]) <= instant(attempt["updated_at"]),
                f"job outside exact run envelope: {j['name']}")
    run_metadata(repo, run, pin, "summary_clock")
    print(f"PASS: {repo} run {pin['run']}/{pin['attempt']}: {total} exact successful jobs.", flush=True)
    evidence = {k: v for k, v in pin.items() if k not in ("names", "summary_clock", "attempt_clock")}
    evidence["repository"] = repo
    evidence["clock"] = {"summary": dict(zip(TIME_FIELDS,pin["summary_clock"],strict=True)),
                         "attempt": dict(zip(TIME_FIELDS,pin["attempt_clock"],strict=True))}
    evidence["jobs"] = [{**{k:j[k] for k in ("id","name","run_attempt","created_at","started_at","completed_at","conclusion")},
                         "step_timeline_sha256":fingerprint(j["steps"])}
                        for j in sorted(rows,key=lambda a:a["name"])]
    return evidence


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write-android-evidence", type=Path)
    args = parser.parse_args()
    require(P["HISTORICAL_SHA"] == HISTORICAL["sha"], "historical source provenance disagrees")
    candidate = verify_review(REPO, SUCCESSOR, 15)
    historical = verify_review(REPO, HISTORICAL, 42)
    require(api(REPO,"git/ref/heads/"+SUCCESSOR["branch"])["object"]["sha"] == SUCCESSOR["sha"],
            "reviewed Android source branch moved")
    previous = api(REPO,"releases/latest")
    require(previous.get("tag_name") == "v5.4.15" and previous.get("id") == 491051981
            and previous.get("draft") is False and previous.get("prerelease") is False,
            "latest stable APK is no longer exact v5.4.15")
    require(api(REPO,"git/ref/tags/v5.4.15")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets",[]) if x.get("name") == "RAK-HA-v5.4.15.apk"]
    require(len(assets) == 1 and assets[0].get("id") == 915329755
            and assets[0].get("digest") == "sha256:"+P["BASELINE_APK_SHA256"]
            and assets[0].get("state") == "uploaded" and assets[0].get("size") == 9921253,
            "published baseline APK asset changed")
    for repository, tag, sha in (
        ("RAK-Car-Integration", "v2.0.9", "b2564b6db9db27ebd58b0ca6320597f817478064"),
        ("RAK-HA-Integration", "v2.0.12", "fa4e0c8305a3b344c302753fe6942665beae9eac"),
    ):
        companion = OWNER+"/"+repository
        now = api(companion,"releases/latest")
        require(now.get("tag_name") == tag and now.get("draft") is False and now.get("prerelease") is False
                and api(companion,"git/ref/tags/"+tag)["object"]["sha"] == sha,
                f"unchanged public companion no longer matches: {repository}")
    require(not any(ref.get("ref") == "refs/tags/v5.4.16"
                    for ref in api(REPO,"git/matching-refs/tags/v5.4.16")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v5.4.16" not in releases, "target release or visible draft already exists")
    try:
        stage = api(REPO,"git/ref/heads/"+P["STAGING_BRANCH"])
    except subprocess.CalledProcessError:
        raise SystemExit("DO NOT STAGE: owner-activated staging ref absent or inaccessible") from None
    require(stage["object"]["sha"] == P["GITHUB_SHA"], "reviewed staging branch moved")
    print("PASS: exact product lineage, both read-only CI runs, baseline and unchanged companion releases.",flush=True)
    if args.write_android_evidence is not None:
        args.write_android_evidence.write_text(json.dumps(
            {"historical":historical,"candidate":candidate}, indent=2, sort_keys=True
        )+"\n")


if __name__ == "__main__":
    main()
