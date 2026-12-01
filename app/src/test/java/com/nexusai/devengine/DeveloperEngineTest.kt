package com.nexusai.devengine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DeveloperEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun architectureReportIsBoundedAndFindsBuildDependenciesAndSymbols() {
        val root = tmp.newFolder("project")
        File(root, "package.json").writeText("""{"scripts":{"test":"node test.js"},"dependencies":{"react":"latest"}}""")
        File(root, "index.js").writeText("function helloWorld() { return 1 }\n")
        File(root, "CMakeLists.txt").writeText("cmake_minimum_required(VERSION 3.20)\nproject(sample)\nfind_package(ZLIB)\nadd_library(native SHARED native.cpp)\ntarget_link_libraries(native ZLIB::ZLIB)\n")
        File(root, "native.cpp").writeText("int native_entry() { return 0; }\n")

        val report = DeveloperEngine.analyzeArchitecture(root)

        assertTrue(report, report.contains("package.json"))
        assertTrue(report, report.contains("CMakeLists.txt"))
        assertTrue(report, report.contains("find_package"))
        assertTrue(report, report.contains("helloWorld"))
        assertTrue(report, report.contains("native_entry"))
        assertTrue(report.length <= 7_000)
    }

    @Test fun validationCommandsUseExistingConfigurationAndDoNotInstallDependencies() {
        val root = tmp.newFolder("js")
        val js = DeveloperEngine.jsValidateCommand(root, "auto")
        assertTrue(js, js.contains("node --check"))
        assertTrue(js, js.contains("npx --no-install tsc"))
        assertFalse(js, js.contains("npm install"))
        assertFalse(js, js.contains("npx --yes"))

        val cpp = DeveloperEngine.cppValidateCommand(root, "auto")
        assertTrue(cpp, cpp.contains("-fsyntax-only"))
        assertTrue(cpp, cpp.contains("cmake --build"))
        assertFalse(cpp, cpp.contains("apt install"))
    }

    @Test fun documentationIndexRetrievesRelevantChunksOnDemand() {
        val docs = tmp.newFolder("docs")
        File(docs, "cmake.md").writeText("# CMake ARM64\nUse readelf Machine AArch64 evidence before claiming ARM64 compatibility.")
        File(docs, "node.md").writeText("# Node\nUse node --check only for JavaScript syntax validation.")
        val store = DocumentationIndexStore(tmp.newFolder("indexes"))

        val build = store.build(docs)
        val result = store.search(docs, "How verify ARM64 ELF?")

        assertTrue(build, build.contains("documentation indexed"))
        assertTrue(result, result.contains("cmake.md"))
        assertTrue(result, result.contains("AArch64"))
    }

    @Test fun specialistKnowledgeDoesNotInventLeviLauncherAbi() {
        val levi = DeveloperEngine.specialistKnowledge("levilauncher")
        assertTrue(levi, levi.contains("does not invent"))
        assertTrue(levi, levi.contains("generic .so scaffold"))
    }

    @Test fun nativeCrashAnalysisExtractsEvidenceWithoutInventingCause() {
        val report = DeveloperEngine.analyzeNativeCrash(
            "signal 11 (SIGSEGV), code 1, fault addr 0xdeadbeef\n" +
                "#00 pc 0000000000010378 /data/app/lib/arm64/libsample.so\n" +
                "backtrace: libsample.so"
        )
        assertTrue(report, report.contains("SIGSEGV"))
        assertTrue(report, report.contains("0xdeadbeef"))
        assertTrue(report, report.contains("libsample.so"))
        assertTrue(report, report.contains("not inferred"))
    }

}
