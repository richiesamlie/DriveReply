# DriveReply Roadmap (Validated)

Last updated: May 29, 2026

This roadmap prioritizes reliability first, then UX clarity, then scale features.

## Planning Guardrails

- Goal: Improve real-world auto-reply reliability for supported chat apps while driving.
- Non-goal: Add AI-generated replies before delivery reliability is consistently high.
- Constraint: Keep Android 10+ compatibility and avoid new heavy dependencies.

## Current Baseline (Observed)

- Notification listener rebind recovery and watchdog health checks are implemented.
- WhatsApp interception and auto-reply flow is working in recent real-device logs.
- Supported-app detection and setup-status UX are implemented in Settings.
- Main screen has been simplified; setup and diagnostics moved under Settings subpages.

## Progress Tracking

- See current delivery status and recent milestone commits in:
  - [docs/PROGRESS.md](docs/PROGRESS.md)

## Phase 1: Reliability Lock (May 30, 2026 to June 12, 2026)

- Scope:
  - Finalize and release listener health UX and diagnostics.
  - Validate reply behavior across WhatsApp, WhatsApp Business, Telegram, Telegram X, Signal, Messenger, and SMS packages (Google/Samsung/AOSP).
  - Ensure no self-reply or repeated reply loops in one driving session.
- Deliverables:
  - Structured debug logs covering full decision path (received, filtered, replied, skipped reason).
  - Stable notification listener status on Home (`ReadinessCard`) with manual rebind fallback.
  - Release checklist for permission and listener-state verification:
    - [docs/PHASE1_RELIABILITY_CHECKLIST.md](docs/PHASE1_RELIABILITY_CHECKLIST.md)
- Exit criteria:
  - `listenerConnected=true` within 10 seconds after enabling service in >95% manual test runs.
  - No duplicate auto-reply per conversation per driving session (plus cross-session cooldown guard).
  - No reply sent to self-authored notification events.

## Phase 2: UX Confidence Layer (June 13, 2026 to June 26, 2026)

- Scope:
  - Ship supported-app detection status with clear installed/not-installed indicators.
  - Improve setup clarity for permissions and failure recovery actions.
  - Reduce ambiguity between "permission granted" and "listener connected" states.
- Deliverables:
  - `Settings → Setup & Access` "Supported Apps" list with installed green check indicators and Home `ReadinessCard` blockers.
  - Schedule & contact rule editor in `EditTemplateScreen` (contact filter, days of week, start/end time window).
  - Setup flow copy updates for listener recovery steps.
  - Quick diagnostics section users can paste into support reports.
- Exit criteria:
  - New users can complete setup without external guidance in one pass.
  - Support logs include permission state, listener state, and reply decision reasons.

## Phase 3: Update + Release Robustness (June 27, 2026 to July 10, 2026)

- Scope:
  - Harden version alignment between installed APK metadata and GitHub release tags.
  - Prevent false positive update prompts for legacy version metadata.
  - Standardize release artifact naming and metadata checks.
- Deliverables:
  - CI guardrail that fails if release tag/versionName/versionCode mismatch.
  - Update checker regression tests for legacy version edge cases.
  - Documented manual QA for update flow.
- Exit criteria:
  - No false "update available" prompts on matching installed version.
  - CI green with explicit version-alignment validation.

## Phase 4: Quality Automation (July 11, 2026 to July 31, 2026)

- Scope:
  - Expand unit/instrumentation coverage around notification extraction and reply filtering.
  - Add deterministic test fixtures for known notification payload variants.
  - Add CI smoke checks for core flow.
- Deliverables:
  - Test matrix by app package and notification shape.
  - Regression tests for duplicate suppression and group-summary filtering.
  - CI summary artifact for test coverage delta.
- Exit criteria:
  - Core listener/reply path has automated regression coverage for major app variants.
  - CI failures clearly identify which app payload profile regressed.

## Backlog (After Phase 4)

- ~~Quick Settings tile for instant manual override~~ (Delivered — `DriveReplyTileService` + `MANUAL_OVERRIDE` state).
- ~~Optional Android Auto companion cues~~ (Delivered — `AndroidAutoConnectionMonitor`, `DrivingStateSource.ANDROID_AUTO`, `AndroidAutoCompanionCoordinator`, and private trip summaries).
- ~~Context-aware reply personalization (only after reliability KPI holds)~~ (Delivered — Split Hybrid: `ReplyContextPersonalizer` variables + EN/ID intent personalization in background, plus foreground Gemini Nano template rewriting via `MlKitTemplateAiRewriter`).

## Risks and Mitigations

- Risk: OEM background restrictions break listener/service state.
  - Mitigation: Keep rebind action visible and improve battery optimization guidance.
- Risk: Messaging apps change notification action formats.
  - Mitigation: Maintain app payload fixtures and release hotfix path.
- Risk: Users misunderstand "service on" vs "listener connected".
  - Mitigation: Keep explicit dual-state indicators and guided recovery text.

## Definition of "Roadmap Correct"

- Each phase has:
  - a narrow scope,
  - a concrete time window,
  - measurable exit criteria,
  - explicit risk handling.
- Work sequencing is reliability -> UX clarity -> release hardening -> automation.
