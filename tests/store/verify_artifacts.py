#!/usr/bin/env python3
"""Check built release artifacts, not just source or intermediate manifests.

Run with SDK command-line tools (apkanalyzer), SDK build-tools (aapt, apksigner),
JDK (java/jarsigner/keytool), and official bundletool all installed:
  python3 tests/store/verify_artifacts.py --apk STORE.apk --aab STORE.aab \
      --bundletool /path/to/bundletool-all.jar --full-apk FULL.apk
Pass explicit tool paths if tools aren't on PATH. The default requires signed APKs
and AAB and verifies signatures, not just a filename. --unsigned is only for
local unsigned, pre-signing checks and must not be used to approve publication.
Use --certificate-sha256 to pin the approved store signing/upload certificate
when the APK and AAB are intended to share it.
"""
import argparse
import collections
import hashlib
import pathlib
import re
import struct
import subprocess
import shutil
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ANDROID = "{http://schemas.android.com/apk/res/android}"
FULL = "ru.rak.ha"
STORE = "ru.rak.ha.se"
# Preserve legitimate StarLine manual OTP and the application-private harmless
# Sms* shim class names. Forbid platform SMS APIs, actual permissions, intents,
# content providers and APK installation mechanisms. Outgoing ACTION_SENDTO,
# smsto: and sms_body are allowed only as the manual system-compose contract.
# The explicit tap/confirmation is separately tested by instrumentation. These checks cover every
# DEX string pool, including libraries, not Android resource display strings.
FORBIDDEN_STRINGS = (
    "Landroid/telephony/SmsManager;", "Landroid/telephony/SmsMessage;",
    "Landroid/telephony/gsm/SmsManager;", "Landroid/telephony/gsm/SmsMessage;",
    "Landroid/provider/Telephony$Sms", "Landroid/provider/Telephony$Mms",
    "Landroid/provider/Telephony$MmsSms", "Landroid/provider/Telephony$Threads",
    "Landroid/provider/Telephony$TextBasedSmsColumns;",
    "Landroid/telephony/SmsCbMessage;",
    "android.permission.SEND_SMS", "android.permission.READ_SMS",
    "android.permission.RECEIVE_SMS", "android.permission.WRITE_SMS",
    "android.permission.RECEIVE_MMS", "android.permission.RECEIVE_WAP_PUSH",
    "android.permission.BROADCAST_SMS", "android.permission.BROADCAST_WAP_PUSH",
    "android.permission.READ_CELL_BROADCASTS", "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.provider.Telephony.SMS_RECEIVED", "android.provider.Telephony.SMS_DELIVER",
    "android.provider.Telephony.WAP_PUSH_RECEIVED", "android.provider.Telephony.WAP_PUSH_DELIVER",
    "android.intent.action.INSTALL_PACKAGE", "android.intent.action.PACKAGE_NEEDS_VERIFICATION",
    "Landroid/content/pm/PackageInstaller", "canRequestPackageInstalls",
    "android.settings.MANAGE_UNKNOWN_APP_SOURCES",
    "application/vnd.android.package-archive", "ru.rak.ha.updates",
    "content://sms", "content://mms",
)
# ZXing core 3.5.3 (public Maven JAR SHA256
# 8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82)
# contains exactly these four URI prefixes in two pure Java result parsers.
# They are not Android transport APIs. Permit only one inspected
# const-string -> String.startsWith site per exact marker ID and owner.
ZXING_PREFIX_OWNER = {
    "mms:": "Lcom/google/zxing/client/result/SMSMMSResultParser;",
    "MMS:": "Lcom/google/zxing/client/result/SMSMMSResultParser;",
    "mmsto:": "Lcom/google/zxing/client/result/SMSTOMMSTOResultParser;",
    "MMSTO:": "Lcom/google/zxing/client/result/SMSTOMMSTOResultParser;",
}
ZXING_PARSE_SIG = "(Lcom/google/zxing/Result;)Lcom/google/zxing/client/result/SMSParsedResult;"

