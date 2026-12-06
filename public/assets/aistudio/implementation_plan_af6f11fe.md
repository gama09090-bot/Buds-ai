# BUDS AI — Hey Gamma Voice Activation Upgrade

This plan upgrades your existing **BUDS AI** Android application with a resilient, privacy-first **Hey Gamma** wake-word and voice activation system—requiring zero external `.onnx`, `.ppn`, or third-party model downloads—while preserving every existing BUDS AI capability (Dashboard, Bluetooth Earbuds Discovery, Command Processing App Launcher, PDF Smart Reader, Notification Reader, Voice Keyboard, and AI Intelligence Lab).

> [!IMPORTANT]
> **Confirmed Decisions & Platform Boundaries**
> - **Upgrade Existing BUDS AI Project**: All existing BUDS AI screens, services, and AI features remain intact—nothing is deleted or replaced with a separate app.
> - **Wake-Word Variations**: Recognizes `"Hey Gamma"`, `"Hi Gamma"`, `"He Gamma"`, and Hindi `"हे गामा"` by default, with an optional **"Bare Gamma"** toggle (**OFF by default**) plus false-trigger rejection and duplicate-activation cooldown protection.
> - **Privacy-First Defaults**: Voice command history saving is **OFF by default** (opt-in toggle in Privacy Controls), and cloud/network speech recognition is strictly **opt-in** when on-device recognition is preferred.
> - **Honest Android Platform Limits**: Android's built-in `SpeechRecognizer` is not a hardware DSP wake-word chip. The engine combines a lightweight local PCM Voice Activity Detector (VAD) + controlled, beep-suppressed native `SpeechRecognizer` verification with automatic backoff, battery/thermal throttling, and clear user messaging whenever an on-device speech pack is missing or Android requires user re-activation after a device reboot.

---

## 1. Overview & Core Concept

- **What It Does**: Transforms BUDS AI into a reliable hands-free earbud voice assistant that listens for `"Hey Gamma"` (including `"Hi Gamma"`, `"He Gamma"`, and `"हे गामा"`), acknowledges with a light confirmation tone and optional vibration, and immediately executes spoken commands in Hindi, English, or Hinglish—even with the screen off or locked while the Foreground Microphone Service is active.
- **Target Audience / Persona**: Daily Bluetooth earbud users (commuters, students, multitaskers) on entry-level to flagship Android 12–16 devices who want fast, low-RAM hands-free voice control without heavy ML downloads, API keys, or hidden background recording.
- **Key Value**: Single-listener hardware safety (no duplicate mic capture or audio-focus fights), automatic Bluetooth earbud microphone priority with clean A2DP music preservation, battery/thermal protection, and zero dummy buttons.

---

## 2. User Experience & Visual Design

### Key User Flows
1. **Enabling Hey Gamma**: User toggles **Hey Gamma ON** in the upgraded Control Center (or Dashboard banner). If microphone permission is missing, BUDS AI shows a clear pre-permission rationale dialog explaining foreground microphone usage before requesting runtime permissions (`RECORD_AUDIO`, `POST_NOTIFICATIONS`, `BLUETOOTH_CONNECT`).
2. **Background & Screen-Off Monitoring**: An ongoing Foreground Microphone notification appears immediately with live state text and **Pause / Resume**, **Listen Now**, and **Stop Listening** controls. When the user taps **Stop Listening**, the microphone, Bluetooth SCO channel, and service release instantaneously.
3. **Wake-Word Detection → Instant Command**:
   - *Single-Sentence Flow*: User says `"Hey Gamma, battery kitni hai"` or `"Hi Gamma, WhatsApp kholo"` → duplicate-wake guard locks, tone/vibration confirms, and the trailing command runs immediately before returning to Wake Mode.
   - *Two-Step Flow*: User says `"Hey Gamma"` → wake loop pauses & releases hardware → confirmation tone + optional vibration + optional `"Yes, I'm listening."` prompt → command recognizer captures the next phrase → command executes → if silent or timed out, automatically returns to Wake Mode.
