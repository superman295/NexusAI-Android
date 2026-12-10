package com.nexusai.reverse

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CraftMcpPolicyTest {
    @Test
    fun staticAnalysisFamiliesAreAllowedAndMachineActingFamiliesBlocked() {
        assertTrue(CraftMcpPolicy.isAllowedTool("android_package_show"))
        assertTrue(CraftMcpPolicy.isAllowedTool("native_functions_list"))
        assertTrue(CraftMcpPolicy.isAllowedTool("formats_zip_list"))
        assertTrue(CraftMcpPolicy.isAllowedTool("game_pak_list"))
        assertTrue(CraftMcpPolicy.isAllowedTool("core_archives_compare"))
        assertFalse(CraftMcpPolicy.isAllowedTool("adb_shell"))
        assertFalse(CraftMcpPolicy.isAllowedTool("frida_attach"))
        assertFalse(CraftMcpPolicy.isAllowedTool("runtime_launch"))
        assertFalse(CraftMcpPolicy.isAllowedTool("browser_open"))
        assertFalse(CraftMcpPolicy.isAllowedTool("setup_install"))
        assertFalse(CraftMcpPolicy.isAllowedTool("rebuild_project"))
    }

    @Test
    fun filesystemArgumentsMustStayInsideCaseWorkspace() {
        val case = "apk-0123456789abcdef"
        val root = CraftCliCommands.casePath(case)
        val accepted = buildJsonObject {
            put("path", "$root/input/target.apk")
            put("output", "$root/output/texture.png")
            put("file", "Game/Content/InternalArchivePath.uasset")
        }
        assertNull(CraftMcpPolicy.validatePaths(case, accepted))

        val rejected = buildJsonObject { put("path", "/data/data/com.termux/files/home/other-secret.txt") }
        assertNotNull(CraftMcpPolicy.validatePaths(case, rejected))
    }
}
