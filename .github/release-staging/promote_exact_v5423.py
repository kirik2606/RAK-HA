"""One exact stable Full promotion, gated on the independently verified signed SE.
Run --verify-only on a read-only token first. No rebuild or secret loading.
"""
import argparse,hashlib,io,json,os,re,subprocess,time,urllib.request,urllib.error,zipfile
from pathlib import Path
from datetime import datetime, timezone
REPO="kirik2606/RAK-HA"
SOURCE="6f9a4a9dad5eaaab793117db3e7967ac994430bb"; TREE="3cf608af47c6090d5f314ab7e245fd01e853be39"; PARENT="a9279a33b047f2af100f7d076e73069dc08ecd10"
BRANCH="release/audit-fixes-v5423"; PROMOTION="promotion/5.4.23-exact-signed-pair-v3"
FULL_BRANCH="staging/5.4.23-exact-signed-artifact-verified"; SE_BRANCH="staging/RAK-HA-SE-5.4.23-exact-signed-v1"
FULL_STAGE="9cf3b5dda5c70464a3782d85d8789afe7a1294c1"; SE_STAGE="2820d7aa0a8ed494053a7cc503e13c98719420bb"
TAG="v5.4.23"; APK="RAK-HA-v5.4.23.apk"; SUMS="RAK-HA-v5.4.23-SHA256SUMS"
FILES={APK,SUMS,"RAK-HA-v5.4.23-licenses.md","RAK-HA-v5.4.23-sbom.json"}
SA="RAK-HA-SE-5.4.23.apk"; SB="RAK-HA-SE-5.4.23.aab"
SIGNER="0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef"
OLD_FULL="355c21810e4fcf0ab9cbf5515e027073798f105eacc244f815480c3e58ca7b70"
OLD_SE="c33f5b9ed41d94b502531b1297e44b8935285bb602b88c3c9311f6a1a200d629"
def need(ok,msg):
    if not ok:raise RuntimeError("REFUSED: "+msg)
def sha(b):return hashlib.sha256(b).hexdigest()
def fingerprint(value):return sha(json.dumps(value,sort_keys=True,separators=(",",":"),ensure_ascii=True).encode())
def gh(path,repo=REPO,*,opt=(),data=None):
    return subprocess.check_output(["gh","api",*opt,f"repos/{repo}/{path}"],input=data)
def get(path,repo=REPO):return json.loads(gh(path,repo))
def git(*a):return subprocess.check_output(["git",*a],text=True).strip()
def context():
    e=os.environ
    need(e["GITHUB_REPOSITORY"]==REPO and e["GITHUB_REF"]=="refs/heads/"+PROMOTION and e["GITHUB_ACTOR"]==e["GITHUB_TRIGGERING_ACTOR"]=="kirik2606"
         and e["GITHUB_EVENT_NAME"]=="push" and e["GITHUB_RUN_ATTEMPT"]=="1" and e["GITHUB_SHA"]==e["GITHUB_WORKFLOW_SHA"],"reviewed promotion context")
    for branch,s in ((PROMOTION,e["GITHUB_SHA"]),(BRANCH,SOURCE),(FULL_BRANCH,FULL_STAGE),(SE_BRANCH,SE_STAGE)):
        need(get("git/ref/heads/"+branch)["object"]["sha"]==s,"reviewed ref moved: "+branch)
    c=get("git/commits/"+SOURCE)
    need(c["tree"]["sha"]==TREE and [p["sha"] for p in c["parents"]]==[PARENT],"candidate lineage")
    for commit,files in ((e["GITHUB_SHA"],{".github/workflows/promote-exact-android-v5423.yml",".github/release-staging/promote_exact_v5423.py"}),
                  (FULL_STAGE,{".github/workflows/stage-exact-android-v5423.yml","tests/check_exact_android_staging_v5423.py"}),
                  (SE_STAGE,{".github/workflows/stage-exact-android-se-v5423.yml"})):
        c=get("commits/"+commit)
        need([p["sha"] for p in c["parents"]]==[SOURCE] and {(f["filename"],f["status"]) for f in c["files"]}=={(f,"added") for f in files},"direct reviewed child files")