4. **Bluetooth Earbuds Routing**: When earbuds connect, BUDS AI detects audio profiles automatically. If auto-enable on Bluetooth connect is turned on (while the app is in an eligible state), wake listening arms automatically. Manual microphone selection lets users switch anytime between **Auto (Earbuds First)**, **Bluetooth Earbuds Mic**, and **Phone Microphone** to preserve hi-fi A2DP music playback whenever desired.

### Visual Identity & Theme
- **Aesthetic Direction**: Preserves BUDS AI's lightweight **Acoustic Precision** aesthetic—AMOLED Dark (default) and crisp Light Material 3 themes with zero heavy blur shaders or unnecessary animations so 2–4 GB RAM phones stay fluid.
- **Color Palette & Mood**: Deep obsidian/AMOLED surfaces (`surface`, `background`), vibrant electric primary accents (`primary`, `primaryContainer`), live Emerald status indicators (`EmeraldPulse`) for active listening, Amber notices (`AmberNotice`) for low-battery/offline limitations, and high-contrast Error red (`error`) for the permanent Stop Listening button.
- **Typography & Hierarchy**: Clean Material 3 typographic scale (`headlineSmall` headers, `titleMedium` control cards, `labelMedium` telemetry pills, `bodySmall` transparent disclosures) with generous 8dp grid spacing and 48dp minimum touch targets.
- **Upgraded Hey Gamma Control Center Layout**:
  - **Live Status Hero Card**: Master ON/OFF switch, **Pause / Resume** + **Stop Listening** action bar, live listening phase badge, real-time local mic activity bar, active microphone route pill, and Offline/Online recognition indicator.
  - **Wake Word & Sensitivity Card**: Default phrase chips (`Hey Gamma`, `Hi Gamma`, `He Gamma`, `हे गामा`), custom phrase input, **Allow Bare "Gamma"** switch (OFF by default), and sensitivity slider with false-trigger filter explanation.
  - **Bluetooth & Microphone Selector Card**: 3-way segmented selector (`Auto Earbuds`, `Earbuds Mic`, `Phone Mic`), **Auto-Enable on Earbuds Connect** toggle, and live Bluetooth SCO / A2DP status readout.
  - **Activation Feedback & Language Card**: Confirmation Tone toggle, Vibration toggle, Voice Confirmation toggle, and Hindi / English / Hinglish language selector.
  - **Power, Thermal & Privacy Card**: Battery Saver toggle + live battery/thermal telemetry banner, **Allow Network Speech Fallback** toggle (opt-in), and **Save Voice History** toggle (**OFF by default**).

### Interactive Feedback & Motion
- Subtle animated status transitions (`AnimatedVisibility`), real-time mic RMS meter (never simulated), haptic feedback on wake detection when enabled, and clear non-blocking limitation banners when an offline speech pack is unavailable or battery/thermal throttling activates.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Hybrid Local VAD + Silent Auto-Restarting Native `SpeechRecognizer` (Zero External Models)**
  - *Chosen Approach*: Keep a tiny bounded PCM Voice Activity Detector (`AudioRecord` with minimal buffer) gating a silent, beep-suppressed native `SpeechRecognizer` (preferring `SpeechRecognizer.createOnDeviceSpeechRecognizer` on API 31+, with optional user-enabled network fallback and controlled exponential-backoff restarts).
  - *Why*: Pure nonstop `SpeechRecognizer` loops drain battery, trigger OEM recognition limits, and interrupt A2DP music every few seconds. Gating verification with a lightweight VAD + controlled restart loop achieves minimal RAM/CPU overhead, preserves music playback during silence, and still supports silent auto-recovery when speech occurs.
  - *Alternatives Considered*: Downloading `.onnx`/`.ppn` third-party models (explicitly excluded by requirements) or blind tight-loop cloud `SpeechRecognizer` (excessive battery drain and privacy risk).

