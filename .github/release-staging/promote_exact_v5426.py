"""One exact stable Full promotion, gated on the independently verified signed SE.
Run --verify-only on a read-only token first. No rebuild or secret loading.
"""
import argparse,hashlib,io,json,os,re,subprocess,time,urllib.request,zipfile
from pathlib import Path
from datetime import datetime, timezone
REPO="kirik2606/RAK-HA"
SOURCE="fd257512e719b7e172909b4a55cc26b5b2182825"; TREE="e12f3f071927e828ab5214c1d5c14296fb5d4dd2"; PARENT="645c347b2cc1d00ff6a2133b9dc662422b43dcfc"
BRANCH="release/updater-lifecycle-v5426"; PROMOTION="promotion/5.4.26-exact-signed-pair"
FULL_BRANCH="staging/5.4.26-exact-signed-artifact-verified"; SE_BRANCH="staging/RAK-HA-SE-5.4.26-exact-signed-v2"
FULL_STAGE="3ff6ac5b69e5021e2d97dcc21cc7bcea320afc64"; SE_STAGE="72d8ac26e65b00e88b6fb96e1c1102c7bcd04cfa"
TAG="v5.4.26"; APK="RAK-HA-v5.4.26.apk"; SUMS="RAK-HA-v5.4.26-SHA256SUMS"
FILES={APK,SUMS,"RAK-HA-v5.4.26-licenses.md","RAK-HA-v5.4.26-sbom.json"}
SA="RAK-HA-SE-5.4.26.apk"; SB="RAK-HA-SE-5.4.26.aab"
SIGNER="0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef"
OLD_FULL="6ca81dd2bbdaf05d01a8199d8a959ecdf8084d3600c70683dd6d5cdd3f8ad949"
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
    old_stage=get("contents/.github/workflows/stage-exact-android-se-v5426.yml?ref="+SE_STAGE)
    import base64
    old_stage_text=base64.b64decode(old_stage["content"]).decode("utf-8")
    need("PREV_SE_ARTIFACT: '17702176214'" in old_stage_text and OLD_SE in old_stage_text and "BACKUP_ARTIFACT: '17796236459'" in old_stage_text,
         "exact historical signed SE5.4.22 artifact pin in verified stage")
    for commit,files in ((e["GITHUB_SHA"],{".github/workflows/promote-exact-android-v5426.yml",".github/release-staging/promote_exact_v5426.py"}),
                  (FULL_STAGE,{".github/workflows/stage-exact-android-v5426.yml","tests/check_exact_android_staging_v5426.py"}),
                  (SE_STAGE,{".github/workflows/stage-exact-android-se-v5426.yml"})):
        c=get("commits/"+commit)
        need([p["sha"] for p in c["parents"]]==[SOURCE] and {(f["filename"],f["status"]) for f in c["files"]}=={(f,"added") for f in files},"direct reviewed child files")
def previous():
    r=get("releases/latest")
    need(r["id"]==496564088 and r["tag_name"]=="v5.4.25" and not r["draft"] and not r["prerelease"] and
         get("commits/v5.4.25")["sha"]=="645c347b2cc1d00ff6a2133b9dc662422b43dcfc" and
         sum(a["id"]==936531897 and a["digest"]=="sha256:"+OLD_FULL and a["size"]==10019557 and a["name"]=="RAK-HA-v5.4.25.apk" and a["state"]=="uploaded" for a in r["assets"])==1,"prior actual stable APK")
    result=subprocess.run(["git","ls-remote","--exit-code","https://github.com/"+REPO+".git","refs/tags/"+TAG],capture_output=True,timeout=30)
    need(result.returncode==2 and not result.stdout,"target tag already exists or could not establish absence")
def no_release():
    need(not gh("releases?per_page=100",opt=("--paginate","--jq",'.[] | select(.tag_name=="'+TAG+'") | .id')).strip(),"existing draft; inspect instead of re-creating")
