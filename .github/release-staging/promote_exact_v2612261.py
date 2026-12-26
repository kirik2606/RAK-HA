"""One exact stable Full promotion, gated on the independently verified signed SE.
Run --verify-only on a read-only token first. No rebuild or secret loading.
"""
import argparse,hashlib,io,json,os,re,subprocess,time,urllib.request,zipfile
from pathlib import Path
from datetime import datetime, timezone
REPO="kirik2606/RAK-HA"
SOURCE="bbfa7aa8c62b57e3fd547e185e06750e8575cca1"; TREE="18913ba01f6c8348a7f9eb77dca569729c5ec345"; PARENT="dbaf01a0ad60582d6994581c346e4a7ee164c984"
BRANCH="release/calver-26.12.26.1"; PROMOTION="promotion/26.12.26.1-exact-signed-pair"
FULL_BRANCH="staging/26.12.26.1-exact-signed-artifact-verified"; SE_BRANCH="staging/RAK-HA-SE-26.12.26.1-exact-signed"
FULL_STAGE="073ce1018796f831ee94e634809cfa5bf7f5ad8a"; SE_STAGE="babc56cdab58873bc85778b7967091626b1847a7"
TAG="v26.12.26.1"; APK="RAK-HA-v26.12.26.1.apk"; SUMS="RAK-HA-v26.12.26.1-SHA256SUMS"
FILES={APK,SUMS,"RAK-HA-v26.12.26.1-licenses.md","RAK-HA-v26.12.26.1-sbom.json"}
SA="RAK-HA-SE-26.12.26.1.apk"; SB="RAK-HA-SE-26.12.26.1.aab"
SIGNER="0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef"
OLD_FULL="64d1476f9d6235d5138f5ade7dfdf52ccd692baf297fbd5c80b27abb721fc043"
OLD_SE="c4698c114133c0cad3d6c73c09812131136cac1803b88ea00b83e0a41669f26b"
OLDER_STORE_SE="c33f5b9ed41d94b502531b1297e44b8935285bb602b88c3c9311f6a1a200d629"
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
    old_stage=get("contents/.github/workflows/stage-exact-android-se-v2612261.yml?ref="+SE_STAGE)
    import base64
    old_stage_text=base64.b64decode(old_stage["content"]).decode("utf-8")
    need("PREV_SE_ARTIFACT: '17857945682'" in old_stage_text and OLD_SE in old_stage_text
         and "PREV_SE_ARCHIVE_SHA: 'b0d0ea24cc103acea324d1a513b39b7ad044b61302b699ae5a366ddf3b293609'" in old_stage_text
         and "PREV_SE_PRIOR_STORE_APK_SHA: '"+OLDER_STORE_SE+"'" in old_stage_text,
         "exact immediately previous signed SE26.12.25.3 artifact pin in verified stage")
    for commit,files in ((e["GITHUB_SHA"],{".github/workflows/promote-exact-android-v2612261.yml",".github/release-staging/promote_exact_v2612261.py"}),
                  (FULL_STAGE,{".github/workflows/stage-exact-android-v2612261.yml","tests/check_exact_android_staging_v2612261.py"}),
                  (SE_STAGE,{".github/workflows/stage-exact-android-se-v2612261.yml"})):
        c=get("commits/"+commit)
        need([p["sha"] for p in c["parents"]]==[SOURCE] and {(f["filename"],f["status"]) for f in c["files"]}=={(f,"added") for f in files},"direct reviewed child files")
def previous():
    r=get("releases/latest")
    need(r["id"]==497473334 and r["tag_name"]=="v26.12.25.3" and not r["draft"] and not r["prerelease"] and
         get("commits/v26.12.25.3")["sha"]=="ed3ebf6551e22067d36d7dc269872d761d945a08" and
         sum(a["id"]==941416085 and a["digest"]=="sha256:"+OLD_FULL and a["size"]==10027749 and a["name"]=="RAK-HA-v26.12.25.3.apk" and a["state"]=="uploaded" for a in r["assets"])==1,"prior actual stable APK")
    result=subprocess.run(["git","ls-remote","--exit-code","https://github.com/"+REPO+".git","refs/tags/"+TAG],capture_output=True,timeout=30)
    need(result.returncode==2 and not result.stdout,"target tag already exists or could not establish absence")
def no_release():
    need(not gh("releases?per_page=100",opt=("--paginate","--jq",'.[] | select(.tag_name=="'+TAG+'") | .id')).strip(),"existing draft; inspect instead of re-creating")
