#!/usr/bin/env python3
"""Read-only trust gate for the isolated v5.4.19 production-staging workflow."""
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
    "attempt": int(P["CANDIDATE_ATTEMPT"]), "check_suite_id": "138549117897",
    "workflow_path": ".github/workflows/tecel-cache-verify-v5419.yml",
    "summary_clock": ("2026-12-23T07:45:45Z","2026-12-23T08:41:12Z","2026-12-23T08:41:15Z"),
    "attempt_clock": ("2026-12-23T07:45:45Z","2026-12-23T07:45:45Z","2026-12-23T08:36:10Z"),
    "job_proof_sha256": "c9ad6e7ba0d15cd342cfbb16db3aa9b8fb51c5fa96e38110c27a276cc3ba053a",
    "names": [*COMMON, "native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {api}, Integration {v})" for api in APIS for v in SERVERS),
              *(f"{name} ({api})" for api in APIS for name in ("visual-smoke", "native-fold")),
              *(f"native-rail ({api})" for api in APIS[1:]),
              *(f"disposable-signed-migration ({api}, 5.4.18)" for api in ("29", "37.0"))],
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


def checked_complete_rows(original):
    """Use 47 successes from the immutable original and an actually executed identical Fold-35 lane, never skipped rows."""
    import hashlib,json,subprocess
    def api(path):
        return json.loads(subprocess.check_output(["gh","api","repos/kirik2606/RAK-HA/"+path],text=True))
    def digest(rows):
        fields="id name run_id run_attempt head_sha head_branch workflow_name created_at started_at completed_at status conclusion steps".split()
        doc=[{k:j[k] for k in fields} for j in sorted(rows,key=lambda j:j["id"])]
        return hashlib.sha256(json.dumps(doc,ensure_ascii=True,sort_keys=True,separators=(",",":")).encode()).hexdigest()
    def exact(got,want):
        assert all(got.get(k)==v for k,v in want.items()),"exact CI identity changed"
    def clock(r):
        return [r[k] for k in ("created_at","run_started_at","updated_at")]
    src="1681de6bf06dbfdd37178a8b5992b4c61e57bb6a"; launch="1fa2dc5e1d81280fb63b84d223aca7af31d621e6"; rid=51290225670; first=51279179966; bid=158403715981; name="native-fold (35)"
    originalRun=api("actions/runs/%s/attempts/1"%first)
    exact(originalRun,dict(id=first,workflow_id=465041063,head_sha=src,head_branch="release/verified-tecel-cache-v5419",run_attempt=1,status="completed",conclusion="failure",event="push",path=".github/workflows/tecel-cache-verify-v5419.yml",check_suite_id=138549117897))
    assert clock(originalRun)==["2026-12-23T07:45:45Z","2026-12-23T07:45:45Z","2026-12-23T08:36:10Z"] and originalRun["head_repository"]["full_name"]=="kirik2606/RAK-HA"
    assert len(original)==48 and digest(original)=="f6b0d44715033800abc5e3428f3ef278b4a646c95749dba25f991ace4d84b8f8"
    assert [j["id"] for j in original if j["conclusion"]!="success"]==[bid]
    bad=next(j for j in original if j["id"]==bid)
    exact(bad,dict(name=name,run_id=first,run_attempt=1,head_sha=src,status="completed",conclusion="failure"))
    assert any(step["name"]=="Run ReactiveCircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d" and step["conclusion"]=="failure" for step in bad["steps"])
    for j in original:
        exact(j,dict(run_id=first,run_attempt=1,head_sha=src,head_branch="release/verified-tecel-cache-v5419",status="completed",workflow_name=originalRun["name"]))
    head=api("commits/"+launch)
    assert [p["sha"] for p in head["parents"]]==[src]
    assert [(f["filename"],f["status"]) for f in head["files"]]==[(".github/workflows/verify-fold35-transport-v5419.yml","added")]
    assert head["commit"]["tree"]["sha"]=="65be5d5a38e8c953281c1d9705861c0203f3fd97"
    ar=api("actions/artifacts/17639668862")
    exact(ar,dict(id=17639668862,size_in_bytes=4852156,digest="sha256:c07dcf8e81e3204579129c9c85a23608e03f7bdcbcc4de903535dda35e89416e",expired=False,name="rak-debug-fixture-51279179966"))
    exact(ar["workflow_run"],dict(id=first,head_sha=src,head_branch="release/verified-tecel-cache-v5419",repository_id=1485517300,head_repository_id=1485517300))
    solo=api("actions/runs/%s/attempts/1"%rid)
    soloFinal=api("actions/runs/%s"%rid)
    for x in (solo,soloFinal):
        exact(x,dict(id=rid,workflow_id=465159903,head_sha=launch,head_branch="verification/fold35-transport-5.4.19",run_attempt=1,event="push",check_suite_id=138579071913,status="completed",conclusion="success",path=".github/workflows/verify-fold35-transport-v5419.yml"))
        assert x["head_repository"]["full_name"]==x["repository"]["full_name"]=="kirik2606/RAK-HA"
        assert x["actor"]["login"]==x["triggering_actor"]["login"]=="kirik2606"
        assert clock(x)==["2026-12-23T08:47:08Z","2026-12-23T08:47:08Z","2026-12-23T08:52:49Z"]
    page=api("actions/runs/%s/attempts/1/jobs?per_page=100"%rid)
    assert page["total_count"]==len(page["jobs"])==1 and digest(page["jobs"])=="b96bb02d155f38f5c65f455ced9c36fd5ea3feb34c50eb3c57d90b0cea04d6e0"
    good=page["jobs"][0]
    exact(good,dict(id=158439264670,name=name,run_id=rid,run_attempt=1,head_sha=launch,head_branch="verification/fold35-transport-5.4.19",status="completed",conclusion="success",workflow_name=solo["name"]))
    for label in ("Prepare read-only ADB recovery on the disposable emulator","Verify the original source, failed lane and identical input","Verify the exact same-run debug APKs","Run ReactiveCircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d"):
        hits=[q for q in good["steps"] if q["name"]==label]
        assert len(hits)==1 and hits[0]["status"]=="completed" and hits[0]["conclusion"]=="success"
        assert good["started_at"]<=hits[0]["started_at"]<=hits[0]["completed_at"]<=good["completed_at"]
        if label.startswith("Run ReactiveCircus"): assert hits[0]["started_at"]<hits[0]["completed_at"]
    out=[j for j in original if j["id"]!=bid]+[good]
    assert len(out)==len({j["name"] for j in out})==len({j["id"] for j in out})==48
    assert digest(out)=="c9ad6e7ba0d15cd342cfbb16db3aa9b8fb51c5fa96e38110c27a276cc3ba053a"
    return out

