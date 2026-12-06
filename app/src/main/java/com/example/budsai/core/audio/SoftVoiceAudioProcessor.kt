package com.example.budsai.core.audio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

enum class SoftVoicePreset(
    val label: String,
    val defaultGain: Float,
    val snrMarginDb: Float
) {
    NORMAL("Normal", 1.15f, 10.5f),
    SENSITIVE("Sensitive", 2.0f, 8.0f),
    WHISPER("Whisper", 3.0f, 6.0f)
}

enum class MicAudioSourceOption(val label: String) {
    VOICE_RECOGNITION("Voice Recognition (Recommended)"),
    UNPROCESSED("Unprocessed (Raw)"),
    MIC("Standard Mic")
}

data class VadFrameAnalysis(
    val normalizedRms: Float,
    val speechBandRms: Float,
    val zeroCrossingRate: Float,
    val noiseFloorRms: Float,
    val snrDb: Float,
    val isSpeechActive: Boolean,
    val appliedGain: Float
)

/**
 * Lightweight, zero-allocation-per-frame Soft-Voice Digital Pre-Amp, Adaptive Noise-Floor VAD,
 * and ~400ms Pre-Roll Circular PCM Buffer designed for 4 GB RAM Android 12–16 devices.
 *
 * Key properties:
 * 1. Smooth `tanh` soft-clipping limiter amplifies quiet whispers (1.0x–3.5x) cleanly without
 *    harsh digital clipping on loud speech.
 * 2. Exponential Moving Average (EMA) tracks ambient silence noise floor dynamically and triggers
 *    when 300–3400 Hz speech-band energy + Zero-Crossing Rate exceeds the floor by an adaptive
 *    SNR margin (lowered further automatically when Bluetooth Earbuds HFP/SCO mic is active).
 * 3. Tiny circular buffer (~13 KB at 16 kHz, ~6.4 KB at 8 kHz) retains ~400ms of recent PCM audio
 *    so quiet leading syllables are preserved across wake-to-command transitions.
 */
