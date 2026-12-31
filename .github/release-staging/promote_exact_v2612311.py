"""One exact stable Full promotion, gated on the independently verified signed SE.
Run --verify-only on a read-only token first. No rebuild or secret loading.
"""
import argparse,hashlib,io,json,os,re,subprocess,time,urllib.request,zipfile
from pathlib import Path
from datetime import datetime, timezone
REPO="kirik2606/RAK-HA"
SOURCE="dc6ebc400e12b9de83e9e102a5f2f480748cd424"; TREE="1b52ebd737f2022a9612d30a94d1f87ae5693d4d"; PARENT="4e36211f39268de559cb69e5c9690c4c7ce27bbd"
BRANCH="release/calver-26.12.31.1"; PROMOTION="promotion/26.12.31.1-exact-signed-pair"
FULL_BRANCH="staging/26.12.31.1-exact-signed-artifact-verified-r2"; SE_BRANCH="staging/RAK-HA-SE-26.12.31.1-exact-signed"
FULL_STAGE="746fa68f26f8d6a547877c8e222f1032f1826fc1"; SE_STAGE="1604d5f90473cbe729b6ec9135916da98e7717d4"
TAG="v26.12.31.1"; APK="RAK-HA-v26.12.31.1.apk"; SUMS="RAK-HA-v26.12.31.1-SHA256SUMS"
FILES={APK,SUMS,"RAK-HA-v26.12.31.1-licenses.md","RAK-HA-v26.12.31.1-sbom.json"}
SA="RAK-HA-SE-26.12.31.1.apk"; SB="RAK-HA-SE-26.12.31.1.aab"
SIGNER="0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef"
OLD_FULL="d15d0226b333c26d7210b8f6e09af3e51cc13195cebda9ef116932333c7254c9"
OLD_SE="b72dd800f9ae374a875679a2bfdf7f5283b51d6556750ea51e95e2e94e0dec05"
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
    old_stage=get("contents/.github/workflows/stage-exact-android-se-v2612311.yml?ref="+SE_STAGE)
    import base64
    old_stage_text=base64.b64decode(old_stage["content"]).decode("utf-8")
    need("PREV_SE_ARTIFACT: '18227520868'" in old_stage_text and OLD_SE in old_stage_text,
         "exact historical signed SE172 artifact pin in verified stage")
    for commit,files in ((e["GITHUB_SHA"],{".github/workflows/promote-exact-android-v2612311.yml",".github/release-staging/promote_exact_v2612311.py"}),
                  (FULL_STAGE,{".github/workflows/stage-exact-android-v2612311.yml","tests/check_exact_android_staging_v2612311.py"}),
                  (SE_STAGE,{".github/workflows/stage-exact-android-se-v2612311.yml"})):
        c=get("commits/"+commit)
        need([p["sha"] for p in c["parents"]]==[SOURCE] and {(f["filename"],f["status"]) for f in c["files"]}=={(f,"added") for f in files},"direct reviewed child files")
def previous():
    r=get("releases/latest")
    need(r["id"]==503686356 and r["tag_name"]=="v26.12.30.1" and not r["draft"] and not r["prerelease"] and
         get("commits/v26.12.30.1")["sha"]=="96ecc4a0dd7409ed49de6e5e46abb8d78e36a823" and
         sum(a["id"]==970661942 and a["digest"]=="sha256:"+OLD_FULL and a["size"]==10048229 and a["name"]=="RAK-HA-v26.12.30.1.apk" and a["state"]=="uploaded" for a in r["assets"])==1,"prior actual stable APK")
    result=subprocess.run(["git","ls-remote","--exit-code","https://github.com/"+REPO+".git","refs/tags/"+TAG],capture_output=True,timeout=30)
    need(result.returncode==2 and not result.stdout,"target tag already exists or could not establish absence")
def no_release():
    need(not gh("releases?per_page=100",opt=("--paginate","--jq",'.[] | select(.tag_name=="'+TAG+'") | .id')).strip(),"existing draft; inspect instead of re-creating")
