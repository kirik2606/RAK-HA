#!/usr/bin/env python3
"""Read-only trust gate for the isolated v26.12.25.2 production-staging workflow."""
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
SERVERS = ("2.0.7", "2.0.17", "26.12.25.1")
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
    "attempt": int(P["CANDIDATE_ATTEMPT"]), "check_suite_id": 139901007504,
    "workflow_path": ".github/workflows/android-calver-full-2612252.yml",
    "summary_clock": ("2026-12-25T09:34:03Z", "2026-12-25T09:34:03Z", "2026-12-25T09:36:31Z"),
    "attempt_clock": ("2026-12-25T09:34:03Z", "2026-12-25T09:34:03Z", "2026-12-25T09:36:31Z"),
    "job_proof_sha256": "4aae1e9131a6251b9eea6a8acfce62fb35575eb4726ee9c7162460816c7bb4c1",
    "names": ["full"],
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
        required=['Verify exact reviewed candidate and registered release identities', 'Repository and common offline regressions (history and lifecycle)', 'Ordinary data and request regression against shared source (synthetic only)', 'Build and lint unsigned Full, compile signed-upgrade probe', 'Package exact unsigned release and inventory', 'Run actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9']
        require(required and all(isinstance(step,str) and step for step in required),"missing scoped Full steps")
        for step in required: required_step(j,step)
    evidence={k:v for k,v in pin.items() if k not in ("names","summary_clock","attempt_clock")}
    evidence["repository"]=repo
    evidence["clock"]={"attempt":dict(zip(TIME_FIELDS,pin["attempt_clock"],strict=True)),"summary":dict(zip(TIME_FIELDS,pin["summary_clock"],strict=True))}
    evidence["native_reruns"]=0
    evidence["independent_visual_jobs"]=0
    evidence["jobs"]=[{**{k:j[k] for k in ("id","name","run_id","run_attempt","head_sha","created_at","started_at","completed_at","conclusion")},"step_timeline_sha256":fingerprint(j["steps"])} for j in sorted(old,key=lambda row:row["name"])]
    return evidence


def candidate_artifact(repo, run, source, branch, *, aid, digest, size, name):
    item = api(repo, f"actions/artifacts/{aid}")
    require(item['name']==name and item['id']==aid and item['expired'] is False
            and item['digest']=='sha256:'+digest and item['size_in_bytes']==size
            and item['workflow_run']['id']==run and item['workflow_run']['head_sha']==source
            and item['workflow_run']['head_branch']==branch, 'exact reviewed CI artifact mismatch')
    archive = subprocess.check_output(['gh','api',f'repos/{repo}/actions/artifacts/{aid}/zip'])
    require(len(archive)==size and sha256(archive).hexdigest()==digest, 'CI artifact bytes differ')
    import io, zipfile
    with zipfile.ZipFile(io.BytesIO(archive)) as z:
        require(len(z.namelist())==len(set(z.namelist())) and z.testzip() is None, 'CI artifact CRC/duplicates')
        if name.startswith('rak-release-unsigned-'):
            require(set(z.namelist())=={'candidate.apk','source-sha','SHA256SUMS','RAK-HA-v26.12.25.2-licenses.md','RAK-HA-v26.12.25.2-sbom.json'},'unsigned stage file set')
            require(z.read('source-sha').decode().strip()==source,'unsigned stage source marker')
            sums = [line.split() for line in z.read('SHA256SUMS').decode('ascii').splitlines()]
            require(len(sums)==4 and {row[1] for row in sums}==set(z.namelist())-{'SHA256SUMS'},'unsigned stage sidecar')
            require(all(sha256(z.read(name)).hexdigest()==digest for digest,name in sums),'unsigned stage sidecar mismatch')
        else:
            se_files={'RAK-HA-SE-26.12.25.2-unsigned.apk','RAK-HA-SE-26.12.25.2-unsigned.aab','source-sha'}
            require(set(z.namelist())==se_files|{'artifacts.txt','device.txt','SHA256SUMS'},'unsigned SE stage file set')
            require(z.read('source-sha').decode().strip()==source,'unsigned SE exact source marker')
            sums=[row.split() for row in z.read('SHA256SUMS').decode('ascii').splitlines()]
            require(len(sums)==3 and {row[1] for row in sums}==se_files,'unsigned SE exact sidecar set')
            require(all(sha256(z.read(name)).hexdigest()==digest for digest,name in sums),'unsigned SE sidecar mismatch')
    return {'id':aid,'digest':digest,'size':size,'name':name}


