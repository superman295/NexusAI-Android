package com.nexusai.agent

import org.junit.Assert.assertTrue
import org.junit.Test

class OfficialCliModuleTest {
    @Test fun exposesOnlyOfficialAccountOwnedClients() {
        val names = OfficialCliModule.SPECS.map { it.name }
        assertTrue("official_cli_catalog" in names)
        assertTrue("official_cli_exec" in names)
        val catalog = OfficialCliModule.OfficialCli.entries.map { it.binary }
        assertTrue("codex" in catalog)
        assertTrue("claude" in catalog)
        assertTrue("gemini" in catalog)
    }
}
