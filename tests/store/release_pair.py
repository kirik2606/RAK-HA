#!/usr/bin/env python3
"""One exact source and version, mandatory Full + SE publication proof.

This is an artifact gate within the existing release pipeline, not new CI.
Use `source` / `precheck` while building; only `verify-signed` checks the
production signatures, variant contents and signed migration receipt. The
caller still must verify exact CI and stage run/artifact provenance on GitHub.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import zipfile

HEX40 = re.compile(r"[a-f0-9]{40}")
HEX64 = re.compile(r"[a-f0-9]{64}")
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from release_versions import STABLE, stable
ARTIFACTS = ("full", "se_apk", "se_aab")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def version_from_gradle(text):
    codes = re.findall(r"\bversionCode\s+(\d+)\b", text)
    versions = re.findall(r"\bversionName\s+['\"]([^'\"]+)['\"]", text)
    require(len(codes) == len(versions) == 1 and stable(versions[0]),
            "Exactly one shared stable versionName/versionCode is required")
    require(int(codes[0]) > 0, "Invalid shared versionCode")
    return versions[0], int(codes[0])


def source_info(checkout):
    def git(*args):
        return subprocess.check_output(["git", "-C", str(checkout), *args], text=True).strip()
    require(not git("status", "--porcelain", "--untracked-files=all"), "Candidate checkout is dirty")
    sha, tree = git("rev-parse", "HEAD"), git("rev-parse", "HEAD^{tree}")
    require(HEX40.fullmatch(sha) and HEX40.fullmatch(tree), "Missing exact candidate identity")
    version, code = version_from_gradle((checkout / "app/build.gradle").read_text())
    return dict(source=sha, tree=tree, version=version, version_code=code)


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def artifact_source(path, bundle, source, signed):
    require(path.is_file(), "Missing required variant artifact: " + str(path))
    vcs = ("base/root/" if bundle else "") + "META-INF/version-control-info.textproto"
    config = ("base/" if bundle else "") + "assets/rak_provider_config.json"
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)) and archive.testzip() is None, "Invalid variant archive")
        require(vcs in names, "Missing exact source metadata: " + path.name)
        revisions = re.findall(r'^\s*revision:\s*"([a-f0-9]{40})"\s*$', archive.read(vcs).decode(), re.M)
        require(revisions == [source], "Variant source commit differs: " + path.name)
        require(not signed or config in names, "Missing distribution provider configuration")
        return hashlib.sha256(archive.read(config)).digest() if config in names else None


def pair_sources(info, paths, signed=False):
    require(set(paths) == set(ARTIFACTS), "Full APK, SE APK and SE AAB are all mandatory")
    require(len({p.resolve() for p in paths.values()}) == 3, "Do not substitute one variant for another")
    configs = {artifact_source(paths[k], k == "se_aab", info["source"], signed) for k in ARTIFACTS}
    require(len(configs) == 1, "Full and SE distribution provider configuration differs")
    hashes = {k: sha256(paths[k]) for k in ARTIFACTS}
    require(len(set(hashes.values())) == 3, "Variant archives must be distinct")
    return hashes


def fields(text):
    out = {}
    for line in text.splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            require(key not in out, "Duplicate release receipt field: " + key)
            out[key] = value
    return out


def signed_receipt(info, hashes, signer, provenance, migration):
    require(HEX64.fullmatch(signer), "Expected exact approved signer SHA256")
    p = fields(provenance)
    require(p.get("source") == info["source"] and p.get("tree") == info["tree"] and p.get("signer") == signer,
            "SE stage provenance differs from exact candidate or approved signer")
    require(re.fullmatch(r"\d+/1", p.get("ci", "")) and HEX64.fullmatch(p.get("evidence", "")), "Missing exact SE CI proof")
    m = fields(migration)
    label = re.match(rf"^PASS: exact signed Full ({STABLE}) and SE ({STABLE})-to-({STABLE}) migrate(?:;|$)", migration)
    require(label and all(stable(v) for v in label.groups()) and label[1] == label[3] == info["version"] and tuple(map(int, label[2].split("."))) < tuple(map(int, info["version"].split("."))),
            "Missing real signed previous-to-current SE migration/coexistence proof")
    require(m.get("full_apk_sha256") == hashes["full"] and m.get("tested_new_se_apk_sha256") == hashes["se_apk"] and m.get("signer_sha256") == signer,
            "SE migration did not install the exact signed APK pair")
    old_hash = m.get("old_se_apk_sha256", "")
    require(HEX64.fullmatch(old_hash) and old_hash != hashes["se_apk"], "Missing distinct prior SE APK proof")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkout", type=Path, default=Path(__file__).resolve().parents[2])
    sub = parser.add_subparsers(dest="mode", required=True)
    sub.add_parser("source", help="Read exact shared version/commit without building")
    check = sub.add_parser("precheck", help="Unsigned VCS/config parity only; never publication evidence")
    signed = sub.add_parser("verify-signed", help="Actual signed artifact policy and migration proof")
    for mode in (check, signed):
        mode.add_argument("--full-apk", type=Path, required=True)
        mode.add_argument("--se-apk", type=Path, required=True)
        mode.add_argument("--se-aab", type=Path, required=True)
    signed.add_argument("--certificate-sha256", required=True)
    signed.add_argument("--provenance", type=Path, required=True)
    signed.add_argument("--signed-install", type=Path, required=True)
    signed.add_argument("--bundletool", type=Path, required=True)
    for tool in ("apkanalyzer", "aapt", "apksigner", "jarsigner", "keytool", "java"):
        signed.add_argument("--"+tool, default=tool)
    args = parser.parse_args()
    info = source_info(args.checkout)
    if args.mode == "source":
        print(json.dumps(info, sort_keys=True));return
    paths = dict(full=args.full_apk, se_apk=args.se_apk, se_aab=args.se_aab)
    hashes = pair_sources(info, paths, args.mode == "verify-signed")
    if args.mode == "precheck":
        print("PASS candidate source/config parity ONLY; unsigned files do not authorize release")
        return
    cert = args.certificate_sha256.lower().replace(":", "")
    signed_receipt(info, hashes, cert, args.provenance.read_text(), args.signed_install.read_text())
    # Reuse the established policy/manifest/DEX verification rather than copy it.
    from verify_artifacts import apk_signer
    apk_signer(paths["full"], args.apksigner, cert)
    cmd = [sys.executable, str(args.checkout / "tests/store/verify_artifacts.py"),
           "--full-apk", str(paths["full"]), "--apk", str(paths["se_apk"]), "--aab", str(paths["se_aab"]),
           "--version", info["version"], "--version-code", str(info["version_code"]), "--certificate-sha256", cert,
           "--bundletool", str(args.bundletool)]
    for tool in ("apkanalyzer", "aapt", "apksigner", "jarsigner", "keytool", "java"):
        cmd += ["--"+tool, getattr(args, tool)]
    subprocess.run(cmd, check=True)
    print("PASS exact signed Full + SE artifact identities and migration receipt")
    print(json.dumps({**info, "certificate_sha256": cert, "sha256": hashes}, sort_keys=True))


if __name__ == "__main__":
    main()
