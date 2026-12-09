package com.nexusai.agent

import com.nexusai.doctor.AndroidDoctorFixer
import com.nexusai.doctor.NexusDoctor
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.JsonObject

/** Unified live diagnostics with user-readable recovery guidance and explicitly authorized guided fixes. */
internal class DoctorModule(
    private val doctor: NexusDoctor,
    private val gate: UserGate,
    private val fixer: AndroidDoctorFixer,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "nexus_doctor",
            "Run NEXUS Doctor: internet, provider authentication/models, GitHub, Termux, MCP, Android permissions, storage, background execution and internal subsystem health, with recovery actions. Deep validation performs live API checks. Guided-fix ids shown in the report can be passed to nexus_doctor_fix.",
            obj("deep" to prop("boolean", "When true, perform live provider/GitHub/MCP validation; default false for a cheap local scan.")),
        ),
        ToolSpec(
            "nexus_doctor_fix",
            "Open the official Android/Termux surface for a guided fix currently shown by nexus_doctor. This never grants permissions silently, installs apps silently or changes security settings; the user completes the action in the opened screen.",
            schema(required = listOf("fix_id"), props = mapOf("fix_id" to prop("string", "Exact guided-fix id from the latest Doctor report."))),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "nexus_doctor" -> ToolResult(doctor.run(deep = args.bool("deep") ?: false).render(), null, null, null)
            "nexus_doctor_fix" -> applyFix(args.requireStr("fix_id"))
            else -> ToolResult("ERROR: unknown tool $name", null, null, null)
        }
    } catch (e: IllegalArgumentException) {
        ToolResult("ERROR: invalid arguments: ${e.message}", null, null, null)
    } catch (e: Exception) {
        ToolResult("ERROR: " + (e.message ?: e.toString()), null, null, null)
    }

    private suspend fun applyFix(fixId: String): ToolResult {
        val report = doctor.run(deep = false)
        val plan = fixer.planFor(fixId, report)
            ?: return ToolResult("ERROR: guided fix '$fixId' is not currently applicable; run nexus_doctor again for a fresh report", null, null, null)
        val summary = "Open guided fix '${plan.title}' (${plan.id})? ${plan.summary} NEXUS will only open the official screen/page; it cannot grant the permission or complete the user-controlled step by itself."
        if (!gate.confirm(RiskCategory.CHANGE, summary)) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        return ToolResult(fixer.apply(plan), null, null, null)
    }
}
