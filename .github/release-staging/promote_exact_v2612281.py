"""One exact stable Full promotion, gated on the independently verified signed SE.
Run --verify-only on a read-only token first. No rebuild or secret loading.
"""
import argparse,hashlib,io,json,os,re,subprocess,time,urllib.request,zipfile
from pathlib import Path
from datetime import datetime, timezone
REPO="kirik2606/RAK-HA"
SOURCE="8e8213773a5c5a0e2123a2d795de8171ed57738b"; TREE="64a1abd6746b45bf3a1f9e63c2ccfbb665311611"; PARENT="5530c1afb0d3eaac306046f2f6048a9ba9979eb4"
BRANCH="release/calver-26.12.28.1"; PROMOTION="promotion/26.12.28.1-exact-signed-pair"
FULL_BRANCH="staging/26.12.28.1-exact-signed-artifact-verified"; SE_BRANCH="staging/RAK-HA-SE-26.12.28.1-exact-signed"
FULL_STAGE="7f4cba5e51c8d2792ad39c66f324f70fb7d5e812"; SE_STAGE="cc63c6b70ec189bf275cbc2d60598018e27f3c5d"
TAG="v26.12.28.1"; APK="RAK-HA-v26.12.28.1.apk"; SUMS="RAK-HA-v26.12.28.1-SHA256SUMS"
FILES={APK,SUMS,"RAK-HA-v26.12.28.1-licenses.md","RAK-HA-v26.12.28.1-sbom.json"}
SA="RAK-HA-SE-26.12.28.1.apk"; SB="RAK-HA-SE-26.12.28.1.aab"
SIGNER="0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef"
OLD_FULL="5c7e011dcff084f30f00f86e5b22b3ec748f1776cce9b19f7ec90596fbb66c7c"
OLD_SE="93fa955cc5caab892dec891ee366ba3c8a6708142d135cf9c39936103135e4f6"
FULL_SHA="43dc229fbe972623dee475f1b1113edc52b043db72125c8e3e55141f6f8dcb1f"
SE_SHA="b0eda76b3a7e76b9a2e853ee9d0f165ee7f4f5ecda78bc38c04416e9200a5bef"
AAB_SHA="bb9987f67e756e0ef50a50d479f03036101a9e65b6a54ba36eb78b9735dd2840"
# Owner expressly approved replacing blocked SE emulator migration with static identity verification for this release only.
# Recovered private, previously distributed SE APK was verified with Android SDK apksigner and aapt:
# OLD_SE: ru.rak.ha.se versionName 26.12.26.1 versionCode 170 signer SIGNER.
# SE_SHA: ru.rak.ha.se versionName 26.12.28.1 versionCode 171 signer SIGNER.
# FULL_SHA: ru.rak.ha versionName 26.12.28.1 versionCode 171 signer SIGNER.
# Exact old SE APK remains private. No emulator SE migration or coexistence was performed.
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
    for commit,files in ((e["GITHUB_SHA"],{".github/workflows/promote-exact-android-v2612281.yml",".github/release-staging/promote_exact_v2612281.py"}),
                  (FULL_STAGE,{".github/workflows/stage-exact-android-v2612281.yml","tests/check_exact_android_staging_v2612281.py"}),
                  (SE_STAGE,{".github/workflows/stage-exact-android-se-v2612281.yml"})):
        c=get("commits/"+commit)
        need([p["sha"] for p in c["parents"]]==[SOURCE] and {(f["filename"],f["status"]) for f in c["files"]}=={(f,"added") for f in files},"direct reviewed child files")
def previous():
    r=get("releases/latest")
    need(r["tag_name"]=="v26.12.26.1" and not r["draft"] and not r["prerelease"] and
         get("commits/v26.12.26.1")["sha"]=="bbfa7aa8c62b57e3fd547e185e06750e8575cca1" and
         sum(a["id"]==945407947 and a["digest"]=="sha256:"+OLD_FULL and a["name"]=="RAK-HA-v26.12.26.1.apk" and a["state"]=="uploaded" for a in r["assets"])==1,"prior actual stable APK")
    result=subprocess.run(["git","ls-remote","--exit-code","https://github.com/"+REPO+".git","refs/tags/"+TAG],capture_output=True,timeout=30)
    need(result.returncode==2 and not result.stdout,"target tag already exists or could not establish absence")
def no_release():
    need(not gh("releases?per_page=100",opt=("--paginate","--jq",'.[] | select(.tag_name=="'+TAG+'") | .id')).strip(),"existing draft; inspect instead of re-creating")