def require_store_ci():
    run=51763777484
    workflow=467874785
    suite=139901007291
    job_id=160024817589
    endpoint=f'actions/runs/{run}'
    for suffix in ('','/attempts/1'):
        r=api(REPO,endpoint+suffix)
        want={'id':run,'workflow_id':workflow,'check_suite_id':suite,'head_sha':P['CANDIDATE_SHA'],
              'head_branch':P['CANDIDATE_BRANCH'],'path':'.github/workflows/android-calver-store-2612252.yml',
              'event':'push','status':'completed','conclusion':'success','run_attempt':1}
        require(all(r[k]==v for k,v in want.items()) and r['head_repository']['full_name']==REPO
                and r['actor']['login']==r['triggering_actor']['login']==OWNER,'exact SE source CI not green')
    keys=('id','name','head_sha','run_id','run_attempt','status','conclusion','steps')
    for ep in (endpoint+'/jobs?per_page=100',endpoint+'/attempts/1/jobs?per_page=100'):
        page=api(REPO,ep); require(page['total_count']==len(page['jobs'])==1,'SE verify job count')
        j=page['jobs'][0]
        require(j['id']==job_id and j['name']=='store' and j['head_sha']==P['CANDIDATE_SHA']
                and j['run_id']==run and j['run_attempt']==1 and j['status']=='completed'
                and j['conclusion']=='success' and fingerprint({k:j[k] for k in keys})=='f3d24c8449fae617692374ef2684cf084796741479b63771b19e1b64dc6fd17e','SE CI fingerprint')
        good={step['name'] for step in j['steps'] if step['status']=='completed' and step['conclusion']=='success'}
        required={'Compile SE APK/AAB and lint only the SE variant','Run actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9','Verify exact source and SE isolation policy','Verify exact unsigned SE manifests and DEX'}
        require(required and required<=good,"SE scoped CI required steps")
    return candidate_artifact(REPO,run,P['CANDIDATE_SHA'],P['CANDIDATE_BRANCH'],aid=17840101827,
            digest='aeef640c2e93766d444ec51cf7e3e9768284ce8a59816f0d8f36c873339bf274',size=7716198,
            name='RAK-HA-SE-26.12.25.2-unsigned-check-'+P['CANDIDATE_SHA'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write-android-evidence", type=Path)
    args = parser.parse_args()
    require("PIN_" + "PENDING_" not in Path(__file__).read_text(), "DO NOT STAGE: final reviewed CI evidence pins unresolved")
    candidate = verify_review(REPO, SUCCESSOR, 1)
    candidate['unsigned_artifact']=candidate_artifact(REPO,SUCCESSOR['run'],SUCCESSOR['sha'],SUCCESSOR['branch'],
          aid=17839537479,digest='e0a113ab58a3f171a7de05710a96ef6bc0745f1a963b41018a8f2e415f538b76',size=3970147,
          name=f"rak-release-unsigned-{SUCCESSOR['run']}")
    candidate['se_unsigned_artifact']=require_store_ci()
    require(api(REPO,"git/ref/heads/"+SUCCESSOR["branch"])["object"]["sha"] == SUCCESSOR["sha"],
            "reviewed Android source branch moved")
    reviewed = api(REPO, "git/commits/"+P["CANDIDATE_SHA"])
    require(reviewed["tree"]["sha"] == P["CANDIDATE_TREE"]
            and [parent["sha"] for parent in reviewed["parents"]] == [P["CANDIDATE_PARENT"]],
            "reviewed Android source tree or parent changed")
    previous = api(REPO,"releases/latest")
    require(previous.get("tag_name") == "v26.12.25.1" and previous.get("id") == 497013074
            and previous.get("draft") is False and previous.get("prerelease") is False,
            "latest stable APK is no longer exact v26.12.25.1")
    require(api(REPO,"git/ref/tags/v26.12.25.1")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets",[]) if x.get("name") == "RAK-HA-v26.12.25.1.apk"]
    require(len(assets) == 1 and assets[0].get("id") == 938968528
            and assets[0].get("digest") == "sha256:"+P["BASELINE_APK_SHA256"]
            and assets[0].get("state") == "uploaded" and assets[0].get("size") == 10027749,
            "published baseline APK asset changed")
    for repository, tag, sha, release_id in (
        ("RAK-Car-Integration", "v26.12.25.1", "5143efde2331ccbbd66496f5319b40624817b59a", 496972135),
        ("RAK-HA-Integration", "v26.12.25.1", "358a2c1c6d0acdab4a100d6fb1988eeaa20037fc", 496973089),
    ):
        companion = OWNER+"/"+repository
        now = api(companion,"releases/latest")
        require(now.get("tag_name") == tag and now.get("id") == release_id and now.get("draft") is False and now.get("prerelease") is False
                and api(companion,"git/ref/tags/"+tag)["object"]["sha"] == sha,
                f"unchanged public companion no longer matches: {repository}")
    require(api(REPO,"contents/README.md?ref=main")["sha"] == "722a9b44d0bcadb853ffcbeb3547496d7ca7c806",
            "current public README changed")
    for repo, key, domain, version in (
        ("RAK-Car-Integration","TARGET_CAR","rak_car","26.12.25.1"),
        ("RAK-HA-Integration","TARGET_GATEWAY","rak_ha","26.12.25.1"),
    ):
        import base64
        sha=P[key]
        require(re.fullmatch(r"[0-9a-f]{40}",sha), "companion source pin unresolved")
        blob=api(OWNER+"/"+repo,f"contents/custom_components/{domain}/manifest.json?ref={sha}")
        manifest=json.loads(base64.b64decode(blob["content"]))
        require(manifest["domain"] == domain and manifest["version"] == version, "companion candidate changed")
    require(not any(ref.get("ref") == "refs/tags/v26.12.25.2"
                    for ref in api(REPO,"git/matching-refs/tags/v26.12.25.2")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v26.12.25.2" not in releases, "target release or visible draft already exists")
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

