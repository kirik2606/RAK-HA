#!/usr/bin/env python3
"""Read-only trust gate for the isolated v5.4.15 production-staging workflow."""
import argparse
from collections import Counter
from datetime import datetime
from hashlib import sha256
from pathlib import Path
import json
import os
import subprocess

OWNER = "kirik2606"
REPO = OWNER + "/RAK-HA"
REPOS = [REPO, OWNER + "/RAK-Car-Integration", OWNER + "/RAK-HA-Integration"]
P = os.environ
APIS = ("29", "35", "36", "37.0")
SERVERS = ("2.0.7", "2.0.8", "2.0.9", "2.0.10", "2.0.11", "2.0.12")
APK = "RAK-HA-v5.4.14.apk"
DIGEST = "sha256:" + P["BASELINE_APK_SHA256"]
EXPECTED = [
    (
        P["CANDIDATE_SHA"], P["CANDIDATE_BRANCH"], P["CANDIDATE_RUN"],
        P["CANDIDATE_WORKFLOW"], P["CANDIDATE_ATTEMPT"],
        ".github/workflows/tecel-manual-start-verify-v5415.yml",
        ["exact-candidate", "safety-and-lint", "history-secrets", "dependency-review",
         "native-mechanics",
         *(f"android-api-v2 (API {api}, Integration {server})" for api in APIS for server in SERVERS),
         *(f"{name} ({api})" for api in APIS for name in ("visual-smoke", "native-fold")),
         *(f"native-rail ({api})" for api in APIS[1:]),
         *(f"disposable-signed-migration ({api}, 5.4.14)" for api in ("29", "37.0"))],
    ),
    (
        "b2564b6db9db27ebd58b0ca6320597f817478064", "audit/stable-2.0.9-20261221", "50759848592",
        "462225061", "1", ".github/workflows/validate-stable-2.0.9.yml",
        ["core", "dependencies", "validation", "package"],
    ),
    (
        "fa4e0c8305a3b344c302753fe6942665beae9eac", "fix/tecel-manual-start-gateway-20261221", "50760061241",
        "462226114", "1", ".github/workflows/validate-stable-2.0.12.yml",
        ["Build unchanged Android 5.4.14 probe", "Exact Car 2.0.8 with Gateway 2.0.12",
         "Exact Car 2.0.9 with Gateway 2.0.12", "marketplace-validation", "validated-package",
         "Android 5.4.14 vs Gateway 2.0.12 (API 35)"],
    ),
]


def require(ok, label):
    if not ok:
        raise SystemExit(label)


def api(repo, suffix):
    return json.loads(subprocess.check_output(
        ["gh", "api", f"repos/{repo}/{suffix}"], text=True
    ))


def verify_run(repo, pins):
    sha, branch, run_id, workflow_id, attempt, path, names = pins
    metadata = dict(
        id=int(run_id), workflow_id=int(workflow_id), run_attempt=int(attempt),
        head_sha=sha, head_branch=branch, path=path, event="push",
        status="completed", conclusion="success",
    )
    for suffix in ("", f"/attempts/{attempt}"):
        data = api(repo, f"actions/runs/{run_id}{suffix}")
        require(all(data.get(key) == value for key, value in metadata.items()),
                f"{repo}: pinned workflow run, attempt or conclusion did not match")
        require(data.get("head_repository", {}).get("full_name") == repo,
                f"{repo}: unexpected workflow repository")
    jobs = api(repo, f"actions/runs/{run_id}/attempts/{attempt}/jobs?per_page=100")
    observed = jobs.get("jobs", [])
    require(jobs.get("total_count") == len(names)
            and Counter(job["name"] for job in observed) == Counter(names)
            and all(job["status"] == "completed" and job["conclusion"] == "success"
                    and job.get("head_sha") == sha and job.get("run_id") == int(run_id)
                    and job.get("run_attempt") == int(attempt) for job in observed),
            f"{repo}: exact required jobs were not all successful")
    print(f"PASS: {repo} run {run_id}/{attempt}: {len(names)} exact jobs", flush=True)


