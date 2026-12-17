#!/usr/bin/env python3
"""Unit tests for tools/verify_release_apk.py and tools/generate_ci_summary.py."""

from __future__ import annotations

import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest

TOOLS_DIR = Path(__file__).resolve().parent
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import generate_ci_summary  # noqa: E402
import verify_release_apk  # noqa: E402


def _badging(package: str = "com.drivereply.app", code: int = 54, name: str = "2.0.54") -> str:
    return (
        f"package: name='{package}' versionCode='{code}' versionName='{name}' "
        "platformBuildVersionName='17' compileSdkVersion='37'\n"
        "sdkVersion:'29'\n"
        "targetSdkVersion:'37'\n"
    )


def _metadata_json(package: str = "com.drivereply.app", code: int = 54, name: str = "2.0.54") -> str:
    return json.dumps(
        {
            "version": 3,
            "applicationId": package,
            "variantName": "release",
            "elements": [
                {
                    "type": "SINGLE",
                    "versionCode": code,
                    "versionName": name,
                    "outputFile": "app-release.apk",
                }
            ],
        }
    )


class VerifyReleaseApkTests(unittest.TestCase):
    def test_valid_stable_prerelease_and_minor_bump_apks_pass(self) -> None:
        cases = [
            (54, "2.0.54", "v2.0.54", "DriveReply-v2.0.54-release.apk"),
            (54, "2.0.54-rc1", "v2.0.54-rc1", "DriveReply-v2.0.54-rc1-release.apk"),
            (54, "2.0.54-rc.1", "v2.0.54-rc.1", "DriveReply-v2.0.54-rc.1-release.apk"),
            (60, "2.1.60", "v2.1.60", "DriveReply-v2.1.60-release.apk"),
        ]
        for code, name, tag, filename in cases:
            payload = f"apk-{name}".encode()
            digest = hashlib.sha256(payload).hexdigest()
            sums = f"{digest}  {filename}\n"
            pkg, actual_code, actual_name = verify_release_apk.verify_apk_contract(
                apk_path=Path(filename),
                badging_output=_badging(code=code, name=name),
                expected_package="com.drivereply.app",
                expected_version_code=code,
                expected_version_name=name,
                expected_tag=tag,
                metadata_json_text=_metadata_json(code=code, name=name),
                checksums_text=sums,
                actual_sha256=digest,
                require_release_asset_name=True,
            )
            self.assertEqual(("com.drivereply.app", code, name), (pkg, actual_code, actual_name))

    def test_rejects_package_version_and_invariant_mismatches(self) -> None:
        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("app-debug.apk"),
                badging_output=_badging(package="com.example.drivereply"),
            )

        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("app-debug.apk"),
                badging_output=_badging(code=54, name="2.0.53"),
            )

        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("app-debug.apk"),
                badging_output=_badging(code=54, name="v2.0.54"),
            )

        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("app-debug.apk"),
                badging_output=_badging(code=54, name="2.0.54"),
                expected_version_code=55,
            )

        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("app-debug.apk"),
                badging_output=_badging(code=54, name="2.0.54"),
                expected_tag="v2.0.55",
            )

    def test_rejects_metadata_checksum_and_release_filename_mismatches(self) -> None:
        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("DriveReply-v2.0.54-release.apk"),
                badging_output=_badging(code=54, name="2.0.54"),
                metadata_json_text=_metadata_json(code=53, name="2.0.53"),
            )

        for bad_name in (
            "app-release-unsigned.apk",
            "DriveReply-v2.0.54-debug.apk",
            "DriveReply-v2.0.53-release.apk",
        ):
            with self.assertRaises(verify_release_apk.VerificationError):
                verify_release_apk.verify_apk_contract(
                    apk_path=Path(bad_name),
                    badging_output=_badging(code=54, name="2.0.54"),
                    expected_tag="v2.0.54",
                    require_release_asset_name=True,
                )

        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("DriveReply-v2.0.54-release.apk"),
                badging_output=_badging(code=54, name="2.0.54"),
                checksums_text=("a" * 64) + "  DriveReply-v2.0.54-release.apk\n",
                actual_sha256="b" * 64,
            )

        with self.assertRaises(verify_release_apk.VerificationError):
            verify_release_apk.verify_apk_contract(
                apk_path=Path("DriveReply-v2.0.54-release.apk"),
                badging_output=_badging(code=54, name="2.0.54"),
                checksums_text=("a" * 64) + "  other.apk\n",
                actual_sha256="a" * 64,
            )


class GenerateCiSummaryTests(unittest.TestCase):
    def test_renders_junit_and_jacoco_summary_and_handles_missing_jacoco(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            junit_dir = tmp_dir / "junit"
            junit_dir.mkdir()
            (junit_dir / "TEST-suite1.xml").write_text(
                """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="com.drivereply.app.service.NotificationExtractorTest" tests="4" skipped="1" failures="1" errors="0" time="1.25">
  <testcase name="okTest" classname="NotificationExtractorTest" time="0.25"/>
  <testcase name="badTest" classname="NotificationExtractorTest" time="1.00">
    <failure message="expected true"/>
  </testcase>
</testsuite>
""",
                encoding="utf-8",
            )
            jacoco_xml = tmp_dir / "jacoco.xml"
            jacoco_xml.write_text(
                """<?xml version="1.0" encoding="UTF-8"?>
<report name="app">
  <package name="com/drivereply/app/service">
    <counter type="INSTRUCTION" missed="20" covered="80"/>
    <counter type="BRANCH" missed="5" covered="15"/>
    <counter type="LINE" missed="4" covered="16"/>
  </package>
  <counter type="INSTRUCTION" missed="20" covered="80"/>
  <counter type="BRANCH" missed="5" covered="15"/>
  <counter type="LINE" missed="4" covered="16"/>
</report>
""",
                encoding="utf-8",
            )

            junit = generate_ci_summary.parse_junit_dir(junit_dir)
            jacoco = generate_ci_summary.parse_jacoco_xml(jacoco_xml)
            md = generate_ci_summary.render_markdown(junit, jacoco)

            self.assertIn("| 4 | 2 | 1 | 0 | 1 | 1.25s |", md)
            self.assertIn("`NotificationExtractorTest.badTest`", md)
            self.assertIn("**Instructions:** 80.0% (80/100)", md)
            self.assertIn("`com.drivereply.app.service`", md)

            md_no_cov = generate_ci_summary.render_markdown(junit, None)
            self.assertIn("JaCoCo coverage report unavailable", md_no_cov)


if __name__ == "__main__":
    unittest.main()
