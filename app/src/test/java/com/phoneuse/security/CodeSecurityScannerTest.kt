package com.phoneuse.security

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeSecurityScannerTest {
    @Test
    fun reportsEvidenceForDeterministicRiskPatterns() {
        val root = File.createTempFile("scan", "dir").apply { delete(); mkdirs() }
        File(root, "App.kt").writeText("val token = \"123456789abcdef\"\nRuntime.getRuntime().exec(command)\n")
        val result = CodeSecurityScanner.scan(root)
        assertTrue(result.contains("hardcoded credential"))
        assertTrue(result.contains("dynamic code/shell execution"))
        assertTrue(result.contains("false positives"))
    }

    @Test
    fun cleanSmallProjectHasNoFindings() {
        val root = File.createTempFile("scan", "dir").apply { delete(); mkdirs() }
        File(root, "Safe.py").writeText("def add(a, b):\n    return a + b\n")
        assertTrue(CodeSecurityScanner.scan(root).contains("no deterministic findings"))
    }
}
