# BUDS AI — Bug Tracker

| ID | Stage Discovered | Description | Root Cause | Resolution | Status |
|---|---|---|---|---|---|
| BUG-001 | Stage 5 Compile | Kotlin smart-cast error on nullable `bluetoothAdapter` inside `runCatching` lambdas in `BluetoothAudioManager.kt` | Accessing nullable property directly inside lambda capture | Bound local non-null `val adapter = bluetoothAdapter` prior to lambda | FIXED |
| BUG-002 | Stage 7 Compile | Unresolved `Modifier.padding` reference in `SettingsAndPermissionsScreen.kt` | Missing `androidx.compose.foundation.layout.padding` import | Added import | FIXED |
| BUG-003 | Stage 3 Unit Test | `"PDF Reader open karo"` misclassified as `PDF_READ` instead of `APP_OPEN("BUDS AI PDF")` | Substring `"read"` matched inside word `"reader"` | Added explicit `"pdf reader"` rule + word-boundary regex `\bread\b` | FIXED & REGRESSION TESTED |
| BUG-004 | Stage 6 Unit Test | `"Now playing"` misclassified as `MEDIA_PLAY` instead of `MEDIA_INFO` | Substring `"play"` matched inside `"playing"` before `MEDIA_INFO` check | Evaluated `MEDIA_INFO` before `MEDIA_PLAY` and used word-boundary `\bplay\b` | FIXED & REGRESSION TESTED |
| BUG-005 | QA Environment | Robolectric SDK 36 artifact fetch returned HTTP 429 from Maven Central during container test run | External Maven Central rate limiting on 150MB `android-all-instrumented` runtime download | Extracted pure Kotlin matching helpers so integration suite runs 100% offline & deterministically | RESOLVED |

## Known Platform Limitations (Not Bugs)
- Android does not allow silent background WhatsApp/SMS sending without an active notification `RemoteInput` action; BUDS AI opens the messaging composer as an honest fallback.
- On-device offline speech recognition depends on OEM/Google Speech Services offline packs installed on the user's phone.
- Scanned image-only PDFs contain no embedded text layer and are flagged honestly without cloud upload.
