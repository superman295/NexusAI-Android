package com.nexusai.agent

import com.nexusai.model.InputItem
import com.nexusai.model.ToolSpec
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.screen.ScreenSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SemanticFileLockExecutorTest {
    private class SlowWriteModule(private val started: CompletableDeferred<Unit> = CompletableDeferred()) : ToolModule {
        override val specs = listOf(ToolSpec("write_file", "write a file", schema(required = listOf("path", "content"), props = mapOf(
            "path" to prop("string", "path"),
            "content" to prop("string", "content"),
        ))))
        override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
            started.complete(Unit)
            delay(180)
            return ToolResult("written", null, null, null)
        }
    }

    @Test
    fun concurrentOwnersCannotWriteOverlappingFilePaths() = runBlocking {
        val dir = Files.createTempDirectory("executor-locks").toFile()
        val store = SemanticFileLockStore(File(dir, "locks.json"))
        val target = File(dir, "shared.txt").absolutePath
        val started = CompletableDeferred<Unit>()
        val device = FakeDeviceController(listOf(ScreenSnapshot("com.app", 1080, 2400, emptyList())))
        fun executor(owner: String) = ToolExecutor(
            device,
            FakeUserGate(),
            registry = { listOf(SlowWriteModule(started)) },
            runOwner = owner,
            semanticFileLocks = store,
        )
        val firstExecutor = executor("owner-a")
        val secondExecutor = executor("owner-b")
        val args = """{"path":${quoteJson(target)},"content":"x"}"""

        val first = async { firstExecutor.execute(InputItem.FunctionCall("c1", "write_file", args), null) }
        started.await()
        val second = secondExecutor.execute(InputItem.FunctionCall("c2", "write_file", args), null)
        assertTrue(second.output, second.output.contains("semantic file lock conflict"))
        assertEquals("written", first.await().output)
        assertTrue(store.list().isEmpty())
    }


    @Test
    fun automaticWriteGuardDoesNotReleaseAnExplicitLongLock() = runBlocking {
        val dir = Files.createTempDirectory("executor-locks").toFile()
        val store = SemanticFileLockStore(File(dir, "locks.json"))
        val target = File(dir, "shared.txt").absolutePath
        val device = FakeDeviceController(listOf(ScreenSnapshot("com.app", 1080, 2400, emptyList())))
        val executor = ToolExecutor(
            device,
            FakeUserGate(),
            registry = { listOf(SlowWriteModule(CompletableDeferred())) },
            runOwner = "owner-a",
            semanticFileLocks = store,
        )
        val (explicit, _) = store.acquire("owner-a", target, "explicit long edit", 30 * 60_000)
        val args = """{"path":${quoteJson(target)},"content":"x"}"""
        val result = executor.execute(InputItem.FunctionCall("c1", "write_file", args), null)
        assertEquals("written", result.output)
        val remaining = store.list()
        assertEquals(1, remaining.size)
        assertEquals(explicit!!.id, remaining.first().id)
    }

    private fun quoteJson(value: String): String = buildString {
        append('"')
        value.forEach { ch -> if (ch == '\\' || ch == '"') append('\\'); append(ch) }
        append('"')
    }
}
