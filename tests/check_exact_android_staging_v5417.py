#!/usr/bin/env python3
"""Read-only trust gate for the isolated v5.4.17 production-staging workflow."""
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
SERVERS = ("2.0.7", "2.0.8", "2.0.9", "2.0.10", "2.0.11", "2.0.12", "2.0.13")
COMMON = ("exact-candidate", "safety-and-lint", "history-secrets", "dependency-review")
TIME_FIELDS = ("created_at", "run_started_at", "updated_at")
JOB_FIELDS = (
    "id", "name", "run_id", "run_attempt", "head_sha", "head_branch", "workflow_name",
    "created_at", "started_at", "completed_at", "status", "conclusion", "steps",
)
# Exact pins filled only after independently reviewing the whole attempt.
SUCCESSOR = {
    "sha": P["CANDIDATE_SHA"], "branch": P["CANDIDATE_BRANCH"],
    "run": int(P["CANDIDATE_RUN"]), "workflow_id": int(P["CANDIDATE_WORKFLOW"]),
    "attempt": int(P["CANDIDATE_ATTEMPT"]), "check_suite_id": "137769774700",
    "workflow_path": ".github/workflows/tecel-timer-verify-v5417.yml",
    "summary_clock": ("2026-12-22T06:47:48Z", "2026-12-22T06:47:48Z", "2026-12-22T07:37:54Z"),
    "attempt_clock": ("2026-12-22T06:47:48Z", "2026-12-22T06:47:48Z", "2026-12-22T07:37:54Z"),
    "job_proof_sha256": "7fff9e1685209e8f5ce1b52eae9cb2d3f7960003f9026bce7203659f9aad8017",
    "names": [*COMMON, "native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {api}, Integration {v})" for api in APIS for v in SERVERS),
              *(f"{name} ({api})" for api in APIS for name in ("visual-smoke", "native-fold")),
              *(f"native-rail ({api})" for api in APIS[1:]),
              *(f"disposable-signed-migration ({api}, 5.4.16)" for api in ("29", "37.0"))],
}

# The GitHub rerun is pinned as ineligible: its matrix never expanded.
REJECTED_SUMMARY_CLOCK = ("2026-12-22T06:47:48Z","2026-12-22T07:38:45Z","2026-12-22T07:38:47Z")
REJECTED_ATTEMPT_CLOCK = ("2026-12-22T07:38:46Z","2026-12-22T07:38:45Z","2026-12-22T07:38:47Z")
REJECTED_ROW_SHA256 = "ac89ac04ad3596ead7cb91d2f73ebab84b988a38bb6b47e0d02d3620ebbb2aeb"
NARROW = json.loads("{\"sha\":\"feb5930c07cc6dd7cb3b2ea91febff72207845eb\",\"branch\":\"audit/verify-5417-two-visual-lanes\",\"run\":51002696919,\"workflow_id\":463559149,\"attempt\":1,\"check_suite_id\":\"137793602829\",\"workflow_path\":\".github/workflows/verify-two-visual-lanes-v5417.yml\",\"workflow_blob\":\"1da4753b8d6483784ca97b83b212f1b663f34458\",\"tree\":\"e282dbc93de3d9ea108d2529d5f426c969e78a1e\",\"product_sha\":\"f072a9b800cbbf9412e925880edc4ebe47d79716\",\"product_tree\":\"11fb3fa14af51b03b158f268635c68bdfd94654c\",\"summary_clock\":[\"2026-12-22T07:41:39Z\",\"2026-12-22T07:41:39Z\",\"2026-12-22T07:45:43Z\"],\"attempt_clock\":[\"2026-12-22T07:41:39Z\",\"2026-12-22T07:41:39Z\",\"2026-12-22T07:45:43Z\"],\"job_proof_sha256\":\"5a944a7cd16f791698eae20a3fb567f7b1a76f3c146565ef9e06a4a9aa145bc5\",\"job_ids\":{\"native-fold (36)\":157459375367,\"native-rail (37.0)\":157459375962}}")
for _clock in ("summary_clock","attempt_clock"):
    NARROW[_clock] = tuple(NARROW[_clock])