- **Decision 2: Modern Bluetooth Audio Routing (`setCommunicationDevice` + `startBluetoothSco` Fallback)**
  - *Chosen Approach*: On Android 12+ (API 31+), prefer `AudioManager.setCommunicationDevice(...)` targeting the connected Bluetooth SCO / BLE headset device, falling back cleanly to `AudioManager.startBluetoothSco()` on older APIs, and releasing the SCO/communication link immediately when idle or paused so A2DP stereo music quality is minimally disrupted.
  - *Why*: Android 12+ deprecated `startBluetoothSco()` on newer OEMs while older devices rely on it. Supporting both behind a single Audio Routing controller ensures reliable earbud mic capture across Android 12–16 while recovering cleanly if earbuds disconnect mid-session.
  - *Alternatives Considered*: Keeping SCO forced open 24/7 (degrades all Bluetooth music into mono phone-call quality and drains earbud batteries rapidly).

- **Decision 3: Privacy-First Persistence & Opt-In Network Recognition**
  - *Chosen Approach*: Default **Save Voice History** to `false` (off) and **Allow Network Speech Recognition** to `false` (on-device first, explicit opt-in for network recognition when offline pack is unavailable).
  - *Why*: Directly satisfies strict privacy requirements so no voice transcripts are stored or sent over the network without explicit user consent.