def peers():
    for repo,tag,s,n,hs,size in (
        ("kirik2606/RAK-Car-Integration","v26.12.28.1","30fb818492ee16ea09932193cf8ebd1fd9e69766","rak_car.zip","23985005c8645083e6a9687225b7babc553f77c66999c0eeae234b38039bc0f2",160641),
        ("kirik2606/RAK-HA-Integration","v26.12.25.1","358a2c1c6d0acdab4a100d6fb1988eeaa20037fc","rak_ha-26.12.25.1.zip","9b91d117086375853aad50c5343c5c406d01d005c5583948fd886921b5affd07",118831)):
        r=get("releases/latest",repo)
        need(r["tag_name"]==tag and r["draft"] is False and r["prerelease"] is False and get("commits/"+tag,repo)["sha"]==s,"stable exact peer")
        a={x["name"]:x for x in r["assets"]}
        for name in (n,n+".sha256"):
            row=a[name];url=f"https://github.com/{repo}/releases/download/{tag}/{name}"
            need(row["state"]=="uploaded" and row["browser_download_url"]==url,"peer asset identity")
            with urllib.request.urlopen(url,timeout=60) as response:b=response.read(5_000_000)
            need(len(b)==row["size"] and row["digest"]=="sha256:"+sha(b),"peer public asset bytes")
            if name==n:need(len(b)==size and sha(b)==hs,"peer archive size/hash")
            else:need(b.decode("ascii").split()==[hs,n],"peer sidecar")
