package com.example.budsai

import android.speech.SpeechRecognizer
import com.example.budsai.core.language.LanguageManager
import com.example.budsai.data.preferences.VoiceLanguageMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BudsAiLanguageManagerTest {

    @Test
    fun detectLanguagePattern_identifiesEnglishHindiAndHinglishAccurately() {
        assertEquals(
            VoiceLanguageMode.ENGLISH,
            LanguageManager.detectLanguagePattern("Hey Gamma, open YouTube and play music")
        )
        assertEquals(
            VoiceLanguageMode.ENGLISH,
            LanguageManager.detectLanguagePattern("What time is it right now?")
        )

        assertEquals(
            VoiceLanguageMode.HINDI,
            LanguageManager.detectLanguagePattern("यूट्यूब खोलो और अगला गाना चलाओ")
        )
        assertEquals(
            VoiceLanguageMode.HINDI,
            LanguageManager.detectLanguagePattern("अभी समय क्या है")
        )

        assertEquals(
            VoiceLanguageMode.HINGLISH,
            LanguageManager.detectLanguagePattern("WhatsApp kholo aur Papa ka message padho")
        )
        assertEquals(
            VoiceLanguageMode.HINGLISH,
            LanguageManager.detectLanguagePattern("Agla song chalao, volume kam karo")
        )
        assertEquals(
            VoiceLanguageMode.HINGLISH,
            LanguageManager.detectLanguagePattern("Meri PDF files ke naam batao")
        )
    }

    @Test
    fun selectTtsLocaleTag_matchesDevanagariAndLanguageModes() {
        assertEquals("hi-IN", LanguageManager.selectTtsLocaleTag("नमस्ते बड्स एआई", VoiceLanguageMode.ENGLISH))
        assertEquals("hi-IN", LanguageManager.selectTtsLocaleTag("Abhi 5 baje hain", VoiceLanguageMode.HINDI))
        assertEquals("en-IN", LanguageManager.selectTtsLocaleTag("WhatsApp khol raha hoon", VoiceLanguageMode.HINGLISH))
        assertEquals("en-US", LanguageManager.selectTtsLocaleTag("Opening YouTube.", VoiceLanguageMode.ENGLISH))
    }

    @Test
    fun buildRecognizerLocaleConfig_providesBilingualHintsForHinglish() {
        val hinglish = LanguageManager.buildRecognizerLocaleConfig(VoiceLanguageMode.HINGLISH)
        assertEquals("en-IN", hinglish.primaryLocaleTag)
        assertTrue(hinglish.secondaryHints.contains("hi-IN"))
        assertTrue(hinglish.secondaryHints.contains("en-US"))

        val hindi = LanguageManager.buildRecognizerLocaleConfig(VoiceLanguageMode.HINDI)
        assertEquals("hi-IN", hindi.primaryLocaleTag)

        val english = LanguageManager.buildRecognizerLocaleConfig(VoiceLanguageMode.ENGLISH)
        assertEquals("en-US", english.primaryLocaleTag)
    }

    @Test
    fun normalizeInputTranscript_cleansHinglishSpacingAndDevanagariPunctuation() {
        assertEquals(
            "Hey Gamma open YouTube",
            LanguageManager.normalizeInputTranscript("  Hey Gamma   open you tube  ")
        )
        assertEquals(
            "WhatsApp kholo",
            LanguageManager.normalizeInputTranscript("whats app kholo।")
        )
    }

    @Test
    fun mapSpeechError_returnsClearUserFriendlyMessages() {
        assertTrue(LanguageManager.mapSpeechError(SpeechRecognizer.ERROR_AUDIO).contains("microphone", ignoreCase = true))
        assertTrue(LanguageManager.mapSpeechError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS).contains("permission", ignoreCase = true))
        assertTrue(LanguageManager.mapSpeechError(SpeechRecognizer.ERROR_NO_MATCH).contains("recognize", ignoreCase = true))
    }
}
