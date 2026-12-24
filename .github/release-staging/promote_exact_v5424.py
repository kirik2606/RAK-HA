"""One exact stable Full promotion, gated on the independently verified signed SE.
Run --verify-only on a read-only token first. No rebuild or secret loading.
"""
import argparse,hashlib,io,json,os,re,subprocess,time,urllib.request,zipfile
from pathlib import Path
from datetime import datetime, timezone
REPO="kirik2606/RAK-HA"
SOURCE="ae0201c48514947adf6be3ea980dca7c2dbfd52f"; TREE="0f17c20de0687f70d862c106e86189971a41eb0c"; PARENT="e634c27eb38d31bbc4d92143d03148632e732413"
BRANCH="release/autostart-availability-v5424"; PROMOTION="promotion/5.4.24-exact-signed-pair"
FULL_BRANCH="staging/5.4.24-exact-signed-artifact-verified"; SE_BRANCH="staging/RAK-HA-SE-5.4.24-exact-signed-v1"
FULL_STAGE="168366579e49e6eccd389cfae792eaded9207fc0"; SE_STAGE="4d2eed4bf5bdc629ee82770e8c936be3b5e4bddd"
TAG="v5.4.24"; APK="RAK-HA-v5.4.24.apk"; SUMS="RAK-HA-v5.4.24-SHA256SUMS"
FILES={APK,SUMS,"RAK-HA-v5.4.24-licenses.md","RAK-HA-v5.4.24-sbom.json"}
SA="RAK-HA-SE-5.4.24.apk"; SB="RAK-HA-SE-5.4.24.aab"
SIGNER="0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef"
OLD_FULL="e65ed0ddea5d2d67a4eeba75f3a002c06860edf300d31e6f4c137be0263204c6"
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
    for commit,files in ((e["GITHUB_SHA"],{".github/workflows/promote-exact-android-v5424.yml",".github/release-staging/promote_exact_v5424.py"}),
                  (FULL_STAGE,{".github/workflows/stage-exact-android-v5424.yml","tests/check_exact_android_staging_v5424.py"}),
                  (SE_STAGE,{".github/workflows/stage-exact-android-se-v5424.yml"})):
        c=get("commits/"+commit)
        need([p["sha"] for p in c["parents"]]==[SOURCE] and {(f["filename"],f["status"]) for f in c["files"]}=={(f,"added") for f in files},"direct reviewed child files")
def previous():
    r=get("releases/latest")
    need(r["id"]==495903508 and r["tag_name"]=="v5.4.23" and not r["draft"] and not r["prerelease"] and
         get("commits/v5.4.23")["sha"]=="6f9a4a9dad5eaaab793117db3e7967ac994430bb" and
         sum(a["id"]==933619934 and a["digest"]=="sha256:"+OLD_FULL and a["size"]==9990885 and a["name"]=="RAK-HA-v5.4.23.apk" and a["state"]=="uploaded" for a in r["assets"])==1,"prior actual stable APK")
    result=subprocess.run(["git","ls-remote","--exit-code","https://github.com/"+REPO+".git","refs/tags/"+TAG],capture_output=True,timeout=30)
    need(result.returncode==2 and not result.stdout,"target tag already exists or could not establish absence")
def no_release():
    need(not gh("releases?per_page=100",opt=("--paginate","--jq",'.[] | select(.tag_name=="'+TAG+'") | .id')).strip(),"existing draft; inspect instead of re-creating")
