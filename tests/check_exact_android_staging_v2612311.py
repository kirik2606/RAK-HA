#!/usr/bin/env python3
"""Read-only trust gate for the isolated v26.12.31.1 production-staging workflow."""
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
SERVERS = ("2.0.7", "26.12.25.1", "26.12.30.1")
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
    "attempt": int(P["CANDIDATE_ATTEMPT"]), "check_suite_id": 143104382140,
    "workflow_path": ".github/workflows/android-calver-full-2612311.yml",
    "summary_clock": ("2026-12-31T05:32:37Z", "2026-12-31T05:32:37Z", "2026-12-31T05:54:54Z"),
    "attempt_clock": ("2026-12-31T05:32:37Z", "2026-12-31T05:32:37Z", "2026-12-31T05:54:55Z"),
    "job_proof_sha256": "4aa1fc92e569f729beb83de424b05fbdaaf6ccdf53943e1c1b28f07828b95f71",
    "names": [*COMMON, "native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {api}, Integration {v})" for api in APIS for v in SERVERS),
              *(f"{name} ({api})" for api in APIS for name in ("visual-smoke", "native-fold")),
              *(f"native-rail ({api})" for api in APIS[1:]),
              *(f"disposable-signed-migration ({api}, 26.12.30.1)" for api in ("29", "37.0"))],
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
            require(set(z.namelist())=={'candidate.apk','source-sha','SHA256SUMS','RAK-HA-v26.12.31.1-licenses.md','RAK-HA-v26.12.31.1-sbom.json'},'unsigned stage file set')
            require(z.read('source-sha').decode().strip()==source,'unsigned stage source marker')
            sums = [line.split() for line in z.read('SHA256SUMS').decode('ascii').splitlines()]
            require(len(sums)==4 and {row[1] for row in sums}==set(z.namelist())-{'SHA256SUMS'},'unsigned stage sidecar')
            require(all(sha256(z.read(name)).hexdigest()==digest for digest,name in sums),'unsigned stage sidecar mismatch')
        else:
            se_files={'RAK-HA-SE-26.12.31.1-unsigned.apk','RAK-HA-SE-26.12.31.1-unsigned.aab','source-sha'}
            require(set(z.namelist())==se_files|{'artifacts.txt','device.txt','SHA256SUMS'},'unsigned SE stage file set')
            require(z.read('source-sha').decode().strip()==source,'unsigned SE exact source marker')
            sums=[row.split() for row in z.read('SHA256SUMS').decode('ascii').splitlines()]
            require(len(sums)==3 and {row[1] for row in sums}==se_files,'unsigned SE exact sidecar set')
            require(all(sha256(z.read(name)).hexdigest()==digest for digest,name in sums),'unsigned SE sidecar mismatch')
    return {'id':aid,'digest':digest,'size':size,'name':name}


