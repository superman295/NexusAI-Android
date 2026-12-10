package com.nexusai.doctor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoctorFixPlannerTest {
    @Test
    fun reportExposesGuidedFixIds() {
        val report = DoctorReport(
            1L,
            false,
            listOf(
                DoctorCheck("notifications", "Notifications", DoctorStatus.ACTION_NEEDED, "missing", "open settings", DoctorFixPlanner.OPEN_NOTIFICATION_SETTINGS),
                DoctorCheck("unknown", "Unknown", DoctorStatus.INFO, "none", "", "not_a_real_fix"),
            ),
        )
        val rendered = report.render()
        assertTrue(rendered.contains(DoctorFixPlanner.OPEN_NOTIFICATION_SETTINGS))
        assertEquals(listOf(DoctorFixPlanner.OPEN_NOTIFICATION_SETTINGS), DoctorFixPlanner.availableFor(report).map { it.id })
    }

    @Test
    fun fixerOnlyAcceptsCurrentlyApplicablePlan() {
        val report = DoctorReport(
            1L,
            false,
            listOf(DoctorCheck("termux", "Termux", DoctorStatus.ACTION_NEEDED, "missing", "install", DoctorFixPlanner.OPEN_TERMUX_DOWNLOAD)),
        )
        val fixer = AndroidDoctorFixer(null)
        assertEquals(DoctorFixPlanner.OPEN_TERMUX_DOWNLOAD, fixer.planFor(DoctorFixPlanner.OPEN_TERMUX_DOWNLOAD, report)?.id)
        assertNull(fixer.planFor(DoctorFixPlanner.OPEN_ACCESSIBILITY_SETTINGS, report))
    }

    @Test
    fun applyWithoutAndroidContextFailsHonestly() {
        val plan = DoctorFixPlanner.byId(DoctorFixPlanner.OPEN_WIRELESS_SETTINGS)!!
        val error = org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            AndroidDoctorFixer(null).apply(plan)
        }
        assertTrue(error.message.orEmpty().contains("Android context unavailable"))
    }
}
