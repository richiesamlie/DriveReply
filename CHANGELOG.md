# Changelog

All notable changes to DriveReply will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [2.0.55] — 2026-12-18

### Added
- **Optional Android Auto Companion Cues**: Zero-dependency `AndroidAutoConnectionMonitor` (`content://androidx.car.app.connection` + `UiModeManager` fallback), `DrivingStateSource.ANDROID_AUTO` with a 15-second reconnect grace window, `AndroidAutoAudioCuePlayer` / `AndroidAutoCompanionCoordinator` (Chime & Voice TTS cues with `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` ducking, call/Total-Silence-DND suppression, 6-second burst throttling, and opt-in sender-name privacy), silent `VISIBILITY_PRIVATE` count-only end-of-drive summary notifications deep-linking to **Activity → Log** (`AndroidAutoSummaryNotifier`), live Home AA badge, unified **Settings → Automation** AA card, and **Settings → Debugging** AA simulation + diagnostics.
- **Context-Aware Reply Personalization (Split Hybrid)**: Deterministic local `ReplyContextPersonalizer` supporting `{first_name}`, `{name}`, `{time}`, `{app}`, and `{drive_duration}` with smart phone-number/group fallbacks, opt-in English/Indonesian intent classification (`URGENT`, `ETA_LOCATION`, `QUESTION`) with customizable per-intent notes and duplicate-phrase guard in **Settings → Preferences** (direct chats only; incoming text never persisted or logged), dynamic variable chips and interactive `General`/`ETA`/`Urgent`/`Question` preview in `EditTemplateScreen`, plus optional foreground Gemini Nano rewriting (`com.google.mlkit:genai-rewriting:1.0.0-beta1` + `TemplatePlaceholderShield`) on AICore-capable devices.

### Quality & Testing
- Added `AndroidAutoCompanionCoordinatorTest`, `AndroidAutoConnectionMonitorTest`, `ReplyContextPersonalizerTest`, and `TemplatePlaceholderShieldTest`, expanded `DrivingStateControllerTest`, `WhatsAppNotificationListenerPipelineTest`, and `MainScreenTest`, bumped default fallback version to `2.0.55` (`55`), and synced `README.md`, `docs/ROADMAP.md`, `docs/PROGRESS.md`, and `docs/ARCHITECTURE.md`.

## [2.0.54] — 2026-12-17

### Fixed
- Stripped unread-count suffixes (e.g. `(2 new messages)`) in `WhatsAppNotificationListener.buildDedupeKey` and direct `extractContactName` title fallbacks so multi-message updates without a notification tag keep a stable dedupe key and match contact rules reliably.

### Security & Quality
- Added a 9-app notification payload matrix in `NotificationPayloadRobolectricTest`, lightweight internal test seams in `WhatsAppNotificationListener`, and end-to-end `WhatsAppNotificationListenerPipelineTest` covering all 9 supported packages, pre-driving baselines, self-message guards, group preferences, persisted DB cooldown, rule priority, send failure rollback, and log retention pruning.
- Extracted and unit-tested `AppUpdateController.formatInstalledGitHubStyleTag` (`AppUpdateControllerTagTest` and `GitHubReleaseJsonRobolectricTest`) for tag alignment with GitHub releases.
- Hardened `app/build.gradle.kts` with configuration-cache-safe, fail-fast `RELEASE_VERSION_*` invariant validation (`<major>.<minor>.<versionCode>(-<suffix>)?`) and enabled JaCoCo unit-test coverage reporting (`createDebugUnitTestCoverageReport`), bumping default fallback version to `2.0.54` (`54`).
- Added `tools/verify_release_apk.py`, `tools/generate_ci_summary.py`, and `tools/test_ci_tools.py`, wiring `aapt2` + `output-metadata.json` + `SHA256SUMS.txt` alignment gates and JUnit/JaCoCo CI summaries into `.github/workflows/ci.yml` and `.github/workflows/release.yml`.
- Added manual release verification steps in `docs/UPDATE_FLOW_QA_CHECKLIST.md` and updated `docs/PROGRESS.md`.

## [2.0.53] — 2026-12-17