def peers():
    for repo,tag,s,rid,n,aid,side,hs,hside,size in (
        ("kirik2606/RAK-Car-Integration","v2.0.19","7a9b8db052e893700286262932bba87b4d0797ff",
         496443173,"rak_car.zip",935954586,935954523,"5cb6105989a04a2e63c8552f9e1ceb2aa1a2a2f5a988cf5d0094827a38f7f779","bbbb83f10750ec29a334b1b6ab7f598ce6f93e5c5edbddcc117079afa2375f88",154963),
        ("kirik2606/RAK-HA-Integration","v2.0.16","bfd851a1ce24d7f95431eb32658a9b69bc2db67a",
         496443831,"rak_ha-2.0.16.zip",935957460,935957359,"fe659b39e92ad0b2129bf669d76658982d4fb0cc3d158578c390afd965ff65aa","d985821bd1fcf16ef5e6284ad385b48ca15103199ffb6d4e959a0aefcb0fd604",117919)):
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
def verify_pair(folder):
    context();previous();peers()
    ids={'exact-candidate': 159594553170, 'dependency-review': 159594553699, 'history-secrets': 159594553906, 'tecel-cross-layer-exact': 159594699881, 'tecel-next-product-contracts': 159594699903, 'safety-and-lint': 159594699931, 'disposable-signed-migration (37.0, 5.4.23)': 159595951076, 'native-mechanics': 159595951121, 'visual-smoke (29)': 159595951195, 'native-fold (35)': 159595951209, 'native-rail (37.0)': 159595951220, 'native-fold (36)': 159595951232, 'native-rail (36)': 159595951236, 'visual-smoke (36)': 159595951240, 'disposable-signed-migration (29, 5.4.23)': 159595951244, 'native-rail (35)': 159595951275, 'native-fold (37.0)': 159595951286, 'visual-smoke (35)': 159595951330, 'visual-smoke (37.0)': 159595951349, 'native-fold (29)': 159595951369, 'android-api-v2 (API 36, Integration 2.0.16)': 159595951378, 'android-api-v2 (API 36, Integration 2.0.7)': 159595951389, 'android-api-v2 (API 37.0, Integration 2.0.16)': 159595951402, 'android-api-v2 (API 37.0, Integration 2.0.15)': 159595951419, 'android-api-v2 (API 29, Integration 2.0.15)': 159595951425, 'android-api-v2 (API 35, Integration 2.0.7)': 159595951431, 'android-api-v2 (API 29, Integration 2.0.7)': 159595951438, 'android-api-v2 (API 36, Integration 2.0.15)': 159595951463, 'android-api-v2 (API 37.0, Integration 2.0.7)': 159595951490, 'android-api-v2 (API 35, Integration 2.0.15)': 159595951567, 'android-api-v2 (API 35, Integration 2.0.16)': 159595951617, 'android-api-v2 (API 29, Integration 2.0.16)': 159595951639}
    expected={"exact-candidate","safety-and-lint","history-secrets","dependency-review","native-mechanics","tecel-next-product-contracts","tecel-cross-layer-exact",
              *(f"android-api-v2 (API {x}, Integration {v})" for x in ("29","35","36","37.0") for v in ("2.0.7","2.0.15","2.0.16")),
              *(f"{name} ({x})" for x in ("29","35","36","37.0") for name in ("visual-smoke","native-fold")),
              *(f"native-rail ({x})" for x in ("35","36","37.0")),*(f"disposable-signed-migration ({x}, 5.4.23)" for x in ("29","37.0"))}
    need(set(ids)==expected and len(ids)==32,"bounded exact CI")
    jobs(51632347720,467109298,SOURCE,BRANCH,".github/workflows/autostart-availability-verify-v5424.yml",ids,digest="3aca101161fb7e98188d31788c4be84a755e9cd51d917ffd52f16b82aca105fa")
    jobs(51632347731,467109299,SOURCE,BRANCH,".github/workflows/store-autostart-availability-verify-v5424.yml",{"verify":159594504649},store_digest="19227ee3ecf36fbbda8995771487f89332a5ca72cd81cc9e2f61fce5ccde63a6")
    stage_ids={"exact-signed-upgrade":159609106886,"verify-review":159608974506};need(set(stage_ids)=={"verify-review","exact-signed-upgrade"},"Full stage jobs")
    jobs(51636672650,467149983,FULL_STAGE,FULL_BRANCH,".github/workflows/stage-exact-android-v5424.yml",stage_ids,
         steps={"exact-signed-upgrade":["Signed in-place upgrade of untouched v5.4.23 on API29","Signed in-place upgrade of untouched v5.4.23 on API37",
                                       "Verify the tested signed bytes again and stage final files only"]})
    jobs(51638052105,467158992,SE_STAGE,SE_BRANCH,".github/workflows/stage-exact-android-se-v5424.yml",{"exact-stage":159613551110},
         steps={"exact-stage":["Independently verify signed bytes and unchanged standard release","Install exact production SE beside exact pending Full and verify signed 162-to-164 migration","Verify the exact files before delivery"]})
    f=archive(17789291265,51636672650,FULL_STAGE,FULL_BRANCH,"a8cc948b27033c8e0a4fa8740365b1ca21b5340ba8248ca5da12dc630a4a38ec",3986586,
              "rak-android-5.4.24-signed-staging-"+str(51636672650)+"-"+FULL_STAGE)
    s=archive(17789062604,51638052105,SE_STAGE,SE_BRANCH,"d1ad3c0e799089425d94339d24efe6156d958acbe5de75e1debcf68a09065b15",7743686,"RAK-HA-SE-5.4.24-signed-staging-"+SE_STAGE)
    need(set(f)==FILES|{"android-ci-job-evidence.json","staging-receipt.json","aapt.txt","apksigner.txt","STAGING-SHA256SUMS"} and
         set(s)=={SA,SB,"RAK-HA-SE-5.4.24-licenses.md","RAK-HA-SE-5.4.24-sbom.json","verification.txt","provenance.txt","signed-install.txt","SHA256SUMS"},"exact artifact file sets")
    checksums(f,SUMS,FILES-{SUMS});checksums(f,"STAGING-SHA256SUMS",set(f)-{"STAGING-SHA256SUMS"});checksums(s,"SHA256SUMS",set(s)-{"SHA256SUMS"})
    need(sha(f[APK])=="21d25a3aa5ae028f687797e0279bb34f1bf1d379c5190b28e02bf888fbdcffb8" and sha(s[SA])=="05ecce864dad63bc8d7d4fbf628e4dddc3a8841848629595f8554f31115b066e" and sha(s[SB])=="5aa3dcfa965e42ac0df958c0eee74f854e8797476a5f08bf371cf28c06169154","reviewed signed payloads")
    receipt=json.loads(f["staging-receipt.json"]);ci=json.loads(f["android-ci-job-evidence.json"])["candidate"]
    need(receipt["source_commit"]==SOURCE and receipt["source_tree"]==TREE and receipt["repository"]==REPO and
         receipt["version"]=="5.4.24" and receipt["version_code"]==164 and receipt["staging_commit"]==FULL_STAGE and receipt["staging_run"]==51636672650
         and receipt["apk_sha256"]==sha(f[APK]) and receipt["signer_sha256"]==SIGNER and receipt["previous_apk_sha256"]==OLD_FULL
         and receipt["reviewed_run"]==51632347720 and receipt["reviewed_attempt"]==1 and receipt["successor_reviewed_jobs"]==32
         and receipt["android_ci_job_evidence_sha256"]==sha(f["android-ci-job-evidence.json"]) and ci["sha"]==SOURCE
         and ci["run"]==51632347720 and ci["job_proof_sha256"]=="3aca101161fb7e98188d31788c4be84a755e9cd51d917ffd52f16b82aca105fa"
         and set(receipt["upgrade"])=={"api29","api37"} and
         all(x["tested_apk_sha256"]==sha(f[APK]) and x["production_updater_verified"] is True and x["migration_probe_passes"]==3 for x in receipt["upgrade"].values()),"Full signed migration receipts")
    lines=s["signed-install.txt"].decode("utf-8").splitlines()
    need(any(x.startswith("PASS: exact signed Full 5.4.24 and SE 5.4.22-to-5.4.24 migrate;") for x in lines) and
         {"full_apk_sha256="+sha(f[APK]),"old_se_apk_sha256="+OLD_SE,"tested_new_se_apk_sha256="+sha(s[SA]),"signer_sha256="+SIGNER}<=set(lines),"SE migration/coinstall proof")
    need({"source="+SOURCE,"tree="+TREE,"ci="+str(51632347731)+"/1","evidence=19227ee3ecf36fbbda8995771487f89332a5ca72cd81cc9e2f61fce5ccde63a6","signer="+SIGNER}<=set(s["provenance.txt"].decode("ascii").splitlines()),"SE CI identity")
    folder.mkdir();(folder/APK).write_bytes(f[APK])
    for n in (SA,SB,"signed-install.txt","provenance.txt"):(folder/n).write_bytes(s[n])
    prod=Path("product").resolve()
    need(git("-C",str(prod),"rev-parse","HEAD")==SOURCE and git("-C",str(prod),"rev-parse","HEAD^{tree}")==TREE and not git("-C",str(prod),"status","--porcelain","--untracked-files=all"),"clean exact candidate")
    sdk=Path(os.environ["ANDROID_HOME"]);bt=Path(os.environ["RUNNER_TEMP"])/"bundletool.jar"
    need(sha(bt.read_bytes())=="a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29","bundletool pin")
    subprocess.run(["python3",str(prod/"tests/store/release_pair.py"),"--checkout",str(prod),"verify-signed","--full-apk",str(folder/APK),
         "--se-apk",str(folder/SA),"--se-aab",str(folder/SB),"--certificate-sha256",SIGNER,"--provenance",str(folder/"provenance.txt"),
         "--signed-install",str(folder/"signed-install.txt"),"--bundletool",str(bt),"--aapt",str(sdk/"build-tools/36.0.0/aapt"),
         "--apksigner",str(sdk/"build-tools/36.0.0/apksigner"),"--apkanalyzer",str(sdk/"cmdline-tools/latest/bin/apkanalyzer")],check=True)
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
    m=re.search(r"(?m)^#{1,3}\s+(?:v)?5\.4\.24(?:\s|$).*?(?=^#{1,3}\s+(?:v)?5\.4\.\d+\b|\Z)",notes,re.S|re.M);need(m,"actual changelog notes")
    context();previous();peers();no_release()
    r=json.loads(gh("releases",opt=("--method","POST","--input","-"),data=json.dumps({"tag_name":TAG,"target_commitish":SOURCE,"name":"RAK HA 5.4.24",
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
    metadata(get(f"releases/{rid}"),rid,True,values,ids)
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