def previous():
    r=get("releases/latest")
    need(r["id"]==495152982 and r["tag_name"]=="v5.4.22" and not r["draft"] and not r["prerelease"] and
         get("commits/v5.4.22")["sha"]=="1ecedb227a47cae34ea07180084c13bf8af77953" and
         sum(a["id"]==930131338 and a["digest"]=="sha256:"+OLD_FULL and a["size"]==9986789 and a["name"]=="RAK-HA-v5.4.22.apk" and a["state"]=="uploaded" for a in r["assets"])==1,"prior actual stable APK")
    result=subprocess.run(["git","ls-remote","--exit-code","https://github.com/"+REPO+".git","refs/tags/"+TAG],capture_output=True,timeout=30)
    need(result.returncode==2 and not result.stdout,"target tag already exists or could not establish absence")
def public_peer_json(repo,endpoint):
    # The companion repositories are already *public*. Use the explicit public
    # representation, not a token scoped to the Android repository or a cached
    # pre-publication draft view. No credentials are sent to public endpoints.
    nonce=f"{os.environ.get('GITHUB_RUN_ID','local')}-{time.time_ns()}"
    url=f"https://api.github.com/repos/{repo}/{endpoint}?observation={nonce}"
    request=urllib.request.Request(url,headers={"Accept":"application/vnd.github+json",
        "X-GitHub-Api-Version":"2022-11-28","Cache-Control":"no-cache, no-store",
        "Pragma":"no-cache","User-Agent":"RAK-exact-release-verifier"})
    with urllib.request.urlopen(request,timeout=20) as response:
        return json.load(response)
def public_peer_bytes(url):
    request=urllib.request.Request(url,headers={"Cache-Control":"no-cache","Pragma":"no-cache",
        "User-Agent":"RAK-exact-release-verifier"})
    with urllib.request.urlopen(request,timeout=45) as response:
        return response.read(5_000_000)
def peer_match(label,actual,wanted):
    # On a mismatch show the precise public identity fields, never headers,
    # credentials, or raw HTTP bodies. Missing metadata is a failed check.
    diff={k:{"actual":actual.get(k),"expected":v} for k,v in wanted.items() if actual.get(k)!=v}
    need(not diff,label+" "+json.dumps(diff,sort_keys=True,ensure_ascii=True))
def peer_once(repo,tag,source,rid,n,aid,side,hs,hside,size):
    need(re.fullmatch(r"[a-f0-9]{40}",source) and re.fullmatch(r"[a-f0-9]{64}",hs)
         and re.fullmatch(r"[a-f0-9]{64}",hside),repo+" malformed local peer pin")
    release=public_peer_json(repo,"releases/latest")
    peer_match(repo+" latest",release,{"id":rid,"tag_name":tag,"draft":False,"prerelease":False})
    need(bool(release.get("published_at")),repo+" latest missing publication timestamp")
    peer_match(repo+" tag source",public_peer_json(repo,"commits/"+tag),{"sha":source})
    rows=release.get("assets",[])
    assets={a["name"]:a for a in rows}
    need(len(rows)==len(assets)==2 and set(assets)=={n,n+".sha256"},repo+" exact asset set "+str(sorted(assets)))
    # Both the fresh Latest list and the canonical numeric asset API must
    # independently agree with the sealed identities. No digest fallback.
    for name,id,dig,expected_size in ((n,aid,hs,size),(n+".sha256",side,hside,78 if n=="rak_car.zip" else 84)):
        url=f"https://github.com/{repo}/releases/download/{tag}/{name}"
        want={"id":id,"name":name,"digest":"sha256:"+dig,"state":"uploaded","browser_download_url":url,"size":expected_size}
        peer_match(repo+" latest asset "+name,assets[name],want)
        peer_match(repo+" numeric asset "+name,public_peer_json(repo,f"releases/assets/{id}"),want)
        b=public_peer_bytes(url)
        need(len(b)==expected_size and sha(b)==dig,repo+" public asset bytes "+name+" sha256="+sha(b)+" bytes="+str(len(b)))
        if name!=n:need(b.decode("ascii").split()==[hs,n],repo+" peer sidecar "+name)
    print("PUBLIC_PEER_VERIFIED",repo,tag,rid,aid,side,hs,hside,flush=True)