def peers():
    for repo,tag,s,rid,n,aid,side,hs,hside,size in (
        ("kirik2606/RAK-Car-Integration","v26.12.30.1","c31e5fad0e7496ccc212e65f2c7acc3fe5ca887a",
         503652178,"rak_car.zip",970513265,970513264,"8c10ce5817fad344f444b6e25cd5ad7c1ee821415c6007022b937258a954f7a7","6ad342e32e59eb8035e98735fe3edc68b0cd5f334f76f3006b6046a241bf86d2",161858),
        ("kirik2606/RAK-HA-Integration","v26.12.30.1","8e1a26d86a8dbb97151100719ef02069da6040f5",
         503681815,"rak_ha-26.12.30.1.zip",970642448,970642388,"1698ea06876cad2d8813366259d08d5bbec24d88a7bd20457f664b11aceaa6ec","9137549bdb99fac1c6bcbe67464925205d2a1724220668aa9585bb736bbe88ed",119214)):
        r=get("releases/latest",repo)
        need(r["id"]==rid and r["tag_name"]==tag and r["draft"] is False and r["prerelease"] is False and get("commits/"+tag,repo)["sha"]==s,"stable exact peer")
        a={x["name"]:x for x in r["assets"]}
        for name,id,dig in ((n,aid,hs),(n+".sha256",side,hside)):
            row=a[name];url=f"https://github.com/{repo}/releases/download/{tag}/{name}"
            need(row["id"]==id and row["digest"]=="sha256:"+dig and row["state"]=="uploaded" and row["browser_download_url"]==url,"peer asset identity")
            with urllib.request.urlopen(url,timeout=60) as response:b=response.read(5_000_000)
            need(len(b)==row["size"] and sha(b)==dig,"peer public asset bytes")
            if name==n:need(len(b)==size,"peer archive size")
            else:need(b.decode("ascii").split()==[hs,n],"peer sidecar")