# Only this separately authorized retry at the exact reviewed Android commit.
# Retrying another job/run, or a full rerun, requires a new reviewed pin set.
RERUN_LANE = "android-api-v2 (API 37.0, Integration 2.0.12)"
ORIGINAL_JOB = 156643273330
REPLACEMENT_JOB = 156663771427
EMULATOR_STEP = "Run ReactiveCircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d"
CHECK_SUITE = 137153805044
# GitHub exposes different creation fields for a run and a rerun attempt.
# On attempt 2, the attempt metadata was persisted one second after the
# scheduler's run_started_at. Pin each observed endpoint's semantics exactly.
TIME_FIELDS = ("created_at", "run_started_at", "updated_at")
ATTEMPT_TIMES = {
    "summary": ("2026-12-21T08:36:01Z", "2026-12-21T09:16:49Z", "2026-12-21T09:35:45Z"),
    "attempt1": ("2026-12-21T08:36:01Z", "2026-12-21T08:36:01Z", "2026-12-21T09:15:58Z"),
    "attempt2": ("2026-12-21T09:16:50Z", "2026-12-21T09:16:49Z", "2026-12-21T09:35:45Z"),
}
# The two complete 42-row proof projections were independently fetched
# using the public API. Only stable identity, time, conclusion and steps
# enter these hashes; runner labels/identifiers and JSON ordering do not.
JOB_PROOF_SHA256 = {
    1: "37b5401be130cfac713e7f316f6406b76d2980020fd2e183616889d33b3af596",
    2: "1e9c85612b77bc06446cd589a5128e7454f0676874963111f7b3a1982ea25510",
}
JOB_FIELDS = ("id", "name", "run_id", "run_attempt", "head_sha", "head_branch",
              "workflow_name", "created_at", "started_at", "completed_at", "status", "conclusion", "steps")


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


def android_jobs(repo, endpoint, expected_names):
    page = api(repo, endpoint + ("&" if "?" in endpoint else "?") + "per_page=100")
    jobs = page.get("jobs", [])
    require(page.get("total_count") == len(expected_names) and len(jobs) == len(expected_names)
            and Counter(job["name"] for job in jobs) == Counter(expected_names)
            and len({job.get("id") for job in jobs}) == len(jobs),
            f"{repo}: missing, extra or duplicate effective Android jobs at {endpoint}")
    return jobs


def proof_fingerprint(jobs):
    proof = [projection(job) for job in sorted(jobs, key=lambda row: row["id"])]
    return sha256(json.dumps(proof, sort_keys=True, separators=(",", ":"), ensure_ascii=True).encode()).hexdigest()


def android_attempt(repo, endpoint, metadata, clock):
    raw = api(repo, endpoint)
    require(all(raw.get(key) == value for key, value in metadata.items())
            and raw.get("head_repository", {}).get("full_name") == repo
            and raw.get("check_suite_id") == CHECK_SUITE,
            "Android workflow/repository/branch/SHA/check suite/attempt/status did not match pinned evidence")
    stamps = tuple(raw.get(key) for key in TIME_FIELDS)
    require(stamps == ATTEMPT_TIMES[clock], f"unreviewed Android {clock} timestamps")
    require(instant(stamps[1]) <= instant(stamps[2]) and instant(stamps[0]) <= instant(stamps[2]),
            "Android scheduling or creation falls after completion")
    return raw


