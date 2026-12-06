# Changelog — BUDS AI

## [1.1.0] - 2026-12-06
### Added
- **Dedicated Bluetooth & Earbuds Screen (`BluetoothScreen.kt`)**: Built Jetpack Compose screen wired directly to `BluetoothManager` (`BluetoothAdapter`), displaying live adapter status, active A2DP/Headset audio & microphone routing, 12-second nearby earbuds discovery with RSSI signal strength and one-tap pairing, and paired earbuds list.
- **Hey Gamma Smart Wake Word Engine (`HeyGammaWakeWordEngine.kt`, `WakeWordMatcher.kt`)**: Implemented genuine offline-first local wake-word monitoring combining low-CPU 16kHz PCM `AudioRecord` Voice Activity Detection (RMS + ZCR) with Android 12+ on-device `SpeechRecognizer` verification, false-trigger filtering (`"Hey Mama"`, `"Hey Camera"`, etc.), confirmation chime, `"Yes, I'm listening."` spoken confirmation, and full 12-step command activation sequence.
- **Wake Word Control Center (`WakeWordControlScreen.kt`)**: Added dedicated settings screen with master toggle, custom wake phrase, sensitivity slider, voice confirmation & chime toggles, listening indicator toggle, battery-saving mode, live PCM mic activity meter, permanent Stop Listening button, microphone permission status, fallback activation guide, and privacy disclosure.
- **Android-Compliant Background Service & Fallbacks**: Upgraded `BudsAiVoiceService` for Android 14+ foreground microphone wake-word mode with permanent `Listen Now` and `Stop Listening` actions, plus `BudsAiQuickTileService` Quick Settings Tile.
- **Real Audio-Activity Waveform & Wake-Up Illumination**: Replaced idle sinusoidal animation in `DynamicVoiceWaveform` with a real rolling microphone RMS history buffer and enhanced `AcousticMicOrb` with stage-aware wake-up illumination (`WakeActivationStage`).
- **Expanded NLU & Tests**: Added wake-phrase stripping, `TELL_TIME`, `STOP_LISTENING`, `WAKE_ASSISTANT`, and flexible `"read supported notifications"` parsing; expanded automated JVM test suite to 18/18 passing tests.

## [1.0.0] - 2026-12-06
### Added
- **Checkpoint 01 — Project Foundation**: Configured `BUDS AI` (`com.aistudio.budsai.kzxqpm`), `minSdk 26`, `targetSdk 36`, Java 17, Material 3 AMOLED Dark & OriginOS Light themes, bundled Space Grotesk / Plus Jakarta Sans / JetBrains Mono fonts, custom adaptive launcher icon, Gradle Wrapper 9.3.1, GitHub Actions workflow (`.github/workflows/android-build.yml`), local CrashGuard, and Room + DataStore persistence.
- **Checkpoint 02 — Voice Engine**: Implemented real Android `SpeechRecognizer` supporting Hindi, English, and Hinglish with honest API 31+ on-device detection, online fallback, timeout protection, and RMS amplitude streaming.
- **Checkpoint 03 — Command Engine**: Built offline-first `NaturalLanguageCommandEngine` (20+ categories, Hindi/English/Hinglish aliases, custom user aliases) and multi-turn `DialogStateMachine` with confirmation prompts.
- **Checkpoint 04 — App Launcher**: Added Play-compliant `AppLauncherEngine` with `<queries>` discovery, fuzzy matching, favorites, recents, and Settings/Camera shortcuts.
- **Checkpoint 05 — Bluetooth & Audio Engine**: Added `BluetoothAudioManager` and `SmartAudioAndTtsEngine` with A2DP/SCO/BLE/Wired detection, phone fallback, `AudioFocusRequest` ducking, and Hindi/English TTS.
- **Checkpoint 06 — Media, Video & Search**: Added `MediaAndSearchEngine` using `MediaSessionManager` / `MediaController`, volume controls, YouTube search, and UTF-8 Google browser search.
- **Checkpoint 07 — Notification & Reply Engine**: Added `BudsAiNotificationListenerService` and `NotificationBridge` supporting official `RemoteInput` direct replies, Privacy Mode, package filtering, and honest SMS composer fallback.
- **Checkpoint 08 — Built-in Voice Keyboard**: Integrated `BudsAiInputMethodService` (`res/xml/method.xml`) inside the same APK with Hindi/English/Hinglish voice dictation, punctuation, space, delete, enter, and IME switcher.
- **Checkpoint 09 — Built-in PDF Smart Reader**: Added `PdfSmartReaderEngine` with Storage Access Framework folder/file indexing, native `PdfRenderer`, local Apache PDFBox-Android text extraction, scanned-image detection, and voice controls.
- **Checkpoint 10 — Final Integration & QA**: Connected Feature Control Center toggles, Home Screen Quick Mic Widget (`BudsAiWidgetProvider`), Permission Onboarding Dashboard, Privacy Center, 11 passing automated tests, and full QA documentation.

### Fixed
- Fixed `"PDF Reader open karo"` and `"Now playing"` NLU classification edge cases caught by unit tests.
- Fixed nullable `BluetoothAdapter` lambda smart-cast in `BluetoothAudioManager`.