def jobs(run,workflow,s,branch,path,ids,*,suite,digest=None,store_digest=None,steps=None):
    base=f"actions/runs/{run}"
    for ep in (base,base+"/attempts/1"):
        r=get(ep);want={"id":run,"workflow_id":workflow,"check_suite_id":suite,"head_sha":s,"head_branch":branch,"path":path,"event":"push",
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
def verify_pair(folder):
    context();previous();peers()
    ids={"dependency-review":163802456279,"exact-candidate":163802456604,"history-secrets":163802456639,"safety-and-lint":163802568277,"tecel-next-product-contracts":163802568308,"tecel-cross-layer-exact":163802568344,"visual-smoke (35)":163803622612,"disposable-signed-migration (37.0, 26.12.30.1)":163803622623,"native-rail (37.0)":163803622644,"visual-smoke (29)":163803622657,"disposable-signed-migration (29, 26.12.30.1)":163803622676,"native-fold (29)":163803622685,"visual-smoke (37.0)":163803622698,"native-fold (35)":163803622719,"native-mechanics":163803622723,"android-api-v2 (API 29, Integration 26.12.30.1)":163803622741,"native-fold (37.0)":163803622753,"native-fold (36)":163803622765,"android-api-v2 (API 37.0, Integration 2.0.7)":163803622793,"native-rail (35)":163803622795,"visual-smoke (36)":163803622805,"native-rail (36)":163803622814,"android-api-v2 (API 29, Integration 26.12.25.1)":163803622839,"android-api-v2 (API 35, Integration 26.12.30.1)":163803622860,"android-api-v2 (API 37.0, Integration 26.12.25.1)":163803622876,"android-api-v2 (API 35, Integration 26.12.25.1)":163803622882,"android-api-v2 (API 36, Integration 2.0.7)":163803622899,"android-api-v2 (API 35, Integration 2.0.7)":163803622915,"android-api-v2 (API 36, Integration 26.12.30.1)":163803622917,"android-api-v2 (API 29, Integration 2.0.7)":163803622973,"android-api-v2 (API 36, Integration 26.12.25.1)":163803622985,"android-api-v2 (API 37.0, Integration 26.12.30.1)":163803623023}
    expected={"exact-candidate","safety-and-lint","history-secrets","dependency-review","native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {x}, Integration {v})" for x in ("29","35","36","37.0") for v in ("2.0.7","26.12.25.1","26.12.30.1")),
              *(f"{name} ({x})" for x in ("29","35","36","37.0") for name in ("visual-smoke","native-fold")),
              *(f"native-rail ({x})" for x in ("35","36","37.0")),*(f"disposable-signed-migration ({x}, 26.12.30.1)" for x in ("29","37.0"))}
    need(set(ids)==expected and len(ids)==32,"bounded exact CI")
    jobs(52909253148,475266067,SOURCE,BRANCH,".github/workflows/android-calver-full-2612311.yml",ids,suite=143104382140,digest="4aa1fc92e569f729beb83de424b05fbdaaf6ccdf53943e1c1b28f07828b95f71")
    jobs(52909253154,475266066,SOURCE,BRANCH,".github/workflows/android-calver-store-2612311.yml",{"store":163802456256},suite=143104382157,store_digest="bad6b2b10da128182d8eb3aee9d6d6e0f88df2c4e37316336829c8a53abf78b3")
    stage_ids={"exact-signed-upgrade":163817429929,"verify-review":163817306414};need(set(stage_ids)=={"verify-review","exact-signed-upgrade"},"Full stage jobs")
    jobs(52913805447,475287792,FULL_STAGE,FULL_BRANCH,".github/workflows/stage-exact-android-v2612311.yml",stage_ids,suite=143117124252,
         steps={"exact-signed-upgrade":["Signed in-place upgrade of untouched v26.12.30.1 on API29","Signed in-place upgrade of untouched v26.12.30.1 on API37",
                                       "Verify the tested signed bytes again and stage final files only"]})
    jobs(52915212816,475301991,SE_STAGE,SE_BRANCH,".github/workflows/stage-exact-android-se-v2612311.yml",{"exact-stage":163821953827},suite=143121030748,
         steps={"exact-stage":["Independently verify signed bytes and unchanged standard release","Record pending migration without implying release approval","Record one-day staging artifact (repository visibility)"]})
    f=archive(18308323781,52913805447,FULL_STAGE,FULL_BRANCH,"ac61db1e92f834bea858edcf422cc0ab7c9bc37db2eff7b77ea5fa659c948e2f",4007723,
              "rak-android-26.12.31.1-signed-staging-"+str(52913805447)+"-"+FULL_STAGE)
    s=archive(18309915970,52915212816,SE_STAGE,SE_BRANCH,"961db39a5e128646283e25ed69bd1e76c643ed7cc46972ee87bc4169d0678397",7785496,"RAK-HA-SE-26.12.31.1-signed-pending-migration-"+SE_STAGE)
    need(set(f)==FILES|{"android-ci-job-evidence.json","staging-receipt.json","aapt.txt","apksigner.txt","STAGING-SHA256SUMS"} and
         set(s)=={SA,SB,"RAK-HA-SE-26.12.31.1-licenses.md","RAK-HA-SE-26.12.31.1-sbom.json","verification.txt","provenance.txt","pending-migration.txt","SHA256SUMS"},"exact artifact file sets")
    checksums(f,SUMS,FILES-{SUMS});checksums(f,"STAGING-SHA256SUMS",set(f)-{"STAGING-SHA256SUMS"});checksums(s,"SHA256SUMS",set(s)-{"SHA256SUMS"})
    need(sha(f[APK])=="2fe31f1b6b1ac1c88e8e2a5dcc85fb1fac0658020a59ff54423e00642da7421e" and sha(s[SA])=="420b84d9a4712924403c1325d0ce9b493446dea8b74caecba9c285c42289817a" and sha(s[SB])=="0737ae890136f9acf83182f5506921a924005691947e691d85b95c8699f3bf5c","reviewed signed payloads")
    receipt=json.loads(f["staging-receipt.json"]);ci=json.loads(f["android-ci-job-evidence.json"])["candidate"]
    need(receipt["source_commit"]==SOURCE and receipt["source_tree"]==TREE and receipt["repository"]==REPO and
         receipt["version"]=="26.12.31.1" and receipt["version_code"]==173 and receipt["staging_commit"]==FULL_STAGE and receipt["staging_run"]==52913805447
         and receipt["apk_sha256"]==sha(f[APK]) and receipt["signer_sha256"]==SIGNER and receipt["previous_apk_sha256"]==OLD_FULL
         and receipt["previous_apk_version"]=="26.12.30.1" and receipt["previous_apk_source"]=="96ecc4a0dd7409ed49de6e5e46abb8d78e36a823"
         and receipt["reviewed_run"]==52909253148 and receipt["reviewed_attempt"]==1 and receipt["successor_reviewed_jobs"]==32
         and receipt["android_ci_job_evidence_sha256"]==sha(f["android-ci-job-evidence.json"]) and ci["sha"]==SOURCE
         and ci["run"]==52909253148 and ci["job_proof_sha256"]=="4aa1fc92e569f729beb83de424b05fbdaaf6ccdf53943e1c1b28f07828b95f71"
         and set(receipt["upgrade"])=={"api29","api37"} and
         all(x["tested_apk_sha256"]==sha(f[APK]) and x["production_updater_verified"] is True and x["migration_probe_passes"]==3 for x in receipt["upgrade"].values()),"Full signed migration receipts")
    pending=s["pending-migration.txt"].decode("utf-8").splitlines()
    need(pending[0].startswith("NOT RUN: exact signed SE migration and co-install pending.") and
         {"source="+SOURCE,"tree="+TREE,"old_se_apk_sha256="+OLD_SE,"full_apk_sha256="+sha(f[APK]),"signed_se_apk_sha256="+sha(s[SA])}<=set(pending),"truthful signed SE staging identity")
    # Independently reviewed actual private migration evidence is separate from unchanged public signed archive.
    # No private repository identity, new token, or claim that this public workflow itself installed SE.
    signed_install = b"PASS: exact signed Full 26.12.31.1 and SE 26.12.30.1-to-26.12.31.1 migrate; API35 in-place update and coexistence verified\nfull_apk_sha256=2fe31f1b6b1ac1c88e8e2a5dcc85fb1fac0658020a59ff54423e00642da7421e\nold_se_apk_sha256=b72dd800f9ae374a875679a2bfdf7f5283b51d6556750ea51e95e2e94e0dec05\ntested_new_se_apk_sha256=420b84d9a4712924403c1325d0ce9b493446dea8b74caecba9c285c42289817a\nsigner_sha256=0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef\nPreserved Android UID and firstInstallTime; changed appearance preference persisted; Full and SE installed with separate package IDs and UIDs. Synthetic disconnected check only, no account, vehicle or RakUpgradeProbe claims.\n"
    need(sha(signed_install)=="022f4a685a5a669feea3429e254c4a69259ada45643123a385810cd3ee945991","independently reviewed exact private migration receipt")
    lines=signed_install.decode("utf-8").splitlines()
    need(any(x.startswith("PASS: exact signed Full 26.12.31.1 and SE 26.12.30.1-to-26.12.31.1 migrate;") for x in lines) and
         {"full_apk_sha256="+sha(f[APK]),"old_se_apk_sha256="+OLD_SE,"tested_new_se_apk_sha256="+sha(s[SA]),"signer_sha256="+SIGNER}<=set(lines),"SE migration/coinstall proof")
    need({"source="+SOURCE,"tree="+TREE,"ci="+str(52909253154)+"/1","evidence=bad6b2b10da128182d8eb3aee9d6d6e0f88df2c4e37316336829c8a53abf78b3","signer="+SIGNER}<=set(s["provenance.txt"].decode("ascii").splitlines()),"SE CI identity")
    folder.mkdir();(folder/APK).write_bytes(f[APK])
    for n in (SA,SB,"provenance.txt"):(folder/n).write_bytes(s[n])
    (folder/"signed-install.txt").write_bytes(signed_install)
    prod=Path("product").resolve()
    need(git("-C",str(prod),"rev-parse","HEAD")==SOURCE and git("-C",str(prod),"rev-parse","HEAD^{tree}")==TREE and not git("-C",str(prod),"status","--porcelain","--untracked-files=all"),"clean exact candidate")
    sdk=Path(os.environ["ANDROID_HOME"]);bt=Path(os.environ["RUNNER_TEMP"])/"bundletool.jar"
    need(sha(bt.read_bytes())=="a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29","bundletool pin")
    subprocess.run(["python3","-B",str(prod/"tests/store/release_pair.py"),"--checkout",str(prod),"verify-signed","--full-apk",str(folder/APK),
         "--se-apk",str(folder/SA),"--se-aab",str(folder/SB),"--certificate-sha256",SIGNER,"--provenance",str(folder/"provenance.txt"),
         "--signed-install",str(folder/"signed-install.txt"),"--bundletool",str(bt),"--aapt",str(sdk/"build-tools/36.0.0/aapt"),
         "--apksigner",str(sdk/"build-tools/36.0.0/apksigner"),"--apkanalyzer",str(sdk/"cmdline-tools/latest/bin/apkanalyzer")],check=True,
         env={**os.environ,"PYTHONDONTWRITEBYTECODE":"1"})
    need(not git("-C",str(prod),"status","--porcelain","--untracked-files=all"),"verifier modified product checkout")
    print("PAIR_VERIFIED",SOURCE,TREE,sha(f[APK]),sha(s[SA]),sha(s[SB]),flush=True)
    return {n:f[n] for n in FILES}
