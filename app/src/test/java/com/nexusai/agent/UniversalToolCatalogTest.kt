package com.nexusai.agent

import com.nexusai.model.ToolSpec
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalToolCatalogTest {
    private fun spec(name: String, description: String = "") = ToolSpec(name, description, JsonObject(emptyMap()))

    @Test
    fun curatedTermuxMetadataDeclaresDependencyAndTimeout() {
        val d = UniversalToolCatalog.descriptor(spec("termux_exec", "run shell command"))
        assertEquals(UniversalToolEnvironment.TERMUX, d.environment)
        assertEquals(UniversalToolRisk.LOCAL_CHANGE, d.risk)
        assertTrue(d.dependencies.contains("termux"))
        assertTrue(d.timeoutMs >= 180_000)
        assertEquals("curated", d.metadataSource)
    }

    @Test
    fun teamConsolidationHasEnoughCuratedTimeoutForExplicitWait() {
        val d = UniversalToolCatalog.descriptor(spec("subagent_team_result", "consolidate team reports"))
        assertEquals(UniversalToolEnvironment.INTERNAL, d.environment)
        assertEquals(UniversalToolRisk.READ_ONLY, d.risk)
        assertEquals(70_000L, d.timeoutMs)
        assertEquals("curated", d.metadataSource)
    }

    @Test
    fun destructiveInferenceIsExplicitlyConservative() {
        val d = UniversalToolCatalog.descriptor(spec("project_delete_file", "delete a project file"))
        assertEquals(UniversalToolRisk.DESTRUCTIVE, d.risk)
        assertTrue(d.executionPolicy.contains("confirmation"))
        assertTrue(d.metadataSource.contains("inferred"))
    }

    @Test
    fun registryRenderShowsCountsAndHonestInferenceNote() {
        val rendered = UniversalToolCatalog.render(listOf(spec("termux_exec", "run shell"), spec("unknown_custom", "custom")), limit = 10)
        assertTrue(rendered.contains("registered=2"))
        assertTrue(rendered.contains("inferred metadata is conservative"))
        assertTrue(rendered.contains("termux_exec"))
    }
    @Test
    fun sshRemoteProcessToolsHaveNetworkAwareTimeoutsAndRisk() {
        val processes = UniversalToolCatalog.descriptor(spec("runtime_processes", "list runtime processes"))
        assertTrue(processes.timeoutMs >= 35_000)
        assertTrue(processes.dependencies.any { it.contains("SSH") })
        val cancel = UniversalToolCatalog.descriptor(spec("runtime_cancel", "cancel runtime process"))
        assertEquals(UniversalToolRisk.EXTERNAL_WRITE, cancel.risk)
        assertTrue(cancel.timeoutMs >= 30_000)
    }

}
