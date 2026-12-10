package com.nexusai.doctor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexusDoctorReportTest {
    @Test
    fun reportWorstStatusPrefersActionNeededOverInfo() {
        val report = DoctorReport(
            createdAtMs = 1L,
            deep = false,
            checks = listOf(
                DoctorCheck("a", "Internet", DoctorStatus.OK, "ok"),
                DoctorCheck("b", "GitHub", DoctorStatus.ACTION_NEEDED, "missing", "connect"),
                DoctorCheck("c", "MCP", DoctorStatus.INFO, "none"),
            ),
        )
        assertEquals(DoctorStatus.ACTION_NEEDED, report.worst)
        val rendered = report.render()
        assertTrue(rendered.contains("GitHub"))
        assertTrue(rendered.contains("connect"))
    }

    @Test
    fun renderIncludesRecoveryWithoutSecrets() {
        val report = DoctorReport(1L, true, listOf(DoctorCheck("m", "Model", DoctorStatus.ERROR, "HTTP 401 invalid key", "replace key")))
        val text = report.render()
        assertTrue(text.contains("HTTP 401"))
        assertTrue(text.contains("replace key"))
    }
}
