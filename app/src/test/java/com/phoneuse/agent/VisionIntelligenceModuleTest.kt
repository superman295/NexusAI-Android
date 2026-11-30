package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionIntelligenceModuleTest {
    private fun node(text: String?, clickable: Boolean = false, y: Int = 0) = UiNode(
        windowId = 1,
        path = emptyList(),
        className = if (clickable) "android.widget.Button" else "android.widget.TextView",
        text = text,
        contentDescription = null,
        hint = null,
        viewId = null,
        bounds = Bounds(0, y, 500, y + 80),
        clickable = clickable,
    )

    private fun module(): VisionIntelligenceModule {
        val root = node(null, y = 0).copy(
            bounds = Bounds(0, 0, 1080, 2400),
            children = listOf(
                node("Salvar", clickable = true, y = 100),
                node("Configurações", y = 220),
            ),
        )
        return VisionIntelligenceModule(FakeDeviceController(listOf(ScreenSnapshot("com.test", 1080, 2400, listOf(root)))))
    }

    private suspend fun call(module: VisionIntelligenceModule, name: String, args: Map<String, JsonPrimitive>) =
        module.run(name, JsonObject(args), object : ToolContext {
            override val screen = null
            override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
        }).output

    @Test fun findsActionableTargetWithConciseEvidence() = runTest {
        val out = call(module(), "vision_find", mapOf("target" to JsonPrimitive("salvar")))
        assertTrue(out, out.contains("FOUND"))
        assertTrue(out, out.contains("clickable"))
    }

    @Test fun verifiesPresenceAndAbsenceHonestly() = runTest {
        val present = call(module(), "vision_verify", mapOf("target" to JsonPrimitive("Configurações")))
        val absent = call(module(), "vision_verify", mapOf("target" to JsonPrimitive("Inexistente"), "expected_present" to JsonPrimitive(false)))
        assertTrue(present, present.startsWith("PASS"))
        assertTrue(absent, absent.startsWith("PASS"))
    }

    @Test fun digestSummarizesScreenWithoutWholeTree() = runTest {
        val out = call(module(), "vision_digest", emptyMap())
        assertTrue(out, out.contains("app=com.test"))
        assertTrue(out, out.contains("main_labels"))
    }
}
