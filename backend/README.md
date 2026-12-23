# KidGuard Pro — Backend, FCM & Managed Device Owner Setup Guide

## 1. Architecture Overview
KidGuard Pro operates on a **zero-trust, offline-resilient hybrid architecture**:
- **Cloud Firestore (Primary Real-Time Sync)**: Coordinates parent policies (`control_policies`), recurring/date schedules (`schedules`), single-use expiring pairing sessions (`pairing_sessions`), remote commands (`remote_commands`), bonus-time requests (`time_requests`), installed app catalogs (`app_inventory`), and daily screen-time reports (`app_usage_daily`).
- **Offline Room Database + AlarmManager (Child Device)**: Every downloaded policy and schedule is mirrored into SQLite (Room). Local usage enforcement, bedtime/school schedules, and emergency allowlists continue operating with zero internet connectivity.
- **Firebase Cloud Functions + FCM Kit (`/backend/functions`)**: Optional server-side TypeScript functions that send high-priority FCM wakeup pings when commands are created, write server-verified activity logs, and clean up expired pairing codes/commands.

## 2. Deploying Cloud Functions
```bash
cd backend/functions
npm install
npm run build
firebase deploy --only functions
```
> Ensure the target Firestore database ID matches `app/src/main/res/values/firebase_applet_config.xml` (default: `ai-studio-android-kidguard-0b403804-df4e-4f2d-8f8d-64af5ed0dcda`).

## 3. Mode A (Standard Consumer Mode) vs. Mode B (Managed Device Owner Mode)
- **Mode A (Standard Consumer Mode)**: Works out of the box on any retail Android 8.0+ phone using clearly disclosed `UsageStatsManager`, `AccessibilityService` (`canRetrieveWindowContent="false"`), foreground supervision notification, and `AlarmManager`.
- **Mode B (Managed Device Owner Mode)**: For dedicated child devices provisioned via Android Enterprise QR or DPC provisioning at initial factory setup:
  - Unlocks native `DevicePolicyManager.setPackagesSuspended()` and `DevicePolicyManager.lockNow()`.
  - To provision a dedicated test device before adding any Google account (requires a freshly reset device):
    ```bash
    adb shell dpm set-device-owner com.aistudio.kidguard.kpxrvm/com.example.services.devicepolicy.KidGuardDeviceAdminReceiver
    ```
  - **Removal**: Parents can unenroll the device in KidGuard Pro settings (PIN-protected) or perform a standard factory reset in Android Settings.

## 4. Security & Privacy Safeguards
- **Zero-Trust Firestore Rules (`/firestore.rules`)**: Every document enforces strict `parentUid` / `childUid` ownership, prevents privilege escalation or tampering with protected fields, validates single-use pairing code expiry, and forbids anonymous access.
- **Immutable Essential Allowlist**: Emergency calling, default dialer, System UI, Android Settings, Accessibility services, and KidGuard Pro itself can never be blocked.
- **No Content Inspection**: `KidGuardAccessibilityService` declares `canRetrieveWindowContent="false"` and only inspects foreground package names.
