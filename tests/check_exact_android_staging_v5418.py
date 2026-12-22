#!/usr/bin/env python3
"""Read-only trust gate for the isolated v5.4.18 production-staging workflow."""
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
    "attempt": int(P["CANDIDATE_ATTEMPT"]), "check_suite_id": "137813695143",
    "workflow_path": ".github/workflows/zont-gps-verify-v5418.yml",
    "summary_clock": ("2026-12-22T08:24:26Z", "2026-12-22T08:24:26Z", "2026-12-22T09:15:27Z"),
    "attempt_clock": ("2026-12-22T08:24:26Z", "2026-12-22T08:24:26Z", "2026-12-22T09:15:28Z"),
    "job_proof_sha256": "adc23db7dabae5df84a18caff3f17bd48a7de0676329ff945bb6422ac1c8e320",
    "names": [*COMMON, "native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {api}, Integration {v})" for api in APIS for v in SERVERS),
              *(f"{name} ({api})" for api in APIS for name in ("visual-smoke", "native-fold")),
              *(f"native-rail ({api})" for api in APIS[1:]),
              *(f"disposable-signed-migration ({api}, 5.4.17)" for api in ("29", "37.0"))],
}

# Original attempt 1 must remain the only attempt; missing jobs are independently replayed.
NARROW = json.loads("{\"run\":51019957446,\"workflow_id\":463660834,\"workflow_path\":\".github/workflows/exact-rail-5418.yml\",\"check_suite_id\":\"137839814641\",\"branch\":\"audit/exact-rail-5418-20261222\",\"sha\":\"0ea0709858bda8bad769b8d3301f88757e483c61\",\"tree\":\"40f2ca382eb6b52c14c2d270bca70fe844ca53d6\",\"workflow_blob\":\"65767fc1f49dbabe1ac769bab88cceadec580da2\",\"job_ids\":{\"native-rail (35)\":157517168233},\"fixture_step\":\"Verify the exact same-run debug APKs\",\"attempt\":1,\"product_sha\":\"c044215d33cc86ec4f9f6fa9a755549acb5eb2a2\",\"product_tree\":\"6ee523562204e983bf573756c03589e9a67f3aa5\",\"job_proof_sha256\":\"0d9e3f49c394eeac95956c5b2a49e20298f16bb5f86d8eee5afec90622be1aa9\",\"summary_clock\":[\"2026-12-22T09:16:11Z\",\"2026-12-22T09:16:11Z\",\"2026-12-22T09:18:46Z\"],\"attempt_clock\":[\"2026-12-22T09:16:11Z\",\"2026-12-22T09:16:11Z\",\"2026-12-22T09:18:46Z\"],\"fixture_steps\":{\"native-rail (35)\":{\"number\":5,\"started_at\":\"2026-12-22T09:16:21Z\",\"completed_at\":\"2026-12-22T09:16:21Z\"}}}")
for _clock in ("summary_clock","attempt_clock"):
    NARROW[_clock] = tuple(NARROW[_clock])
MISSING_JOBS = {"native-rail (35)":157485616818}
EMULATOR_STEP = "Run ReactiveCircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d"
FIXTURE_CHECK_STEP = "Verify the exact same-run debug APKs"
FIXTURE = {"id":17526556751,"name":"rak-debug-fixture-51010136895","size_in_bytes":4844264,"digest":"sha256:59dab65f98e97a41098913dc6098bd54a47dc4e7a234e022230b706858f72f3a", "expired":False}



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



def envelope(row, attempt):
    return (instant(attempt["run_started_at"]) <= instant(row["created_at"])
            <= instant(row["started_at"]) <= instant(row["completed_at"]) <= instant(attempt["updated_at"]))


def check_step(row, name, outcome):
    steps = [s for s in row["steps"] if s["name"]==name]
    require(len(steps)==1 and steps[0]["status"]=="completed" and steps[0]["conclusion"]==outcome,
            f"missing actual {outcome} execution for job {row['id']}: {name}")
    started, completed = (instant(steps[0][k]) for k in ("started_at","completed_at"))
    require(instant(row["started_at"]) <= started <= completed <= instant(row["completed_at"]),
            f"step timeline outside job for {row['id']}: {name}")
    if name==FIXTURE_CHECK_STEP:
        # GitHub's REST API rounds to seconds. Only the exact checked fast fixture step
        # can have the same timestamp; the signed job projection and logs pin its real execution.
        pin = NARROW["fixture_steps"].get(row["name"])
        require(outcome=="success" and row["id"]==NARROW["job_ids"].get(row["name"]) and pin is not None
                and all(steps[0][key]==value for key,value in pin.items()),
                f"fast fixture step does not match exact verified receipt: {row['id']}")
    else:
        require(started < completed, f"no actual nonzero-duration execution for job {row['id']}: {name}")


