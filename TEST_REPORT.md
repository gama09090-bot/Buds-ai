# BUDS AI — Test Report

## 1. Automated JVM Test Results (`gradle :app:testDebugUnitTest`)
- **Result**: `BUILD SUCCESSFUL` — **18 tests executed, 18 passed, 0 failed, 0 skipped**.

| Test Suite | Test Case | Status |
|---|---|---|
| `BudsAiWakeWordTest` | Default `"Hey Gamma"`, `"Hey Gama"`, Devanagari `"हे गामा"` & custom wake-phrase matching | PASSED |
| `BudsAiWakeWordTest` | Trailing command extraction (`"Hey Gamma, open YouTube"`, custom phrase chaining) | PASSED |
| `BudsAiWakeWordTest` | False-trigger rejection (`"Hey Mama"`, `"Hey Camera"`, `"Hey Drama"`, `"Hey Google"`, noise) | PASSED |
| `BudsAiWakeWordTest` | Real 16-bit PCM RMS & ZCR Voice Activity Detection (rejects silence/DC, detects 1kHz speech wave) | PASSED |
| `BudsAiWakeWordTest` | Wake-word prefixed Hindi/English/Hinglish commands (`open YouTube`, `what time is it`, `turn off listening`, `read supported notifications`, media/volume/search) | PASSED |
| `BudsAiBluetoothManagerTest` | Earbud audio class/name heuristics & discovered device RSSI sorting | PASSED |
| `BudsAiCommandEngineTest` | 41 Hindi, English & Hinglish command variations (apps, media, volume, search, YouTube, notifications, reply, keyboard, PDF, Bluetooth, help) | PASSED |
| `BudsAiCommandEngineTest` | Empty & unrecognized utterance fallback (`UNKNOWN_COMMAND`) | PASSED |
| `BudsAiCommandEngineTest` | User-defined custom alias resolution | PASSED |
| `BudsAiCommandEngineTest` | Multi-turn Hindi message flow (`Message bhejo` → `Papa ko` → body → `Haan`) | PASSED |
| `BudsAiCommandEngineTest` | Cancellation (`Nahi`) aborts without sending | PASSED |
| `BudsAiCommandEngineTest` | `SpeechRecognizer` error-to-message diagnostics mapping | PASSED |
| `BudsAiCommandEngineTest` | Security & privacy posture verification (no Accessibility/Root/Cloud/Ads) | PASSED |
| `ExampleRobolectricTest` | App Launcher exact, ambiguous, and missing app resolution | PASSED |
| `ExampleRobolectricTest` | PDF filename matcher (Hinglish & English queries) | PASSED |
| `ExampleRobolectricTest` | `NotificationBridge` live upsert, sender lookup, and removal | PASSED |
| `ExampleUnitTest` | Baseline JUnit sanity verification | PASSED |

## 2. Required Physical Android Device QA Checklist
Because no physical Android device, Bluetooth radio, or live microphone exists in this server environment, perform the following checks after installing `app/build/outputs/apk/debug/app-debug.apk`:
1. **Clean Install & First Launch**: Verify custom BUDS AI launcher icon, AMOLED Dark & Light themes, and responsive layout.
2. **Permissions**: Grant/deny `RECORD_AUDIO`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `POST_NOTIFICATIONS`; verify graceful fallback and App Settings shortcut.
3. **Hey Gamma Wake Word Engine**: Enable *Hey Gamma* in Wake Word Control Center on an Android 12+ phone with an installed offline speech pack; verify local PCM mic meter reacts to real speech, say `"Hey Gamma"` → confirm chime + `"Yes, I'm listening."` → say `"Open YouTube"`, test false-trigger rejection (`"Hey Mama"`, `"Hey Camera"`), test permanent **Stop Listening** button in app & ongoing notification, and test Quick Settings Tile `"BUDS AI"` fallback.
4. **Dedicated Bluetooth Screen & Earbuds**: Open **Bluetooth & Earbuds**, scan nearby earbuds in pairing mode, pair a device, connect/disconnect TWS earbuds, and verify live audio output + Bluetooth mic vs phone mic fallback.
5. **Voice Input**: Test Hindi, English, and Hinglish commands with internet ON and OFF, quiet vs noisy room, timeout, and manual Stop button.
6. **Notifications & Direct Reply**: Grant Notification Access, receive WhatsApp/SMS notifications, test `"Papa ka message padho"`, test confirmed `RemoteInput` reply and Privacy Mode hiding.
7. **Built-in Voice Keyboard**: Enable *BUDS AI Voice Keyboard* in Android System Keyboard settings, switch via keyboard picker, dictate Hindi/English/Hinglish in WhatsApp/Browser/Notes.
8. **Built-in PDF Reader**: Select a local folder via SAF, open a text PDF (verify page render + extracted text + Read Aloud + Next/Prev Page + Speed) and a scanned PDF (verify honest scanned-image warning banner).
9. **Lifecycle & Low RAM**: Test screen lock/unlock, home widget launch, Feature Control switches disabling modules, battery-saving mode, and process restart persistence.
