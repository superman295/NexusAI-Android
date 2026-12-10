package com.nexusai.projects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectImportPlannerTest {
    @Test
    fun unchangedDefaultRootCreatesNamedChildDirectory() {
        val root = "/storage/emulated/0/NexusAIProjects"
        assertEquals(
            "$root/meu-projeto",
            ProjectImportPlanner.targetDirectory(root, "meu projeto", root),
        )
        assertEquals(
            "$root/meu-projeto",
            ProjectImportPlanner.targetDirectory("$root/", "meu projeto", root),
        )
    }

    @Test
    fun editedDirectoryIsTreatedAsExactWorkspace() {
        val root = "/storage/emulated/0/NexusAIProjects"
        val exact = "$root/existing-project"
        assertEquals(exact, ProjectImportPlanner.targetDirectory(exact, "other name", root))
    }

    @Test
    fun unsafeDirectoryNamesAreReducedWithoutBlankFallback() {
        assertEquals("NewProject", ProjectImportPlanner.safeDirectoryName("  "))
        assertEquals("projeto-a", ProjectImportPlanner.safeDirectoryName("projeto/a"))
        assertFalse(ProjectImportPlanner.safeDirectoryName("../x").startsWith("."))
    }

    @Test
    fun controlCharacterDetection() {
        assertTrue(ProjectImportPlanner.hasControlCharacters("abc\n"))
        assertFalse(ProjectImportPlanner.hasControlCharacters("abc"))
    }
}