def verify_review(repo, pin, total):
    require(pin["attempt"] == 1 and pin["run"] > 0 and pin["workflow_id"] > 0
            and re.fullmatch(r"[1-9][0-9]*", pin["check_suite_id"])
            and re.fullmatch(r"[a-f0-9]{40}", pin["sha"])
            and all(re.fullmatch(r"[a-f0-9]{64}", s)
                    for s in (pin["job_proof_sha256"], NARROW["job_proof_sha256"]))
            and len(pin["names"]) == len(set(pin["names"])) == total and MISSING_JOBS and set(MISSING_JOBS) <= set(pin["names"]),
            "review pins incomplete; no staging permitted")
    run = f"actions/runs/{pin['run']}"
    first = run_metadata(repo, run+"/attempts/1", pin, "attempt_clock", "failure")
    original_summary = run_metadata(repo, run, pin, "summary_clock", "failure")
    require(first.get("name") and first["name"] == original_summary["name"], "unexpected original workflow name")
    old = job_rows(repo, run+"/attempts/1/jobs", pin["names"])
    latest = job_rows(repo, run+"/jobs?filter=latest", pin["names"])
    history = job_rows(repo, run+"/jobs?filter=all", pin["names"])
    require(proof_fingerprint(old)==proof_fingerprint(latest)==proof_fingerprint(history)==pin["job_proof_sha256"],
            "original attempt, latest or full history differs; native rerun is not eligible")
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
            and instant(first["updated_at"]) < instant(n_attempt["run_started_at"]),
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
        check_step(j,"Confirm exact product, original job evidence and fixture","success")
        check_step(j,FIXTURE_CHECK_STEP,"success")
        check_step(j,EMULATOR_STEP,"success")
    effective = [j for j in old if j["conclusion"]=="success"]+new
    require(len(effective)==total and Counter(j["name"] for j in effective)==Counter(pin["names"])
            and len({j["id"] for j in effective})==total,"effective proof incomplete")
    run_metadata(repo,run,pin,"summary_clock","failure")
    run_metadata(repo,narrow_path,NARROW,"summary_clock")
    print(f"PASS: {total-len(new)} exact original successes + {len(new)} exact independent emulator successes; no reruns or skipped results.",
          flush=True)
    evidence = {k: v for k, v in pin.items() if k not in ("names", "summary_clock", "attempt_clock")}
    evidence["repository"] = repo
    evidence["clock"]={"attempt":dict(zip(TIME_FIELDS,pin["attempt_clock"],strict=True)),
                       "summary":dict(zip(TIME_FIELDS,pin["summary_clock"],strict=True))}
    evidence["native_reruns"]=0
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
    require(previous.get("tag_name") == "v5.4.17" and previous.get("id") == 492449248
            and previous.get("draft") is False and previous.get("prerelease") is False,
            "latest stable APK is no longer exact v5.4.17")
    require(api(REPO,"git/ref/tags/v5.4.17")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets",[]) if x.get("name") == "RAK-HA-v5.4.17.apk"]
    require(len(assets) == 1 and assets[0].get("id") == 920356905
            and assets[0].get("digest") == "sha256:"+P["BASELINE_APK_SHA256"]
            and assets[0].get("state") == "uploaded" and assets[0].get("size") == 9929445,
            "published baseline APK asset changed")
    for repository, tag, sha, release_id in (
        ("RAK-Car-Integration", "v2.0.10", "bfb95fcab4c15057c2a80ad135caf6342864458e", 492387598),
        ("RAK-HA-Integration", "v2.0.13", "eb46bbaa8c35e9adea39109a93acd18bf2084c84", 492389409),
    ):
        companion = OWNER+"/"+repository
        now = api(companion,"releases/latest")
        require(now.get("tag_name") == tag and now.get("id") == release_id and now.get("draft") is False and now.get("prerelease") is False
                and api(companion,"git/ref/tags/"+tag)["object"]["sha"] == sha,
                f"unchanged public companion no longer matches: {repository}")
    require(api(REPO,"contents/README.md?ref=main")["sha"] == P["CURRENT_README"],
            "current public README changed")
    for repo, key, domain, version in (
        ("RAK-Car-Integration","TARGET_CAR","rak_car","2.0.11"),
        ("RAK-HA-Integration","TARGET_GATEWAY","rak_ha","2.0.13"),
    ):
        import base64
        sha=P[key]
        require(re.fullmatch(r"[0-9a-f]{40}",sha), "companion source pin unresolved")
        blob=api(OWNER+"/"+repo,f"contents/custom_components/{domain}/manifest.json?ref={sha}")
        manifest=json.loads(base64.b64decode(blob["content"]))
        require(manifest["domain"] == domain and manifest["version"] == version, "companion candidate changed")
    require(not any(ref.get("ref") == "refs/tags/v5.4.18"
                    for ref in api(REPO,"git/matching-refs/tags/v5.4.18")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v5.4.18" not in releases, "target release or visible draft already exists")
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