def jobs(run,workflow,s,branch,path,ids,*,suite=None,digest=None,store_digest=None,steps=None):
    base=f"actions/runs/{run}"
    for ep in (base,base+"/attempts/1"):
        r=get(ep);want={"id":run,"workflow_id":workflow,"head_sha":s,"head_branch":branch,"path":path,"event":"push",
                       "status":"completed","conclusion":"success","run_attempt":1}
        need((suite is None or r["check_suite_id"]==suite) and all(r[k]==v for k,v in want.items()) and r["head_repository"]["full_name"]==r["repository"]["full_name"]==REPO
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
    jobs(52259704096,471305717,SOURCE,BRANCH,".github/workflows/android-calver-full-2612281.yml",{"full":161610267631},
         steps={"full":["Verify exact reviewed candidate and registered release identities","Build and lint unsigned Full, compile signed-upgrade probe","Ordinary data and request regression against shared source (synthetic only)"]})
    jobs(52259704132,471305718,SOURCE,BRANCH,".github/workflows/android-calver-store-2612281.yml",{"store":161610267584},
         store_digest="b98a23af8a119b4e1d1c7217f01dec1dde8703cd0a986e8b91987d90717c849a",
         steps={"store":["Verify exact source and SE isolation policy","Verify exact unsigned SE manifests and DEX"]})
    jobs(52260586753,471311199,FULL_STAGE,FULL_BRANCH,".github/workflows/stage-exact-android-v2612281.yml",{"exact-signed-upgrade":161613182692},
         steps={"exact-signed-upgrade":["Signed in-place upgrade of untouched v26.12.26.1 on API37","Verify the tested signed bytes again and stage final files only"]})
    jobs(52261911164,471319235,SE_STAGE,SE_BRANCH,".github/workflows/stage-exact-android-se-v2612281.yml",{"exact-stage":161617628340},
         steps={"exact-stage":["Independently verify signed bytes and unchanged standard release","Record pending migration without implying release approval"]})
    f=archive(18035981598,52260586753,FULL_STAGE,FULL_BRANCH,"9f37679634b50c4d795395ac939a8023038818bb9f5ec44b30d15d03a042333e",3996104,"rak-android-26.12.28.1-signed-staging-52260586753-"+FULL_STAGE)
    s=archive(18035678240,52261911164,SE_STAGE,SE_BRANCH,"c43fa37c0c3338eb1e7c244c1c2bb4dd053e4e24331ddb49e1837ab33e625080",7769422,"RAK-HA-SE-26.12.28.1-signed-pending-migration-"+SE_STAGE)
    need(set(f)==FILES|{"android-ci-job-evidence.json","staging-receipt.json","aapt.txt","apksigner.txt","STAGING-SHA256SUMS"} and
         set(s)=={SA,SB,"RAK-HA-SE-26.12.28.1-licenses.md","RAK-HA-SE-26.12.28.1-sbom.json","verification.txt","provenance.txt","pending-migration.txt","SHA256SUMS"},"exact artifact file sets")
    checksums(f,SUMS,FILES-{SUMS});checksums(f,"STAGING-SHA256SUMS",set(f)-{"STAGING-SHA256SUMS"});checksums(s,"SHA256SUMS",set(s)-{"SHA256SUMS"})
    need(sha(f[APK])==FULL_SHA and sha(s[SA])==SE_SHA and sha(s[SB])==AAB_SHA,"exact signed payloads")
    receipt=json.loads(f["staging-receipt.json"])
    need(receipt["source_commit"]==SOURCE and receipt["source_tree"]==TREE and receipt["repository"]==REPO and receipt["version"]=="26.12.28.1" and receipt["version_code"]==171
         and receipt["staging_commit"]==FULL_STAGE and receipt["staging_run"]==52260586753
         and receipt["apk_sha256"]==FULL_SHA and receipt["signer_sha256"]==SIGNER and receipt["previous_apk_sha256"]==OLD_FULL
         and receipt["previous_apk_version"]=="26.12.26.1" and receipt["previous_apk_source"]=="bbfa7aa8c62b57e3fd547e185e06750e8575cca1"
         and receipt["reviewed_run"]==52259704096 and receipt["reviewed_attempt"]==1 and receipt["successor_reviewed_jobs"]==1
         and receipt["android_ci_job_evidence_sha256"]==sha(f["android-ci-job-evidence.json"])
         and receipt["upgrade"]=={"api37":{"migration_probe_passes":3,"production_updater_verified":True,"tested_apk_sha256":FULL_SHA}},"Full actual signed migration receipt")
    need({"source="+SOURCE,"tree="+TREE,"ci=52259704132/1","evidence=b98a23af8a119b4e1d1c7217f01dec1dde8703cd0a986e8b91987d90717c849a","signer="+SIGNER}<=set(s["provenance.txt"].decode("ascii").splitlines()),"SE CI identity")
    pending=s["pending-migration.txt"].decode("utf-8").splitlines()
    need(pending[0].startswith("NOT RUN: exact signed SE migration and co-install pending.")
         and {"source="+SOURCE,"tree="+TREE,"old_se_apk_sha256="+OLD_SE,"full_apk_sha256="+FULL_SHA,"signed_se_apk_sha256="+SE_SHA}<=set(pending),"truthful SE migration status")
    folder.mkdir();(folder/APK).write_bytes(f[APK])
    for n in (SA,SB):(folder/n).write_bytes(s[n])
    prod=Path("product").resolve()
    need(git("-C",str(prod),"rev-parse","HEAD")==SOURCE and git("-C",str(prod),"rev-parse","HEAD^{tree}")==TREE and not git("-C",str(prod),"status","--porcelain","--untracked-files=all"),"clean exact candidate")
    sdk=Path(os.environ["ANDROID_HOME"]);bt=Path(os.environ["RUNNER_TEMP"])/"bundletool.jar"
    need(sha(bt.read_bytes())=="a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29","bundletool pin")
    # Call the same underlying read-only source/config and signed artifact policy checks;
    # do not manufacture a signed-install receipt or modify release_pair.py's generic strict gate.
    import sys
    sys.path.insert(0,str(prod/"tests/store"))
    from release_pair import pair_sources,source_info
    from verify_artifacts import apk_signer
    need(pair_sources(source_info(prod),{"full":folder/APK,"se_apk":folder/SA,"se_aab":folder/SB},True)=={"full":FULL_SHA,"se_apk":SE_SHA,"se_aab":AAB_SHA},"exact signed source/config parity")
    apksigner=str(sdk/"build-tools/36.0.0/apksigner")
    aapt=str(sdk/"build-tools/36.0.0/aapt")
    apk_signer(folder/APK,apksigner,SIGNER)
    apk_signer(folder/SA,apksigner,SIGNER)
    for n,pkg in ((APK,"ru.rak.ha"),(SA,"ru.rak.ha.se")):
        badging=subprocess.check_output([aapt,"dump","badging",str(folder/n)],text=True)
        need(f"package: name='{pkg}' versionCode='171' versionName='26.12.28.1'" in badging,"correct distinct package and increasing versionCode")
    subprocess.run(["python3","-B",str(prod/"tests/store/verify_artifacts.py"),"--full-apk",str(folder/APK),"--apk",str(folder/SA),"--aab",str(folder/SB),"--version","26.12.28.1","--version-code","171","--certificate-sha256",SIGNER,"--bundletool",str(bt),"--aapt",aapt,"--apksigner",apksigner,"--apkanalyzer",str(sdk/"cmdline-tools/latest/bin/apkanalyzer")],check=True)
    need(not git("-C",str(prod),"status","--porcelain","--untracked-files=all"),"verifier modified product checkout")
    print("PAIR_STATIC_COMPATIBILITY_VERIFIED",SOURCE,TREE,FULL_SHA,SE_SHA,AAB_SHA,flush=True)
    print("Full API37 actual signed migration PASS; SE signed install and co-install NOT RUN; owner-approved version-specific alternative with verified previous APK identity",flush=True)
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
    notes='# 26.12.28.1\\n\\n- Tecel: обычное обновление и повторное обращение используют события статуса от WatchDevice; если необходимых полей нет, остаётся ограниченный резервный RequestCachedState. Существующее подтверждение команды и восстановление связи не менялись.\\n- Full и SE собраны из одного исходника, versionCode 171. RAK Car 26.12.28.1; RAK HA Integration 26.12.25.1.\\n- Проверка обновления подписанного Full 26.12.26.1 → 26.12.28.1 прошла на API37. Для SE по согласованному исключению проверены точные подпись, пакет, рост versionCode и ограничения; установка поверх предыдущего SE и совместная установка с Full на эмуляторе не выполнялись. SE передаётся владельцу для ручной публикации.\\n'
    context();previous();peers();no_release()
    r=json.loads(gh("releases",opt=("--method","POST","--input","-"),data=json.dumps({"tag_name":TAG,"target_commitish":SOURCE,"name":"RAK HA 26.12.28.1",
                         "body":notes.strip(),"draft":True,"prerelease":False,"make_latest":"false"}).encode()))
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
