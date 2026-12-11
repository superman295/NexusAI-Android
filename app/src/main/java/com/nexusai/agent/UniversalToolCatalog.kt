package com.nexusai.agent

import com.nexusai.model.ToolSpec

enum class UniversalToolRisk { READ_ONLY, LOCAL_CHANGE, EXTERNAL_WRITE, DESTRUCTIVE, SECURITY_SENSITIVE, UNKNOWN }

enum class UniversalToolEnvironment { INTERNAL, ANDROID_UI, FILES, TERMUX, REMOTE, MCP_CONNECTOR, NETWORK_API, MODEL_PROVIDER, STUDIO, WORKFLOW, MIXED }

data class UniversalToolDescriptor(
    val name: String,
    val description: String,
    val environment: UniversalToolEnvironment,
    val risk: UniversalToolRisk,
    val permissions: List<String>,
    val dependencies: List<String>,
    val timeoutMs: Long,
    val executionPolicy: String,
    val schemaPresent: Boolean,
    val metadataSource: String,
) {
    fun render(): String = buildString {
        append("- ").append(name).append(" | env=").append(environment).append(" risk=").append(risk)
        append(" | timeoutMs=").append(timeoutMs).append(" | schema=").append(schemaPresent)
        if (permissions.isNotEmpty()) append("\n  permissions=").append(permissions.joinToString(","))
        if (dependencies.isNotEmpty()) append("\n  dependencies=").append(dependencies.joinToString(","))
        append("\n  policy=").append(executionPolicy)
        append(" | metadata=").append(metadataSource)
        if (description.isNotBlank()) append("\n  ").append(description.replace('\n', ' ').take(220))
    }
}

/** NEXUS-owned tool metadata layer. Curated entries cover high-impact tools; inference is explicitly marked instead of pretending full manifests exist. */
object UniversalToolCatalog {
    private data class Curated(
        val environment: UniversalToolEnvironment,
        val risk: UniversalToolRisk,
        val permissions: List<String> = emptyList(),
        val dependencies: List<String> = emptyList(),
        val timeoutMs: Long = 60_000,
    )

