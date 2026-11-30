package com.phoneuse.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PtTranslationsTest {
    @Test fun legacyStaticStringsHavePortugueseFallback() {
        val oldPt = Lang.portuguese
        val oldKo = Lang.korean
        try {
            Lang.portuguese = true
            Lang.korean = false
            assertEquals("Pergunte-me qualquer coisa", tr("Ask me anything", "무엇이든 물어보세요"))
            assertNotEquals("Accessibility service", tr("Accessibility service", "접근성 서비스"))
        } finally {
            Lang.portuguese = oldPt
            Lang.korean = oldKo
        }
    }

    @Test fun explicitPortugueseStillWins() {
        val oldPt = Lang.portuguese
        val oldKo = Lang.korean
        try {
            Lang.portuguese = true
            Lang.korean = false
            assertEquals("Central avançada", tr("Advanced Hub", "허브", "Central avançada"))
        } finally {
            Lang.portuguese = oldPt
            Lang.korean = oldKo
        }
    }
}
