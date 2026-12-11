#!/usr/bin/env python3
"""Validate the APK identity and update compatibility before creating release assets."""
import argparse
import hashlib
import json
import re
import shutil
import subprocess
from pathlib import Path

APPLICATION_ID = "dev.bags156.edgepanel"


def read_version(build_file):
    text = Path(build_file).read_text()
    code = re.search(r"^\s*versionCode\s+(\d+)\s*$", text, re.MULTILINE)
    name = re.search(r"^\s*versionName\s+'(\d+\.\d+\.\d+)'\s*$", text, re.MULTILINE)
    if not code or not name or int(code[1]) < 1:
        raise ValueError("Set a positive versionCode and a three-part versionName in app/build.gradle")
    return int(code[1]), name[1]


def validate_tag(tag, version_name):
    if tag != "v" + version_name:
        raise ValueError(f"Release tag must be v{version_name}")


def normalize_fingerprint(value):
    value = value.strip().replace(":", "").lower()
    if not re.fullmatch(r"[0-9a-f]{64}", value):
        raise ValueError("Permanent signing certificate is not configured; see docs/OBTAINIUM.md")
    return value


def certificate_from_output(output):
    fingerprints = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)$", output, re.MULTILINE)
    if len(fingerprints) != 1:
        raise ValueError("Expected exactly one APK signing certificate")
    return normalize_fingerprint(fingerprints[0])


def validate_previous(previous, code, fingerprint):
    if previous.get("applicationId") != APPLICATION_ID:
        raise ValueError("Previous release has a different application ID")
    old_code = previous.get("versionCode")
    if type(old_code) is not int or code <= old_code:
        raise ValueError("Increment versionCode before publishing an update")
    if normalize_fingerprint(previous.get("certificateSha256", "")) != fingerprint:
        raise ValueError("The signing certificate changed; this APK cannot update the previous release")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tag", required=True)
    parser.add_argument("--check-tag-only", action="store_true")
    parser.add_argument("--apk")
    parser.add_argument("--sdk")
    parser.add_argument("--previous")
    parser.add_argument("--certificate", default="signing-certificate.sha256")
    parser.add_argument("--output", default="dist")
    args = parser.parse_args()
    code, name = read_version("app/build.gradle")
    validate_tag(args.tag, name)
    if args.check_tag_only:
        print(name)
        return
    if not args.apk or not args.sdk:
        parser.error("--apk and --sdk are required to prepare assets")
    expected = normalize_fingerprint(Path(args.certificate).read_text())
    build_tools = Path(args.sdk) / "build-tools" / "35.0.0"
    verification = subprocess.check_output([str(build_tools / "apksigner"), "verify", "--print-certs", args.apk], text=True)
    fingerprint = certificate_from_output(verification)
    if fingerprint != expected:
        raise ValueError("APK certificate does not match the permanent signing identity")
    badging = subprocess.check_output([str(build_tools / "aapt"), "dump", "badging", args.apk], text=True)
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.MULTILINE)
    if not package or package[1] != APPLICATION_ID or int(package[2]) != code or package[3] != name:
        raise ValueError("APK identity/version does not match the source release")
    if args.previous:
        validate_previous(json.loads(Path(args.previous).read_text()), code, fingerprint)
    output = Path(args.output)
    output.mkdir(parents=True, exist_ok=True)
    apk = output / "edge-panel.apk"
    shutil.copyfile(args.apk, apk)
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    (output / "edge-panel.apk.sha256").write_text(digest + "  edge-panel.apk\n")
    (output / "release-info.json").write_text(json.dumps({
        "applicationId": APPLICATION_ID, "versionCode": code, "versionName": name,
        "certificateSha256": fingerprint, "apkSha256": digest,
    }, indent=2) + "\n")
    print(f"Verified {APPLICATION_ID} {name} (versionCode {code})")


if __name__ == "__main__":
    main()