    private val curated = mapOf(
        "termux_exec" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.LOCAL_CHANGE, listOf("Termux RUN_COMMAND"), listOf("termux", "termux_bridge"), 600_000),
        "termux_run" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.LOCAL_CHANGE, listOf("Termux RUN_COMMAND"), listOf("termux", "termux_bridge"), 600_000),
        "github_repo_list" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.READ_ONLY, listOf("GitHub credential"), listOf("internet", "github_token"), 30_000),
        "github_create_pr" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.EXTERNAL_WRITE, listOf("GitHub repository write"), listOf("internet", "github_token"), 45_000),
        "devin_cloud_status" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.READ_ONLY, emptyList(), listOf("devin cloud encrypted configuration"), 10_000),
        "devin_cloud_test" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.READ_ONLY, listOf("Devin Cloud API credential"), listOf("internet"), 30_000),
        "devin_cloud_list" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.READ_ONLY, listOf("Devin Cloud ViewOrgSessions or session visibility"), listOf("internet"), 30_000),
        "devin_cloud_repos" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.READ_ONLY, listOf("Devin Cloud organization Read"), listOf("internet"), 30_000),
        "devin_cloud_get" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.READ_ONLY, listOf("Devin Cloud session visibility"), listOf("internet"), 30_000),
        "devin_cloud_messages" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.READ_ONLY, listOf("Devin Cloud session visibility"), listOf("internet"), 30_000),
        "devin_cloud_create" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.EXTERNAL_WRITE, listOf("Devin Cloud UseDevinSessions", "explicit user confirmation", "possible paid ACU usage"), listOf("internet"), 45_000),
        "devin_cloud_send" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.EXTERNAL_WRITE, listOf("Devin Cloud ManageOrgSessions or session ownership", "explicit user confirmation", "possible paid ACU usage"), listOf("internet"), 30_000),
        "devin_cloud_terminate" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.DESTRUCTIVE, listOf("Devin Cloud ManageOrgSessions or session ownership", "explicit user confirmation"), listOf("internet"), 30_000),
        "devin_cloud_disconnect" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.SECURITY_SENSITIVE, listOf("explicit user confirmation"), emptyList(), 10_000),
        "nexus_doctor" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), listOf("internet for deep checks"), 120_000),
        "nexus_doctor_fix" to Curated(UniversalToolEnvironment.ANDROID_UI, UniversalToolRisk.LOCAL_CHANGE, listOf("explicit user confirmation"), listOf("android settings or installed termux"), 15_000),
        "model_gateway_validate" to Curated(UniversalToolEnvironment.MODEL_PROVIDER, UniversalToolRisk.READ_ONLY, listOf("provider API credential"), listOf("internet"), 45_000),
        "model_gateway_configure_preset" to Curated(UniversalToolEnvironment.MODEL_PROVIDER, UniversalToolRisk.LOCAL_CHANGE, listOf("settings write"), emptyList(), 20_000),
        "agent_plan" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 5_000),
        "agent_step" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 5_000),
        "agent_record" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, emptyList(), emptyList(), 5_000),
        "agent_handoff" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 5_000),
        "subagent_start" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.LOCAL_CHANGE, listOf("configured provider quota", "optional exact approved file writes"), emptyList(), 30_000),
        "subagent_delegate_team" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.LOCAL_CHANGE, listOf("configured provider quota", "optional exact approved executor file writes"), emptyList(), 30_000),
        "subagent_list" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 5_000),
        "subagent_result" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 70_000),
        "subagent_team_result" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 70_000),
        "subagent_cancel" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, emptyList(), emptyList(), 5_000),
        "workflow_run" to Curated(UniversalToolEnvironment.WORKFLOW, UniversalToolRisk.LOCAL_CHANGE, emptyList(), listOf("workflow_store"), 30_000),
        "workflow_create" to Curated(UniversalToolEnvironment.WORKFLOW, UniversalToolRisk.LOCAL_CHANGE, emptyList(), emptyList(), 15_000),
        "ssh_worker_submit" to Curated(UniversalToolEnvironment.REMOTE, UniversalToolRisk.EXTERNAL_WRITE, listOf("configured SSH trust"), listOf("network", "ssh_server"), 30_000),
        "ssh_worker_jobs" to Curated(UniversalToolEnvironment.REMOTE, UniversalToolRisk.READ_ONLY, listOf("configured SSH trust"), listOf("network", "ssh_server"), 30_000),
        "ssh_worker_output" to Curated(UniversalToolEnvironment.REMOTE, UniversalToolRisk.READ_ONLY, listOf("configured SSH trust"), listOf("network", "ssh_server"), 30_000),
        "ssh_worker_cancel" to Curated(UniversalToolEnvironment.REMOTE, UniversalToolRisk.DESTRUCTIVE, listOf("configured SSH trust", "explicit user confirmation"), listOf("network", "ssh_server"), 30_000),
        "social_publish" to Curated(UniversalToolEnvironment.NETWORK_API, UniversalToolRisk.EXTERNAL_WRITE, listOf("social provider credential"), listOf("internet", "official social api"), 120_000),
        "studio_render" to Curated(UniversalToolEnvironment.STUDIO, UniversalToolRisk.LOCAL_CHANGE, emptyList(), listOf("ffmpeg when rendering"), 600_000),
        "runtime_exec" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.EXTERNAL_WRITE, listOf("runtime-specific execution permission"), listOf("termux, trusted SSH or GitHub token/workflow"), 600_000),
        "runtime_transfer" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.EXTERNAL_WRITE, listOf("file access", "remote trust when SSH"), listOf("termux or trusted SSH"), 180_000),
        "runtime_list" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 30_000),
        "runtime_processes" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.READ_ONLY, emptyList(), listOf("runtime process bridge or SSH network"), 35_000),
        "runtime_logs" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.READ_ONLY, emptyList(), listOf("runtime process bridge"), 15_000),
        "runtime_cancel" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.EXTERNAL_WRITE, listOf("explicit user confirmation"), listOf("runtime process bridge or SSH network"), 30_000),
        "craft_status" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux RUN_COMMAND"), listOf("termux", "craft-anything Android/NDK CLI"), 90_000),
        "craft_setup" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.SECURITY_SENSITIVE, listOf("explicit install approval"), listOf("termux", "network access", "pinned release asset"), 600_000),
        "craft_capabilities" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux RUN_COMMAND"), listOf("termux", "craft-anything Android/NDK CLI"), 120_000),
        "craft_analyze" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.SECURITY_SENSITIVE, listOf("Termux RUN_COMMAND", "explicit approval for Deep target inspection"), listOf("termux", "craft-anything Android/NDK CLI", "authorized target file"), 600_000),
        "craft_compare" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.SECURITY_SENSITIVE, listOf("Termux RUN_COMMAND", "explicit approval for Deep artifact comparison"), listOf("termux", "craft-anything Android/NDK CLI", "authorized target files"), 600_000),
        "craft_bg_analyze" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.SECURITY_SENSITIVE, listOf("Termux authenticated HTTP bridge", "explicit approval for Deep target inspection"), listOf("termux", "craft-anything Android/NDK CLI", "authorized target file"), 30_000),
        "craft_bg_compare" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.SECURITY_SENSITIVE, listOf("Termux authenticated HTTP bridge", "explicit approval for Deep artifact comparison"), listOf("termux", "craft-anything Android/NDK CLI", "authorized target files"), 30_000),
        "craft_bg_status" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux authenticated HTTP bridge"), listOf("termux", "craft-anything background process"), 30_000),
        "craft_bg_cancel" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.LOCAL_CHANGE, listOf("Termux authenticated HTTP bridge"), listOf("termux", "craft-anything background process"), 30_000),
        "craft_rebuild_backends" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux RUN_COMMAND"), listOf("termux", "craft-anything AI backend metadata"), 60_000),
        "craft_rebuild_configure" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.SECURITY_SENSITIVE, listOf("Termux authenticated HTTP bridge", "explicit credential-copy approval"), listOf("termux", "craft-anything backend store", "active provider API key"), 120_000),
        "craft_rebuild_start" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.EXTERNAL_WRITE, listOf("Termux authenticated HTTP bridge", "configured Craft rebuild backend", "explicit rebuild approval"), listOf("termux", "craft-anything rebuild workflow", "provider API usage"), 30_000),
        "craft_rebuild_status" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux RUN_COMMAND"), listOf("termux", "craft-anything rebuild manifest"), 30_000),
        "craft_mcp_discover" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux authenticated MCP proxy"), listOf("termux", "craft-anything Android/NDK CLI"), 90_000),
        "craft_mcp_call" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.SECURITY_SENSITIVE, listOf("Termux authenticated MCP proxy", "explicit approval for Deep target inspection"), listOf("termux", "craft-anything Android/NDK CLI", "authorized target"), 600_000),
        "craft_cases" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux RUN_COMMAND"), listOf("termux", "craft-anything .cany cases"), 30_000),
        "craft_artifacts" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux RUN_COMMAND"), listOf("termux", "craft-anything .cany case"), 60_000),
        "craft_evidence" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.READ_ONLY, listOf("Termux RUN_COMMAND", "explicit approval for full evidence details"), listOf("termux", "craft-anything .cany case"), 45_000),
        "file_lock_acquire" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, emptyList(), emptyList(), 30_000),
        "file_lock_release" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, emptyList(), emptyList(), 30_000),
        "file_lock_check" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 30_000),
        "file_lock_list" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 30_000),
        "nexus_code_verify" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.LOCAL_CHANGE, listOf("project terminal execution approval"), listOf("termux or configured runtime"), 600_000),
        "nexus_code_shell" to Curated(UniversalToolEnvironment.TERMUX, UniversalToolRisk.LOCAL_CHANGE, listOf("project terminal execution approval"), listOf("termux"), 600_000),
        "nexus_code_patch" to Curated(UniversalToolEnvironment.FILES, UniversalToolRisk.LOCAL_CHANGE, listOf("project file write approval"), listOf("authorized project files"), 30_000),
        "nexus_code_open" to Curated(UniversalToolEnvironment.FILES, UniversalToolRisk.LOCAL_CHANGE, emptyList(), listOf("authorized project files"), 120_000),
        "nexus_code_status" to Curated(UniversalToolEnvironment.FILES, UniversalToolRisk.READ_ONLY, emptyList(), listOf("authorized project files"), 30_000),
        "nexus_code_diff" to Curated(UniversalToolEnvironment.FILES, UniversalToolRisk.READ_ONLY, emptyList(), listOf("termux git when repository"), 30_000),
        "nexus_code_finish" to Curated(UniversalToolEnvironment.FILES, UniversalToolRisk.READ_ONLY, emptyList(), listOf("project verification evidence"), 30_000),
        "adaptive_status" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 15_000),
        "adaptive_experience_save" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, emptyList(), listOf("structured adaptive memory"), 15_000),
        "adaptive_experience_search" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), listOf("structured adaptive memory"), 15_000),
        "adaptive_experience_manage" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, listOf("explicit confirmation for deletion"), emptyList(), 15_000),
        "adaptive_experience_export_md" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), listOf("structured adaptive memory"), 15_000),
        "adaptive_experience_import_md" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.SECURITY_SENSITIVE, listOf("prompt-injection quarantine"), emptyList(), 15_000),
        "adaptive_evolution_list" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), emptyList(), 15_000),
        "adaptive_evolution_propose" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, emptyList(), listOf("validated adaptive evidence"), 15_000),
        "adaptive_evolution_decide" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.SECURITY_SENSITIVE, listOf("explicit user confirmation for approval"), emptyList(), 15_000),
        "adaptive_evolution_activate" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.SECURITY_SENSITIVE, listOf("explicit user confirmation"), emptyList(), 15_000),
        "adaptive_evolution_rollback" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, listOf("explicit user confirmation"), emptyList(), 15_000),
        "adaptive_regression_audit" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.LOCAL_CHANGE, listOf("explicit user confirmation"), listOf("measured adaptive run history"), 20_000),
        "adaptive_recovery_plan" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), listOf("adaptive error memory"), 15_000),
        "adaptive_evaluations" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), listOf("objective evaluation records"), 15_000),
        "adaptive_settings" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.SECURITY_SENSITIVE, listOf("explicit confirmation before DEEP paid-provider experimentation"), emptyList(), 15_000),
        "adaptive_experiment_start" to Curated(UniversalToolEnvironment.MIXED, UniversalToolRisk.EXTERNAL_WRITE, listOf("explicit user confirmation", "configured provider quota"), listOf("supervised probe subagents"), 30_000),
        "adaptive_experiment_status" to Curated(UniversalToolEnvironment.INTERNAL, UniversalToolRisk.READ_ONLY, emptyList(), listOf("adaptive experiment store"), 130_000),
    )

    fun descriptor(spec: ToolSpec): UniversalToolDescriptor {
        val c = curated[spec.name]
        val env = c?.environment ?: inferEnvironment(spec.name)
        val risk = c?.risk ?: inferRisk(spec.name, spec.description)
        return UniversalToolDescriptor(
            name = spec.name,
            description = spec.description,
            environment = env,
            risk = risk,
            permissions = c?.permissions ?: inferPermissions(spec.name, env),
            dependencies = c?.dependencies ?: inferDependencies(spec.name, env),
            timeoutMs = c?.timeoutMs ?: defaultTimeout(spec.name, env, risk),
            executionPolicy = policyFor(risk),
            schemaPresent = spec.parameters.isNotEmpty(),
            metadataSource = if (c != null) "curated" else "inferred conservatively from name/description",
        )
    }

    fun catalog(specs: List<ToolSpec>): List<UniversalToolDescriptor> = specs.map(::descriptor).sortedBy { it.name }

    fun render(specs: List<ToolSpec>, query: String = "", limit: Int = 80): String {
        val q = query.trim().lowercase()
        val all = catalog(specs)
        val filtered = if (q.isBlank()) all else all.filter { it.name.lowercase().contains(q) || it.description.lowercase().contains(q) || it.environment.name.lowercase().contains(q) || it.risk.name.lowercase().contains(q) }
        val shown = filtered.take(limit.coerceIn(1, 200))
        return buildString {
            append("NEXUS universal tool registry: registered=").append(all.size)
            append(" shown=").append(shown.size)
            append(" dynamic_selection=enabled\n")
            append("Risk counts: ")
            append(UniversalToolRisk.entries.joinToString(", ") { r -> "${r.name}=${all.count { it.risk == r }}" })
            append("\n")
            shown.forEach { append(it.render()).append('\n') }
            if (filtered.size > shown.size) append("… ").append(filtered.size - shown.size).append(" more; narrow the query.\n")
            append("Note: inferred metadata is conservative; owning modules still enforce their real permission gates.")
        }.trimEnd()
    }

    private fun inferEnvironment(name: String): UniversalToolEnvironment = when {
        name.startsWith("mcp_") || name.startsWith("google_") -> UniversalToolEnvironment.MCP_CONNECTOR
        name.startsWith("termux_") || name.startsWith("local_ai_") -> UniversalToolEnvironment.TERMUX
        name.startsWith("github_") || name.startsWith("social_") || name.startsWith("web_") -> UniversalToolEnvironment.NETWORK_API
        name.startsWith("ssh_") || name.startsWith("remote_") -> UniversalToolEnvironment.REMOTE
        name.startsWith("studio_") || name.startsWith("video_") || name.startsWith("audio_") -> UniversalToolEnvironment.STUDIO
        name.startsWith("workflow_") -> UniversalToolEnvironment.WORKFLOW
        name.startsWith("file_") || name.startsWith("project_") || name.startsWith("coding_") || name.startsWith("advanced_file") -> UniversalToolEnvironment.FILES
        name in setOf("click", "tap", "type", "open_app", "back", "home", "observe") || name.startsWith("device_") -> UniversalToolEnvironment.ANDROID_UI
        name.startsWith("model_") || name.startsWith("reasoning_") -> UniversalToolEnvironment.MODEL_PROVIDER
        else -> UniversalToolEnvironment.INTERNAL
    }

    private fun inferRisk(name: String, description: String): UniversalToolRisk {
        val text = "$name $description".lowercase()
        return when {
            listOf("password", "credential", "secret", "permission", "security", "payment", "purchase").any { it in text } -> UniversalToolRisk.SECURITY_SENSITIVE
            listOf("delete", "remove", "destroy", "wipe", "revoke", "cancel").any { it in text } -> UniversalToolRisk.DESTRUCTIVE
            listOf("publish", "post", "send", "commit", "push", "create_pr", "upload", "share", "message").any { it in text } -> UniversalToolRisk.EXTERNAL_WRITE
            listOf("write", "edit", "patch", "create", "configure", "install", "start", "enable", "disable", "run", "execute").any { it in text } -> UniversalToolRisk.LOCAL_CHANGE
            listOf("read", "list", "get", "status", "inspect", "diagnose", "search", "show", "catalog", "validate").any { it in text } -> UniversalToolRisk.READ_ONLY
            else -> UniversalToolRisk.UNKNOWN
        }
    }

    private fun inferPermissions(name: String, env: UniversalToolEnvironment): List<String> = when (env) {
        UniversalToolEnvironment.ANDROID_UI -> listOf("accessibility service when visual control is used")
        UniversalToolEnvironment.TERMUX -> listOf("Termux RUN_COMMAND")
        UniversalToolEnvironment.NETWORK_API -> listOf("provider credential when configured")
        UniversalToolEnvironment.REMOTE -> listOf("configured remote trust")
        UniversalToolEnvironment.FILES -> listOf("scoped/file storage access")
        else -> emptyList()
    }

    private fun inferDependencies(name: String, env: UniversalToolEnvironment): List<String> = when (env) {
        UniversalToolEnvironment.NETWORK_API, UniversalToolEnvironment.REMOTE, UniversalToolEnvironment.MCP_CONNECTOR, UniversalToolEnvironment.MODEL_PROVIDER -> listOf("internet")
        UniversalToolEnvironment.TERMUX -> listOf("termux")
        UniversalToolEnvironment.STUDIO -> listOf("media codec/runtime when rendering")
        else -> emptyList()
    }

    private fun defaultTimeout(name: String, env: UniversalToolEnvironment, risk: UniversalToolRisk): Long = when {
        env == UniversalToolEnvironment.STUDIO -> 600_000
        env == UniversalToolEnvironment.TERMUX -> 600_000
        env == UniversalToolEnvironment.WORKFLOW -> 30_000
        env == UniversalToolEnvironment.INTERNAL -> 20_000
        risk == UniversalToolRisk.EXTERNAL_WRITE -> 90_000
        else -> 60_000
    }

    private fun policyFor(risk: UniversalToolRisk): String = when (risk) {
        UniversalToolRisk.READ_ONLY -> "may run automatically; output is logged/redacted"
        UniversalToolRisk.LOCAL_CHANGE -> "runs inside NEXUS permissions; owning module/RiskGuard may require confirmation"
        UniversalToolRisk.EXTERNAL_WRITE -> "external side effect; explicit user approval or pre-approved narrow scope required"
        UniversalToolRisk.DESTRUCTIVE -> "always requires explicit user confirmation; reversible alternative preferred"
        UniversalToolRisk.SECURITY_SENSITIVE -> "protected security path; autonomous weakening is denied"
        UniversalToolRisk.UNKNOWN -> "conservative: owning module decides; unknown side effects are not presumed safe"
    }
}
