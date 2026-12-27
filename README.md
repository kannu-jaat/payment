# Kannu Payment Soundbox

A privacy-first, offline-only native Android application (Kotlin + Jetpack Compose) that announces incoming **PhonePe** payment notifications aloud in **Hindi** and **English**.

> **Disclaimer:** Kannu Payment Soundbox only reads and announces payment notifications posted on your device. It is **not** a payment processor, bank verifier, or financial service. Always verify large transactions directly inside PhonePe.

---

## Features

- **PhonePe Payment Detection (`NotificationListenerService`)**
  - Monitors `com.phonepe.app` by default (optional toggle for PhonePe Business `com.phonepe.app.business`).
  - Recognizes genuine incoming payment phrases such as `"Money received"`, `"Payment received"`, `"has sent you ₹"`, `"sent you Rs."`, and `"paid you ₹"`.
  - Ignores `"Wallet Credited"`, `"Your current balance is"`, balance updates, cashback, offers, collect requests, refunds, and failed/pending alerts.
  - Ignores outgoing payments (`"You sent"`, `"Paid ₹"`, `"debited"`, `"Sent to"`, etc.).
  - Configurable filtering toggles, minimum rupee amount filter, and custom ignored keywords.
- **Offline Voice Announcements (`TextToSpeech`)**
  - Speaks in **Hindi** (`"50 रुपये प्राप्त हुए"`) and **English** (`"50 rupees received"`).
  - Prefers installed offline TTS voices (`isNetworkConnectionRequired == false`) whenever available.
  - Adjustable speech speed, announcement volume, and optional subtle payment chime.
  - Built-in sliding-window duplicate notification filter so reposted notifications are never announced twice.
  - Works with the screen **OFF** and the app closed without using an unnecessary foreground service.
  - Detects missing Hindi offline voice data and safely falls back to English with a direct shortcut to Android TTS Settings.
- **Clean White Dashboard & Local History**
  - Today's total received amount, payment count, last payment amount, and Start/Stop announcing control.
  - Local Room database storing **only** payment amount (integer paise) and timestamp — no payer names, UPI IDs, or raw notification text.
  - One-tap Clear Local History option with confirmation dialog.
- **Privacy First**
  - **NO `INTERNET` permission** (and explicitly stripped via `tools:node="remove"`).
  - **NO** Firebase, ads, analytics, tracking, user accounts, SMS permissions, contacts permissions, or storage permissions.
  - `android:allowBackup="false"` with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.

---

## Android Notification Access Disclosure

To detect incoming PhonePe payment notifications, Android requires you to enable **Notification Access** for Kannu Payment Soundbox in system settings.

**Honest technical note:** Android's `NotificationListenerService` API technically grants an enabled listener service access to notifications posted by apps on the device. Kannu Payment Soundbox immediately checks each notification's package name first and discards all non-selected apps (such as OTP messages, WhatsApp, SMS, and emails) in memory without reading, processing, storing, or transmitting their contents.

---

## Vivo (Funtouch OS / OriginOS) Background & Autostart Setup

If payment announcements stop when the screen is off or after closing the app on a Vivo phone:

1. Open **iManager → App Manager → Autostart Manager** and enable **Kannu Payment Soundbox**.
2. Go to **Settings → Battery → Background power consumption management → Kannu Payment Soundbox** and select **High background power usage** (or **Don't restrict**).
3. Open **App Info → Battery** and choose **Unrestricted**.
4. Open **Recents**, tap the dropdown menu above **Kannu Payment Soundbox**, and select **Lock**.

---

## Offline Hindi Voice Setup

If Hindi announcements fall back to English:

1. Open **Android Settings → Accessibility / System → Text-to-speech output**.
2. Select your preferred engine (e.g., Speech Services by Google) and tap its **Settings** icon.
3. Open **Install voice data → Hindi (India)** and download the offline voice pack.

---

## Project Architecture

```text
app/src/main/java/com/kannu/paymentsoundbox/
├── KannuSoundboxApp.kt              # Application entry point
├── AppContainer.kt                  # Manual DI container
├── MainActivity.kt                  # Edge-to-edge Compose host
├── domain/
│   ├── model/SoundboxModels.kt      # Immutable domain models
│   ├── formatter/AmountFormatter.kt # Indian ₹ & Hindi/English speech formatter
│   └── parser/
│       ├── PaymentNotificationParser.kt # Pure in-memory PhonePe parser
│       └── DuplicatePaymentFilter.kt    # Sliding-window deduplicator
├── data/
│   ├── local/                       # Room entity, DAO, database
│   ├── repository/                  # PaymentRepository
│   └── preferences/                 # DataStore Preferences repository
├── service/
│   ├── PaymentNotificationListenerService.kt
│   ├── SoundboxTtsManager.kt
│   └── NotificationAccessHelper.kt
└── ui/
    ├── theme/                       # Clean white M3 emerald theme & bundled fonts
    ├── components/                  # Reusable cards, pills, dialogs
    ├── dashboard/                   # Dashboard screen
    ├── history/                     # Local payment history screen
    ├── settings/                    # Voice, filter, Vivo guide, privacy settings
    ├── MainScreen.kt                # Adaptive NavigationBar / NavigationRail
    └── SoundboxViewModel.kt         # MVVM state holder
```

- **Package Name:** `com.kannu.paymentsoundbox`
- **Minimum SDK:** `23` (Android 6.0)
- **UI:** Kotlin + Jetpack Compose + Material 3

---

## Build Locally

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The generated Debug APK will be at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## GitHub Actions Automatic Debug APK Build

Every push to the `main` branch (and manual workflow dispatch) triggers `.github/workflows/android-build.yml`, which:

1. Runs unit tests (`:app:testDebugUnitTest`)
2. Builds the Debug APK (`:app:assembleDebug`)
3. Uploads `kannu-payment-soundbox-debug-apk` as a downloadable artifact in the **Actions** tab.
