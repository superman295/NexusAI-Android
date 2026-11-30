package com.phoneuse.projects

import com.phoneuse.files.AdvancedFileTools
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeModScaffoldTest {
    @Test
    fun scaffoldsNativeModAndRequiresCompiledLibraryForPackage() {
        val root = File.createTempFile("native", "mod").apply { delete(); mkdirs() }
        val files = AdvancedFileTools(root)
        val engine = CodingSessionEngine(ProjectWorkspaceStore(File(root, "projects.json")), files)
        val msg = engine.scaffoldNativeMod("mod", "My Native Mod", "test description")
        assertTrue(msg.contains("Native mod scaffold"))
        assertTrue(File(root, "mod/native/src/main.cpp").readText().contains("opua_native_mod_entry"))
        assertTrue(File(root, "mod/native/CMakeLists.txt").readText().contains("add_library"))
        assertTrue(engine.nativeBuildCommand("mod").contains("cmake --build build"))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            engine.packageNativeMcaddon("mod", "out.mcaddon")
        }
        root.deleteRecursively()
    }

    @Test
    fun doesNotClaimLeviLauncherAbiCompatibility() {
        val root = File.createTempFile("native", "mod").apply { delete(); mkdirs() }
        val files = AdvancedFileTools(root)
        val engine = CodingSessionEngine(ProjectWorkspaceStore(File(root, "projects.json")), files)
        engine.scaffoldNativeMod("mod", "Test", "desc")
        assertTrue(File(root, "mod/native_mod.json").readText().contains("not falsely"))
        assertFalse(File(root, "mod/native_mod.json").readText().contains("guaranteed-compatible"))
        root.deleteRecursively()
    }
}
