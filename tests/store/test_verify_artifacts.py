#!/usr/bin/env python3
"""Small, offline provenance gate regressions. Run python3 tests/store/test_verify_artifacts.py."""
import io
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET
from verify_artifacts import (
    ZXING_PREFIX_OWNER, ZXING_PARSE_SIG, inspect_zxing_prefix_sites,
    FORBIDDEN_STRINGS, ANDROID, composer_widget_manifest,
)


def valid(marker="mms:", index=0x1234):
    return f"""Class descriptor  : '{ZXING_PREFIX_OWNER[marker]}'
      name          : 'parse'
      type          : '{ZXING_PARSE_SIG}'
01abf4: 1a01 3412                              |0014: const-string v1, "{marker}" // string@{index:04x}
01abf8: 6e20 0009 1000                         |0016: invoke-virtual {{v0, v1}}, Ljava/lang/String;.startsWith:(Ljava/lang/String;)Z // method@0900
"""


class ProvenanceTests(unittest.TestCase):
    def assert_rejected(self, text, expected=None):
        with self.assertRaises(SystemExit):
            inspect_zxing_prefix_sites(io.StringIO(text), {0x1234:"mms:"} if expected is None else expected)

    def test_exact_pure_qr_parser_only(self):
        fragments=[]
        ids={}
        for i, marker in enumerate(ZXING_PREFIX_OWNER, start=0x1234):
            fragments.append(valid(marker,i))
            ids[i]=marker
        inspect_zxing_prefix_sites(io.StringIO("".join(fragments)),ids)

    def test_application_owner_rejected(self):
        self.assert_rejected(valid().replace(ZXING_PREFIX_OWNER["mms:"],"Lru/rak/ha/SmsComposer;"))

    def test_other_method_and_usage_rejected(self):
        self.assert_rejected(valid().replace("'parse'","'send'"))
        self.assert_rejected(valid().replace(".startsWith:(Ljava/lang/String;)Z",".equals:(Ljava/lang/Object;)Z"))
        self.assert_rejected(valid().replace("{v0, v1}", "{v0, v2}"))

    def test_no_usage_evidence_and_duplicate_rejected(self):
        self.assert_rejected("")
        self.assert_rejected(valid()+valid())
        self.assert_rejected(valid()+"value : mms:\n")
        self.assert_rejected(valid(), {0x1234:"mms:", 0x1235:"MMS:"})

    def test_sms_widget_exact_manifest(self):
        parts=[]
        for name,tag,exported,action in (("SmsWidget","receiver","false","APPWIDGET_UPDATE"),("SmsWidgetConfig","activity","true","APPWIDGET_CONFIGURE")):
            c=ET.Element(tag,{ANDROID+"name":"ru.rak.ha."+name,ANDROID+"exported":exported}); parts.append(c)
            f=ET.SubElement(c,"intent-filter"); ET.SubElement(f,"action",{ANDROID+"name":"android.appwidget.action."+action})
            if name=="SmsWidget": ET.SubElement(c,"meta-data",{ANDROID+"name":"android.appwidget.provider",ANDROID+"resource":"@xml/widget_sms_info"})
        composer_widget_manifest(parts)
        for key,value in (("exported","true"),("name","ru.rak.ha.foreign.SmsWidget")):
            prev=parts[0].get(ANDROID+key); parts[0].set(ANDROID+key,value)
            with self.assertRaises(SystemExit): composer_widget_manifest(parts)
            parts[0].set(ANDROID+key,prev)
        ET.SubElement(parts[0][0],"action",{ANDROID+"name":"android.provider.Telephony.SMS_RECEIVED"})
        with self.assertRaises(SystemExit): composer_widget_manifest(parts)

    def test_shared_runtime_tests_have_physical_source_set_isolation(self):
        root=Path(__file__).resolve().parents[2]/"app"
        gradle=(root/"build.gradle").read_text()
        store=gradle.split(" if (storeEdition) {",1)[1].split(" } else {",1)[0]
        full=gradle.split(" } else {",1)[1]
        self.assertIn("androidTest.java.setSrcDirs([])",store)
        self.assertNotIn("src/androidTest/java",store)
        self.assertIn("androidTestNoSms.java.setSrcDirs(['src/androidTestNoSms/java','src/androidTestShared/java'])",store)
        self.assertIn("sourceSets.androidTest.java.srcDir 'src/androidTestShared/java'",full)
        shared=root/"src/androidTestShared/java/ru/rak/ha"
        expected={"SyntheticProviderRouteChecks","ExternalFieldMergeChecks","ExternalCommandClockChecks","MalformedFieldChecks",
                  "WidgetAccessChecks","TecelFieldOrderChecks","StarlineFieldMergeTest","ZontGpsChecks","WidgetFieldViewChecks",
                  "HaWidgetPollWindowChecks","WidgetReadDeadlineChecks"}
        self.assertEqual(expected,{p.stem for p in shared.glob("*.java")})
        ordinary=root/"src/androidTest/java/ru/rak/ha"
        self.assertTrue((ordinary/"RakApiProbe.java").is_file() and (ordinary/"RakUpgradeProbe.java").is_file())
        self.assertFalse(any((ordinary/(name+".java")).exists() for name in expected))
        runner=root/"src/androidTestNoSms/java/ru/rak/ha/StoreIsolationProbe.java"
        self.assertTrue(runner.is_file())
        # Every shared check is either called from both variant runners or from
        # another shared check. Prevent accidental loss of test coverage on move.
        full_suite="\n".join(p.read_text() for p in ordinary.glob("*.java"))
        store_suite=runner.read_text()
        for name in expected:
            nested="\n".join(p.read_text() for p in shared.glob("*.java") if p.stem!=name)
            self.assertIn(name+".run(",full_suite+nested)
            self.assertIn(name+".run(",store_suite+nested)

    def test_platform_sms_permissions_not_exempted(self):
        self.assertIn("android.permission.READ_SMS",FORBIDDEN_STRINGS)
        self.assertIn("android.permission.SEND_SMS",FORBIDDEN_STRINGS)
        self.assertIn("Landroid/telephony/SmsManager;",FORBIDDEN_STRINGS)
        self.assertIn("android.permission.REQUEST_INSTALL_PACKAGES",FORBIDDEN_STRINGS)


if __name__=="__main__":
    unittest.main()
