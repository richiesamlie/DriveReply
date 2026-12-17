# In-App Update & Release Flow QA Checklist

Last updated: December 17, 2026

Use this checklist before promoting a signed release candidate to verify version metadata alignment, in-app GitHub Release update checks, integrity verification, and system installer handoff.

## Preconditions

- Target device running Android 10 (API 29) or higher with network connectivity to `github.com` / `api.github.com`.
- Signed DriveReply build (`com.drivereply.app`) installed on the test device.
- Debug logs enabled in **Settings → Debugging** (optional for support capture, recommended for QA).
- At least one saved auto-reply template/rule and Notification Listener permission granted before upgrading (to verify upgrade preservation).

## Validation Steps

1. Installed version display & matching-tag check
- Open **Settings → Updates & About**.
- Verify the installed version matches the expected `v2.0.<run_number>` (or `v<major>.<minor>.<run_number>-<suffix>`) release tag.
- Tap **Check for updates** when running the latest published release.
- Pass condition:
  - Status reports up-to-date (`You're on the latest version`) with no false-positive update prompt.
  - Note: legacy builds reporting `v1.0.1` suppress false-positive prompts against pre-refactor tags `<= v1.0.19` and prompt normally for `v1.0.20+` / `v2.0.*`.

2. New release discovery & release-page fallback
- Test from a signed build whose `versionCode` is strictly lower than the latest published signed GitHub Release.
- Tap **Check for updates**.
- Pass condition:
  - Latest release tag is displayed and **Download & install** becomes available.
  - **View release on GitHub** opens the trusted `https://github.com/richiesamlie/DriveReply/releases/...` page in the browser.

3. Background download persistence & progress notification
- Tap **Download & install**, then immediately navigate back to Home or background the app.
- Observe the system download progress notification and return to **Settings → Updates & About**.
- Pass condition:
  - Download continues in `AppUpdateController` without cancelling when leaving Settings.
  - Progress bar and notification remain synchronized and transition to **Verifying** then **Ready to install**.

4. Cancel & retry flow
- Start a download, tap **Cancel** mid-transfer, then start **Download & install** again.
- Pass condition:
  - Partial `.apk.part` staging file is cleaned up, UI resets cleanly (`isDownloading=false`, `downloadPercent=0`), and a retry completes without leftover-file errors.

5. Integrity & security verification
- Confirm the release includes `SHA256SUMS.txt` alongside `DriveReply-<tag>-release.apk`.
- Verify `ApkUpdateInstaller` rejects (and cleans up `.apk.part` on):
  - Mismatched `SHA256SUMS.txt` digest (`ChecksumMismatch`),
  - Wrong `applicationId` (`WrongPackage`),
  - Equal or lower `versionCode` (`AlreadyCurrent` / `Downgrade`),
  - Different signing certificate without valid key-rotation lineage (`SignatureMismatch`).
- Pass condition:
  - Tampered/mismatched APKs never reach the system installer and leave no staged `.apk` or `.apk.part` files on disk.

6. Unknown-sources permission & system installer handoff
- On a fresh install where "Install unknown apps" is disabled for DriveReply, tap **Download & install** (or **Install downloaded APK**).
- Pass condition:
  - App routes to `ACTION_MANAGE_UNKNOWN_APP_SOURCES` for `com.drivereply.app`; once allowed, tapping **Install** opens Android's package installer via `FileProvider`.

7. Post-install upgrade continuity
- Complete the system update installation and reopen DriveReply.
- Pass condition:
  - **Settings → Updates & About** shows the new `v<versionName>` tag.
  - Existing Room templates, rules, reply logs, DataStore preferences, and Notification Listener permission remain intact.

## Release Gate

A release candidate passes update-flow QA when:
- Steps 1–7 pass on at least one physical Android device (Android 13+ preferred for notification + unknown-apps flows).
- CI `release.yml` APK alignment (`verify_release_apk.py`), `SHA256SUMS.txt` verification, and `apksigner verify` all passed before release publication.
