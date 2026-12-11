# Obtainium setup

Obtainium checks GitHub Releases for APK assets. This repository has a separate **Obtainium release** workflow
that builds a non-debug APK, checks its signing certificate/version, and publishes one universal `edge-panel.apk`.

Every build is signed with the public key in `signing/` (see `signing/README.md`), so no secrets or one-time
setup are needed, and debug test APKs from Actions install over releases and the other way round.

## Publish a version

1. Set a higher integer `versionCode` and a matching three-part `versionName` in `app/build.gradle`.
2. Add release notes at `docs/releases/vVERSION.md`.
3. Merge to `main`. The **Obtainium release** workflow sees the new version, tests, builds, verifies, and publishes
   `edge-panel.apk`, its SHA-256 checksum, and `release-info.json` as release `vVERSION`.
   You can also run it from **Actions → Obtainium release → Run workflow** on `main`.

Release checks reject a signer other than the pinned public key, a non-increasing versionCode, and an APK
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

## Moving from an earlier test APK

APKs built before version 0.4.0 were signed with temporary debug keys, so switching to the first release needs one
uninstall. First tap **Back up pins and edge** (or **Back up layout**) in the installed app and save the file. Then
uninstall, install the release, restore the layout, grant display-over-other-apps permission again, and tap Start.
Every later build is signed with the same public key and updates in place.

## References

- [Obtainium sources and GitHub settings](https://wiki.obtainium.imranr.dev/sources/)
- [Android app signing and update identity](https://developer.android.com/studio/publish/app-signing)