def peers():
    for repo,tag,s,rid,n,aid,side,hs,hside,size in (
        ("kirik2606/RAK-Car-Integration","v2.0.17","25e0e50329cf34dd58cb1acf3b2eff48b95f2d69",
         495895442,"rak_car.zip",933585340,933585441,"48eba3228741c48a372fb60836f3bdd1da3be618bdaeb4b8ca5c9492776b2dd5","8c871c08e81ef868564063ae16917bf7448946a4d469a2ab7960ae78a0e0c2cb",153472),
        ("kirik2606/RAK-HA-Integration","v2.0.15","44e1941ca462fff08e650b1388d8b6001add415b",
         495896713,"rak_ha-2.0.15.zip",933590969,933590901,"75f77b617935a63f3793b2a523bb882d119e6b9ea1f26b8061827ba6824b0619","8ccb0dde4b95f612f93fcdaa454cea0ab368bfa38d4a40b6c444c24b978f71eb",117491)):
        # A recently published release may be visible through Latest while
        # individual public metadata is still propagating. Retry reads only.
        # Every retry starts again at the pinned release + commit; no partial
        # previous success, legacy digest, changed id, or missing field counts.
        for attempt in range(5):
            try:
                peer_once(repo,tag,s,rid,n,aid,side,hs,hside,size)
                break
            except (RuntimeError,urllib.error.URLError,TimeoutError,KeyError,ValueError,TypeError) as error:
                print("PUBLIC_PEER_READ_RECHECK",repo,tag,"attempt",attempt+1,type(error).__name__,str(error),flush=True)
                if attempt==4:raise
                time.sleep((1,3,6,10)[attempt])
def jobs(run,workflow,s,branch,path,ids,*,digest=None,store_digest=None,steps=None):
    base=f"actions/runs/{run}"
    for ep in (base,base+"/attempts/1"):
        r=get(ep);want={"id":run,"workflow_id":workflow,"head_sha":s,"head_branch":branch,"path":path,"event":"push",
                       "status":"completed","conclusion":"success","run_attempt":1}
        need(all(r[k]==v for k,v in want.items()) and r["head_repository"]["full_name"]==r["repository"]["full_name"]==REPO
             and r["actor"]["login"]==r["triggering_actor"]["login"]=="kirik2606","exact reviewed run")
    page=get(base+"/attempts/1/jobs?per_page=100");rs=page["jobs"]
    need(page["total_count"]==len(rs)==len(ids) and {j["name"]:j["id"] for j in rs}==ids and
         all(j["run_id"]==run and j["run_attempt"]==1 and j["head_sha"]==s and j["head_branch"]==branch and j["status"]=="completed" and j["conclusion"]=="success" for j in rs),"exact reviewed jobs")
    if digest:
        fields=("id","name","run_id","run_attempt","head_sha","head_branch","workflow_name","created_at","started_at","completed_at","status","conclusion","steps")
        need(fingerprint([{k:j[k] for k in fields} for j in sorted(rs,key=lambda j:j["id"])])==digest,"full job timeline receipt")
    if store_digest:
        fields=("id","name","head_sha","run_id","run_attempt","status","conclusion","steps")
        need(len(rs)==1 and fingerprint({k:rs[0][k] for k in fields})==store_digest,"SE job timeline receipt")
    for j in rs:
        good={x["name"] for x in j["steps"] if x["status"]=="completed" and x["conclusion"]=="success"}
        need(set((steps or {}).get(j["name"],()))<=good,"required actual step")