def inspect_zxing_prefix_sites(lines, expected):
    """Streaming SDK dexdump -a -d inspection; never expose DEX text in logs."""
    owner = name = signature = None
    pending = None
    seen = collections.Counter()
    for line in lines:
        if pending is not None:
            reg = pending
            expression = (r"\|[0-9a-fA-F]+: invoke-virtual \{v[0-9]+, " + re.escape(reg) +
                          r"\}, Ljava/lang/String;\.startsWith:\(Ljava/lang/String;\)Z // method@[0-9a-fA-F]+\s*$")
            require(re.search(expression,line) is not None, "ZXing URI prefix is not immediately used by String.startsWith")
            pending = None
        class_line = re.fullmatch(r"\s*Class descriptor\s*:\s*'([^']+)'\s*",line)
        member = re.fullmatch(r"\s*(name|type)\s*:\s*'([^']+)'\s*",line)
        if class_line:
            owner = class_line.group(1)
            name = signature = None
        if member:
            if member.group(1) == "name":
                name = member.group(2)
                signature = None
            else:
                signature = member.group(2)
        references = [int(x,16) for x in re.findall(r"\bstring@([0-9a-fA-F]+)\b",line)]
        ids = [idx for idx in references if idx in expected]
        has_marker = any(val in line for val in ZXING_PREFIX_OWNER)
        if not ids and not has_marker:
            continue
        require(len(ids)==1, "Unattributed or ambiguous MMS-prefix DEX usage")
        idx = ids[0]
        marker = expected[idx]
        require(owner==ZXING_PREFIX_OWNER[marker] and name=="parse" and signature==ZXING_PARSE_SIG,
                "MMS-prefix owner/method is not the reviewed ZXing parser")
        instruction = re.search(r'\|[0-9a-fA-F]+: const-string(?:/jumbo)? (v[0-9]+), "([^"]+)" // string@([0-9a-fA-F]+)\s*$',line)
        require(instruction is not None and instruction.group(2)==marker and int(instruction.group(3),16)==idx,
                "Unrecognised ZXing URI-prefix use")
        pending=instruction.group(1)
        seen[idx]+=1
    require(pending is None and seen==collections.Counter({i:1 for i in expected}),
            "Missing or additional URI-prefix references in SDK dexdump")

def verify_zxing_prefixes(blob, strings, dexdump):
    expected = {}
    for idx, raw in enumerate(strings):
        if b"mms:" in raw.lower() or b"mmsto:" in raw.lower():
            require(raw in {s.encode("ascii") for s in ZXING_PREFIX_OWNER}, "Unexpected MMS URI prefix string")
            expected[idx] = raw.decode("ascii")
    if not expected:
        return
    require(dexdump is not None and shutil.which(str(dexdump)) is not None,
            "Pinned SDK dexdump unavailable for MMS-prefix attribution")
    # -a includes annotations in addition to the complete disassembly.
    # Stream from a temporary output file, not stdout, to avoid disclosing
    # product strings. Require an actual successful SDK command exit.
    with tempfile.TemporaryDirectory(prefix="rak-se-dexcheck-") as directory:
        path=pathlib.Path(directory)
        dex=path/"classes.dex"
        dex.write_bytes(blob)
        dump=path/"dex.txt"
        with dump.open("wb") as out:
            proc=subprocess.run([str(dexdump),"-a","-d",str(dex)],stdout=out,stderr=subprocess.DEVNULL,check=False)
        require(proc.returncode==0,"SDK dexdump error during URI-prefix attribution")
        with dump.open(encoding="utf-8",errors="replace") as lines:
            inspect_zxing_prefix_sites(lines,expected)

REQUIRED_PERMISSIONS = {
    "android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_LOCAL_NETWORK", "android.permission.CAMERA",
    "android.permission.USE_BIOMETRIC",
    "android.permission.HIDE_OVERLAY_WINDOWS",
}
VEHICLE_WIDGETS = {"VehicleWidgets$" + x for x in ("Large", "Car", "Open", "Start")}
SMS_COMPONENTS = {"SmsWidgetResult", "SmsArrival",
                  "SmsWidgetTransport", "SmsReceiver", "SmsService"}