def android_review(repo, pins):
    sha, branch, run_id, workflow_id, attempt, path, names = pins
    require(attempt == "2" and len(names) == 42 and names.count(RERUN_LANE) == 1,
            "unsupported Android rerun pin set")
    end = f"actions/runs/{run_id}"
    target = dict(id=int(run_id), workflow_id=int(workflow_id), run_attempt=2, head_sha=sha,
                  head_branch=branch, path=path, event="push", status="completed", conclusion="success")
    live = android_attempt(repo, end, target, "summary")
    final = android_attempt(repo, end+"/attempts/2", target, "attempt2")
    first = android_attempt(repo, end+"/attempts/1", dict(target, run_attempt=1, conclusion="failure"), "attempt1")
    require(live.get("name") == final.get("name") == first.get("name")
            and live["run_started_at"] == final["run_started_at"]
            and instant(first["updated_at"]) < instant(final["run_started_at"]),
            "unexpected Android workflow name or attempt ordering")
    original_rows = android_jobs(repo, end+"/attempts/1/jobs", names)
    final_rows = android_jobs(repo, end+"/attempts/2/jobs", names)
    latest_rows = android_jobs(repo, end+"/jobs?filter=latest", names)
    history_rows = android_jobs(repo, end+"/jobs?filter=all", names+names)
    fingerprints = {1: proof_fingerprint(original_rows), 2: proof_fingerprint(final_rows)}
    require(fingerprints == JOB_PROOF_SHA256, "unreviewed Android attempt job IDs, times or steps")
    known_by_id = {j["id"]: projection(j) for j in original_rows+final_rows}
    require(len(known_by_id) == 84 and {j["id"]: projection(j) for j in history_rows} == known_by_id,
            "Android all-jobs history does not exactly match both reviewed attempts")
    require({j["name"]: projection(j) for j in latest_rows} == {j["name"]: projection(j) for j in final_rows},
            "Android effective latest jobs do not match the final reviewed attempt")

    original = {j["name"]: j for j in original_rows}
    effective = {j["name"]: j for j in final_rows}
    evidence = []
    replaced = []
    for name in sorted(names):
        old, new = original[name], effective[name]
        retry = name == RERUN_LANE
        for row, a, result in ((old, 1, "failure" if retry else "success"), (new, 2, "success")):
            require(type(row["id"]) is int and row["id"] > 0 and row["run_id"] == int(run_id)
                    and row["run_attempt"] == a and row["head_sha"] == sha and row["head_branch"] == branch
                    and row["workflow_name"] == live["name"] and row["status"] == "completed"
                    and row["conclusion"] == result,
                    f"invalid original/effective Android job: {name}")
            require(instant(row["started_at"]) <= instant(row["completed_at"]),
                    f"invalid job chronology: {name}")
        require(instant(first["run_started_at"]) <= instant(old["created_at"]) <= instant(old["started_at"])
                <= instant(old["completed_at"]) <= instant(first["updated_at"]),
                f"original job outside the first attempt envelope: {name}")
        require(instant(final["run_started_at"]) <= instant(new["created_at"]) <= instant(final["updated_at"]),
                f"effective job row created outside the final attempt: {name}")
        if retry:
            require(old["id"] == ORIGINAL_JOB and new["id"] == REPLACEMENT_JOB
                    and old["started_at"] == "2026-12-21T08:38:39Z" and old["completed_at"] == "2026-12-21T08:42:39Z"
                    and (new["created_at"], new["started_at"], new["completed_at"]) ==
                        ("2026-12-21T09:16:51Z", "2026-12-21T09:16:55Z", "2026-12-21T09:35:44Z")
                    and instant(first["updated_at"]) < instant(final["run_started_at"])
                    <= instant(new["created_at"]) <= instant(new["started_at"])
                    < instant(new["completed_at"]) <= instant(final["updated_at"]),
                    f"historical failure or actual replacement not exactly pinned: {name}")
            for row, result in ((old, "failure"), (new, "success")):
                direct = api(repo, f"actions/jobs/{row['id']}")
                require(projection(direct) == projection(row), f"individual job API differs: {row['id']}")
                steps = [x for x in row["steps"] if x.get("name") == EMULATOR_STEP]
                require(len(steps) == 1 and steps[0].get("status") == "completed"
                        and steps[0].get("conclusion") == result
                        and instant(row["started_at"]) <= instant(steps[0].get("started_at"))
                        < instant(steps[0].get("completed_at")) <= instant(row["completed_at"]),
                        f"missing actual isolated emulator execution: {row['id']}")
            replaced.append({"name": name, "original_id": old["id"], "original_attempt": 1,
                             "original_conclusion": "failure", "effective_id": new["id"],
                             "effective_attempt": 2, "effective_conclusion": "success"})
        else:
            # GitHub assigns new row IDs and run_attempt=2 to the 41 carried results.
            # Only independently matched identical execution times and full steps count as carried.
            for field in ("started_at", "completed_at", "steps"):
                require(old[field] == new[field], f"unexpected execution/change in carried job: {name} field {field}")
        def row_summary(job):
            row = {k: job[k] for k in ("id", "run_attempt", "created_at", "started_at", "completed_at", "conclusion")}
            row["step_timeline_sha256"] = sha256(json.dumps(job["steps"], sort_keys=True, separators=(",", ":")).encode()).hexdigest()
            return row
        evidence.append({"name": name, "original": row_summary(old), "effective": row_summary(new),
                         "mode": "rerun" if retry else "carried_identical_timeline"})

    # Verify latest identity again after querying independent history; fail if a new attempt started.
    android_attempt(repo, end, target, "summary")
    require(len(replaced) == 1 and len(evidence) == 42, "not exactly 41 carried checks and one executed replacement")
    print(f"PASS: {repo} run {run_id}/2: 41 exact carried successes + 1 separately verified replacement", flush=True)
    return {"repository": repo, "run": int(run_id), "workflow_id": int(workflow_id),
            "workflow_path": path, "branch": branch, "source": sha, "final_attempt": 2,
            "reviewed_endpoint_times": {name: dict(zip(TIME_FIELDS, values, strict=True))
                                        for name, values in ATTEMPT_TIMES.items()},
            "reviewed_job_proof_sha256": fingerprints,
            "original_attempt_completed_at": first["updated_at"], "final_attempt_started_at": final["run_started_at"],
            "final_attempt_completed_at": final["updated_at"], "jobs": evidence, "replacements": replaced}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write-android-evidence", type=Path)
    args = parser.parse_args()
    android = android_review(REPOS[0], EXPECTED[0])
    for repo, pins in zip(REPOS[1:], EXPECTED[1:], strict=True):
        verify_run(repo, pins)
    require(api(REPO, "git/ref/heads/" + P["CANDIDATE_BRANCH"])["object"]["sha"] == P["CANDIDATE_SHA"],
            "reviewed Android source branch moved")
    for repo, pins in zip(REPOS[1:], EXPECTED[1:], strict=True):
        require(api(repo, "git/ref/heads/" + pins[1])["object"]["sha"] == pins[0],
                f"{repo}: reviewed source branch moved")
    previous = api(REPO, "releases/latest")
    require(previous.get("tag_name") == "v5.4.14" and previous.get("draft") is False
            and previous.get("prerelease") is False, "latest stable APK is no longer v5.4.14")
    require(api(REPO, "git/ref/tags/v5.4.14")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets", []) if x.get("name") == APK]
    require(len(assets) == 1 and assets[0].get("id") == 914525352
            and assets[0].get("digest") == DIGEST and assets[0].get("state") == "uploaded"
            and assets[0].get("size") == 9908965, "published baseline APK asset changed")
    require(not any(ref.get("ref") == "refs/tags/v5.4.15"
                    for ref in api(REPO, "git/matching-refs/tags/v5.4.15")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v5.4.15" not in releases, "target release or visible draft already exists")
    try:
        staging_ref = api(REPO, "git/ref/heads/" + P["STAGING_BRANCH"])
    except subprocess.CalledProcessError:
        raise SystemExit("DO NOT STAGE: owner-activated staging ref absent or inaccessible") from None
    require(staging_ref["object"]["sha"] == P["GITHUB_SHA"], "reviewed staging branch moved")
    print("PASS: exact source, peer runs, current published baseline, no target tag or release", flush=True)
    if args.write_android_evidence is not None:
        args.write_android_evidence.write_text(json.dumps(android, indent=2, sort_keys=True) + "\n")


if __name__ == "__main__":
    main()