- **Decision 4: Android-Compliant Voice Commands (Calls & App Closing)**
  - *Chosen Approach*: Add direct voice commands for **Date** (`"Aaj kya tarikh hai"` / `"What is today's date"`), **Battery Status** (`"Battery kitni hai"` / `"Battery status"`), **Calls** (launching Android's safe pre-filled dialer via `ACTION_DIAL`—requiring zero invasive `CALL_PHONE` permission), **YouTube** launch/play search, and **Open / Close Apps** (launching supported apps via `PackageManager` and returning cleanly to Home / closing BUDS AI when asked to close, with an honest explanation that Android blocks third-party apps from force-killing other apps).
  - *Why*: Full Google Play policy compliance with zero restricted permissions or Accessibility Service workarounds.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Diagram

```text
┌────────────────────────────────────────────────────────────────────────────┐
│                       BUDS AI Presentation Layer                           │
│  ┌──────────────────────┐   ┌───────────────────────────┐   ┌───────────┐  │
│  │  Dashboard Screen    │   │ Hey Gamma Control Center  │   │ Existing  │  │
│  │ (Orb + Quick Status) │   │ (Wake/Mic/Power/Privacy)  │   │ Modules   │  │
│  └──────────┬───────────┘   └─────────────┬─────────────┘   └─────┬─────┘  │
└─────────────┼─────────────────────────────┼───────────────────────┼────────┘
              └──────────────┬──────────────┘                       │
                             ▼                                      │
┌────────────────────────────────────────────────────────────────────────────┐
│                   Coordination & State Layer (MVVM)                        │
│  ┌──────────────────────────────────────────────────────────────────────┐  │
│  │ BudsAiViewModel  ◄──►  DataStore Preferences (Wake, Mic, Privacy)    │  │
│  │                  ◄──►  Power & Thermal Monitor (Battery + Heat)      │  │
│  └─────────┬──────────────────────────────┬─────────────────────────────┘  │
└────────────┼──────────────────────────────┼────────────────────────────────┘
             ▼                              ▼
┌─────────────────────────────────┐  ┌───────────────────────────────────────┐
│ Foreground Microphone Service   │  │   Single-Listener Audio & Speech Hub  │
│ (foregroundServiceType="mic")   │  │                                       │
│ ┌─────────────────────────────┐ │  │ ┌───────────────────────────────────┐ │
│ │   MicrophoneStateMachine    │ │  │ │ HeyGammaWakeWordEngine            │ │
│ │ IDLE ⇄ WAKE ⇄ PAUSED        │ │  │ │ • Bounded PCM VAD + WakeMatcher   │ │
│ │   ↓                         │ │  │ │ • Beep-Suppressed SpeechRecognizer│ │
│ │ HANDOFF → COMMAND → REPLY   │ │  │ │ • Duplicate Lock & Error Backoff  │ │
│ └─────────────────────────────┘ │  │ └─────────────────┬─────────────────┘ │
│ • Ongoing Notification          │  │                   ▼                   │
│ • Pause / Resume / Stop Actions │  │ ┌───────────────────────────────────┐ │
│ • Android 12–16 FGS Guards      │  │ │ Bluetooth & Audio Routing Manager │ │
└─────────────────────────────────┘  │ │ • setCommunicationDevice / SCO    │ │
                                     │ │ • Earbuds Auto-Detect & Fallback  │ │
                                     │ │ • Beep Mute Guard + Tone/Vibrate  │ │
                                     │ └─────────────────┬─────────────────┘ │
                                     └───────────────────┼───────────────────┘
                                                         ▼
                                     ┌───────────────────────────────────────┐
                                     │  Command Processing & Action Engines  │
                                     │ • Volume / Media / YouTube / Dialer   │
                                     │ • Time, Date & Live Battery Status    │
                                     │ • PackageManager App Launcher Service │
                                     └───────────────────────────────────────┘
```

### Data Model & State
- **Wake Word Settings (DataStore)**: Expands existing `WakeWordSettings` with `allowBareGamma` (`false` by default), `vibrationEnabled` (`true`), `micSourcePreference` (`AUTO_EARBUDS`, `EARBUDS_ONLY`, `PHONE_ONLY`), `autoEnableOnBluetoothConnect` (`false`), `allowNetworkSpeechFallback` (`false`), and `saveVoiceHistory` (`false` by default).
- **Microphone Service State Machine**: Adds explicit `PAUSED` state alongside `IDLE`, `WAKE_WORD_LISTENING`, `TRANSITIONING_TO_COMMAND`, `CAPTURING_COMMAND`, `PROCESSING_RESPONSE`, and `ERROR`, plus single-listener ownership enforcement so wake-word VAD, wake verification, and command `SpeechRecognizer` never open the microphone simultaneously.
- **Device Health Telemetry State**: Tracks live battery percentage, charging state, low-battery threshold (`<= 15%`), and Android thermal status (`PowerManager.THERMAL_STATUS_MODERATE` or higher) to engage automatic Battery/Thermal Saver throttling cleanly.

### Interactive Component & State Mapping
- **Master Toggle / Pause / Resume / Stop**: Updates DataStore + `BudsAiVoiceService` notification actions; `Pause` suspends mic capture while keeping user-visible session ready for instant `Resume`; `Stop` immediately cancels recognizers, releases Bluetooth SCO, clears audio mute guard, and stops the foreground service.
- **Wake Phrase & Bare Gamma Controls**: Immediately updates `WakeWordMatcher` rules—matching `"Hey Gamma"`, `"Hi Gamma"`, `"He Gamma"`, `"हे गामा"` (and optional `"Gamma"` only when enabled), filtering homophone false positives (`"Hey Mama"`, `"Hey Camera"`, `"Gamma Ray"`), and enforcing a duplicate-trigger cooldown window.
- **Mic Source & Bluetooth Events**: Broadcast listeners detect Bluetooth headset connect/disconnect and SCO audio state changes; disconnects automatically fall back to the phone microphone without crashing; connects refresh capability and optionally arm listening if enabled and permitted.
- **Voice Command Dispatch**: Extends `NaturalLanguageCommandEngine` with `TELL_DATE`, `BATTERY_STATUS`, `DIAL_CALL`, and `APP_CLOSE` categories while keeping all existing PDF, Notification, Keyboard, Volume, Media, YouTube, and App Launch commands fully functional.

### Reliability & Verification Plan
- Add `VIBRATE` (normal install-time permission) to the manifest while verifying existing `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `BLUETOOTH_CONNECT`, and `RecognitionService` `<queries>` remain Play-compliant for Android 12–16.
- Run comprehensive JVM unit tests—including 10-iteration repeatability stress checks for wake-word matching, duplicate-trigger suppression, state machine Pause/Resume/Stop/Error recovery, Bluetooth fallback logic, battery/thermal throttling, and new voice commands—followed by a full debug APK compilation verification.