FORBIDDEN_SCHEMES = {"sms", "smsto", "mms", "mmsto"}
APP_COMPONENTS = {"activity", "activity-alias", "receiver", "service", "provider"}


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def run(*cmd):
    p = subprocess.run([str(x) for x in cmd], text=True,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
    require(p.returncode == 0,
            f"Tool failed: {pathlib.Path(cmd[0]).name} exit={p.returncode}: {p.stderr[-1400:]}")
    return p.stdout


def attr(node, name, default=""):
    return node.attrib.get(ANDROID + name, default)


def component_name(name, package):
    if name.startswith("."):
        return package + name
    return package + "." + name if "." not in name else name


def short_name(name):
    return name.rsplit(".", 1)[-1]


def composer_widget_manifest(comps):
    """The SMS widget is a launcher entry point, not an incoming-SMS endpoint."""
    for name, tag, exported, action in (
        ("SmsWidget","receiver","false","android.appwidget.action.APPWIDGET_UPDATE"),
        ("SmsWidgetConfig","activity","true","android.appwidget.action.APPWIDGET_CONFIGURE"),
    ):
        matches = [c for c in comps if short_name(attr(c,"name")) == name]
        require(len(matches) == 1, "Missing or duplicate " + name)
        c = matches[0]
        require(attr(c,"name") == FULL + "." + name and c.tag == tag and
                attr(c,"exported") == exported, "Unexpected widget identity or exposure: " + name)
        filters = c.findall("intent-filter")
        require(len(filters) == 1 and len(filters[0]) == 1 and
                filters[0][0].tag == "action" and attr(filters[0][0],"name") == action,
                "Unexpected SMS widget filter: " + name)
        if name == "SmsWidget":
            require(any(attr(m,"name") == "android.appwidget.provider" and attr(m,"resource")
                        for m in c.findall("meta-data")), "Missing SMS widget provider definition")


def manifest(xml, package, store, version, code, target):
    root = ET.fromstring(xml)
    require(root.tag == "manifest" and root.get("package") == package, "Wrong application ID")
    require(attr(root, "versionCode") == str(code) and attr(root, "versionName") == version,
            "Wrong release version")
    sdk = root.find("uses-sdk")
    require(sdk is not None and attr(sdk, "targetSdkVersion") == str(target)
            and attr(sdk, "minSdkVersion") == "29", "Wrong min/targetSdk")
    perms = set(attr(n, "name") for n in root if n.tag.startswith("uses-permission"))
    if store: require("android.permission.POST_NOTIFICATIONS" not in perms, "Updater-only notification permission retained")
    require(REQUIRED_PERMISSIONS <= perms, "Missing essential permissions: " +
            str(sorted(REQUIRED_PERMISSIONS - perms)))
    app = root.find("application")
    require(app is not None and attr(app, "allowBackup") == "false"
            and attr(app, "usesCleartextTraffic") == "false",
            "Wrong app security defaults")
    comps = [n for n in app if n.tag in APP_COMPONENTS]
    names = {short_name(attr(n, "name")): n for n in comps}
    require(VEHICLE_WIDGETS | {"MainActivity", "WidgetActionActivity", "WidgetCommand"} <=
            set(names), "Missing launcher/vehicle widgets")
    require(attr(names["MainActivity"], "exported") == "true", "Main activity inaccessible")
    require(attr(names["WidgetActionActivity"], "exported") == "false", "Widget action exported")
    require(all(names[n].tag == "receiver" and attr(names[n], "exported") == "false"
                for n in VEHICLE_WIDGETS | {"WidgetCommand"}), "Unexpected widget receiver exposure")
    require(any(attr(x, "name") == "android.intent.category.LAUNCHER"
                for x in names["MainActivity"].iter("category")), "Missing launcher filter")
    authorities = set()
    for c in comps:
        if c.tag == "provider":
            for authority in attr(c, "authorities").split(";"):
                require(bool(authority), "Empty provider authority")
                authorities.add(authority)
        if store:
            affinity = attr(c, "taskAffinity", package)
            require(not affinity or affinity.startswith(package),
                    "Task affinity can collide with standard app: " + affinity)
            require(short_name(attr(c, "name")) not in SMS_COMPONENTS and
                    not any(word in short_name(attr(c, "name")).lower()
                            for word in ("smsreceiver", "smsservice", "mmsreceiver", "wapreceiver")),
                    "SMS component in store manifest")
            require(not any(attr(x, "scheme").lower() in FORBIDDEN_SCHEMES
                            for x in c.iter("data")), "SMS deep-link scheme in store manifest")
            require(not any(any(tok in attr(x, "name").upper()
                                for tok in ("SMS_RECEIVED", "SMS_DELIVER", "WAP_PUSH", "INSTALL_PACKAGE"))
                            for x in c.iter("action")), "Forbidden intent action")
    if store:
        composer_widget_manifest(comps)
        bad_perms = {p for p in perms if re.search(r"SMS|MMS|WAP_PUSH|CELL_BROADCAST|"
                      r"INSTALL_PACKAGES|DELETE_PACKAGES", p, re.I)}
        require(not bad_perms, "Forbidden permissions: " + str(sorted(bad_perms)))
        require(all(a.startswith(package + ".") for a in authorities),
                "Provider authority is not scoped to store package")
        require(not any(a.endswith(".updates") for a in authorities), "APK updater provider retained")
        require(not any(attr(n, "name").startswith("android.hardware.telephony")
                        and attr(n, "required", "true") != "false"
                        for n in root.findall("uses-feature")), "Telephony unexpectedly required")
    else:
        require({"android.permission.SEND_SMS", "android.permission.READ_SMS",
                 "android.permission.REQUEST_INSTALL_PACKAGES"} <= perms,
                "Standard app lost SMS or APK updater")
        require({"SmsWidget", "SmsWidgetConfig", "SmsWidgetResult"} <= set(names),
                "Standard app lost SMS widget")
        require(FULL + ".updates" in authorities, "Standard app lost existing update authority")
    return perms, authorities


def uleb(data, pos):
    value = 0
    for shift in range(0, 35, 7):
        byte = data[pos]
        pos += 1
        value |= (byte & 127) << shift
        if not byte & 128:
            return value, pos
    raise ValueError("Invalid ULEB128 length")


def dex_strings(data):
    require(len(data) >= 112 and data.startswith(b"dex\n"), "Unrecognised DEX format")
    size, offset = struct.unpack_from("<II", data, 56)
    require(offset <= len(data) and size <= (len(data) - offset) // 4,
            "Invalid DEX string table")
    for pos in range(offset, offset + size * 4, 4):
        pointer = struct.unpack_from("<I", data, pos)[0]
        require(pointer < len(data), "Invalid DEX string pointer")
        _, start = uleb(data, pointer)
        end = data.find(b"\0", start)
        require(end >= start, "Unterminated DEX string")
        yield data[start:end]  # DEX modified UTF-8; all forbidden markers are ASCII.


def artifact_dex(path, bundle=False, dexdump=None):
    needle = tuple(x.encode("ascii") for x in FORBIDDEN_STRINGS)
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        require(len(names) == len(set(names)) and z.testzip() is None,
                "Invalid ZIP / duplicate archive members")
        suffix = r"classes(?:[2-9]|[1-9][0-9]+)?\.dex"
        pattern = r"[^/]+/dex/" + suffix if bundle else suffix
        dexes = [n for n in names if re.fullmatch(pattern, n)]
        require(len(dexes) > 0, "No DEX files")
        # No unresolved/uninspected secondary module or dynamic code containers.
        if bundle:
            modules = sorted({n.split("/")[0] for n in names if n.endswith("/manifest/AndroidManifest.xml")})
            require(modules == ["base"], "Unexpected AAB modules: " + str(modules))
        hits = collections.defaultdict(set)
        composer = set()
        required_composer = (b"android.intent.action.SENDTO", b"smsto", b"sms_body")
        for n in dexes:
            blob=z.read(n)
            strings=list(dex_strings(blob))
            verify_zxing_prefixes(blob, strings, dexdump)
            for s in strings:
                for marker in required_composer:
                    if marker in s:
                        composer.add(marker)
                for value in needle:
                    if value in s:
                        hits[n].add(value.decode())
        require(not hits, "Forbidden runtime DEX markers in " + str(path) + ": " +
                str({n: sorted(h) for n, h in hits.items()}))
        require(composer == set(required_composer), "Expected explicit SMS compose handoff markers missing")
        # The store artifact should have no hidden SMS/install APK bytes in
        # assets or unknown native/dynamic executables.
        dynamic_code = [n for n in names if re.search(r"(?:^|/)assets/.*\.(?:apk|dex|jar|so)$", n, re.I)]
        require(not dynamic_code, "Unexpected executable assets: " + str(dynamic_code))
    return len(dexes)


def apk_signer(path, tool, expected):
    s = run(tool, "verify", "--print-certs", path)
    found = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest:\s*([a-f0-9]{64})\s*$",
                       s, re.I | re.M)
    require(len(found) == 1, "Expected exactly one APK signer")
    digest = found[0].lower()
    require(not expected or expected == digest, "APK certificate differs from pin")
    return digest


