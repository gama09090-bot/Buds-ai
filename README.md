# BUDS AI — Universal Bluetooth Earbuds Voice Assistant

**BUDS AI** is a privacy-first, single-APK native Android voice assistant built with **Kotlin, Jetpack Compose, Material 3, Room, DataStore, and Java 17** (`minSdk 26`, `targetSdk 36`).

## Core Principles
- **One App, One APK**: All modules (Voice Assistant, Bluetooth Audio Router, App Launcher, Notification Reader, RemoteInput Reply Engine, Built-in Voice Typing Keyboard, Built-in PDF Smart Reader, Privacy Center, Home Widget) live inside one Android application.
- **Zero Prohibited APIs**: Strictly NO Accessibility Service, NO Root access, NO hidden background recording, NO broad storage permissions (`MANAGE_EXTERNAL_STORAGE`), and NO `QUERY_ALL_PACKAGES`.
- **Zero Mandatory Paid APIs or Cloud Accounts**: Works without API keys, subscriptions, ads, or external servers. All documents, history, and aliases stay 100% on-device.

## Included Modules (24 Features)
1. **Universal Bluetooth & Smart Audio Router** — Classic A2DP, SCO, BLE Audio (`API 31+`), wired headset, and phone speaker/mic fallback with `AudioFocusRequest` ducking.
2. **Hindi, English & Hinglish Voice Engine** — Android `SpeechRecognizer` with `API 31+` on-device capability check, online fallback, timeout protection, and RMS waveform streaming.
3. **Offline-First Natural Language Command Engine** — 20+ command categories, Hindi/English/Hinglish aliases, user-defined custom aliases, and a multi-turn confirmation dialog state machine (`Message bhejo` → recipient → body → `Haan/Nahi`).
4. **Universal App Launcher** — Play-compliant `<queries>` discovery, fuzzy matching, favorites, and recents.
5. **Music, Video & Google Search** — `MediaSessionManager` / `MediaController` + media key fallback, volume control, YouTube search, and UTF-8 browser search intents.
6. **Notification Reader & Safe Reply Engine** — Official `NotificationListenerService` with `RemoteInput` direct reply, confirmation safety, Privacy Mode, and honest SMS composer fallback.
7. **Built-in Voice Typing Keyboard (`InputMethodService`)** — Hindi, English, and Hinglish dictation with Space, Delete, Enter, Punctuation (`.` `,` `?` `!` `।` `@`), Language switch, and IME switcher.
8. **Built-in PDF Smart Reader** — Storage Access Framework (`OpenDocumentTree` & `OpenDocument`), local Room filename indexing, native `PdfRenderer` visual page rendering, local embedded text extraction via Apache PDFBox-Android (Apache 2.0), scanned-image PDF detection, and TTS read-aloud with speed control.
9. **Flagship AMOLED Dark & OriginOS Light UI + Feature Control Center + Home Widget + Permission Manager + Privacy Center**.

## Building & Testing
```bash
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon lintDebug
./gradlew --no-daemon assembleDebug
```
Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`

## GitHub Actions CI
Automated workflow is configured at `.github/workflows/android-build.yml` (Java 17, Gradle Wrapper validation, unit tests, lint, debug APK build, and `BUDS-AI-Android-APK` artifact upload).

## Honest Platform Limitations
- **Offline Speech-to-Text**: Depends on whether Android's on-device `SpeechRecognizer` pack is installed on the phone; when unavailable, BUDS AI reports this honestly and keeps typed offline commands active.
- **Scanned/Image PDFs**: Pages without an embedded text layer are rendered visually and clearly flagged as scanned-only (no cloud upload).
- **Earbuds Touch Gestures**: Proprietary OEM earbud tap remapping is controlled by hardware vendors; BUDS AI supports standard Android media/assistant triggers and its Home Screen widget.
- **Real-Device QA Required**: Because this build container does not run a physical Bluetooth radio or emulator, real-device verification is required for hardware audio/mic, IME switching, and live notification reply flows (see `TEST_REPORT.md`).
