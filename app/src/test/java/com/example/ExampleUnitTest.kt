package com.example

import com.example.model.Language
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun testLanguageDetection() {
        val koreanText = "안녕하세요"
        val detected = Language.detectFromText(koreanText)
        assertEquals(Language.KOREAN, detected)
    }

    @Test
    fun testLanguageCodeLookup() {
        val lang = Language.fromCode("ko")
        assertEquals(Language.KOREAN, lang)

        val autoLang = Language.fromCode(null)
        assertEquals(Language.AUTO, autoLang)
    }
}
