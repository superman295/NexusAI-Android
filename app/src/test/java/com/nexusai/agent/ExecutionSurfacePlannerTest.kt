package com.nexusai.agent

import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionSurfacePlannerTest {
    @Test
    fun prefersDurableWorkflowAndOfficialApiOverVisualAutomation() {
        val out = ExecutionSurfacePlanner.plan(ExecutionSurfacePlanner.Input(goal = "post YouTube community update weekly", recurring = true, needsVisual = true))
        assertTrue(out.indexOf("workflow_create") < out.indexOf("vision/accessibility"))
        assertTrue(out.contains("official API/MCP"))
    }

    @Test
    fun routesDistributedShellWorkToSshWorker() {
        val out = ExecutionSurfacePlanner.plan(ExecutionSurfacePlanner.Input(goal = "compile ffmpeg render", distributed = true, longRunning = true))
        assertTrue(out.contains("ssh_worker_submit"))
        assertTrue(out.contains("bg_task_enqueue"))
    }
}