def bundle_signer(path, args, expected):
    s = run(args.jarsigner, "-J-Duser.language=en", "-J-Duser.country=US", "-verify", path)
    require(re.search(r"^jar verified\.", s, re.M | re.I) is not None
            and not re.search(r"jar is unsigned", s, re.I), "AAB not verified as signed")
    s = run(args.keytool, "-J-Duser.language=en", "-J-Duser.country=US",
            "-printcert", "-jarfile", path)
    found = re.findall(r"^\s*SHA256:\s*([A-Fa-f0-9:]{95})\s*$", s, re.M)
    require(len(found) == 1, "Expected exactly one AAB signer certificate")
    digest = found[0].replace(":", "").lower()
    require(not expected or expected == digest, "AAB certificate differs from pin")
    return digest


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apk", type=pathlib.Path, required=True)
    p.add_argument("--aab", type=pathlib.Path, required=True)
    p.add_argument("--full-apk", type=pathlib.Path)
    p.add_argument("--bundletool", type=pathlib.Path, required=True)
    p.add_argument("--apkanalyzer", default="apkanalyzer")
    p.add_argument("--aapt", default="aapt")
    p.add_argument("--dexdump", help="Defaults to dexdump alongside --aapt (same SDK build-tools)")
    p.add_argument("--apksigner", default="apksigner")
    p.add_argument("--jarsigner", default="jarsigner")
    p.add_argument("--keytool", default="keytool")
    p.add_argument("--java", default="java")
    p.add_argument("--version", default="5.4.26")
    p.add_argument("--version-code", type=int, default=166)
    p.add_argument("--target-sdk", type=int, default=37)
    p.add_argument("--certificate-sha256")
    p.add_argument("--unsigned", action="store_true")
    args = p.parse_args()
    aapt_path = shutil.which(args.aapt)
    dexdump = args.dexdump or (str(pathlib.Path(aapt_path).with_name("dexdump")) if aapt_path else None)
    expected = args.certificate_sha256.lower().replace(":", "") if args.certificate_sha256 else None
    require(not expected or re.fullmatch(r"[a-f0-9]{64}", expected), "Invalid certificate pin")
    require(not (args.unsigned and expected), "Cannot pin a certificate with --unsigned")
    for path in (args.apk, args.aab, args.full_apk, args.bundletool):
        require(path is None or path.is_file(), f"Missing artifact/tool: {path}")
    bundle = [args.java, "-jar", args.bundletool]
    run(*bundle, "validate", "--bundle=" + str(args.aab))
    params = (args.version, args.version_code, args.target_sdk)
    a = manifest(run(args.apkanalyzer, "manifest", "print", args.apk), STORE, True, *params)
    b = manifest(run(*bundle, "dump", "manifest", "--bundle=" + str(args.aab), "--module=base"),
                 STORE, True, *params)
    require(a == b, "APK/AAB manifest permissions or provider authorities differ")
    badging = run(args.aapt, "dump", "badging", args.apk)
    require("application-label:'RAK HA SE'" in badging, "Store launcher label is wrong")
    if args.full_apk:
        full = manifest(run(args.apkanalyzer, "manifest", "print", args.full_apk),
                        FULL, False, *params)
        require(not (full[1] & a[1]), "Package coexistence: provider authority collision")
        if not args.unsigned:
            print("Full APK certificate SHA-256:", apk_signer(args.full_apk, args.apksigner, None))
    for path, is_bundle in ((args.apk, False), (args.aab, True)):
        print(f"{path.name}: {artifact_dex(path, is_bundle, dexdump)} clean DEX files")
        print(f"SHA256 {hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}")
    print("Store permits:", ", ".join(sorted(a[0])))
    if args.unsigned:
        print("PASS UNSIGNED PRECHECK ONLY: no signer or install evidence")
    else:
        print("Store APK signer SHA-256:", apk_signer(args.apk, args.apksigner, expected))
        print("AAB signer SHA-256:", bundle_signer(args.aab, args, expected))
        print("PASS artifact policy, manifest and signature checks (not installation/Play review)")


if __name__ == "__main__":
    main()