def peers():
    for repo,tag,s,rid,n,aid,side,hs,hside,size in (
        ("kirik2606/RAK-Car-Integration","v2.0.20","935c026f02adcdb6130a08f4bc0e335cd7bd29a7",
         496559182,"rak_car.zip",936509063,936509008,"9611ac1551d9b9611320e5c4ffaef1d753b06398345dc4f7ba1c4dd62bb15841","8ac57c645e09ee9e909a06e5059e792430e032d4bffcce5224eb4ebec7426e0a",157031),
        ("kirik2606/RAK-HA-Integration","v2.0.17","e812808e99f7a09bdc150a50e03c07ebd45d9f75",
         496559789,"rak_ha-2.0.17.zip",936512029,936511988,"55be42fc737b941a18cf89d33a92e94425c46dbd9fb9bdef8437a952e8eca1b1","6170eb62e1dbb215c25202ba4f46309b2b4d2082466cc9f645aeb913c3acc33c",118214)):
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
    ids={'full': 159694098001}
    expected={"full"}
    need(set(ids)==expected and len(ids)==1,"bounded exact CI")
    jobs(51662252616,467302316,SOURCE,BRANCH,".github/workflows/updater-lifecycle-verify-v5426.yml",ids,suite=139612275959,digest="80cebfc61d47348d0bbdf5494caf577e440ddd2b1d376b923350f82dd0319b6a")
    jobs(51662252615,467302317,SOURCE,BRANCH,".github/workflows/store-updater-lifecycle-verify-v5426.yml",{"store":159694098104},suite=139612275986,store_digest="e0749054319127e501fa2736f5a63dbd4034826b6098f37568a80e5965af9a40")
    stage_ids={"exact-signed-upgrade":159695830517};need(set(stage_ids)=={"exact-signed-upgrade"},"Full stage jobs")
    jobs(51662776798,467305252,FULL_STAGE,FULL_BRANCH,".github/workflows/stage-exact-android-v5426.yml",stage_ids,suite=139613762065,
         steps={"exact-signed-upgrade":["Signed in-place upgrade of untouched v5.4.25 on API37",
                                       "Verify the tested signed bytes again and stage final files only"]})
    jobs(51664696110,467311610,SE_STAGE,SE_BRANCH,".github/workflows/stage-exact-android-se-v5426.yml",{"exact-stage":159702178036},suite=139619273451,
         steps={"exact-stage":["Independently verify signed bytes and unchanged standard release","Install exact production SE beside exact pending Full and verify signed 162-to-166 migration","Verify the exact files before delivery"]})
    f=archive(17799137595,51662776798,FULL_STAGE,FULL_BRANCH,"8ce3113bc617b5d46efec47c8b52baf03b11f307affa4d2b6eba69b5df6d6abd",3990672,
              "rak-android-5.4.26-signed-staging-"+str(51662776798)+"-"+FULL_STAGE)
    s=archive(17801100387,51664696110,SE_STAGE,SE_BRANCH,"9d890ccf4b805f85080e0829b0e930be7f1e8f76cd7bf817171f0d6896100788",7755461,"RAK-HA-SE-5.4.26-signed-staging-"+SE_STAGE)
    need(set(f)==FILES|{"android-ci-job-evidence.json","staging-receipt.json","aapt.txt","apksigner.txt","STAGING-SHA256SUMS"} and
         set(s)=={SA,SB,"RAK-HA-SE-5.4.26-licenses.md","RAK-HA-SE-5.4.26-sbom.json","verification.txt","provenance.txt","signed-install.txt","SHA256SUMS"},"exact artifact file sets")
    checksums(f,SUMS,FILES-{SUMS});checksums(f,"STAGING-SHA256SUMS",set(f)-{"STAGING-SHA256SUMS"});checksums(s,"SHA256SUMS",set(s)-{"SHA256SUMS"})
    need(sha(f[APK])=="e25608b58f2e350582fc4adbae31516c2b823fb81b0332f78bdd39b64f044dfa" and sha(s[SA])=="cec7325f06d66f9d7893618bc5b42a20d4d26e138080bf462837bcf8ec3935f8" and sha(s[SB])=="8a4545c071e15ddc58999472cb1f215d2a708e9f4201635fca727e4f4f6014aa","reviewed signed payloads")
    receipt=json.loads(f["staging-receipt.json"]);ci=json.loads(f["android-ci-job-evidence.json"])["candidate"]
    need(receipt["source_commit"]==SOURCE and receipt["source_tree"]==TREE and receipt["repository"]==REPO and
         receipt["version"]=="5.4.26" and receipt["version_code"]==166 and receipt["staging_commit"]==FULL_STAGE and receipt["staging_run"]==51662776798
         and receipt["apk_sha256"]==sha(f[APK]) and receipt["signer_sha256"]==SIGNER and receipt["previous_apk_sha256"]==OLD_FULL
         and receipt["previous_apk_version"]=="5.4.25" and receipt["previous_apk_source"]=="645c347b2cc1d00ff6a2133b9dc662422b43dcfc"
         and receipt["reviewed_run"]==51662252616 and receipt["reviewed_attempt"]==1 and receipt["successor_reviewed_jobs"]==1
         and receipt["android_ci_job_evidence_sha256"]==sha(f["android-ci-job-evidence.json"]) and ci["sha"]==SOURCE
         and ci["run"]==51662252616 and ci["job_proof_sha256"]=="80cebfc61d47348d0bbdf5494caf577e440ddd2b1d376b923350f82dd0319b6a"
         and set(receipt["upgrade"])=={"api37"} and
         all(x["tested_apk_sha256"]==sha(f[APK]) and x["production_updater_verified"] is True and x["migration_probe_passes"]==3 for x in receipt["upgrade"].values()),"Full signed migration receipts")
    lines=s["signed-install.txt"].decode("utf-8").splitlines()
    need(any(x.startswith("PASS: exact signed Full 5.4.26 and SE 5.4.22-to-5.4.26 migrate;") for x in lines) and
         {"full_apk_sha256="+sha(f[APK]),"old_se_apk_sha256="+OLD_SE,"tested_new_se_apk_sha256="+sha(s[SA]),"signer_sha256="+SIGNER}<=set(lines),"SE migration/coinstall proof")
    need({"source="+SOURCE,"tree="+TREE,"ci="+str(51662252615)+"/1","evidence=e0749054319127e501fa2736f5a63dbd4034826b6098f37568a80e5965af9a40","signer="+SIGNER}<=set(s["provenance.txt"].decode("ascii").splitlines()),"SE CI identity")
    folder.mkdir();(folder/APK).write_bytes(f[APK])
    for n in (SA,SB,"signed-install.txt","provenance.txt"):(folder/n).write_bytes(s[n])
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
    m=re.search(r"(?m)^#{1,3}\s+(?:v)?5\.4\.26(?:\s|$).*?(?=^#{1,3}\s+(?:v)?5\.4\.\d+\b|\Z)",notes,re.S|re.M);need(m,"actual changelog notes")
    context();previous();peers();no_release()
    r=json.loads(gh("releases",opt=("--method","POST","--input","-"),data=json.dumps({"tag_name":TAG,"target_commitish":SOURCE,"name":"RAK HA 5.4.26",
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
