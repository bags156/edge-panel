#!/usr/bin/env python3
"""Create/reuse one release key. Optional upload uses the owner's authenticated gh CLI."""
import argparse
import base64
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import zipfile


def private_write(path, contents):
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as output:
        output.write(contents)


def main():
    repository = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser()
    parser.add_argument("--directory", default=str(repository / ".signing"))
    parser.add_argument("--certificate", default=str(repository / "signing-certificate.sha256"))
    parser.add_argument("--backup", help="Private backup ZIP path outside the Git repository")
    parser.add_argument("--upload", action="store_true", help="Store key/password in this repository's Actions secrets")
    parser.add_argument("--repo", default="bags156/edge-panel")
    args = parser.parse_args()
    os.umask(0o077)
    directory = Path(args.directory).resolve()
    if directory.is_relative_to(repository) and not directory.is_relative_to(repository / ".signing"):
        parser.error("Use .signing/ or a private directory outside the repository for signing files")
    if args.backup and repository in Path(args.backup).resolve().parents:
        parser.error("Keep the private signing backup outside the Git repository")
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    key = directory / "edge-panel.p12"
    password_file = directory / "password.txt"
    pin = Path(args.certificate)
    if key.exists() != password_file.exists():
        raise SystemExit("Incomplete signing setup; recover the existing backup instead of generating another key")
    keytool = shutil.which("keytool")
    if not keytool:
        raise SystemExit("Install JDK 17 with keytool first")
    existing_pin = pin.read_text().strip() if pin.exists() else "UNCONFIGURED"
    if not key.exists() and existing_pin != "UNCONFIGURED":
        raise SystemExit("Signing certificate is already pinned. Restore the original key backup")
    if key.exists():
        password = password_file.read_text().strip()
    else:
        password = secrets.token_urlsafe(36)
        private_write(password_file, (password + "\n").encode())
    env = os.environ.copy()
    env["EDGE_PANEL_KEYSTORE_PASSWORD"] = password
    if not key.exists():
        subprocess.run([keytool, "-genkeypair", "-storetype", "PKCS12", "-keystore", str(key),
                        "-storepass:env", "EDGE_PANEL_KEYSTORE_PASSWORD", "-keypass:env", "EDGE_PANEL_KEYSTORE_PASSWORD",
                        "-alias", "edge-panel", "-keyalg", "RSA", "-keysize", "3072", "-validity", "10000",
                        "-dname", "CN=Edge Panel", "-noprompt"], env=env, check=True, stdout=subprocess.DEVNULL)
    certificate = directory / "certificate.der"
    subprocess.run([keytool, "-exportcert", "-keystore", str(key), "-storepass:env", "EDGE_PANEL_KEYSTORE_PASSWORD",
                    "-alias", "edge-panel", "-file", str(certificate)], env=env, check=True, stdout=subprocess.DEVNULL,
                   stderr=subprocess.DEVNULL)
    fingerprint = hashlib.sha256(certificate.read_bytes()).hexdigest()
    if existing_pin != "UNCONFIGURED" and existing_pin.lower().replace(":", "") != fingerprint:
        raise SystemExit("Existing signing key does not match the pinned certificate")
    pin.write_text(fingerprint + "\n")
    if args.backup:
        backup = Path(args.backup).resolve()
        backup.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(backup, "x", compression=zipfile.ZIP_DEFLATED) as archive:
            archive.write(key, "edge-panel.p12")
            archive.write(password_file, "password.txt")
            archive.writestr("certificate-sha256.txt", fingerprint + "\n")
            archive.writestr("README.txt", "Private Edge Panel signing backup. Keep the entire ZIP private.\n"
                             "It contains the permanent signing key and its password.\n"
                             "Recover these files instead of generating a new signing identity.\n")
        os.chmod(backup, 0o600)
        print("Private signing backup created:", backup)
    if args.upload:
        subprocess.run(["gh", "api", "user", "--jq", ".login"], check=True, stdout=subprocess.DEVNULL)
        for name, value in (("EDGE_PANEL_KEYSTORE_BASE64", base64.b64encode(key.read_bytes())),
                            ("EDGE_PANEL_KEYSTORE_PASSWORD", password.encode())):
            subprocess.run(["gh", "secret", "set", name, "--repo", args.repo], input=value, check=True)
        print("Signing secrets stored for", args.repo)
    print("Public signing-certificate SHA-256:", fingerprint)


if __name__ == "__main__":
    main()
