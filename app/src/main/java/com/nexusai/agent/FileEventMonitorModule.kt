package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.persistent.FileEventMonitor
import com.nexusai.persistent.FileEventMonitorStore
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.JsonObject

/** User-confirmed local file monitors. New/changed/removed files become compact persistent events without uploading file contents. */
internal class FileEventMonitorModule(
    private val store: FileEventMonitorStore,
    private val gate: UserGate? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "file_monitor_upsert" -> {
                val path = args.requireStr("path")
                val event = args.requireStr("event").lowercase()
                val interval = args.int("interval_minutes") ?: 15
                if (gate?.confirm(RiskCategory.CHANGE, "Create/update file monitor for $path -> $event every ${interval}m. File names and change metadata may be used to wake the persistent agent; contents are not uploaded automatically.") == false) return declined()
                val saved = store.upsert(
                    FileEventMonitor(
                        id = args.str("monitor_id") ?: "fm_" + path.hashCode().toUInt().toString(16),
                        name = args.str("name") ?: event,
                        path = path,
                        event = event,
                        intervalMinutes = interval,
                        enabled = args.bool("enabled") ?: true,
                        recursive = args.bool("recursive") ?: true,
                        includeHidden = args.bool("include_hidden") ?: false,
                    ),
                )
                ok("File monitor ${saved.id} saved for ${saved.event}. First scan is a baseline; new, changed or removed files activate matching objectives.")
            }
            "file_monitor_list" -> {
                val list = store.list()
                if (list.isEmpty()) ok("No file monitors configured.")
                else ok(list.joinToString("\n\n") { m ->
                    "[${m.id}] ${if (m.enabled) "enabled" else "disabled"} ${m.name}\npath=${m.path}\nevent=${m.event} interval=${m.intervalMinutes}m recursive=${m.recursive} files=${m.fileSignatures.size} baseline=${m.baselineDone} lastError=${m.lastError.ifBlank { "-" }}"
                })
            }
            "file_monitor_delete" -> {
                val id = args.requireStr("monitor_id")
                if (gate?.confirm(RiskCategory.DELETE, "Delete file monitor '$id'?") == false) return declined()
                if (store.delete(id)) ok("Deleted file monitor $id.") else fail("Monitor not found")
            }
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "file monitor error")
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS = listOf(
            ToolSpec(
                "file_monitor_upsert",
                "Create or update a confirmed local file/directory monitor. First scan is a baseline; later new, changed or removed files record the configured persistent event. Contents are not sent automatically; the authorized agent can inspect files afterward.",
                obj(
                    "monitor_id" to str("Optional existing monitor id."),
                    "name" to str("Human-readable monitor name."),
                    "path" to str("Absolute local file or directory path readable by NEXUS/Termux storage permissions."),
                    "event" to str("Lowercase persistent event trigger, for example file.created or project.input.changed."),
                    "interval_minutes" to prop("integer", "Polling interval, minimum 15."),
                    "recursive" to prop("boolean", "Scan subdirectories."),
                    "include_hidden" to prop("boolean", "Include hidden files."),
                    "enabled" to prop("boolean", "Whether the monitor is enabled."),
                    required = listOf("path", "event"),
                ),
            ),
            ToolSpec("file_monitor_list", "List configured local file monitors, baselines, counts and errors.", obj()),
            ToolSpec("file_monitor_delete", "Delete a local file monitor after confirmation.", obj("monitor_id" to str("Monitor id."), required = listOf("monitor_id"))),
        )
    }
}
