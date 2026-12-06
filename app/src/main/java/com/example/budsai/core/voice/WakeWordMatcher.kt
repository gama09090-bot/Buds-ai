package com.example.budsai.core.voice

import kotlin.math.min
import kotlin.math.sqrt

data class WakeMatchResult(
    val matched: Boolean,
    val score: Float,
    val trailingCommand: String = "",
    val rejectionReason: String? = null
)

data class VadAcousticProfile(
    val sampleRateHz: Int,
    val frameSamples: Int,
    val minRmsThreshold: Float,
    val zcrMin: Float,
    val zcrMax: Float
)

/**
 * Deterministic local wake-phrase verifier and ultra-low-power 8 kHz / 16 kHz PCM
 * Voice Activity Detector (VAD) + duplicate-trigger guard.
 *
 * Recognizes "Hey Gamma", "Hi Gamma", "He Gamma", and Hindi "हे गामा" by default,
 * with optional bare "Gamma" (OFF by default), while strictly rejecting homophones
 * ("Hey Mama", "Hey Camera", "Hey Drama", "Gamma Ray").
 */
object WakeWordMatcher {

    const val SAMPLE_RATE_ULTRA_LOW_POWER_HZ = 8_000
    const val SAMPLE_RATE_STANDARD_HZ = 16_000

    private val defaultGammaVariants = setOf(
        "hey gamma",
        "hi gamma",
        "he gamma",
        "hey gama",
        "hi gama",
        "he gama",
        "hay gamma",
        "hey gammah",
        "hey ganna",
        "हे गामा",
        "हे गमा",
        "हाय गामा",
        "हाई गामा"
    )

    private val bareGammaVariants = setOf(
        "gamma",
        "gama",
        "गामा"
    )

    private val knownFalsePositivesForGamma = setOf(
        "hey mama",
        "hi mama",
        "hey camera",
        "hey drama",
        "hey grandma",
        "hey hannah",
        "hey obama",
        "hey anna",
        "hey siri",
        "hey google",
        "ok google",
        "hey alexa",
        "play gamma",
        "gamma ray",
        "gamma rays",
        "gamma radiation",
        "gamma function",
        "gamma correction"
    )

    fun evaluate(
        transcript: String,
        wakePhrase: String = "Hey Gamma",
        sensitivity: Float = 0.65f,
        allowBareGamma: Boolean = false
    ): WakeMatchResult {
        val cleanTranscript = normalize(transcript)
        val cleanWake = normalize(wakePhrase).ifBlank { "hey gamma" }
        if (cleanTranscript.isEmpty()) {
            return WakeMatchResult(false, 0f, rejectionReason = "Empty audio transcript")
        }

        val isDefaultGamma = cleanWake in setOf("hey gamma", "hi gamma", "he gamma", "हे गामा")

        // Reject explicit known homophones / false positives immediately
        if (isDefaultGamma && knownFalsePositivesForGamma.any {
                cleanTranscript == it || cleanTranscript.startsWith("$it ")
            }
        ) {
            return WakeMatchResult(false, 0.1f, rejectionReason = "Rejected similar-sounding false trigger")
        }

        // 1. Exact or prefix match against configured wake phrase or verified English/Hindi variants
        val acceptedPhrases = buildList {
            add(cleanWake)
            if (isDefaultGamma) {
                addAll(defaultGammaVariants)
                if (allowBareGamma) {
                    addAll(bareGammaVariants)
                }
            }
        }.distinct()

        for (phrase in acceptedPhrases) {
            if (cleanTranscript == phrase) {
                return WakeMatchResult(true, 1.0f, trailingCommand = "")
            }
            if (cleanTranscript.startsWith("$phrase ")) {
                return WakeMatchResult(
                    matched = true,
                    score = 0.98f,
                    trailingCommand = cleanTranscript.removePrefix(phrase).trim()
                )
            }
        }

        // 2. Token-window similarity check gated by sensitivity (only inspects leading words)
        val wakeTokens = cleanWake.split(" ").filter { it.isNotBlank() }
        val transcriptTokens = cleanTranscript.split(" ").filter { it.isNotBlank() }
        if (transcriptTokens.size < wakeTokens.size) {
            return WakeMatchResult(false, 0.2f, rejectionReason = "Utterance shorter than wake phrase")
        }

        val candidateWindow = transcriptTokens.take(wakeTokens.size)
        val trailing = transcriptTokens.drop(wakeTokens.size).joinToString(" ")

        // Guard against wrong consonant onset on the primary keyword (e.g. "mama"/"camera" != "gamma")
        val targetKeyword = wakeTokens.last()
        val spokenKeyword = candidateWindow.last()
        if (targetKeyword.isNotEmpty() && spokenKeyword.isNotEmpty() &&
            targetKeyword.first() != spokenKeyword.first()
        ) {
            return WakeMatchResult(false, 0.25f, rejectionReason = "Primary keyword consonant mismatch")
        }

        val candidateJoined = candidateWindow.joinToString(" ")
        val sim = normalizedSimilarity(candidateJoined, cleanWake)

        // Higher sensitivity => slightly lower similarity threshold, still strictly >= 0.74 to prevent false triggers
        val clampedSens = sensitivity.coerceIn(0.30f, 0.95f)
        val requiredThreshold = (0.94f - (clampedSens * 0.20f)).coerceIn(0.74f, 0.90f)

        return if (sim >= requiredThreshold) {
            WakeMatchResult(matched = true, score = sim, trailingCommand = trailing)
        } else {
            WakeMatchResult(
                matched = false,
                score = sim,
                rejectionReason = "Below wake-word threshold (${(sim * 100).toInt()}% < ${(requiredThreshold * 100).toInt()}%)"
            )
        }
    }