def archive(aid,run,s,branch,digest,size,name):
    a=get(f"actions/artifacts/{aid}");w=a["workflow_run"]
    need(a["id"]==aid and a["digest"]=="sha256:"+digest and a["name"]==name and not a["expired"] and a["size_in_bytes"]==size
         and w["id"]==run and w["head_sha"]==s and w["head_branch"]==branch,"sealed artifact")
    need(datetime.fromisoformat(a["expires_at"].replace("Z","+00:00"))>datetime.now(timezone.utc),"signed artifact expires")
    repo_id=get("actions/runs/"+str(run))["repository"]["id"]
    need(w.get("repository_id")==repo_id and w.get("head_repository_id")==repo_id,"foreign artifact")
    raw=gh(f"actions/artifacts/{aid}/zip");need(sha(raw)==digest and len(raw)==size,"sealed archive bytes")
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        ns=z.namelist();need(len(ns)==len(set(ns)) and z.testzip() is None and all(re.fullmatch(r"[A-Za-z0-9._-]+",n) for n in ns),"archive path/CRC")
        return {n:z.read(n) for n in ns}
def checksums(v,n,expected):
    rows=[re.fullmatch(r"([a-f0-9]{64}) [ *]([A-Za-z0-9._-]+)",line) for line in v[n].decode("ascii").splitlines()]
    need(len(rows)==len(expected) and all(rows) and {m[2] for m in rows}==expected and all(sha(v[m[2]])==m[1] for m in rows),"sidecar "+n)
def clean_candidate(prod):
    head=git("-C",str(prod),"rev-parse","HEAD");tree=git("-C",str(prod),"rev-parse","HEAD^{tree}")
    dirty=git("-C",str(prod),"status","--porcelain","--untracked-files=all")
    need(head==SOURCE and tree==TREE and not dirty,
         "clean exact candidate: head="+head+" tree="+tree+" status="+repr(dirty))
