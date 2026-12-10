package com.nexusai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentOrchestratorTest {
    @Test
    fun defaultAssignmentsUseThreeDistinctRoles() {
        val assignments = SubagentOrchestrator.assignments("implement repository editing")
        assertEquals(listOf("planner", "executor", "auditor"), assignments.map { it.role })
        assertNotEquals(assignments[0].task, assignments[1].task)
        assertNotEquals(assignments[1].task, assignments[2].task)
        assertTrue(assignments[1].task.contains("supervising NEXUS agent performs actual writes"))
    }

    @Test
    fun activeDuplicateDetectionUsesNormalizedText() {
        assertEquals(
            SubagentOrchestrator.normalizedTask("hello   world"),
            SubagentOrchestrator.normalizedTask("hello world"),
        )
    }
}