MISSING_JOBS = {"native-rail (37.0)":157431614820, "native-fold (36)":157431614908}
SKIPPED_MATRICES = {
    "android-api-v2 (API ${{ matrix.api }}, Integration ${{ matrix.server }})",
    "disposable-signed-migration", "visual-smoke", "native-fold", "native-rail",
}
EMULATOR_STEP = "Run ReactiveCircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d"
FIXTURE_CHECK_STEP = "Verify the exact original workflow, product checkout and fixture bytes"
FIXTURE = {"id":17518394812,"name":"rak-debug-fixture-50993717056","size_in_bytes":4838285,
           "digest":"sha256:6c0158ab44d9f554472318ef8ca2a5788960fca87dc97ec217d1ad0bbacfd2ff","expired":False}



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


def run_metadata(repo, endpoint, pin, clock, conclusion="success"):
    data = api(repo, endpoint)
    expect = dict(id=pin["run"], workflow_id=pin["workflow_id"], run_attempt=pin["attempt"],
                  head_sha=pin["sha"], head_branch=pin["branch"], path=pin["workflow_path"],
                  event="push", status="completed", conclusion=conclusion, check_suite_id=int(pin["check_suite_id"]))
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



def loose_fingerprint(rows):
    # A rejected GitHub skipped matrix definition has no step timeline by design.
    require(all(all(k in j for k in JOB_FIELDS) for j in rows), "malformed rejected job metadata")
    return fingerprint([{k:j[k] for k in JOB_FIELDS} for j in sorted(rows,key=lambda a:a["id"])])


def envelope(row, attempt):
    return (instant(attempt["run_started_at"]) <= instant(row["created_at"])
            <= instant(row["started_at"]) <= instant(row["completed_at"]) <= instant(attempt["updated_at"]))


def check_step(row, name, outcome):
    steps = [s for s in row["steps"] if s["name"]==name]
    require(len(steps)==1 and steps[0]["status"]=="completed" and steps[0]["conclusion"]==outcome
            and instant(row["started_at"]) <= instant(steps[0]["started_at"])
            < instant(steps[0]["completed_at"]) <= instant(row["completed_at"]),
            f"missing actual {outcome} execution for job {row['id']}: {name}")