def require_store_ci():
    run=52909253154
    workflow=475266066
    suite=143104382157
    job_id=163802456256
    endpoint=f'actions/runs/{run}'
    for suffix in ('','/attempts/1'):
        r=api(REPO,endpoint+suffix)
        want={'id':run,'workflow_id':workflow,'check_suite_id':suite,'head_sha':P['CANDIDATE_SHA'],
              'head_branch':P['CANDIDATE_BRANCH'],'path':'.github/workflows/android-calver-store-2612311.yml',
              'event':'push','status':'completed','conclusion':'success','run_attempt':1}
        require(all(r[k]==v for k,v in want.items()) and r['head_repository']['full_name']==REPO
                and r['actor']['login']==r['triggering_actor']['login']==OWNER,'exact SE source CI not green')
    keys=('id','name','head_sha','run_id','run_attempt','status','conclusion','steps')
    for ep in (endpoint+'/jobs?per_page=100',endpoint+'/attempts/1/jobs?per_page=100'):
        page=api(REPO,ep); require(page['total_count']==len(page['jobs'])==1,'SE verify job count')
        j=page['jobs'][0]
        require(j['id']==job_id and j['name']=='store' and j['head_sha']==P['CANDIDATE_SHA']
                and j['run_id']==run and j['run_attempt']==1 and j['status']=='completed'
                and j['conclusion']=='success' and fingerprint({k:j[k] for k in keys})=='bad6b2b10da128182d8eb3aee9d6d6e0f88df2c4e37316336829c8a53abf78b3','SE CI fingerprint')
        good={step['name'] for step in j['steps'] if step['status']=='completed' and step['conclusion']=='success'}
        required={'Compile SE APK/AAB and lint only the SE variant','Run actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9','Verify exact source and SE isolation policy','Verify exact unsigned SE manifests and DEX'}
        require(required and required<=good,"SE scoped CI required steps")
    return candidate_artifact(REPO,run,P['CANDIDATE_SHA'],P['CANDIDATE_BRANCH'],aid=18306714701,
            digest='a3215f1433d2feea11537b8828e4865fb3824a43d3badfd0fa176f2bc0f905bf',size=7736029,
            name='RAK-HA-SE-26.12.31.1-unsigned-check-'+P['CANDIDATE_SHA'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write-android-evidence", type=Path)
    args = parser.parse_args()
    require("PIN_" + "PENDING_" not in Path(__file__).read_text(), "DO NOT STAGE: final reviewed CI evidence pins unresolved")
    candidate = verify_review(REPO, SUCCESSOR, 32)
    candidate['unsigned_artifact']=candidate_artifact(REPO,SUCCESSOR['run'],SUCCESSOR['sha'],SUCCESSOR['branch'],
          aid=18306204174,digest='af0939fa22e4ca776dfd98030d52352c61db21f2d3d538c8d4a781964ec1fe4f',size=3981432,
          name=f"rak-release-unsigned-{SUCCESSOR['run']}")
    candidate['se_unsigned_artifact']=require_store_ci()
    require(api(REPO,"git/ref/heads/"+SUCCESSOR["branch"])["object"]["sha"] == SUCCESSOR["sha"],
            "reviewed Android source branch moved")
    reviewed = api(REPO, "git/commits/"+P["CANDIDATE_SHA"])
    require(reviewed["tree"]["sha"] == P["CANDIDATE_TREE"]
            and [parent["sha"] for parent in reviewed["parents"]] == [P["CANDIDATE_PARENT"]],
            "reviewed Android source tree or parent changed")
    previous = api(REPO,"releases/latest")
    require(previous.get("tag_name") == "v26.12.30.1" and previous.get("id") == 503686356
            and previous.get("draft") is False and previous.get("prerelease") is False,
            "latest stable APK is no longer exact v26.12.30.1")
    require(api(REPO,"git/ref/tags/v26.12.30.1")["object"]["sha"] == P["BASELINE_SHA"], "baseline tag moved")
    assets = [x for x in previous.get("assets",[]) if x.get("name") == "RAK-HA-v26.12.30.1.apk"]
    require(len(assets) == 1 and assets[0].get("id") == 970661942
            and assets[0].get("digest") == "sha256:"+P["BASELINE_APK_SHA256"]
            and assets[0].get("state") == "uploaded" and assets[0].get("size") == 10048229,
            "published baseline APK asset changed")
    for repository, tag, sha, release_id in (
        ("RAK-Car-Integration", "v26.12.30.1", "c31e5fad0e7496ccc212e65f2c7acc3fe5ca887a", 503652178),
        ("RAK-HA-Integration", "v26.12.30.1", "8e1a26d86a8dbb97151100719ef02069da6040f5", 503681815),
    ):
        companion = OWNER+"/"+repository
        now = api(companion,"releases/latest")
        require(now.get("tag_name") == tag and now.get("id") == release_id and now.get("draft") is False and now.get("prerelease") is False
                and api(companion,"git/ref/tags/"+tag)["object"]["sha"] == sha,
                f"unchanged public companion no longer matches: {repository}")
    require(api(REPO,"contents/README.md?ref=main")["sha"] == "b41cd16c981f09f09de80081a0b97157b8d8bddf",
            "current public README changed")
    for repo, key, domain, version in (
        ("RAK-Car-Integration","TARGET_CAR","rak_car","26.12.30.1"),
        ("RAK-HA-Integration","TARGET_GATEWAY","rak_ha","26.12.30.1"),
    ):
        import base64
        sha=P[key]
        require(re.fullmatch(r"[0-9a-f]{40}",sha), "companion source pin unresolved")
        blob=api(OWNER+"/"+repo,f"contents/custom_components/{domain}/manifest.json?ref={sha}")
        manifest=json.loads(base64.b64decode(blob["content"]))
        require(manifest["domain"] == domain and manifest["version"] == version, "companion candidate changed")
    require(not any(ref.get("ref") == "refs/tags/v26.12.31.1"
                    for ref in api(REPO,"git/matching-refs/tags/v26.12.31.1")), "target tag already exists")
    releases = subprocess.check_output(
        ["gh", "api", "--paginate", f"repos/{REPO}/releases?per_page=100",
         "--jq", ".[].tag_name"], text=True).splitlines()
    require("v26.12.31.1" not in releases, "target release or visible draft already exists")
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