def peers():
    for repo,tag,s,rid,n,aid,side,hs,hside,size in (
        ("kirik2606/RAK-Car-Integration","v26.12.25.1","5143efde2331ccbbd66496f5319b40624817b59a",
         496972135,"rak_car.zip",938743944,938744034,"0ba0739708cc5f1039e784812b2b28fcaf5c4b63189f6b6b9cab407326fb3825","ce50a5de9ed9391a8a7e6e17421e88c9bd55b11a7109b770854f4257aed8149e",159632),
        ("kirik2606/RAK-HA-Integration","v26.12.25.1","358a2c1c6d0acdab4a100d6fb1988eeaa20037fc",
         496973089,"rak_ha-26.12.25.1.zip",938749195,938749234,"9b91d117086375853aad50c5343c5c406d01d005c5583948fd886921b5affd07","e58b98b3b6fbc5f07cfc23e65c69822e1a0dc4b931429b523b58b8255703947a",118831)):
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
    ids={'full': 160529580296}
    expected={"full"}
    need(set(ids)==expected and len(ids)==1,"bounded exact CI")
    jobs(51921507889,468942175,SOURCE,BRANCH,".github/workflows/android-calver-full-2612261.yml",ids,suite=140350142261,digest="ebe51c196c87c99c9a8d7fe93b183731f99a42deb98b34e54280ae253f90768f")
    jobs(51921507898,468942176,SOURCE,BRANCH,".github/workflows/android-calver-store-2612261.yml",{"store":160529580188},suite=140350142296,store_digest="f1e4de30025e723a94c08439e11a3e0a0de456f78b6378a32d63808ebb022ee4")
    stage_ids={"exact-signed-upgrade":160532754453};need(set(stage_ids)=={"exact-signed-upgrade"},"Full stage jobs")
    jobs(51922469713,468949450,FULL_STAGE,FULL_BRANCH,".github/workflows/stage-exact-android-v2612261.yml",stage_ids,suite=140352869747,
         steps={"exact-signed-upgrade":["Signed in-place upgrade of untouched v26.12.25.3 on API37",
                                       "Verify the tested signed bytes again and stage final files only"]})
    jobs(51923180229,468955578,SE_STAGE,SE_BRANCH,".github/workflows/stage-exact-android-se-v2612261.yml",{"exact-stage":160535059111},suite=140354906143,
         steps={"exact-stage":["Independently verify signed bytes and unchanged standard release","Install exact production SE beside exact pending Full and verify signed 169-to-170 migration","Verify the exact files before delivery"]})
    # Owner approved latest-to-latest migration. Verify the prior signed artifact/receipt,
    # not a new claim of direct Store 5.4.22→26.12.26.1 installation.
    jobs(51808466962,468185201,"c650dd222d6bb0a947a9fc27648d46a0fcc530ce","staging/RAK-HA-SE-26.12.25.3-exact-signed",".github/workflows/stage-exact-android-se-v2612253.yml",{"exact-stage":160167702489},suite=140027446388,
        steps={"exact-stage":["Independently verify signed bytes and unchanged standard release","Install exact production SE beside exact pending Full and verify signed 162-to-169 migration","Verify the exact files before delivery"]})
    old_se=archive(17857945682,51808466962,"c650dd222d6bb0a947a9fc27648d46a0fcc530ce","staging/RAK-HA-SE-26.12.25.3-exact-signed","b0d0ea24cc103acea324d1a513b39b7ad044b61302b699ae5a366ddf3b293609",7764908,"RAK-HA-SE-26.12.25.3-signed-staging-c650dd222d6bb0a947a9fc27648d46a0fcc530ce")
    checksums(old_se,"SHA256SUMS",set(old_se)-{"SHA256SUMS"})
    old_receipt=old_se["signed-install.txt"].decode("utf-8").splitlines()
    need(sha(old_se["RAK-HA-SE-26.12.25.3.apk"])==OLD_SE and any(x.startswith("PASS: exact signed Full 26.12.25.3 and SE 5.4.22-to-26.12.25.3 migrate;") for x in old_receipt)
         and {"full_apk_sha256="+OLD_FULL,"old_se_apk_sha256="+OLDER_STORE_SE,"tested_new_se_apk_sha256="+OLD_SE,"signer_sha256="+SIGNER}<=set(old_receipt),"prior 162-to-169 signed migration receipt")
    f=archive(17902208249,51922469713,FULL_STAGE,FULL_BRANCH,"4df6fafba36b0f8cdffd0342f91102946ec72b257c83df0dbe99ab2b9d5d3d46",3995381,
              "rak-android-26.12.26.1-signed-staging-"+str(51922469713)+"-"+FULL_STAGE)
    s=archive(17902870772,51923180229,SE_STAGE,SE_BRANCH,"50b3a87c2da74ddef9e9ed144722f9467d30bbc4baf5a973dfb97391603adea6",7767397,"RAK-HA-SE-26.12.26.1-signed-staging-"+SE_STAGE)
    need(set(f)==FILES|{"android-ci-job-evidence.json","staging-receipt.json","aapt.txt","apksigner.txt","STAGING-SHA256SUMS"} and
         set(s)=={SA,SB,"RAK-HA-SE-26.12.26.1-licenses.md","RAK-HA-SE-26.12.26.1-sbom.json","verification.txt","provenance.txt","signed-install.txt","SHA256SUMS"},"exact artifact file sets")
    checksums(f,SUMS,FILES-{SUMS});checksums(f,"STAGING-SHA256SUMS",set(f)-{"STAGING-SHA256SUMS"});checksums(s,"SHA256SUMS",set(s)-{"SHA256SUMS"})
    need(sha(f[APK])=="5c7e011dcff084f30f00f86e5b22b3ec748f1776cce9b19f7ec90596fbb66c7c" and sha(s[SA])=="93fa955cc5caab892dec891ee366ba3c8a6708142d135cf9c39936103135e4f6" and sha(s[SB])=="3c32543c0f2ae2e4d5f02dfaa2d5bdd6d16608cb2ccb1bae2da7bdb5f049a2a9","reviewed signed payloads")
    receipt=json.loads(f["staging-receipt.json"]);ci=json.loads(f["android-ci-job-evidence.json"])["candidate"]
    need(receipt["source_commit"]==SOURCE and receipt["source_tree"]==TREE and receipt["repository"]==REPO and
         receipt["version"]=="26.12.26.1" and receipt["version_code"]==170 and receipt["staging_commit"]==FULL_STAGE and receipt["staging_run"]==51922469713
         and receipt["apk_sha256"]==sha(f[APK]) and receipt["signer_sha256"]==SIGNER and receipt["previous_apk_sha256"]==OLD_FULL
         and receipt["previous_apk_version"]=="26.12.25.3" and receipt["previous_apk_source"]=="ed3ebf6551e22067d36d7dc269872d761d945a08"
         and receipt["reviewed_run"]==51921507889 and receipt["reviewed_attempt"]==1 and receipt["successor_reviewed_jobs"]==1
         and receipt["android_ci_job_evidence_sha256"]==sha(f["android-ci-job-evidence.json"]) and ci["sha"]==SOURCE
         and ci["run"]==51921507889 and ci["job_proof_sha256"]=="ebe51c196c87c99c9a8d7fe93b183731f99a42deb98b34e54280ae253f90768f"
         and set(receipt["upgrade"])=={"api37"} and
         all(x["tested_apk_sha256"]==sha(f[APK]) and x["production_updater_verified"] is True and x["migration_probe_passes"]==3 for x in receipt["upgrade"].values()),"Full signed migration receipts")
    lines=s["signed-install.txt"].decode("utf-8").splitlines()
    need(any(x.startswith("PASS: exact signed Full 26.12.26.1 and SE 26.12.25.3-to-26.12.26.1 migrate;") for x in lines) and
         {"full_apk_sha256="+sha(f[APK]),"old_se_apk_sha256="+OLD_SE,"tested_new_se_apk_sha256="+sha(s[SA]),"signer_sha256="+SIGNER}<=set(lines),"SE migration/coinstall proof")
    need({"source="+SOURCE,"tree="+TREE,"ci="+str(51921507898)+"/1","evidence=f1e4de30025e723a94c08439e11a3e0a0de456f78b6378a32d63808ebb022ee4","signer="+SIGNER}<=set(s["provenance.txt"].decode("ascii").splitlines()),"SE CI identity")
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
    notes='# 26.12.26.1\n\n- Если чтение дополнительных координат через Home Assistant потребовало переподключения, приложение один раз открывает и проверяет новую сессию без лишней пятисекундной паузы. Запрос координат повторяется по прежнему расписанию.\n- Прямое подключение Pandora: явный отказ автозапуска из-за неподготовленной программной нейтрали отображается пользователю при ответе на команду, в том числе в виджете. Соответствующее событие сервера во время ожидания отправленного запроса поясняет неподтверждённый результат; не подменяет подтверждение выполнения, не блокирует следующую попытку.\n- Full и SE собраны из одного исходника, versionCode 170. RAK Car и RAK HA Integration остаются 26.12.25.1.\n'
    context();previous();peers();no_release()
    r=json.loads(gh("releases",opt=("--method","POST","--input","-"),data=json.dumps({"tag_name":TAG,"target_commitish":SOURCE,"name":"RAK HA 26.12.26.1",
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