def metadata(r,rid,draft,values,ids):
    need(r["id"]==rid and r["tag_name"]==TAG and r["target_commitish"]==SOURCE and r["draft"] is draft and not r["prerelease"] and
         len(r["assets"])==len(values) and {a["name"]:a["id"] for a in r["assets"]}==ids,"exact release identity/assets")
    for a in r["assets"]:need(a["state"]=="uploaded" and a["size"]==len(values[a["name"]]) and a["digest"]=="sha256:"+sha(values[a["name"]]),"asset digest")
    return r["assets"]
def main():
    parser=argparse.ArgumentParser();parser.add_argument("--publish",action="store_true");args=parser.parse_args()
    need("PIN_"+"PENDING_" not in Path(__file__).read_text(),"unfinished signed-stage/public-release evidence pins")
    root=Path(os.environ["RUNNER_TEMP"]);values=verify_pair(root/"pair-verified");no_release()
    if not args.publish:return
    notes=git("-C","product","show","HEAD:CHANGELOG.md")
    m=re.search(r"(?m)^#{1,3}\s+(?:v)?26\.12\.31\.1(?:\s|$).*?(?=^#{1,3}\s+(?:v)?\d+\.\d+\.\d+(?:\.\d+)?\b|\Z)",notes,re.S|re.M);need(m,"actual changelog notes")
    context();previous();peers();no_release()
    r=json.loads(gh("releases",opt=("--method","POST","--input","-"),data=json.dumps({"tag_name":TAG,"target_commitish":SOURCE,"name":"RAK HA 26.12.31.1",
                         "body":m[0].strip(),"draft":True,"prerelease":False,"make_latest":"false"}).encode()))
    rid=r["id"];need(r["draft"] is True and r["target_commitish"]==SOURCE and r["tag_name"]==TAG and not r["assets"],"new private draft")
    print("DRAFT_CREATED",rid,flush=True);ids={}
    for n,b in sorted(values.items()):
        req=urllib.request.Request(f"https://uploads.github.com/repos/{REPO}/releases/{rid}/assets?name={n}",data=b,method="POST",
              headers={"Authorization":"Bearer "+os.environ["GH_TOKEN"],"Content-Type":"application/octet-stream"})
        with urllib.request.urlopen(req,timeout=90) as response:a=json.load(response)
        need(a["name"]==n and a["size"]==len(b) and a["digest"]=="sha256:"+sha(b),"upload receipt");ids[n]=a["id"]
    for a in metadata(get(f"releases/{rid}"),rid,True,values,ids):
        need(gh(f"releases/assets/{a['id']}",opt=("-H","Accept: application/octet-stream"))==values[a["name"]],"draft byte readback")
    # Revalidate both exact archives and all access/peer guards immediately before the single write.
    need(verify_pair(root/"pair-recheck")==values,"sealed pair changed")
    for a in metadata(get(f"releases/{rid}"),rid,True,values,ids):
        need(gh(f"releases/assets/{a['id']}",opt=("-H","Accept: application/octet-stream"))==values[a["name"]],"final draft byte readback")
    r=json.loads(gh(f"releases/{rid}",opt=("--method","PATCH","--input","-"),data=json.dumps({"draft":False,"prerelease":False,"make_latest":"true"}).encode()))
    print("ANDROID_PATCH_PUBLISHED",rid,SOURCE,flush=True);metadata(r,rid,False,values,ids)
    for count in range(20):
        try:
            r=get("releases/latest");need(get("commits/"+TAG)["sha"]==SOURCE,"public tagged source")
            for a in metadata(r,rid,False,values,ids):
                url=f"https://github.com/{REPO}/releases/download/{TAG}/{a['name']}"
                need(a["browser_download_url"]==url,"public asset URL")
                with urllib.request.urlopen(url,timeout=60) as response:need(response.read(len(values[a["name"]])+1)==values[a["name"]],"public byte readback")
            print("ANDROID_PUBLIC_LATEST",rid,SOURCE,flush=True);return
        except (RuntimeError,OSError,subprocess.SubprocessError):
            if count==19:raise
            time.sleep(3)
if __name__=="__main__":main()
