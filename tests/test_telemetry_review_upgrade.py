#!/usr/bin/env python3
"""Offline checks for the exact review identity and both archive checksums."""
import copy
import hashlib
import io
import unittest
import warnings
import zipfile

import stage_telemetry_review_upgrade as stage


class ReviewBaselineTests(unittest.TestCase):
    def metadata(self):
        run = dict(id=stage.RUN_ID, head_branch=stage.BRANCH, head_sha=stage.REF, conclusion="success")
        artifact = dict(id=stage.ARTIFACT_ID, name=stage.ARTIFACT_NAME, expired=False,
                        digest=f"sha256:{stage.WRAPPER_SHA}", size_in_bytes=stage.ARTIFACT_SIZE,
                        workflow_run=run.copy())
        return run, artifact

    def test_exact_metadata_and_fail_closed(self):
        run, artifact = self.metadata()
        stage.check_run_and_artifact(run, artifact)
        for key, value in [("expired", True), ("id", 1), ("digest", "unknown"), ("size_in_bytes", 0)]:
            with self.subTest(key=key):
                altered = {**artifact, key: value}
                with self.assertRaises(ValueError):
                    stage.check_run_and_artifact(run, altered)
        with self.assertRaises(ValueError):
            stage.check_run_and_artifact({**run, "conclusion": "failure"}, artifact)
        altered = copy.deepcopy(artifact)
        altered["workflow_run"]["head_sha"] = "0" * 40
        with self.assertRaises(ValueError):
            stage.check_run_and_artifact(run, altered)

    def test_only_exact_apk_from_exact_zip(self):
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, "w") as archive:
            archive.writestr(stage.APK, b"synthetic APK")
            archive.writestr("../never-written", b"other entry")
        wrapper = stream.getvalue()
        outer = hashlib.sha256(wrapper).hexdigest()
        inner = hashlib.sha256(b"synthetic APK").hexdigest()
        self.assertEqual(stage.extract_apk(wrapper, outer, inner), b"synthetic APK")
        with self.assertRaisesRegex(ValueError, "wrapper checksum"):
            stage.extract_apk(wrapper, "0" * 64, inner)
        with self.assertRaisesRegex(ValueError, "APK checksum"):
            stage.extract_apk(wrapper, outer, "0" * 64)

    def test_duplicate_apk_cannot_win(self):
        stream = io.BytesIO()
        with warnings.catch_warnings(), zipfile.ZipFile(stream, "w") as archive:
            warnings.simplefilter("ignore", UserWarning)
            archive.writestr(stage.APK, b"first")
            archive.writestr(stage.APK, b"second")
        wrapper = stream.getvalue()
        with self.assertRaisesRegex(ValueError, "exactly one"):
            stage.extract_apk(wrapper, hashlib.sha256(wrapper).hexdigest(), "0" * 64)


if __name__ == "__main__":
    unittest.main()