def verify_pair(folder):
    context();previous();peers()
    ids={"android-api-v2 (API 29, Integration 2.0.14)":159319995286,"android-api-v2 (API 29, Integration 2.0.15)":159319995434,"android-api-v2 (API 29, Integration 2.0.7)":159319995359,"android-api-v2 (API 35, Integration 2.0.14)":159319995338,"android-api-v2 (API 35, Integration 2.0.15)":159319995389,"android-api-v2 (API 35, Integration 2.0.7)":159319995320,"android-api-v2 (API 36, Integration 2.0.14)":159319995415,"android-api-v2 (API 36, Integration 2.0.15)":159319995379,"android-api-v2 (API 36, Integration 2.0.7)":159319995402,"android-api-v2 (API 37.0, Integration 2.0.14)":159319995361,"android-api-v2 (API 37.0, Integration 2.0.15)":159319995369,"android-api-v2 (API 37.0, Integration 2.0.7)":159319995462,"dependency-review":159318574162,"disposable-signed-migration (29, 5.4.22)":159319995046,"disposable-signed-migration (37.0, 5.4.22)":159319995022,"exact-candidate":159318573597,"history-secrets":159318574089,"native-fold (29)":159319995155,"native-fold (35)":159319995125,"native-fold (36)":159319995087,"native-fold (37.0)":159319995086,"native-mechanics":159319994969,"native-rail (35)":159319995082,"native-rail (36)":159319995036,"native-rail (37.0)":159319995048,"safety-and-lint":159318685023,"tecel-cross-layer-exact":159318684916,"tecel-next-product-contracts":159318684897,"visual-smoke (29)":159319995173,"visual-smoke (35)":159319995180,"visual-smoke (36)":159319995236,"visual-smoke (37.0)":159319995051}
    expected={"exact-candidate","safety-and-lint","history-secrets","dependency-review","native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {x}, Integration {v})" for x in ("29","35","36","37.0") for v in ("2.0.7","2.0.14","2.0.15")),
              *(f"{name} ({x})" for x in ("29","35","36","37.0") for name in ("visual-smoke","native-fold")),
              *(f"native-rail ({x})" for x in ("35","36","37.0")),*(f"disposable-signed-migration ({x}, 5.4.22)" for x in ("29","37.0"))}
    need(set(ids)==expected and len(ids)==32,"bounded exact CI")
    jobs(51549723666,466600624,SOURCE,BRANCH,".github/workflows/audit-fixes-verify-v5423.yml",ids,digest="19d5c5151ffa3d183f3e4d63f8fa85f8a84a0fa435368427f55e70bed79ae3f4")
    jobs(51549723657,466600623,SOURCE,BRANCH,".github/workflows/store-audit-fixes-verify-v5423.yml",{"verify":159318518263},store_digest="bf8b4bd1eeba0ce88486dcb481dcbb938c5f068be4f0316aa243ff1cd7dbbcfb")
    stage_ids={"exact-signed-upgrade":159331879982,"verify-review":159331699234};need(set(stage_ids)=={"verify-review","exact-signed-upgrade"},"Full stage jobs")
    jobs(51553718611,466635986,FULL_STAGE,FULL_BRANCH,".github/workflows/stage-exact-android-v5423.yml",stage_ids,
         steps={"exact-signed-upgrade":["Signed in-place upgrade of untouched v5.4.22 on API29","Signed in-place upgrade of untouched v5.4.22 on API37",
                                       "Verify the tested signed bytes again and stage final files only"]})
    jobs(51555307387,466644923,SE_STAGE,SE_BRANCH,".github/workflows/stage-exact-android-se-v5423.yml",{"exact-stage":159336951367},
         steps={"exact-stage":["Independently verify signed bytes and unchanged standard release","Install exact production SE beside exact pending Full and verify signed 162-to-163 migration","Verify the exact files before delivery"]})
    f=archive(17755337333,51553718611,FULL_STAGE,FULL_BRANCH,"db09b80f533c9d9cfb67b6fe849956ab937a1dc94abda8020cab0d319fabbbf6",3978058,
              "rak-android-5.4.23-signed-staging-"+str(51553718611)+"-"+FULL_STAGE)
    s=archive(17755492096,51555307387,SE_STAGE,SE_BRANCH,"6633bae3a2c326b38a2e5f489a4aab9b15bd4d8a09a62f05b40df619f5466770",7728980,"RAK-HA-SE-5.4.23-signed-staging-"+SE_STAGE)
    need(set(f)==FILES|{"android-ci-job-evidence.json","staging-receipt.json","aapt.txt","apksigner.txt","STAGING-SHA256SUMS"} and
         set(s)=={SA,SB,"RAK-HA-SE-5.4.23-licenses.md","RAK-HA-SE-5.4.23-sbom.json","verification.txt","provenance.txt","signed-install.txt","SHA256SUMS"},"exact artifact file sets")
    checksums(f,SUMS,FILES-{SUMS});checksums(f,"STAGING-SHA256SUMS",set(f)-{"STAGING-SHA256SUMS"});checksums(s,"SHA256SUMS",set(s)-{"SHA256SUMS"})
    need(sha(f[APK])=="e65ed0ddea5d2d67a4eeba75f3a002c06860edf300d31e6f4c137be0263204c6" and sha(s[SA])=="e6834494933c838d3eb9f46719e82b120db7b2c346ba23bb61c4439dd2739e20" and sha(s[SB])=="d2798a433dfd2636cc5d4c958505fe27f28077a97f1e71a55d74d3bc2bf23e3d","reviewed signed payloads")
    receipt=json.loads(f["staging-receipt.json"]);ci=json.loads(f["android-ci-job-evidence.json"])["candidate"]
    need(receipt["source_commit"]==SOURCE and receipt["source_tree"]==TREE and receipt["repository"]==REPO and
         receipt["version"]=="5.4.23" and receipt["version_code"]==163 and receipt["staging_commit"]==FULL_STAGE and receipt["staging_run"]==51553718611
         and receipt["apk_sha256"]==sha(f[APK]) and receipt["signer_sha256"]==SIGNER and receipt["previous_apk_sha256"]==OLD_FULL
         and receipt["reviewed_run"]==51549723666 and receipt["reviewed_attempt"]==1 and receipt["successor_reviewed_jobs"]==32
         and receipt["android_ci_job_evidence_sha256"]==sha(f["android-ci-job-evidence.json"]) and ci["sha"]==SOURCE
         and ci["run"]==51549723666 and ci["job_proof_sha256"]=="19d5c5151ffa3d183f3e4d63f8fa85f8a84a0fa435368427f55e70bed79ae3f4"
         and set(receipt["upgrade"])=={"api29","api37","api37_from_5_4_21"} and
         all(x["tested_apk_sha256"]==sha(f[APK]) and x["production_updater_verified"] is True and x["migration_probe_passes"]==3 for x in receipt["upgrade"].values()),"Full signed migration receipts")
    lines=s["signed-install.txt"].decode("utf-8").splitlines()
    need(any(x.startswith("PASS: exact signed Full 5.4.23 and SE 5.4.22-to-5.4.23 migrate;") for x in lines) and
         {"full_apk_sha256="+sha(f[APK]),"old_se_apk_sha256="+OLD_SE,"tested_new_se_apk_sha256="+sha(s[SA]),"signer_sha256="+SIGNER}<=set(lines),"SE migration/coinstall proof")
    need({"source="+SOURCE,"tree="+TREE,"ci="+str(51549723657)+"/1","evidence=bf8b4bd1eeba0ce88486dcb481dcbb938c5f068be4f0316aa243ff1cd7dbbcfb","signer="+SIGNER}<=set(s["provenance.txt"].decode("ascii").splitlines()),"SE CI identity")
    folder.mkdir();(folder/APK).write_bytes(f[APK])
    for n in (SA,SB,"signed-install.txt","provenance.txt"):(folder/n).write_bytes(s[n])
    prod=Path("product").resolve()
    clean_candidate(prod)
    sdk=Path(os.environ["ANDROID_HOME"]);bt=Path(os.environ["RUNNER_TEMP"])/"bundletool.jar"
    need(sha(bt.read_bytes())=="a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29","bundletool pin")
    subprocess.run(["python3","-B",str(prod/"tests/store/release_pair.py"),"--checkout",str(prod),"verify-signed","--full-apk",str(folder/APK),
         "--se-apk",str(folder/SA),"--se-aab",str(folder/SB),"--certificate-sha256",SIGNER,"--provenance",str(folder/"provenance.txt"),
         "--signed-install",str(folder/"signed-install.txt"),"--bundletool",str(bt),"--aapt",str(sdk/"build-tools/36.0.0/aapt"),
         "--apksigner",str(sdk/"build-tools/36.0.0/apksigner"),"--apkanalyzer",str(sdk/"cmdline-tools/latest/bin/apkanalyzer")],check=True,
         env={**os.environ,"PYTHONDONTWRITEBYTECODE":"1"})
    # The verifier imports a local module; do not generate __pycache__ in the
    # product checkout. Recheck exact head, tree and *all* untracked files.
    clean_candidate(prod)
    print("PAIR_VERIFIED",SOURCE,TREE,sha(f[APK]),sha(s[SA]),sha(s[SB]),flush=True)
    return {n:f[n] for n in FILES}
