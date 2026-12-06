package com.example.budsai

import com.example.budsai.data.preferences.VoiceLanguageMode
import com.example.budsai.services.BudsAiInputMethodService
import org.junit.Assert.assertEquals
import org.junit.Test

class BudsAiVoiceKeyboardTest {

    @Test
    fun mapSubtypeLocaleToLanguage_handlesHindiHinglishAndEnglish() {
        assertEquals(VoiceLanguageMode.HINDI, BudsAiInputMethodService.mapSubtypeLocaleToLanguage("hi_IN"))
        assertEquals(VoiceLanguageMode.HINDI, BudsAiInputMethodService.mapSubtypeLocaleToLanguage("hi-IN"))
        assertEquals(VoiceLanguageMode.HINGLISH, BudsAiInputMethodService.mapSubtypeLocaleToLanguage("en_IN"))
        assertEquals(VoiceLanguageMode.ENGLISH, BudsAiInputMethodService.mapSubtypeLocaleToLanguage("en_US"))
    }

    @Test
    fun formatDictatedText_convertsSpokenPunctuationAcrossLanguages() {
        assertEquals(
            "Hello, how are you?",
            BudsAiInputMethodService.formatDictatedText(
                "Hello comma how are you question mark",
                VoiceLanguageMode.ENGLISH
            )
        )

        assertEquals(
            "Papa ghar aa gaye.\nDinner ready hai!",
            BudsAiInputMethodService.formatDictatedText(
                "Papa ghar aa gaye full stop new line Dinner ready hai exclamation mark",
                VoiceLanguageMode.HINGLISH
            )
        )

        assertEquals(
            "नमस्ते। क्या हाल है?",
            BudsAiInputMethodService.formatDictatedText(
                "नमस्ते पूर्ण विराम क्या हाल है प्रश्नवाचक चिन्ह",
                VoiceLanguageMode.HINDI
            )
        )
    }
}
