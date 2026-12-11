# Obtainium setup

Obtainium checks GitHub Releases for APK assets. This repository has a separate **Obtainium release** workflow
that builds a non-debug APK, checks its signing certificate/version, and publishes one universal `edge-panel.apk`.

The first release is gated on permanent signing setup. A successful debug build does not create a release.

## One-time signing setup for the owner

Use JDK 17 and GitHub CLI authenticated as the repository owner. Keep the private signing backup outside Git.

```sh
python3 tools/setup_signing.py --backup /your/private/location/EdgePanel-signing-backup.zip --upload
```

This creates an encrypted PKCS12 key with alias `edge-panel`, a random password, and a private backup containing
both. It uploads these two repository Actions secrets using GitHub CLI:

| Secret | Contents |
| --- | --- |
| `EDGE_PANEL_KEYSTORE_BASE64` | Base64 representation of the permanent encrypted keystore |
| `EDGE_PANEL_KEYSTORE_PASSWORD` | Keystore/key password |

Only the **public certificate fingerprint** in `signing-certificate.sha256` belongs in Git. Commit that file.
The `.signing/` directory, private key, password, and backup ZIP must remain private.
Never regenerate the key for a routine update. Recover it from the backup if necessary.

The setup script can also run without `--upload` when preparing a key before GitHub access is available.
Re-running it with the existing `.signing/` files reuses and validates that key.

## Publish a version

1. Set a higher integer `versionCode` and a matching three-part `versionName` in `app/build.gradle`.
2. Add release notes at `docs/releases/vVERSION.md`, then commit the changes to `main`.
3. Open **Actions → Obtainium release → Run workflow**, select `main`, and enter `vVERSION`.
   Pushing the matching `vVERSION` tag also starts the workflow.
4. The workflow tests, builds, verifies, and publishes `edge-panel.apk`, its SHA-256 checksum, and `release-info.json`.

Release checks reject a changed signing certificate, a non-increasing versionCode, an incorrect tag, and an APK
whose package/version differs from the source. Published versions are not overwritten.

## Add it in Obtainium

Add this source URL:

`https://github.com/bags156/edge-panel`

Keep **Track-only** off and pre-release/draft inclusion off. There is one universal APK per release, so no
CPU-architecture filter is needed. If you set an APK filename filter, use `^edge-panel\.apk$`.

The repository is private. In Obtainium's GitHub token setting, use a fine-grained GitHub token restricted to
`bags156/edge-panel` with **Contents: read-only** (Metadata read access is included automatically).
Enter this token directly into Obtainium; do not put it in an app URL, Git, an import link, or a bug report.
The source URL above needs no query parameters and stays the same across releases.

## Moving from a debug test APK

First tap **Back up pins and edge** in the installed test app. A release key cannot update an earlier APK signed
with a temporary debug key, so switching to the first release requires one uninstall/reinstall. Then restore
the layout, grant display-over-other-apps permission again, and tap Start.
Subsequent release APKs keep the same signing key and can update in place through Obtainium.

## References

- [Obtainium sources and GitHub settings](https://wiki.obtainium.imranr.dev/sources/)
- [Android app signing and update identity](https://developer.android.com/studio/publish/app-signing)
- [GitHub Actions secrets](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/use-secrets)