def metadata(r,rid,draft,values,ids):
    need(r["id"]==rid and r["tag_name"]==TAG and r["target_commitish"]==SOURCE and r["draft"] is draft and not r["prerelease"] and
         len(r["assets"])==len(values) and {a["name"]:a["id"] for a in r["assets"]}==ids,"exact release identity/assets")
    for a in r["assets"]:need(a["state"]=="uploaded" and a["size"]==len(values[a["name"]]) and a["digest"]=="sha256:"+sha(values[a["name"]]),"asset digest")
    return r["assets"]
# v2 write job created this exact private draft and verified all four uploaded
# assets before its clean-check refusal. Never create or re-upload a release.
DRAFT_ID=495903508
DRAFT_ASSETS={
 "RAK-HA-v5.4.23-licenses.md":(933619812,24399,"2955bfed2e2f4d7824744da7b56cf4175f9abbb41f180413c9270dd35feb008d"),
 "RAK-HA-v5.4.23-sbom.json":(933619871,41664,"833c4189cfd4aa3e102606808564c6bc470fd861e8ce69c318d2b3440208f64a"),
 "RAK-HA-v5.4.23-SHA256SUMS":(933619763,269,"f15318642adeb25d6ec7c0e9cd1234c06afab1d6117da78d5d48bb1d28585335"),
 "RAK-HA-v5.4.23.apk":(933619934,9990885,"e65ed0ddea5d2d67a4eeba75f3a002c06860edf300d31e6f4c137be0263204c6"),
}
def draft_payload(values):
    need(set(values)==set(DRAFT_ASSETS)==FILES,"complete exact draft file set")
    need(all(re.fullmatch(r"[a-f0-9]{64}",dig) and sha(values[n])==dig and len(values[n])==size
             for n,(id,size,dig) in DRAFT_ASSETS.items()),"draft pins match tested signed payload")
    return {n:id for n,(id,_,_) in DRAFT_ASSETS.items()}