class SoftVoiceAudioProcessor(
    sampleRateHz: Int = 8_000
) {
    private var sampleRate: Int = sampleRateHz.coerceIn(8_000, 16_000)
    private var noiseFloorRms: Float = INITIAL_NOISE_FLOOR_RMS
    private var hpPrevInput: Float = 0f
    private var hpPrevOutput: Float = 0f
    private var lpPrevOutput: Float = 0f

    // ~400ms circular PCM pre-roll buffer (at 16 kHz = 6400 shorts = 12.8 KB; at 8 kHz = 3200 shorts = 6.4 KB)
    private var preRollBuffer: ShortArray = ShortArray((this.sampleRate * PRE_ROLL_MS) / 1_000)
    private var preRollWriteIndex: Int = 0
    private var preRollFilledCount: Int = 0

    fun reset(newSampleRateHz: Int = sampleRate) {
        sampleRate = newSampleRateHz.coerceIn(8_000, 16_000)
        noiseFloorRms = INITIAL_NOISE_FLOOR_RMS
        hpPrevInput = 0f
        hpPrevOutput = 0f
        lpPrevOutput = 0f
        val targetCapacity = (sampleRate * PRE_ROLL_MS) / 1_000
        if (preRollBuffer.size != targetCapacity) {
            preRollBuffer = ShortArray(targetCapacity)
        } else {
            preRollBuffer.fill(0)
        }
        preRollWriteIndex = 0
        preRollFilledCount = 0
    }

    fun currentNoiseFloor(): Float = noiseFloorRms

    fun preRollCapacitySamples(): Int = preRollBuffer.size

    fun preRollBufferedSamples(): Int = preRollFilledCount

    /**
     * Returns a chronological snapshot of up to the last ~400ms of boosted PCM samples.
     */
    fun snapshotPreRollPcm(): ShortArray {
        val count = preRollFilledCount
        if (count == 0) return ShortArray(0)
        val out = ShortArray(count)
        val capacity = preRollBuffer.size
        val start = if (count < capacity) 0 else preRollWriteIndex
        val firstChunk = (capacity - start).coerceAtMost(count)
        preRollBuffer.copyInto(out, destinationOffset = 0, startIndex = start, endIndex = start + firstChunk)
        val remaining = count - firstChunk
        if (remaining > 0) {
            preRollBuffer.copyInto(out, destinationOffset = firstChunk, startIndex = 0, endIndex = remaining)
        }
        return out
    }

    /**
     * Processes one 16-bit PCM frame in-place (optional) and returns real-time adaptive VAD metrics.
     * Zero heap allocations per call.
     */
    fun processFrame(
        samples: ShortArray,
        readCount: Int,
        softVoiceBoostEnabled: Boolean,
        configuredGain: Float,
        preset: SoftVoicePreset,
        sensitivity: Float,
        isBluetoothMicActive: Boolean,
        mutateBufferInPlace: Boolean = false
    ): VadFrameAnalysis {
        val count = readCount.coerceAtMost(samples.size)
        if (count <= 0) {
            return VadFrameAnalysis(
                normalizedRms = 0f,
                speechBandRms = 0f,
                zeroCrossingRate = 0f,
                noiseFloorRms = noiseFloorRms,
                snrDb = 0f,
                isSpeechActive = false,
                appliedGain = 1.0f
            )
        }

        val btGainFactor = if (isBluetoothMicActive) BT_MIC_EXTRA_GAIN else 1.0f
        val effectiveGain = if (softVoiceBoostEnabled) {
            (configuredGain.coerceIn(1.0f, 3.5f) * btGainFactor).coerceIn(1.0f, 4.0f)
        } else {
            btGainFactor
        }

        // First-order IIR coefficients for approximate 300 Hz – 3400 Hz speech band isolation
        val hpAlpha = if (sampleRate <= 8_000) 0.80f else 0.89f
        val lpAlpha = if (sampleRate <= 8_000) 0.88f else 0.72f

        var fullBandSq = 0.0
        var speechBandSq = 0.0
        var crossings = 0
        var prevSignSample = 0f

        val preRollCap = preRollBuffer.size

        for (i in 0 until count) {
            val rawNorm = samples[i] / 32768.0f
            val boosted = applySoftClipGain(rawNorm, effectiveGain)

            val boostedShort = (boosted * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            if (mutateBufferInPlace) {
                samples[i] = boostedShort
            }

            // Write into circular 400ms pre-roll buffer
            preRollBuffer[preRollWriteIndex] = boostedShort
            preRollWriteIndex = (preRollWriteIndex + 1) % preRollCap
            if (preRollFilledCount < preRollCap) preRollFilledCount++

            // High-pass ~300 Hz to strip HVAC/fan rumble, then low-pass ~3400 Hz to strip hiss
            val hpOut = hpAlpha * (hpPrevOutput + boosted - hpPrevInput)
            hpPrevInput = boosted
            hpPrevOutput = hpOut

            val bpOut = lpPrevOutput + lpAlpha * (hpOut - lpPrevOutput)
            lpPrevOutput = bpOut

            fullBandSq += (boosted * boosted).toDouble()
            speechBandSq += (bpOut * bpOut).toDouble()

            if (i > 0 && ((prevSignSample >= 0f && bpOut < 0f) || (prevSignSample < 0f && bpOut >= 0f))) {
                crossings++
            }
            prevSignSample = bpOut
        }

        val rawRms = sqrt(fullBandSq / count).toFloat()
        val speechBandRms = sqrt(speechBandSq / count).toFloat()
        val zcr = if (count > 1) (crossings.toFloat() / (count - 1).toFloat()).coerceIn(0f, 1f) else 0f

        val floorSafe = max(noiseFloorRms, MIN_NOISE_FLOOR_RMS)
        val snrDb = linearRatioToDb(speechBandRms / floorSafe)

        // Adaptive SNR margin lowered in Whisper / Sensitive / Bluetooth Earbuds modes
        val sensitivityAdjustDb = ((sensitivity.coerceIn(0.30f, 0.95f) - 0.65f) * 6.0f)
        val btSnrReliefDb = if (isBluetoothMicActive) 1.5f else 0f
        val requiredSnrDb = (preset.snrMarginDb - sensitivityAdjustDb - btSnrReliefDb).coerceIn(4.5f, 13.5f)

        val minAbsoluteSpeechRms = when {
            preset == SoftVoicePreset.WHISPER && softVoiceBoostEnabled -> 0.008f
            softVoiceBoostEnabled -> 0.012f
            else -> 0.018f
        }
        val zcrMax = if (sampleRate <= 8_000) 0.60f else 0.50f
        val zcrMin = 0.015f

        val speechDetected = speechBandRms >= minAbsoluteSpeechRms &&
            snrDb >= requiredSnrDb &&
            zcr in zcrMin..zcrMax

        // Update ambient noise floor EMA slowly during silence (and very slowly during non-speech)
        val emaAlpha = if (!speechDetected) NOISE_FLOOR_EMA_SILENCE_ALPHA else NOISE_FLOOR_EMA_SPEECH_ALPHA
        val clampedObservation = speechBandRms.coerceIn(MIN_NOISE_FLOOR_RMS, MAX_NOISE_FLOOR_RMS)
        noiseFloorRms = ((1f - emaAlpha) * noiseFloorRms + emaAlpha * clampedObservation)
            .coerceIn(MIN_NOISE_FLOOR_RMS, MAX_NOISE_FLOOR_RMS)

        val normalizedMeter = (rawRms * 3.8f).coerceIn(0f, 1f)
        return VadFrameAnalysis(
            normalizedRms = normalizedMeter,
            speechBandRms = speechBandRms,
            zeroCrossingRate = zcr,
            noiseFloorRms = noiseFloorRms,
            snrDb = snrDb,
            isSpeechActive = speechDetected,
            appliedGain = effectiveGain
        )
    }

    companion object {
        const val PRE_ROLL_MS = 400
        private const val INITIAL_NOISE_FLOOR_RMS = 0.006f
        private const val MIN_NOISE_FLOOR_RMS = 0.0015f
        private const val MAX_NOISE_FLOOR_RMS = 0.14f
        private const val NOISE_FLOOR_EMA_SILENCE_ALPHA = 0.08f
        private const val NOISE_FLOOR_EMA_SPEECH_ALPHA = 0.006f
        private const val BT_MIC_EXTRA_GAIN = 1.25f

        /**
         * Smooth digital pre-amp with `tanh` soft-clipping peak limiter.
         * Amplifies quiet whispers linearly while smoothly saturating loud peaks inside (-0.98..0.98)
         * so output never hard-clips.
         */
        fun applySoftClipGain(sampleNormalized: Float, gain: Float): Float {
            val safeGain = gain.coerceIn(1.0f, 4.0f)
            val amplified = sampleNormalized * safeGain
            if (abs(amplified) <= 0.65f) return amplified
            // Smooth tanh compression above knee to preserve headroom
            return (0.98 * tanh(amplified.toDouble() / 0.98)).toFloat().coerceIn(-0.98f, 0.98f)
        }

        fun linearRatioToDb(ratio: Float): Float {
            if (ratio <= 1e-6f) return -120f
            return (20.0 * (ln(ratio.toDouble()) / ln(10.0))).toFloat()
        }
    }
}
