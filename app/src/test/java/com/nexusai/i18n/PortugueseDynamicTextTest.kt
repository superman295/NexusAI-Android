package com.nexusai.i18n

import com.nexusai.proactive.BriefingText
import com.nexusai.routine.RoutineText
import java.time.LocalDate
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PortugueseDynamicTextTest {
    private var oldPt = false
    private var oldKo = true

    @Before fun portuguese() {
        oldPt = Lang.portuguese
        oldKo = Lang.korean
        Lang.portuguese = true
        Lang.korean = false
    }

    @After fun restore() {
        Lang.portuguese = oldPt
        Lang.korean = oldKo
    }

    @Test fun routineDurationsUsePortuguesePlural() {
        assertEquals("1 hora", RoutineText.minutes(60))
        assertEquals("2 horas", RoutineText.minutes(120))
        assertEquals("1 h 30 min", RoutineText.minutes(90))
    }

    @Test fun briefingPromptBodyAndWeatherUsePortuguese() {
        assertEquals("Mostre o clima, a agenda, as encomendas e as notificações da noite de hoje em um resumo", BriefingText.TODAY_PROMPT)
        val body = BriefingText.body(emptyList(), parcels = 2, replies = 1, zone = ZoneId.of("America/Sao_Paulo"))
        assertTrue(body.contains("2 encomendas chegando hoje."))
        assertTrue(body.contains("1 mensagem da noite precisa de resposta."))
        val ask = BriefingText.weatherAsk("São Paulo", LocalDate.of(2026, 12, 9))
        assertTrue(ask.startsWith("Região: São Paulo"))
        assertTrue(ask.contains("Data: 2026-12-09"))
    }
}
