package com.phoneuse.codeindex

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeIndexStoreTest {
    @Test
    fun buildsPersistentIndexAndRetrievesRelevantChunk() {
        val root = File.createTempFile("src", "dir").apply { delete(); mkdirs() }
        val idx = File.createTempFile("idx", "dir").apply { delete(); mkdirs() }
        File(root, "Auth.kt").writeText("fun loginUser(token: String) {\n    validateToken(token)\n}\n")
        File(root, "Other.py").writeText("def unrelated_math():\n    return 2 + 2\n")
        val store = CodeIndexStore(idx, now = { 1L })
        val built = store.build(root)
        assertTrue(built.contains("indexed 2 files"))
        val result = store.search(root, "token login validation")
        assertTrue(result.contains("Auth.kt"))
        assertTrue(store.stats(root).contains("chunks="))
        assertTrue(store.clear(root))
    }
}