    /**
     * Prevents duplicate wake activations within the active cooldown window (e.g., partial + final STT).
     */
    fun isDuplicateWakeTrigger(
        nowMs: Long,
        lastTriggerAtMs: Long,
        cooldownMs: Long = 1_800L
    ): Boolean {
        if (lastTriggerAtMs <= 0L) return false
        return (nowMs - lastTriggerAtMs) in 0L until cooldownMs
    }

    /**
     * Selects the optimal ultra-low-power 8 kHz (256-sample = 32ms) or 16 kHz (512-sample = 32ms)
     * acoustic trigger profile, auto-downshifting to 8 kHz under Battery Saver or thermal throttle.
     */
    fun selectVadProfile(
        preferredSampleRateHz: Int,
        sensitivity: Float,
        forceUltraLowPower: Boolean
    ): VadAcousticProfile {
        val effectiveRate = if (forceUltraLowPower || preferredSampleRateHz <= SAMPLE_RATE_ULTRA_LOW_POWER_HZ) {
            SAMPLE_RATE_ULTRA_LOW_POWER_HZ
        } else {
            SAMPLE_RATE_STANDARD_HZ
        }
        val frameSamples = if (effectiveRate == SAMPLE_RATE_ULTRA_LOW_POWER_HZ) 256 else 512
        val clampedSens = sensitivity.coerceIn(0.30f, 0.95f)
        val rmsThreshold = (0.34f - (clampedSens * 0.24f)).coerceIn(0.08f, 0.30f)
        // 8 kHz PCM spans 0..4 kHz (so speech ZCR occupies slightly wider normalized ratio)
        val zcrMax = if (effectiveRate == SAMPLE_RATE_ULTRA_LOW_POWER_HZ) 0.56f else 0.48f
        return VadAcousticProfile(
            sampleRateHz = effectiveRate,
            frameSamples = frameSamples,
            minRmsThreshold = rmsThreshold,
            zcrMin = 0.02f,
            zcrMax = zcrMax
        )
    }

    /**
     * Computes real normalized RMS amplitude (0f..1f) from 16-bit PCM microphone samples.
     */
    fun computeNormalizedRms(samples: ShortArray, readCount: Int): Float {
        if (readCount <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until readCount) {
            val normalized = samples[i] / 32768.0
            sumSq += normalized * normalized
        }
        val rms = sqrt(sumSq / readCount)
        return (rms * 3.8).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Computes Zero-Crossing Rate (0f..1f) to separate human speech from low-frequency hum or static.
     */
    fun computeZeroCrossingRate(samples: ShortArray, readCount: Int): Float {
        if (readCount <= 1) return 0f
        var crossings = 0
        for (i in 1 until readCount) {
            if ((samples[i - 1] >= 0 && samples[i] < 0) || (samples[i - 1] < 0 && samples[i] >= 0)) {
                crossings++
            }
        }
        return (crossings.toFloat() / (readCount - 1).toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Lightweight acoustic Voice Activity Detector (VAD) using real RMS + ZCR bounds.
     */
    fun isVoiceActivity(
        normalizedRms: Float,
        zcr: Float,
        sensitivity: Float,
        sampleRateHz: Int = SAMPLE_RATE_STANDARD_HZ
    ): Boolean {
        val profile = selectVadProfile(
            preferredSampleRateHz = sampleRateHz,
            sensitivity = sensitivity,
            forceUltraLowPower = false
        )
        return normalizedRms >= profile.minRmsThreshold && zcr in profile.zcrMin..profile.zcrMax
    }

    fun normalizedSimilarity(a: String, b: String): Float {
        if (a == b) return 1f
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1f
        val dist = levenshtein(a, b)
        return (1f - (dist.toFloat() / maxLen.toFloat())).coerceIn(0f, 1f)
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    private fun normalize(text: String): String {
        return text
            .lowercase()
            .replace(Regex("[.,!?।\"']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
