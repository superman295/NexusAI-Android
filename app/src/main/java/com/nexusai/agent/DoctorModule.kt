package com.nexusai.agent

import com.nexusai.doctor.NexusDoctor
import com.nexusai.model.ToolSpec
import kotlinx.serialization.json.JsonObject

/** Unified live diagnostics with user-readable recovery guidance. */
internal class DoctorModule(private val doctor: NexusDoctor) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "nexus_doctor",
            "Run NEXUS Doctor: internet, provider authentication/models, GitHub, Termux, MCP, Android permissions, storage, background execution and internal subsystem health, with recovery actions. Deep validation performs live API checks.",
            obj("deep" to prop("boolean", "When true, perform live provider/GitHub/MCP validation; default false for a cheap local scan.")),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "nexus_doctor" -> ToolResult(doctor.run(deep = args.bool("deep") ?: false).render(), null, null, null)
            else -> ToolResult("ERROR: unknown tool $name", null, null, null)
        }
    } catch (e: Exception) {
        ToolResult("ERROR: " + (e.message ?: e.toString()), null, null, null)
    }
}
