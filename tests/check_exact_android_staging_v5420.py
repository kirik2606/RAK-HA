#!/usr/bin/env python3
"""Read-only trust gate for the isolated v5.4.20 production-staging workflow."""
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
    "attempt": int(P["CANDIDATE_ATTEMPT"]), "check_suite_id": "138627160931",
    "workflow_path": ".github/workflows/tecel-command-verify-v5420.yml",
    "summary_clock": ("2026-12-23T10:20:15Z","2026-12-23T10:20:15Z","2026-12-23T11:11:45Z"),
    "attempt_clock": ("2026-12-23T10:20:15Z","2026-12-23T10:20:15Z","2026-12-23T11:11:45Z"),
    "job_proof_sha256": "c2819d124895aaac50b93e71ece4fc750a223ef20d911f8b818774375fece849",
    "names": [*COMMON, "native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {api}, Integration {v})" for api in APIS for v in SERVERS),
              *(f"{name} ({api})" for api in APIS for name in ("visual-smoke", "native-fold")),
              *(f"native-rail ({api})" for api in APIS[1:]),
              *(f"disposable-signed-migration ({api}, 5.4.19)" for api in ("29", "37.0"))],
}

EMULATOR_STEP = "Run ReactiveCircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d"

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


def required_step(row, name, *, elapsed=False):
    found=[step for step in row["steps"] if step["name"]==name]
    require(len(found)==1 and found[0]["status"]=="completed" and found[0]["conclusion"]=="success", f"missing actual successful step {row['name']}: {name}")
    started, ended=(instant(found[0][k]) for k in ("started_at","completed_at"))
    require(instant(row["started_at"]) <= started <= ended <= instant(row["completed_at"]) and (not elapsed or started < ended), f"step timeline mismatch {row['name']}: {name}")


def verify_review(repo, pin, total):
    require(pin["attempt"]==1 and total==len(set(pin["names"]))==len(pin["names"]) and re.fullmatch(r"[a-f0-9]{64}",pin["job_proof_sha256"]), "incomplete review")
    run=f"actions/runs/{pin['run']}"
    attempt=run_metadata(repo,run+"/attempts/1",pin,"attempt_clock")
    summary=run_metadata(repo,run,pin,"summary_clock")
    require(attempt["name"]==summary["name"] and attempt["actor"]["login"]==summary["triggering_actor"]["login"]==OWNER, "CI name/owner mismatch")
    old=job_rows(repo,run+"/attempts/1/jobs",pin["names"])
    require(proof_fingerprint(old)==pin["job_proof_sha256"],"effective tested lanes changed")
    for j in old:
        require(j["run_id"] == pin["run"] and j["run_attempt"]==1 and j["head_sha"]==pin["sha"] and j["status"]=="completed" and j["conclusion"]=="success" and envelope(j,attempt),"not an actually executed passing job: "+j["name"])
        name=j["name"]
        if name.startswith(("native-","visual-smoke","android-api-v2","disposable-signed-migration")):
            required_step(j,EMULATOR_STEP,elapsed=True)
            if name.startswith("android-api-v2"):
                required_step(j,"Verify and stage same-run debug APKs")
                required_step(j,"Verify exact gateway and Car revisions and manifests")
                required_step(j,"Stage isolated HA 2026.12.0 and synthetic source")
            elif name.startswith("disposable-signed-migration"):
                required_step(j,"Verify same-run release and probe inputs")
                required_step(j,"Verify installed baseline, then re-sign only disposable emulator copies")
            else:
                required_step(j,"Verify the exact same-run debug APKs")
        else:
            required_step(j,{
                "history-secrets":"Scan accessible Git history without publishing secret values",
                "dependency-review":"Run actions/dependency-review-action@bbc44d14a204704ccc493733616cd1e93a0321ec",
                "exact-candidate":"Verify the exact reviewed Android product bytes",
                "tecel-cross-layer-exact":"Test real paired Car→Gateway code in disposable HA, with no vehicle network access",
                "tecel-next-product-contracts":"Verify the exact offline Android Tecel product cases",
                "safety-and-lint":"Android static analysis and unsigned release build",
            }[name])
    evidence={k:v for k,v in pin.items() if k not in ("names","summary_clock","attempt_clock")}
    evidence["repository"]=repo
    evidence["clock"]={"attempt":dict(zip(TIME_FIELDS,pin["attempt_clock"],strict=True)),"summary":dict(zip(TIME_FIELDS,pin["summary_clock"],strict=True))}
    evidence["native_reruns"]=0
    evidence["independent_visual_jobs"]=0
    evidence["jobs"]=[{**{k:j[k] for k in ("id","name","run_id","run_attempt","head_sha","created_at","started_at","completed_at","conclusion")},"step_timeline_sha256":fingerprint(j["steps"])} for j in sorted(old,key=lambda row:row["name"])]
    return evidence


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write-android-evidence", type=Path)
    args = parser.parse_args()
    candidate = verify_review(REPO, SUCCESSOR, 48)
    require(api(REPO,"git/ref/heads/"+SUCCESSOR["branch"])["object"]["sha"] == SUCCESSOR["sha"],
            "reviewed Android source branch moved")
    previous = api(REPO,"releases/latest")
    require(previous.get("tag_name") == "v5.4.19" and previous.get("id") == 494286733
            and previous.get("draft") is False and previous.get("prerelease") is False,
            "latest stable APK is no longer exact v5.4.19")
    require(api(REPO,"git/ref/tags/v5.4.19")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets",[]) if x.get("name") == "RAK-HA-v5.4.19.apk"]
    require(len(assets) == 1 and assets[0].get("id") == 926918826
            and assets[0].get("digest") == "sha256:"+P["BASELINE_APK_SHA256"]
            and assets[0].get("state") == "uploaded" and assets[0].get("size") == 9945829,
            "published baseline APK asset changed")
    for repository, tag, sha, release_id in (
        ("RAK-Car-Integration", "v2.0.12", "fc5f2ce7585b20dec8da1d5e6b477df5f1c4f503", 494155101),
        ("RAK-HA-Integration", "v2.0.13", "eb46bbaa8c35e9adea39109a93acd18bf2084c84", 492389409),
    ):
        companion = OWNER+"/"+repository
        now = api(companion,"releases/latest")
        require(now.get("tag_name") == tag and now.get("id") == release_id and now.get("draft") is False and now.get("prerelease") is False
                and api(companion,"git/ref/tags/"+tag)["object"]["sha"] == sha,
                f"unchanged public companion no longer matches: {repository}")
    require(api(REPO,"contents/README.md?ref=main")["sha"] == "9f8afbe5515bc2385b8f112fd6d7bfc1e4a5208d",
            "current public README changed")
    for repo, key, domain, version in (
        ("RAK-Car-Integration","TARGET_CAR","rak_car","2.0.13"),
        ("RAK-HA-Integration","TARGET_GATEWAY","rak_ha","2.0.13"),
    ):
        import base64
        sha=P[key]
        require(re.fullmatch(r"[0-9a-f]{40}",sha), "companion source pin unresolved")
        blob=api(OWNER+"/"+repo,f"contents/custom_components/{domain}/manifest.json?ref={sha}")
        manifest=json.loads(base64.b64decode(blob["content"]))
        require(manifest["domain"] == domain and manifest["version"] == version, "companion candidate changed")
    require(not any(ref.get("ref") == "refs/tags/v5.4.20"
                    for ref in api(REPO,"git/matching-refs/tags/v5.4.20")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v5.4.20" not in releases, "target release or visible draft already exists")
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