### Added
- Added Quick Settings tile (`DriveReplyTileService` and `ic_qs_drive_reply.xml`) for one-tap manual driving override: auto-starts monitoring when off, toggles manual override while preserving active automatic triggers, pauses active auto-detected rides, supports lock-screen toggling, and deep-links long-presses (`QS_TILE_PREFERENCES`) directly to **Settings → Automation**.
- Added dedicated `DrivingStateSource.MANUAL_OVERRIDE` state and `ManualDrivingController` with 15-minute cross-session cooldown preservation, DataStore persistence across OEM process kills, and automatic `BOOT_COMPLETED` cleanup in `BootReceiver`.
- Added **Manual Driving Mode** banner and **End Manual Mode** control on Home `StatusCard`, API 33+ `StatusBarManager.requestAddTileService` tile-pin card in **Settings → Automation**, and `manualOverride`/`manualSimulation` fields in diagnostics snapshots.
- Added unit, Robolectric, and Compose UI tests in `DriveReplyTileServiceTest`, `BootReceiverTest`, `DrivingStateControllerTest`, and `MainScreenTest`.

### Changed
- Updated Onboarding's Manual detection mode copy to reference the DriveReply Quick Settings tile, generalized `MainActivity`/`Navigation` settings-pane deep links, and forwarded deterministic `nowMs` into `DriveReplyService.clearRepliedContacts(nowMs)`.

## [2.0.52] — 2026-12-14

### Fixed
- Re-synchronized Activity Recognition, GPS speed tracking, and Bluetooth profile probing in `DriveReplyService` whenever permissions are granted or `onStartCommand` runs, pruned deselected Bluetooth devices from active driving state, and ensured `ActivityTransitionReceiver` starts the service on `IN_VEHICLE ENTER`.
- Fixed `WhatsAppNotificationListener.extractContactName` passing an empty package name to `isLikelyGroupConversation`, preventing 1:1 WhatsApp chats from hitting the group-flag quirk.
- Added persisted `reply_log` cooldown fallback across service restarts and midnight-safe `LocalDate` reactivity in Home and Analytics stats.
- Hoisted in-app APK download/verification to `AppUpdateController` on `DriveReplyApplication` so navigating back from Settings no longer cancels active updates, and kept the Rule Editor dialog open with an inline error on duplicate rules.

### Security & Quality
- Verified release `SHA256SUMS.txt` digests during in-app APK downloads (`GitHubReleaseChecker.parseExpectedSha256` + `ApkUpdateInstaller`).
- Modularized Settings into focused pane composables and ViewModels (`SetupSettingsViewModel`, `AutomationPreferencesViewModel`, `DiagnosticsSettingsViewModel`, `UpdatesSettingsViewModel`), added dynamic setup requirements (`SetupRequirements`), inline speed-location warnings, app badges in `ReplyLogCard`, and extracted hardcoded UI strings into `strings.xml`.
- Enabled Room schema export (`exportSchema = true`) and added Robolectric + `room-testing` tests for `v1 → v5` migrations, Android `Notification`/`MessagingStyle` payloads, `SHA256SUMS.txt` checks, Bluetooth state sync, and dynamic setup checks.

## [2.0.51] — 2026-11-26

### Fixed
- Upgraded Room schema to v5 (`MIGRATION_4_5`) adding `ON DELETE CASCADE` foreign keys and indexes on `template_rules`, fixed overnight rule matching wraparound and specificity sorting, promoted the next template when deleting the active one, and made Bluetooth device toggling atomic.
- Hardened `DriveReplyService`, `WhatsAppNotificationListener`, `BluetoothReceiver`, `BootReceiver`, and `ActivityTransitionReceiver` for foreground-service location permission fallbacks, indoor speed signal-loss exits, multi-device Bluetooth state, unified API 29+ `MessagingStyle` extraction, self-message detection, and isolated post-send reply logging.
- Fixed Compose Navigation 3 state/ViewModel preservation, `MainShell` window insets, template rule validation and `rememberSaveable` dialogs, onboarding manual-mode toggle and completion navigation, Analytics chart alignment, Settings diagnostics threading, and launcher icon stroke/mask rendering.

### Security & Reliability
- Hardened `GitHubReleaseChecker` and `ApkUpdateInstaller` with strict GitHub HTTPS host/path allowlists, manual redirect hop validation, bounded reads, unique `.apk.part` staging, `canRequestPackageInstalls()` checks, and safe cancellation.
- Added per-process salting to `DebugEventLogger.redact()`, stripped `Log.i`/`Log.w` in ProGuard release rules, and excluded Room DB, SharedPreferences, and DataStore files from Android cloud backup (while preserving DB and DataStore across device-to-device transfers).
- Hardened GitHub Actions CI/release workflows with `compileDebugAndroidTestKotlin`, release signing config/signature verification (`apksigner`), concurrency guards, and prerelease tagging.

## [2.0.50] — 2026-11-26

