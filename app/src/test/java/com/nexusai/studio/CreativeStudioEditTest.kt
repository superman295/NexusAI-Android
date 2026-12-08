package com.nexusai.studio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CreativeStudioEditTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun cutAndVerticalCommandsUseRealFfmpegOperations() = runBlocking {
        val workspace = tmp.newFolder("studio")
        val commands = mutableListOf<String>()
        val engine = CreativeStudioEngine(workspace) { command, workdir ->
            commands += command
            val output = command.substringAfterLast("'").removeSuffix("'")
            // The output is the final shell-quoted path; create the expected artifacts by name for deterministic tests.
            when {
                command.contains("cut.mp4") -> File(workdir, "cut.mp4").writeBytes(byteArrayOf(1, 2, 3))
                command.contains("short.mp4") -> File(workdir, "short.mp4").writeBytes(byteArrayOf(1, 2, 3))
            }
            0 to "ok"
        }
        val input = tmp.newFile("input.mp4").apply { writeBytes(byteArrayOf(9)) }
        val cut = engine.cutVideoClip(input.absolutePath, "cut.mp4", 2.0, 4.0)
        assertTrue(cut.first != null)
        assertTrue(commands[0].contains("-ss 2.0"))
        assertTrue(commands[0].contains("-t 4.0"))
        val short = engine.createVerticalShort(input.absolutePath, "short.mp4", 3.0, 15.0, 720, 1280)
        assertTrue(short.first != null)
        assertTrue(commands[1].contains("crop=in_h*9/16:in_h,scale=720:1280"))
        assertEquals("video", short.first!!.kind)
    }
}
