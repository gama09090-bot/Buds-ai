package com.example.budsai

import com.example.budsai.core.command.CommandCategory
import com.example.budsai.core.command.NaturalLanguageCommandEngine
import com.example.budsai.core.voice.WakeWordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class BudsAiWakeWordTest {

    private val nlu = NaturalLanguageCommandEngine()

    @Test
    fun wakeWordMatcher_acceptsDefaultHeyGammaAndVariants() {
        val exact = WakeWordMatcher.evaluate("Hey Gamma")
        assertTrue(exact.matched)
        assertEquals("", exact.trailingCommand)

        val hindi = WakeWordMatcher.evaluate("हे गामा")
        assertTrue(hindi.matched)

        val phonetic = WakeWordMatcher.evaluate("Hey Gama")
        assertTrue(phonetic.matched)
    }

    @Test
    fun wakeWordMatcher_extractsTrailingCommandAfterWakePhrase() {
        val chained = WakeWordMatcher.evaluate("Hey Gamma, open YouTube")
        assertTrue(chained.matched)
        assertEquals("open youtube", chained.trailingCommand)

        val chainedCustom = WakeWordMatcher.evaluate("Hey Jarvis play music", wakePhrase = "Hey Jarvis")
        assertTrue(chainedCustom.matched)
        assertEquals("play music", chainedCustom.trailingCommand)
    }

    @Test
    fun wakeWordMatcher_rejectsSimilarSoundingFalseTriggers() {
        val falsePositives = listOf(
            "Hey Mama",
            "Hey Camera",
            "Hey Drama",
            "Hey Hannah",
            "Hey Google",
            "Hey Siri",
            "Play Gamma",
            "Gamma ray",
            "",
            "Hey"
        )
        falsePositives.forEach { sample ->
            val result = WakeWordMatcher.evaluate(sample)
            assertFalse("Expected false trigger '$sample' to be rejected", result.matched)
        }
    }

    @Test
    fun wakeWordMatcher_pcmVadRejectsSilenceAndDetectsSpeechBandWave() {
        val silence = ShortArray(512) { 0 }
        val silenceRms = WakeWordMatcher.computeNormalizedRms(silence, silence.size)
        val silenceZcr = WakeWordMatcher.computeZeroCrossingRate(silence, silence.size)
        assertEquals(0f, silenceRms, 0.0001f)
        assertFalse(WakeWordMatcher.isVoiceActivity(silenceRms, silenceZcr, sensitivity = 0.65f))

        // Constant DC offset should have zero ZCR and be rejected as non-speech
        val dcOffset = ShortArray(512) { 8000 }
        val dcRms = WakeWordMatcher.computeNormalizedRms(dcOffset, dcOffset.size)
        val dcZcr = WakeWordMatcher.computeZeroCrossingRate(dcOffset, dcOffset.size)
        assertTrue(dcRms > 0.3f)
        assertEquals(0f, dcZcr, 0.0001f)
        assertFalse(WakeWordMatcher.isVoiceActivity(dcRms, dcZcr, sensitivity = 0.65f))

        // 16kHz sampled 1000Hz voice-band sine wave should be detected as real speech activity
        val speechSine = ShortArray(512) { i ->
            (sin(2.0 * PI * 1000.0 * i / 16000.0) * 12000.0).toInt().toShort()
        }
        val speechRms = WakeWordMatcher.computeNormalizedRms(speechSine, speechSine.size)
        val speechZcr = WakeWordMatcher.computeZeroCrossingRate(speechSine, speechSine.size)
        assertTrue("Expected speech RMS > 0.4, was $speechRms", speechRms > 0.4f)
        assertTrue("Expected speech ZCR in voice band, was $speechZcr", speechZcr in 0.05f..0.25f)
        assertTrue(WakeWordMatcher.isVoiceActivity(speechRms, speechZcr, sensitivity = 0.65f))
    }

    @Test
    fun nlu_parsesHeyGammaPrefixedCommandsAcrossLanguages() {
        val openYt = nlu.parse("Hey Gamma, open YouTube")
        assertEquals(CommandCategory.APP_OPEN, openYt.category)
        assertEquals("youtube", openYt.target.lowercase())

        val timeEn = nlu.parse("Hey Gamma, what time is it?")
        assertEquals(CommandCategory.TELL_TIME, timeEn.category)

        val timeHi = nlu.parse("Abhi kitne baje hain?")
        assertEquals(CommandCategory.TELL_TIME, timeHi.category)

        val stopListening = nlu.parse("Hey Gamma, turn off listening")
        assertEquals(CommandCategory.STOP_LISTENING, stopListening.category)

        val stopHi = nlu.parse("Listening band karo")
        assertEquals(CommandCategory.STOP_LISTENING, stopHi.category)

        val wakeCall = nlu.parse("Hey Gamma, call the voice assistant")
        assertEquals(CommandCategory.WAKE_ASSISTANT, wakeCall.category)

        val playMusic = nlu.parse("Hey Gamma, play music")
        assertEquals(CommandCategory.MEDIA_PLAY, playMusic.category)

        val pauseMusic = nlu.parse("Hey Gamma, pause music")
        assertEquals(CommandCategory.MEDIA_PAUSE, pauseMusic.category)

        val volUp = nlu.parse("Hey Gamma, increase volume")
        assertEquals(CommandCategory.VOLUME_UP, volUp.category)

        val volDown = nlu.parse("Hey Gamma, decrease volume")
        assertEquals(CommandCategory.VOLUME_DOWN, volDown.category)

        val searchGoogle = nlu.parse("Hey Gamma, search Google for Jaipur weather")
        assertEquals(CommandCategory.GOOGLE_SEARCH, searchGoogle.category)

        val readNotif = nlu.parse("Hey Gamma, read supported notifications")
        assertEquals(CommandCategory.MESSAGE_READ, readNotif.category)
    }
}
