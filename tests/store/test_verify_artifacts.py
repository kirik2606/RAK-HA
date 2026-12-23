#!/usr/bin/env python3
"""Small, offline provenance gate regressions. Run python3 tests/store/test_verify_artifacts.py."""
import io
import unittest
from verify_artifacts import (
    ZXING_PREFIX_OWNER, ZXING_PARSE_SIG, inspect_zxing_prefix_sites,
    FORBIDDEN_STRINGS,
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

    def test_platform_sms_permissions_not_exempted(self):
        self.assertIn("android.permission.READ_SMS",FORBIDDEN_STRINGS)
        self.assertIn("android.permission.SEND_SMS",FORBIDDEN_STRINGS)
        self.assertIn("Landroid/telephony/SmsManager;",FORBIDDEN_STRINGS)
        self.assertIn("android.permission.REQUEST_INSTALL_PACKAGES",FORBIDDEN_STRINGS)


if __name__=="__main__":
    unittest.main()