### Fixed
- Recorded `drivingStartedAtMs` in `DriveReplyService` on driving session start and added message timestamp plus pre-driving notification snapshot filtering in `WhatsAppNotificationListener` so unread messages from before driving started are not auto-replied when notifications refresh.
- Added unit tests covering `drivingStartedAtMs` lifecycle transitions and pre-driving vs in-drive notification filtering (`DrivingStateControllerTest`, `NotificationExtractorTest`).

## [2.0.49] — 2026-11-25

### Changed
- Upgraded Gradle wrapper to `9.9.2` (with `100755` POSIX permissions and LF line endings on `gradlew`), Android Gradle Plugin to `9.5.2`, Kotlin to `2.4.21`, KSP to `2.3.14`, and AndroidX/Compose dependencies in `gradle/libs.versions.toml` to latest stable releases.
- Raised `compileSdk` to `37.2` and `targetSdk` to `37`.
- Upgraded GitHub Actions workflows (`ci.yml` and `release.yml`) to Node 24–compatible action major versions (`checkout@v7`, `setup-java@v6`, `setup-gradle@v6`, `dependency-submission@v6`, `upload-artifact@v7`, `action-gh-release@v3`) and fixed the invalid `build-scan-publish-action-token` input.

### Fixed
- Wired `R.string.updates_install_signature_mismatch` in `SettingsViewModel` and `R.string.updates_install_no_activity` in `ApkUpdateInstaller`, and removed unused `updates_notification_text` from `strings.xml`.
- Added rounded-square corner masking in `tools/generate_launcher_icons.py` and regenerated legacy `mipmap-*/ic_launcher.png` icons to resolve `IconLauncherShape` warnings.
- Migrated `MainScreenTest` to `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule` to clear Kotlin compiler deprecation warnings.

## [2.0.48] — 2026-11-25

### Added
- Multi-rule template editor in `EditTemplateScreen` with Material 3 `TimePicker` windows, day chips, and per-contact overrides (`TemplateRuleDao.replaceRulesForTemplate`).
- `Activity Recognition Trigger` toggle in **Settings → Automation**, wired end-to-end with onboarding detection mode (`ACTIVITY` / `BLUETOOTH` / `MANUAL`).
- Y-axis tick labels on the Analytics 7-day spline chart.
- End-to-end JVM unit tests for `ApkUpdateInstaller.downloadAndVerify` and `DriveReplyService` multi-trigger / cooldown state.

### Changed
- Kept `StatusCard` and its toggle switch stationary while pulsing only the inner status icon during active driving.
- Merged `mipmap-anydpi-v26` into `mipmap-anydpi` (cleaning obsolete SDK resource qualifiers for `minSdk = 29`).

## [2.0.47] — 2026-11-11

### Security & Reliability
- Upgraded Room DB to v4 with indexed tables, synchronous prepopulation, and automatic log retention pruning.
- Hardened `ApkUpdateInstaller` (`.apk.part` staging, `sanitizeTag`, HTTPS GitHub host allowlist, `MAX_APK_BYTES` cap, key-rotation/multi-signer checks) and `DebugEventLogger` (opt-in by default, PII redaction).
- Added Android 14+/15+ `specialUse|location` foreground service declarations, R8 `NavKey`/`kotlinx.serialization` ProGuard rules, and signed-only CI release publication.

## [2.0.0] — 2026-06-17

### ⚠️ BREAKING CHANGE: package migration `com.example.drivereply` → `com.drivereply.app`

The v2.0.0 release moves the app out of the Play-blocking
`com.example.*` reserved namespace into a real applicationId.

**This is a hard break for existing v1.x users:**
- The 1.x APK and 2.0 APK have **different applicationIds** and
  therefore **different package identities**, even though both
  are signed by the same `Richie Samlie` certificate.
- A user who installs v2.0 over a v1.x install will get
  **"App not installed"** from the package installer, because
  the OS treats the two as separate apps.
- **Required action for v1.x users:** uninstall the old build
  first (Settings → Apps → DriveReply → Uninstall), then install
  v2.0 as a fresh app. Saved settings, reply history, and
  template rules live in the app's private data dir and do **not**
  transfer across this migration (the new app has a different
  internal storage path).

**Why now:** S-06 from the security audit blocked Play
distribution. v2.0 is the unblocking release. The in-app
updater cannot bridge this — a `com.example.drivereply` build
will never see a `com.drivereply.app` update offer, and vice
versa, because the signature-match check in `ApkUpdateInstaller`
includes the package name.

**Migration is one-time only.** Future releases (2.0.x, 2.1.x,
3.x) will use the same `com.drivereply.app` applicationId and
the in-app updater will work normally.

## [1.0.x] — 2026-06-15 and prior

See git history and `docs/PROGRESS.md` for the full per-build changelog.



