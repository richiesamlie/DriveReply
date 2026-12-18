# DriveReply 🚗💬

DriveReply is a premium, high-performance Android companion application designed to automatically detect when you are driving and reply to incoming messages on your behalf using dynamic, highly customizable reply templates.

Built using **Kotlin**, **Jetpack Compose (Material 3)**, **Room Database**, **Google Play Services Location & Activity Recognition**, and **DataStore Preferences**, the app prioritizes driver safety, battery longevity, and strict local privacy.

---

## Key Features

### 🚘 Intelligent Active Triggers
- **Sensor Activity Transition**: Uses the Google Play Services Transition API to seamlessly enter driving mode when physical sensors detect a vehicle entry/exit.
- **GPS Speed Activation**: Automatically launches driving protection when your speed exceeds a configurable threshold (15, 30, or 50 km/h; off by default) using `FusedLocationProviderClient` 10-second background location polling.
- **Car Bluetooth Automation**: Automatically toggles driving protection on or off upon connecting to selected "Car Bluetooth" paired devices.
- **Quick Settings Tile**: Toggle manual driving override directly from Android's Quick Settings shade (auto-starts monitoring when off, pauses active auto-detected rides, and preserves the 15-minute conversation cooldown). Long-pressing opens **Settings → Automation**.
- **Android Auto Companion Cues (Opt-In)**: Detects phone-side Android Auto connections with a 15-second disconnect grace window, optionally activates driving protection, plays car-audio-ducking Chime or Voice TTS cues (with call, Total Silence DND, burst-throttle, and sender-privacy guardrails), and posts a private reply-count summary when the drive ends.
- **Vehicular Exit Debounce**: Employs a 2-minute delay before exiting the driving state. This keeps the auto-reply active during brief stops (e.g., stoplights, fuel stops) and avoids battery-draining state toggles.

### 💬 Platform & Multi-App Support
- **Multi-App Expansion**: Auto-replies are platform-agnostic and support **WhatsApp**, **WhatsApp Business**, **Telegram**, **Telegram X**, **Signal**, **Facebook Messenger**, and common Android SMS apps (Google/Samsung/AOSP Messages packages).
- **Silent Auto-Replies**: Intercepts incoming notifications using a `NotificationListenerService` and dispatches immediate replies back using Android's native `RemoteInput` framework.
- **Privacy-First Deduplication**: Sends at most one auto-reply per conversation per driving session (keyed by package + conversation identity) with a cross-session cooldown guard. Ignores group chat notifications by default (customizable in Settings).

### 🛠 Reliability & Diagnostics
- **Listener Recovery**: If notification access is granted but the listener is not bound, DriveReply automatically requests rebind and exposes a manual **Rebind Listener** action in Home.
- **Manual Simulation Override**: Developer simulation mode is a hard override; auto triggers cannot force-stop it until you manually turn it off.
- **In-App Debug Logs**: Built-in opt-in debug log viewer in Settings → Debugging with enable/disable toggle (disabled by default for privacy), PII redaction, clear, and copy-to-clipboard flow for fast support triage.
- **GitHub Release Updates (in-app)**: Settings → Updates & About has a *Check for updates* button that polls the latest signed GitHub release. When a newer build is available, *Download & install* streams the APK in the background (with a progress bar and notification even if you leave Settings), verifies the package identity, version code, release `SHA256SUMS.txt` digest, and signing certificate against the currently installed app, and hands off to the system package installer — no browser, no manual file-shuffling. The GitHub release page is still offered as a fallback.

### 🎯 Deep Customization & Context-Aware Replies
- **Granular Custom Rules**: Define contact-specific message templates, active days of the week, and start/end time windows (including overnight schedules) directly from the template editor.
- **Dynamic Matching Engine**: Prioritizes contact-specific rules, then schedule rules, before falling back to the active global template.
- **Dynamic Variables & Local Context Personalization**: Use `{first_name}`, `{name}`, `{time}`, `{app}`, and `{drive_duration}` in any template (with clean fallbacks for phone numbers and group chats), plus opt-in on-device English/Indonesian intent detection (`Urgent`, `ETA / Location`, `Question`) that appends customizable contextual notes in direct chats without incoming text ever leaving your device.
- **On-Device Gemini Nano Template Polishing**: On Android AICore-capable devices, `EditTemplateScreen` offers local **Friendly**, **Professional**, **Shorter**, and **Rephrase** suggestions with `{placeholder}` preservation so you can refine templates before driving.

