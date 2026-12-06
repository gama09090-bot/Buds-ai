package com.example.budsai.services

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Self-contained Android [RecognitionService] paired with [BudsAiVoiceInteractionService].
 *
 * Registering a package-local RecognitionService ensures Android's VoiceInteractionManagerService
 * validates `voice_interaction_service.xml` reliably on all Android 8–16 devices (including OEM
 * ROMs and AOSP builds where third-party Google QuickSearchBox class names vary or are absent).
 *
 * Delegates speech recognition cleanly to Android's native on-device [SpeechRecognizer] when
 * available (API 31+), falling back to the standard system recognizer otherwise.
 */
class BudsAiRecognitionService : RecognitionService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var delegateRecognizer: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        if (listener == null) return
        mainHandler.post {
            cleanupDelegate()

            val hasOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(this) }.getOrDefault(false)
            val hasStandard = runCatching { SpeechRecognizer.isRecognitionAvailable(this) }.getOrDefault(false)

            if (!hasOnDevice && !hasStandard) {
                runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
                return@post
            }

            val recognizer = runCatching {
                if (hasOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(this)
                }
            }.getOrNull()

            if (recognizer == null) {
                runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
                return@post
            }

            delegateRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    runCatching { listener.readyForSpeech(params ?: Bundle()) }
                }

                override fun onBeginningOfSpeech() {
                    runCatching { listener.beginningOfSpeech() }
                }

                override fun onRmsChanged(rmsdB: Float) {
                    runCatching { listener.rmsChanged(rmsdB) }
                }

                override fun onBufferReceived(buffer: ByteArray?) {
                    if (buffer != null) {
                        runCatching { listener.bufferReceived(buffer) }
                    }
                }

                override fun onEndOfSpeech() {
                    runCatching { listener.endOfSpeech() }
                }

                override fun onError(error: Int) {
                    runCatching { listener.error(error) }
                    cleanupDelegate()
                }

                override fun onResults(results: Bundle?) {
                    runCatching { listener.results(results ?: Bundle()) }
                    cleanupDelegate()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    runCatching { listener.partialResults(partialResults ?: Bundle()) }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val forwardIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                if (recognizerIntent?.extras != null) {
                    putExtras(recognizerIntent.extras!!)
                }
                if (!hasExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL)) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                }
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }

            runCatching {
                recognizer.startListening(forwardIntent)
            }.onFailure {
                runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
                cleanupDelegate()
            }
        }
    }

    override fun onStopListening(listener: Callback?) {
        mainHandler.post {
            runCatching { delegateRecognizer?.stopListening() }
        }
    }

    override fun onCancel(listener: Callback?) {
        mainHandler.post {
            cleanupDelegate()
        }
    }

    override fun onDestroy() {
        mainHandler.post { cleanupDelegate() }
        super.onDestroy()
    }

    private fun cleanupDelegate() {
        runCatching {
            delegateRecognizer?.cancel()
            delegateRecognizer?.destroy()
        }
        delegateRecognizer = null
    }
}
