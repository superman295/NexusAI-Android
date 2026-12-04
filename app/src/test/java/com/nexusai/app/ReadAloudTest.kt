package com.nexusai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudTest {
    @Test
    fun linksAreReadByTheirText() {
        assertEquals("맑아요 (example.com)", ReadAloud.plain("맑아요 ([example.com](https://example.com/a?utm_source=openai))"))
    }

    @Test
    fun parenthesesInALinkLeaveNothingBehind() {
        assertEquals("서울 끝", ReadAloud.plain("[서울](https://en.wikipedia.org/wiki/Seoul_(city)) 끝"))
    }

    @Test
    fun aFemaleVoiceDoesNotMatchTheMalePreference() {
        assertFalse(voiceNameMatches("pt-BR-female", preferMale = true))
        assertTrue(voiceNameMatches("pt-BR-female", preferMale = false))
        assertTrue(voiceNameMatches("pt-BR-masculino", preferMale = true))
    }

    @Test
    fun longSpeechBreaksOnSentencesAndDoesNotSplitSurrogatePairs() {
        assertEquals(
            listOf("Olá, senhor.", "Tudo pronto.", "Vamos começar."),
            speechChunks("Olá, senhor. Tudo pronto. Vamos começar.", 15, BRAZILIAN_PORTUGUESE),
        )
        assertEquals(listOf("abc", "😀de"), speechChunks("abc😀de", 4, BRAZILIAN_PORTUGUESE))
    }
}