def verify_review(repo, pin, total):
    require(pin["attempt"] == 1 and pin["run"] > 0 and pin["workflow_id"] > 0
            and re.fullmatch(r"[1-9][0-9]*", pin["check_suite_id"])
            and re.fullmatch(r"[a-f0-9]{40}", pin["sha"])
            and all(re.fullmatch(r"[a-f0-9]{64}", s)
                    for s in (pin["job_proof_sha256"], REJECTED_ROW_SHA256, NARROW["job_proof_sha256"]))
            and len(pin["names"]) == len(set(pin["names"])) == total and set(MISSING_JOBS) <= set(pin["names"]),
            "review pins incomplete; no staging permitted")
    run = f"actions/runs/{pin['run']}"
    first = run_metadata(repo, run+"/attempts/1", pin, "attempt_clock", "failure")
    not_used = dict(pin, attempt=2, summary_clock=REJECTED_SUMMARY_CLOCK, attempt_clock=REJECTED_ATTEMPT_CLOCK)
    new_summary = run_metadata(repo, run, not_used, "summary_clock")
    second = run_metadata(repo, run+"/attempts/2", not_used, "attempt_clock")
    require(first.get("name") and first["name"] == second["name"] == new_summary["name"]
            and instant(first["updated_at"]) < instant(second["run_started_at"]),
            "unexpected original attempt ordering")
    old = job_rows(repo, run+"/attempts/1/jobs", pin["names"])
    rejection_names = [*SKIPPED_MATRICES, *COMMON, "native-mechanics",
                       "tecel-cross-layer-exact","tecel-next-product-contracts"]
    invalid = job_rows(repo, run+"/attempts/2/jobs", rejection_names)
    invalid_latest = job_rows(repo, run+"/jobs?filter=latest", rejection_names)
    history = job_rows(repo, run+"/jobs?filter=all", pin["names"]+rejection_names)
    require(proof_fingerprint(old)==pin["job_proof_sha256"]
            and loose_fingerprint(invalid)==loose_fingerprint(invalid_latest)==REJECTED_ROW_SHA256
            and loose_fingerprint(history)==loose_fingerprint(old+invalid),
            "old jobs, explicitly rejected rerun or full history did not match pinned evidence")
    require({j["name"] for j in invalid if j["conclusion"]=="skipped"}==SKIPPED_MATRICES
            and all(j["run_attempt"]==2 and j["run_id"]==pin["run"] and j["head_sha"]==pin["sha"]
                    and j["status"]=="completed" and j["conclusion"] in ("success","skipped") for j in invalid)
            and all(not j["steps"] for j in invalid if j["name"] in SKIPPED_MATRICES),
            "unexpected actual work in explicitly rejected rerun; review fresh evidence")
    for j in old:
        expected = "failure" if j["name"] in MISSING_JOBS else "success"
        require(type(j["id"]) is int and j["id"]>0 and j["run_id"]==pin["run"] and j["run_attempt"]==1
                and j["head_sha"]==pin["sha"] and j["head_branch"]==pin["branch"]
                and j["workflow_name"]==first["name"] and j["status"]=="completed" and j["conclusion"]==expected
                and envelope(j, first), f"old lane provenance/result mismatch: {j['name']}")
        if expected=="failure":
            require(j["id"]==MISSING_JOBS[j["name"]]
                    and projection(api(repo,f"actions/jobs/{j['id']}"))==projection(j),
                    f"historical failure differs from actual job: {j['name']}")
            check_step(j,EMULATOR_STEP,"failure")
    require(NARROW["attempt"]==1 and NARROW["run"]!=pin["run"] and NARROW["sha"]!=pin["sha"]
            and NARROW["product_sha"]==pin["sha"] and NARROW["product_tree"]==P["CANDIDATE_TREE"],
            "narrow verification lineage was not pinned")
    narrow_path = f"actions/runs/{NARROW['run']}"
    n_meta = run_metadata(repo,narrow_path,NARROW,"summary_clock")
    n_attempt = run_metadata(repo,narrow_path+"/attempts/1",NARROW,"attempt_clock")
    require(n_meta.get("name") and n_meta["name"]==n_attempt["name"]
            and instant(second["updated_at"]) < instant(n_attempt["run_started_at"]),
            "narrow verification run chronology mismatch")
    commit=api(repo,f"commits/{NARROW['sha']}")
    require(commit["sha"]==NARROW["sha"] and commit["commit"]["tree"]["sha"]==NARROW["tree"]
            and [parent["sha"] for parent in commit["parents"]]==[pin["sha"]]
            and [(f["filename"],f["status"],f["sha"]) for f in commit["files"]]==
                [(NARROW["workflow_path"],"added",NARROW["workflow_blob"])]
            and api(repo,"git/ref/heads/"+NARROW["branch"])["object"]["sha"]==NARROW["sha"],
            "verification launcher is not the exact workflow-only child")
    fx=api(repo,f"actions/artifacts/{FIXTURE['id']}")
    require(all(fx.get(k)==v for k,v in FIXTURE.items())
            and fx["workflow_run"]["id"]==pin["run"]
            and fx["workflow_run"]["head_sha"]==pin["sha"] and fx["workflow_run"]["head_branch"]==pin["branch"],
            "original debug fixture provenance changed")
    new=job_rows(repo,narrow_path+"/attempts/1/jobs",list(MISSING_JOBS))
    n_latest=job_rows(repo,narrow_path+"/jobs?filter=latest",list(MISSING_JOBS))
    n_history=job_rows(repo,narrow_path+"/jobs?filter=all",list(MISSING_JOBS))
    require(proof_fingerprint(new)==proof_fingerprint(n_latest)==proof_fingerprint(n_history)==NARROW["job_proof_sha256"],
            "unreviewed or inconsistent narrow verification jobs")
    for j in new:
        require(j["id"]==NARROW["job_ids"][j["name"]] and j["run_id"]==NARROW["run"] and j["run_attempt"]==1
                and j["head_sha"]==NARROW["sha"] and j["head_branch"]==NARROW["branch"]
                and j["workflow_name"]==n_meta["name"] and j["status"]=="completed" and j["conclusion"]=="success"
                and envelope(j,n_attempt) and projection(api(repo,f"actions/jobs/{j['id']}"))==projection(j),
                f"narrow lane did not execute exactly: {j['name']}")
        check_step(j,FIXTURE_CHECK_STEP,"success")
        check_step(j,EMULATOR_STEP,"success")
    effective = [j for j in old if j["conclusion"]=="success"]+new
    require(len(effective)==total and Counter(j["name"] for j in effective)==Counter(pin["names"])
            and len({j["id"] for j in effective})==total,"effective 46+2 proof incomplete")
    run_metadata(repo,run,not_used,"summary_clock")
    run_metadata(repo,narrow_path,NARROW,"summary_clock")
    print(f"PASS: {total-2} exact original successes + 2 exact independent emulator successes; skipped rerun excluded.",
          flush=True)
    evidence = {k: v for k, v in pin.items() if k not in ("names", "summary_clock", "attempt_clock")}
    evidence["repository"] = repo
    evidence["clock"]={"attempt":dict(zip(TIME_FIELDS,pin["attempt_clock"],strict=True)),
                       "excluded_summary":dict(zip(TIME_FIELDS,REJECTED_SUMMARY_CLOCK,strict=True)),
                       "excluded_attempt":dict(zip(TIME_FIELDS,REJECTED_ATTEMPT_CLOCK,strict=True))}
    evidence["excluded_rerun"]={"attempt":2,"job_proof_sha256":REJECTED_ROW_SHA256,"skipped":sorted(SKIPPED_MATRICES)}
    evidence["visual_verification"]={**NARROW,"fixture":FIXTURE,"replaced_original_job_ids":MISSING_JOBS}
    evidence["jobs"] = [{**{k:j[k] for k in ("id","name","run_id","run_attempt","head_sha","created_at","started_at","completed_at","conclusion")},
                         "step_timeline_sha256":fingerprint(j["steps"])}
                        for j in sorted(effective,key=lambda a:a["name"])]
    return evidence


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write-android-evidence", type=Path)
    args = parser.parse_args()
    candidate = verify_review(REPO, SUCCESSOR, 48)
    require(api(REPO,"git/ref/heads/"+SUCCESSOR["branch"])["object"]["sha"] == SUCCESSOR["sha"],
            "reviewed Android source branch moved")
    previous = api(REPO,"releases/latest")
    require(previous.get("tag_name") == "v5.4.16" and previous.get("id") == 492304095
            and previous.get("draft") is False and previous.get("prerelease") is False,
            "latest stable APK is no longer exact v5.4.16")
    require(api(REPO,"git/ref/tags/v5.4.16")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets",[]) if x.get("name") == "RAK-HA-v5.4.16.apk"]
    require(len(assets) == 1 and assets[0].get("id") == 919760174
            and assets[0].get("digest") == "sha256:"+P["BASELINE_APK_SHA256"]
            and assets[0].get("state") == "uploaded" and assets[0].get("size") == 9929445,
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
    require(api(REPO,"contents/README.md?ref=main")["sha"] == P["CURRENT_README"],
            "current public README changed")
    for repo, key, domain, version in (
        ("RAK-Car-Integration","TARGET_CAR","rak_car","2.0.10"),
        ("RAK-HA-Integration","TARGET_GATEWAY","rak_ha","2.0.13"),
    ):
        import base64
        sha=P[key]
        require(re.fullmatch(r"[0-9a-f]{40}",sha), "companion source pin unresolved")
        blob=api(OWNER+"/"+repo,f"contents/custom_components/{domain}/manifest.json?ref={sha}")
        manifest=json.loads(base64.b64decode(blob["content"]))
        require(manifest["domain"] == domain and manifest["version"] == version, "companion candidate changed")
    require(not any(ref.get("ref") == "refs/tags/v5.4.17"
                    for ref in api(REPO,"git/matching-refs/tags/v5.4.17")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v5.4.17" not in releases, "target release or visible draft already exists")
    try:
        stage = api(REPO,"git/ref/heads/"+P["STAGING_BRANCH"])
    except subprocess.CalledProcessError:
        raise SystemExit("DO NOT STAGE: owner-activated staging ref absent or inaccessible") from None
    require(stage["object"]["sha"] == P["GITHUB_SHA"], "reviewed staging branch moved")
    print("PASS: exact product lineage, full exact candidate CI, public baseline and unchanged pre-release peers.",flush=True)
    if args.write_android_evidence is not None:
        args.write_android_evidence.write_text(json.dumps(
            {"candidate":candidate}, indent=2, sort_keys=True
        )+"\n")


if __name__ == "__main__":
    main()
