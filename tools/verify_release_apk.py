#!/usr/bin/env python3
"""Verify Android APK metadata, release naming, output-metadata.json, and SHA256SUMS.txt."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from typing import Iterable, Optional

VERSION_NAME_PATTERN = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:-[a-zA-Z0-9._-]+)?$")
BADGING_PACKAGE_PATTERN = re.compile(
    r"^package:\s+name='([^']+)'\s+versionCode='([^']+)'\s+versionName='([^']*)'",
    re.MULTILINE,
)
SHA256_LINE_PATTERN = re.compile(r"^([0-9a-fA-F]{64})\s+\*?(.+)$")


class VerificationError(ValueError):
    """Raised when an APK fails package, version, tag, or checksum alignment checks."""


def parse_aapt2_badging(output: str) -> tuple[str, int, str]:
    """Extract (package_name, version_code, version_name) from `aapt2 dump badging` output."""
    match = BADGING_PACKAGE_PATTERN.search(output)
    if not match:
        raise VerificationError("Could not parse package/version metadata from `aapt2 dump badging` output.")
    package_name = match.group(1).strip()
    raw_code = match.group(2).strip()
    version_name = match.group(3).strip()
    try:
        version_code = int(raw_code)
    except ValueError as exc:
        raise VerificationError(f"Non-integer versionCode in APK badging: '{raw_code}'") from exc
    return package_name, version_code, version_name


def validate_version_invariant(version_code: int, version_name: str) -> None:
    """Enforce versionCode >= 1 and `<major>.<minor>.<versionCode>(-<suffix>)?` with no leading 'v'."""
    if version_code < 1:
        raise VerificationError(f"versionCode must be >= 1, got {version_code}.")
    match = VERSION_NAME_PATTERN.match(version_name)
    if not match:
        raise VerificationError(
            f"versionName '{version_name}' does not match <major>.<minor>.<versionCode>(-<suffix>)? "
            "(no leading 'v')."
        )
    patch_code = int(match.group(3))
    if patch_code != version_code:
        raise VerificationError(
            f"Version alignment mismatch: versionName '{version_name}' has patch {patch_code}, "
            f"but versionCode is {version_code}."
        )


def parse_sha256sums(checksums_body: str, asset_name: str) -> Optional[str]:
    """Mirror GitHubReleaseChecker.parseExpectedSha256 for SHA256SUMS.txt lookup."""
    target_name = asset_name.strip().rsplit("/", 1)[-1]
    if not target_name:
        return None
    case_insensitive_match: Optional[str] = None
    for raw_line in checksums_body.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        match = SHA256_LINE_PATTERN.match(line)
        if not match:
            continue
        hex_digest = match.group(1).lower()
        file_token = match.group(2).strip()
        if file_token.startswith("./"):
            file_token = file_token[2:]
        file_token = file_token.rsplit("/", 1)[-1]
        if file_token == target_name:
            return hex_digest
        if case_insensitive_match is None and file_token.lower() == target_name.lower():
            case_insensitive_match = hex_digest
    return case_insensitive_match


def compute_sha256(file_path: Path) -> str:
    """Return lowercase SHA-256 hex digest of a file."""
    digest = hashlib.sha256()
    with file_path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(65536), b""):
            digest.update(chunk)
    return digest.hexdigest().lower()


def _version_sort_key(name: str) -> tuple[int, ...]:
    parts = []
    for token in re.split(r"[.\-]", name):
        parts.append(int(token) if token.isdigit() else 0)
    return tuple(parts)


def find_aapt2(explicit_path: Optional[str] = None) -> Path:
    """Locate the newest installed `aapt2` binary in the Android SDK build-tools."""
    if explicit_path:
        candidate = Path(explicit_path)
        if not candidate.is_file():
            raise VerificationError(f"Explicit --aapt2 binary not found: {candidate}")
        return candidate

    sdk_roots: list[Path] = []
    for env_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        val = os.environ.get(env_var)
        if val:
            sdk_roots.append(Path(val))
    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        sdk_roots.append(Path(local_app_data) / "Android" / "Sdk")

    exe_names: Iterable[str] = ("aapt2.exe", "aapt2") if os.name == "nt" else ("aapt2",)
    for root in sdk_roots:
        build_tools_dir = root / "build-tools"
        if not build_tools_dir.is_dir():
            continue
        versions = sorted(
            [p for p in build_tools_dir.iterdir() if p.is_dir()],
            key=lambda p: _version_sort_key(p.name),
            reverse=True,
        )
        for ver_dir in versions:
            for exe_name in exe_names:
                candidate = ver_dir / exe_name
                if candidate.is_file():
                    return candidate

    raise VerificationError(
        "Could not locate `aapt2`. Set ANDROID_HOME / ANDROID_SDK_ROOT or pass --aapt2."
    )


def run_aapt2_badging(aapt2_path: Path, apk_path: Path) -> str:
    """Run `aapt2 dump badging <apk>` and return stdout."""
    proc = subprocess.run(
        [str(aapt2_path), "dump", "badging", str(apk_path)],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    if proc.returncode != 0:
        stderr = proc.stderr.strip() or "(no stderr)"
        raise VerificationError(f"`{aapt2_path} dump badging {apk_path}` failed ({proc.returncode}): {stderr}")
    return proc.stdout


def verify_apk_contract(
    apk_path: Path,
    badging_output: str,
    expected_package: str = "com.drivereply.app",
    expected_version_code: Optional[int] = None,
    expected_version_name: Optional[str] = None,
    expected_tag: Optional[str] = None,
    metadata_json_text: Optional[str] = None,
    checksums_text: Optional[str] = None,
    actual_sha256: Optional[str] = None,
    require_release_asset_name: bool = False,
) -> tuple[str, int, str]:
    """Validate APK badging metadata against invariant, CI tag, AGP metadata, and checksums."""
    actual_package, actual_code, actual_name = parse_aapt2_badging(badging_output)

    if actual_package != expected_package:
        raise VerificationError(
            f"Package mismatch: expected '{expected_package}', got '{actual_package}'."
        )

    validate_version_invariant(actual_code, actual_name)

    if expected_version_code is not None and actual_code != expected_version_code:
        raise VerificationError(
            f"versionCode mismatch: expected {expected_version_code}, got {actual_code}."
        )

    if expected_version_name is not None and actual_name != expected_version_name:
        raise VerificationError(
            f"versionName mismatch: expected '{expected_version_name}', got '{actual_name}'."
        )

    if expected_tag is not None:
        if any(ch.isspace() for ch in expected_tag) or not expected_tag:
            raise VerificationError(f"Invalid expected tag '{expected_tag}'.")
        expected_tag_from_apk = f"v{actual_name}"
        if expected_tag != expected_tag_from_apk:
            raise VerificationError(
                f"Release tag mismatch: expected tag '{expected_tag}' does not match APK tag '{expected_tag_from_apk}'."
            )

    if metadata_json_text is not None:
        try:
            meta = json.loads(metadata_json_text)
        except json.JSONDecodeError as exc:
            raise VerificationError(f"Invalid output-metadata.json: {exc}") from exc
        meta_app_id = meta.get("applicationId")
        if meta_app_id != actual_package:
            raise VerificationError(
                f"output-metadata.json applicationId '{meta_app_id}' != APK package '{actual_package}'."
            )
        elements = meta.get("elements") or []
        if len(elements) != 1:
            raise VerificationError(
                f"Expected exactly 1 element in output-metadata.json, found {len(elements)}."
            )
        elem = elements[0]
        if elem.get("versionCode") != actual_code:
            raise VerificationError(
                f"output-metadata.json versionCode {elem.get('versionCode')} != APK versionCode {actual_code}."
            )
        if elem.get("versionName") != actual_name:
            raise VerificationError(
                f"output-metadata.json versionName '{elem.get('versionName')}' != APK versionName '{actual_name}'."
            )

    if require_release_asset_name:
        apk_name = apk_path.name
        lower_name = apk_name.lower()
        if not lower_name.endswith("-release.apk") or "unsigned" in lower_name or "debug" in lower_name:
            raise VerificationError(
                f"Release APK filename '{apk_name}' does not satisfy signed release asset naming rules."
            )
        tag_for_name = expected_tag or f"v{actual_name}"
        expected_asset_name = f"DriveReply-{tag_for_name}-release.apk"
        if apk_name != expected_asset_name:
            raise VerificationError(
                f"Release APK filename '{apk_name}' != expected '{expected_asset_name}'."
            )

    if checksums_text is not None:
        expected_digest = parse_sha256sums(checksums_text, apk_path.name)
        if expected_digest is None:
            raise VerificationError(
                f"SHA256SUMS.txt does not contain an entry for '{apk_path.name}'."
            )
        if actual_sha256 is None:
            actual_sha256 = compute_sha256(apk_path)
        if actual_sha256.lower() != expected_digest:
            raise VerificationError(
                f"SHA-256 mismatch for '{apk_path.name}': expected {expected_digest}, got {actual_sha256.lower()}."
            )

    return actual_package, actual_code, actual_name


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, help="Path to the APK file to inspect.")
    parser.add_argument("--expected-package", default="com.drivereply.app")
    parser.add_argument("--expected-version-code", type=int, default=None)
    parser.add_argument("--expected-version-name", default=None)
    parser.add_argument("--expected-tag", default=None)
    parser.add_argument("--metadata-json", default=None, help="Optional AGP output-metadata.json path.")
    parser.add_argument("--checksums", default=None, help="Optional SHA256SUMS.txt path.")
    parser.add_argument(
        "--require-release-asset-name",
        action="store_true",
        help="Require DriveReply-v<versionName>-release.apk naming.",
    )
    parser.add_argument("--aapt2", default=None, help="Optional explicit path to aapt2 binary.")
    args = parser.parse_args(argv)

    apk_path = Path(args.apk)
    if not apk_path.is_file() or apk_path.stat().st_size == 0:
        print(f"ERROR: APK file missing or empty: {apk_path}", file=sys.stderr)
        return 1

    try:
        aapt2_path = find_aapt2(args.aapt2)
        badging = run_aapt2_badging(aapt2_path, apk_path)
        metadata_text = Path(args.metadata_json).read_text(encoding="utf-8") if args.metadata_json else None
        checksums_text = Path(args.checksums).read_text(encoding="utf-8") if args.checksums else None
        actual_sha256 = compute_sha256(apk_path) if checksums_text is not None else None

        pkg, code, name = verify_apk_contract(
            apk_path=apk_path,
            badging_output=badging,
            expected_package=args.expected_package,
            expected_version_code=args.expected_version_code,
            expected_version_name=args.expected_version_name,
            expected_tag=args.expected_tag,
            metadata_json_text=metadata_text,
            checksums_text=checksums_text,
            actual_sha256=actual_sha256,
            require_release_asset_name=args.require_release_asset_name,
        )
    except (VerificationError, OSError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1

    print(
        f"Verified APK alignment: file={apk_path.name} package={pkg} "
        f"versionCode={code} versionName={name} tag=v{name}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