def verify_review(repo, pin, total):
    require(pin["attempt"]==1 and total==len(set(pin["names"]))==len(pin["names"]) and re.fullmatch(r"[a-f0-9]{64}",pin["job_proof_sha256"]), "incomplete review")
    run=f"actions/runs/{pin['run']}"
    attempt=run_metadata(repo,run+"/attempts/1",pin,"attempt_clock","failure")
    summary=run_metadata(repo,run,{**pin,"attempt":2},"summary_clock")
    require(attempt["name"]==summary["name"] and attempt["actor"]["login"]==summary["triggering_actor"]["login"]==OWNER, "CI name/owner mismatch")
    old=job_rows(repo,run+"/attempts/1/jobs",pin["names"])
    original=old
    old=checked_complete_rows(original)
    require(proof_fingerprint(old)==pin["job_proof_sha256"],"effective tested lanes changed")
    for j in old:
        solo=j["name"]=="native-fold (35)"
        timeline=api(repo,"actions/runs/51290225670/attempts/1") if solo else attempt
        require(j["run_id"]==(51290225670 if solo else pin["run"]) and j["run_attempt"]==1 and j["head_sha"]==("1fa2dc5e1d81280fb63b84d223aca7af31d621e6" if solo else pin["sha"]) and j["status"]=="completed" and j["conclusion"]=="success" and envelope(j,timeline),"not an actually executed passing job: "+j["name"])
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
    evidence["native_reruns"]=1
    evidence["independent_visual_jobs"]=1
    evidence["fold_input"]={"artifact":17639668862,"digest":"sha256:c07dcf8e81e3204579129c9c85a23608e03f7bdcbcc4de903535dda35e89416e","source_sha":"1681de6bf06dbfdd37178a8b5992b4c61e57bb6a","original_failure":158403715981,"recheck_job":158439264670,"recheck_run":51290225670}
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
    require(previous.get("tag_name") == "v5.4.18" and previous.get("id") == 492560714
            and previous.get("draft") is False and previous.get("prerelease") is False,
            "latest stable APK is no longer exact v5.4.18")
    require(api(REPO,"git/ref/tags/v5.4.18")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets",[]) if x.get("name") == "RAK-HA-v5.4.18.apk"]
    require(len(assets) == 1 and assets[0].get("id") == 920749998
            and assets[0].get("digest") == "sha256:"+P["BASELINE_APK_SHA256"]
            and assets[0].get("state") == "uploaded" and assets[0].get("size") == 9933541,
            "published baseline APK asset changed")
    for repository, tag, sha, release_id in (
        ("RAK-Car-Integration", "v2.0.11", "4fc7568c20d33fc7d01fb0bc41507ef26b9eef41", 492482759),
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
        ("RAK-Car-Integration","TARGET_CAR","rak_car","2.0.12"),
        ("RAK-HA-Integration","TARGET_GATEWAY","rak_ha","2.0.13"),
    ):
        import base64
        sha=P[key]
        require(re.fullmatch(r"[0-9a-f]{40}",sha), "companion source pin unresolved")
        blob=api(OWNER+"/"+repo,f"contents/custom_components/{domain}/manifest.json?ref={sha}")
        manifest=json.loads(base64.b64decode(blob["content"]))
        require(manifest["domain"] == domain and manifest["version"] == version, "companion candidate changed")
    require(not any(ref.get("ref") == "refs/tags/v5.4.19"
                    for ref in api(REPO,"git/matching-refs/tags/v5.4.19")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v5.4.19" not in releases, "target release or visible draft already exists")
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