def expected_notes():
    notes=git("-C","product","show","HEAD:CHANGELOG.md")
    m=re.search(r"(?m)^#{1,3}\s+(?:v)?5\.4\.23(?:\s|$).*?(?=^#{1,3}\s+(?:v)?5\.4\.\d+\b|\Z)",notes,re.S|re.M)
    need(m,"actual changelog notes")
    return m[0].strip()
def draft_guard(values,notes,*,readback):
    ids=draft_payload(values)
    matching=gh("releases?per_page=100",opt=("--paginate","--jq",'.[] | select(.tag_name=="'+TAG+'") | .id')).decode("ascii").splitlines()
    need(matching==[str(DRAFT_ID)],"expected exactly one matching, already-created private draft")
    r=get(f"releases/{DRAFT_ID}")
    need(r["name"]=="RAK HA 5.4.23" and r["body"]==notes and r.get("published_at") is None,"exact already-prepared draft title, notes and privacy")
    for a in metadata(r,DRAFT_ID,True,values,ids):
        if readback:
            need(gh(f"releases/assets/{a['id']}",opt=("-H","Accept: application/octet-stream"))==values[a["name"]],
                 "existing draft verified bytes "+a["name"])
    return ids
def main():
    parser=argparse.ArgumentParser();parser.add_argument("--publish",action="store_true");args=parser.parse_args()
    root=Path(os.environ["RUNNER_TEMP"]);values=verify_pair(root/"pair-verified")
    ids=draft_payload(values)
    if not args.publish:
        # Read-only token verifies the signed candidate and exact draft asset
        # pins. The private-draft readback belongs to the write-authorized
        # job below; a read-only token may not be allowed to see drafts.
        print("EXACT_RESUME_PINS_VERIFIED",DRAFT_ID,flush=True)
        return
    notes=expected_notes()
    # Full CI/artifact/migration/signature/peer gate has already run, on a
    # clean exact checkout. No intervening mutation precedes this readback.
    draft_guard(values,notes,readback=True)
    context();previous();peers();clean_candidate(Path("product").resolve())
    draft_guard(values,notes,readback=False)
    print("EXISTING_PRIVATE_DRAFT_VERIFIED",DRAFT_ID,SOURCE,flush=True)
    # Sole write in this resume. Never POST/upload/delete; never retry the
    # PATCH after an uncertain result. On failure inspect the numeric release.
    r=json.loads(gh(f"releases/{DRAFT_ID}",opt=("--method","PATCH","--input","-"),
        data=json.dumps({"draft":False,"prerelease":False,"make_latest":"true"}).encode()))
    print("ANDROID_PATCH_PUBLISHED",DRAFT_ID,SOURCE,flush=True);metadata(r,DRAFT_ID,False,values,ids)
    for count in range(20):
        try:
            r=get("releases/latest");need(get("commits/"+TAG)["sha"]==SOURCE,"public tagged source")
            need(r.get("published_at"),"published timestamp")
            for a in metadata(r,DRAFT_ID,False,values,ids):
                url=f"https://github.com/{REPO}/releases/download/{TAG}/{a['name']}"
                need(a["browser_download_url"]==url,"public asset URL")
                with urllib.request.urlopen(url,timeout=60) as response:need(response.read(len(values[a["name"]])+1)==values[a["name"]],"public byte readback")
            print("ANDROID_PUBLIC_LATEST",DRAFT_ID,SOURCE,flush=True);return
        except (RuntimeError,OSError,subprocess.SubprocessError):
            if count==19:raise
            time.sleep(3)
if __name__=="__main__":main()