### 📊 Safety Analytics Dashboard
- **Protection Summary Cards**: At-a-glance metrics displaying total auto-replies sent and unique contacts reached.
- **Spline Protection Chart**: A smooth cubic-bezier line chart drawn using Jetpack Compose `Canvas` showing auto-replies sent over the last 7 days, complete with visual gridlines and alpha-gradients.
- **Donut App Breakdown**: Segment-based circular donut graph with rounded end-caps and responsive legends showing auto-reply ratios across all 9 supported messaging apps.

---

## Architectural Workflow

The following diagram describes how DriveReply orchestrates transition receivers, active triggers, notification listener interceptors, and database queries:

```mermaid
graph TD
    A[DetectedActivity IN_VEHICLE] -->|Trigger State| B[DriveReplyService]
    C[GPS Speed > Threshold] -->|Location Event| B
    D[Bluetooth Connected ACL_CONNECTED] -->|Matched MAC Address| B
    
    B -->|Toggles Driving State| E[WhatsAppNotificationListener]
    
    F[Incoming Notifications WhatsApp/Telegram/Signal/Messenger/SMS] -->|Intercepted| E
    E -->|Checks Active Triggers & Deduplicates| G{Should Reply?}
    G -->|Yes| H[Consult Database Rules]
    H -->|1. Contact Rule| I[(Room DB)]
    H -->|2. Day & Time Rule| I
    H -->|3. Fallback Active Global| I
    I -->|Returns Template| J[Send RemoteInput Inline Reply]
    J -->|Log Reply & PackageName| I
```

---

## Permissions Guide

To function reliably in the background, DriveReply utilizes:

1. **Activity Recognition** (`android.permission.ACTIVITY_RECOGNITION`)
   - Allows detecting vehicle entry and exit states via physical device sensors.
2. **Notification Listener Access** (`NotificationListenerService`)
   - A system-level permission that allows DriveReply to inspect notification bundles and execute quick-reply actions.
3. **Location (Fine & Background)** (`ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`)
   - Required when speed-based background service activation is enabled.
4. **Bluetooth Connection** (`BLUETOOTH_CONNECT` for Android 12+)
   - Used to fetch and track paired "Car Bluetooth" MAC addresses.
5. **Notification Post Access** (`android.permission.POST_NOTIFICATIONS` for Android 13+)
   - Standard permission to show the persistent foreground service monitoring indicator.
6. **Battery Optimization Exemption** (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)
   - Exempts the background service from aggressive Android Doze limits to guarantee real-time replies.
7. **Internet Access** (`android.permission.INTERNET`)
   - Used to check the latest GitHub release and present APK update links.

---

## Getting Started

### Requirements
- Android SDK **API level 29 (Android 10)** or higher.
- Google Play Services enabled on the device.

### Distribution & Installation
DriveReply is distributed directly via signed **GitHub Releases** (sideload / in-app updater). It is not packaged for Google Play because the app includes an in-app APK updater (`REQUEST_INSTALL_PACKAGES`) and background automation exemptions (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `ACCESS_BACKGROUND_LOCATION`, `FOREGROUND_SERVICE_SPECIAL_USE`).

1. Download the latest signed `DriveReply-v*-release.apk` from [GitHub Releases](https://github.com/richiesamlie/DriveReply/releases) (or build from source below).
2. To build from source:
   ```bash
   git clone https://github.com/richiesamlie/DriveReply.git
   ```
3. Open the directory `DriveReply` in **Android Studio**, sync Gradle, and deploy to a physical device or Play Services-supported emulator.

### Release Versioning
- CI release tags are published as `v2.0.<run_number>`.
- Release APK metadata is aligned to that same value (`versionName = 2.0.<run_number>`, `versionCode = <run_number>`).
- In Settings → Updates & About, DriveReply displays the installed GitHub-style version and can compare it against the latest signed GitHub release.

---

## Future Enhancements 🚀

- 🗺️ **Execution Roadmap**: See the phased delivery plan and delivered backlog items in **[docs/ROADMAP.md](docs/ROADMAP.md)**.

---

## Extensive Documentation

For developer-focused architectural deep dives, database schemas, service binding lifecycles, and troubleshooting guides, please check:
👉 **[Developer & Architecture Documentation](docs/ARCHITECTURE.md)**

For execution tracking and completed roadmap milestones, see:
👉 **[Progress Log](docs/PROGRESS.md)**

For the most recent security & quality audit, see:
👉 **[Security Audit](docs/SECURITY_AUDIT.md)**

## License

This project is licensed under the Apache License 2.0.
