package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import com.phoneuse.screen.TreeCompressor
import kotlinx.serialization.json.JsonObject

/** Targeted visual understanding tools that avoid resending a whole tree when the agent only needs evidence. */
internal class VisionIntelligenceModule(private val device: DeviceController) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "vision_find",
            "Find visible Android screen elements by text/content-description and return concise numbered evidence (state, actionability, coordinates) without dumping the whole screen.",
            obj(
                "target" to str("Visible text, label, or content description to find."),
                "max_results" to intProp("Maximum matches, 1-20 (default 8)."),
                required = listOf("target"),
            ),
        ),
        ToolSpec(
            "vision_verify",
            "Independently verify after an Android action whether a target is present or absent on the current screen. Returns PASS/FAIL with concise element evidence; use before claiming visual success.",
            obj(
                "target" to str("Visible text/label expected or forbidden."),
                "expected_present" to boolProp("True when target must exist; false when it must be absent. Default true."),
                required = listOf("target"),
            ),
        ),
        ToolSpec(
            "vision_digest",
            "Return a compact operational digest of the current Android screen: app, keyboard, counts, focused/editable/scrollable state, and main actionable labels. Cheaper than a full screen tree for orientation.",
            obj(),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        val screen = TreeCompressor.compress(device.snapshot())
        when (name) {
            "vision_find" -> ok(find(screen, args.requireStr("target"), (args.int("max_results") ?: 8).coerceIn(1, 20)))
            "vision_verify" -> {
                val target = args.requireStr("target")
                val expected = args.bool("expected_present") ?: true
                val found = find(screen, target, 5)
                val pass = found.startsWith("FOUND") == expected
                ok((if (pass) "PASS" else "FAIL") + ": expected_present=$expected target='$target'\n" + found)
            }
            "vision_digest" -> ok(digest(screen))
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "vision analysis failed")
    }

    private fun find(screen: com.phoneuse.screen.CompressedScreen, target: String, max: Int): String {
        val q = target.lowercase().trim()
        if (q.isEmpty()) return "ERROR: target is blank"
        val hits = screen.fullLabels.entries.filter { it.value.lowercase().contains(q) }.take(max)
        if (hits.isEmpty()) return "NOT_FOUND: no visible element contains '$target'."
        return "FOUND ${hits.size} match(es) for '$target':\n" + hits.joinToString("\n") { (index, label) ->
            val n = screen.elements[index]
            val state = buildList {
                if (n?.isActionable == true) add("actionable")
                if (n?.clickable == true) add("clickable")
                if (n?.editable == true) add("editable")
                if (n?.focused == true) add("focused")
                if (n?.enabled == false) add("disabled")
            }.joinToString().ifBlank { "static" }
            val point = runCatching { screen.tapPoint(index) }.getOrNull()
            "[$index] \"$label\" $state" + point?.let { " at(${it.first},${it.second})" }.orEmpty()
        }
    }

    private fun digest(screen: com.phoneuse.screen.CompressedScreen): String {
        val nodes = screen.elements.values.toList()
        val actionable = nodes.filter { it.isActionable }
        val editable = nodes.filter { it.editable }
        val scrollable = nodes.filter { it.scrollable }
        val focused = nodes.filter { it.focused }
        val labels = screen.labels.entries.filter { it.key <= 40 && it.value.isNotBlank() }.take(18)
        return buildString {
            append("app=").append(screen.packageName ?: "unknown")
            append(" size=").append(screen.displayWidth).append('x').append(screen.displayHeight)
            append(" elements=").append(nodes.size)
            append(" actionable=").append(actionable.size)
            append(" editable=").append(editable.size)
            append(" scrollable=").append(scrollable.size)
            append(" focused=").append(focused.size)
            if (screen.listContinues) append(" list_continues=true")
            append("\nmain_labels:\n")
            append(labels.joinToString("\n") { "[${it.key}] ${it.value}" }.ifBlank { "(no visible labels)" })
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    private companion object {
        private fun intProp(desc: String) = com.phoneuse.agent.prop("integer", desc)
        private fun boolProp(desc: String) = com.phoneuse.agent.prop("boolean", desc)
    }
}
