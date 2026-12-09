package com.nexusai.app

import com.nexusai.files.AdvancedFileTools
import com.nexusai.files.FileToolException
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SubagentWriteExecutorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun executor(root: File, audit: AuditLogStore? = null): Pair<SubagentWriteExecutor, SemanticFileLockStore> {
        val locks = SemanticFileLockStore(File(root, "locks.json"))
        return SubagentWriteExecutor(AdvancedFileTools(root), locks, audit) to locks
    }

    @Test
    fun executorWritesExactFileWithBackupAndAuditWithoutContent() = runTest {
        val root = tmp.newFolder("project")
        val target = File(root, "a.txt").apply { writeText("old") }
        val audit = AuditLogStore(File(root, "audit.json"))
        val (executor, _) = executor(root, audit)
        val result = executor.execute(SubagentWriteRequest("owner", "write", target.absolutePath, content = "secret-content"))
        assertTrue(result.contains("backup"))
        assertEquals("secret-content", target.readText())
        val event = audit.load().single()
        assertTrue(event.detail.contains(target.canonicalPath))
        assertFalse(event.detail.contains("secret-content"))
    }

    @Test
    fun executorRejectsForeignSemanticLockConflict() = runTest {
        val root = tmp.newFolder("project")
        val target = File(root, "a.txt").apply { writeText("old") }
        val (executor, locks) = executor(root)
        val acquired = locks.acquire("other-owner", target.absolutePath, "other", 60_000)
        assertTrue(acquired.first != null)
        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                executor.execute(SubagentWriteRequest("owner", "write", target.absolutePath, content = "new"))
            }
        }
        assertEquals("old", target.readText())
    }

    @Test
    fun executorUsesUniqueEditAndRejectsDirectories() = runTest {
        val root = tmp.newFolder("project")
        val target = File(root, "a.txt").apply { writeText("hello world") }
        val (executor, _) = executor(root)
        executor.execute(SubagentWriteRequest("owner", "edit", target.absolutePath, oldText = "world", newText = "NEXUS"))
        assertEquals("hello NEXUS", target.readText())
        val whitespace = File(root, "whitespace.txt").apply { writeText("a\tb") }
        executor.execute(SubagentWriteRequest("owner", "edit", whitespace.absolutePath, oldText = "\t", newText = "    "))
        assertEquals("a    b", whitespace.readText())
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                executor.execute(SubagentWriteRequest("owner", "write", root.absolutePath, content = "x"))
            }
        }
    }

    @Test
    fun multiEditIsTransactionalAndReleasesLocks() = runTest {
        val root = tmp.newFolder("project")
        val first = File(root, "a.txt").apply { writeText("alpha one") }
        val second = File(root, "b.txt").apply { writeText("beta two") }
        val (executor, locks) = executor(root)
        assertThrows(FileToolException::class.java) {
            kotlinx.coroutines.runBlocking {
                executor.executeMultiEdit(
                    "owner",
                    listOf(
                        SubagentEditOperation(first.absolutePath, "one", "ONE"),
                        SubagentEditOperation(second.absolutePath, "missing", "TWO"),
                    ),
                )
            }
        }
        assertEquals("alpha one", first.readText())
        assertEquals("beta two", second.readText())
        assertTrue(locks.list().isEmpty())
        val result = executor.executeMultiEdit(
            "owner",
            listOf(
                SubagentEditOperation(first.absolutePath, "one", "ONE"),
                SubagentEditOperation(second.absolutePath, "two", "TWO"),
            ),
        )
        assertTrue(result.contains("2 edit(s)"))
        assertEquals("alpha ONE", first.readText())
        assertEquals("beta TWO", second.readText())
        assertTrue(locks.list().isEmpty())
    }
}
