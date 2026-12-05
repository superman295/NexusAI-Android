package com.nexusai.selfawareness

import com.nexusai.autonomy.AutonomyController
import com.nexusai.autonomy.AutonomyLevel
import com.nexusai.background.BackgroundTaskStore
import com.nexusai.persistent.PersistentAgentStore
import com.nexusai.plugins.PluginStore
import com.nexusai.remote.RemoteServerStore
import com.nexusai.security.AuditLogStore
import com.nexusai.skills.AgentSkillStore
import com.nexusai.termux.TermuxCommandBridge
import kotlinx.serialization.Serializable

@Serializable
data class ServiceHealthItem(
    val id: String,
    val name: String,
    val status: String, // OK, DEGRADED, NOT_CONFIGURED, BLOCKED
    val detail: String,
)

@Serializable
data class SelfDiagnosticReport(
    val appVersion: String,
    val applicationId: String,
    val autonomyLevel: String,
    val killSwitchActive: Boolean,
    val services: List<ServiceHealthItem>,
    val activePlugins: Int,
    val activeSkills: Int,
    val persistentObjectives: Int,
    val backgroundTasks: Int,
    val remoteServers: Int,
    val recentErrors: List<String>,
)

/**
 * Nexus Self-Awareness Engine: gives any connected model (API, official account client, or local AI)
 * direct structured visibility into Nexus AI's architecture, capabilities, tools, permissions,
 * live service health, limitations, and authorized non-UI configuration actions.
 */
class NexusSelfAwarenessEngine(
    private val appVersion: String = "5.0.0",
    private val applicationId: String = "com.nexusai.android",
    private val pluginStore: PluginStore,
    private val skillStore: AgentSkillStore,
    private val persistentStore: PersistentAgentStore,
    private val backgroundStore: BackgroundTaskStore,
    private val remoteStore: RemoteServerStore,
    private val auditStore: AuditLogStore,
    private val autonomy: AutonomyController,
    private val termuxBridge: TermuxCommandBridge? = null,
    private val hasGitHubToken: suspend () -> Boolean = { false },
    private val settingWriter: (suspend (key: String, value: String) -> String)? = null,
) {
    /** Compact architectural self-model injected into system instructions or returned on demand. */
    fun architectureOverview(): String = buildString {
        append("NEXUS AI $appVersion ($applicationId) — Self-Evolving Autonomous Agent\n")
        append("Architecture: Single main agent with modular tool registry, dynamic tool search, universal provider compatibility (API / official account clients / local OpenAI-compatible servers), persistent objectives, proactive event monitors, dynamic non-APK evolution with rollback, and native GitHub CI updates.\n")
        append("Core Subsystems:\n")
        append("- Self-Awareness: nexus_self_inspect, nexus_self_diagnose, nexus_self_configure, nexus_self_capabilities\n")
        append("- Self-Evolution (no APK rebuild + rollback): evolution_create_extension, evolution_test_extension, evolution_rollback, evolution_list, evolution_native_update\n")
        append("- Autonomy & Operational Learning: autonomy_status, autonomy_set_level, autonomy_grant_category, autonomy_kill_switch, operational_learn, operational_recall\n")
        append("- Smart Setup & Execution: smart_setup_check, smart_setup_install, termux_exec, remote_ssh_exec, github_*\n")
        append("- Proactive Events & Persistence: persistent_objective_*, file_monitor_*, external_monitor_*, bg_*, webhook_*\n")
        append("- Official Social/Commercial Connectors & Creative Studio: social_*, studio_generate_image, studio_produce_video, studio_generate_subtitles, studio_list_assets, studio_research_references, studio_storyboard_from_script, studio_scene_generate_clip\n")
        append("Hard Security & Android Boundaries:\n")
        append("- Headless by design (no AccessibilityService visual screen automation on locked screen).\n")
        append("- Cannot grant itself Android protected runtime permissions; must request user action.\n")
        append("- Security core files (auth, keystore, security guards, autonomy policies, manifest permissions) are immutable to autonomous self-modification.\n")
        append("- External publishing, messages, financial transactions, and APK installation require explicit user authorization unless covered by a pre-approved permanent category grant.\n")
    }

    suspend fun diagnoseAll(): SelfDiagnosticReport {
        val services = mutableListOf<ServiceHealthItem>()

        val bridge = termuxBridge
        val termuxHealth = if (bridge == null) {
            ServiceHealthItem("termux", "Termux Bridge", "NOT_CONFIGURED", "Termux bridge unavailable in this runtime")
        } else {
            val st = runCatching { bridge.status() }.getOrNull()
            when {
                st == null -> ServiceHealthItem("termux", "Termux Bridge", "DEGRADED", "Status probe failed")
                st.httpBridgeReachable -> ServiceHealthItem("termux", "Termux Bridge", "OK", "Loopback HTTP bridge reachable")
                st.termuxInstalled && st.runCommandPermissionGranted -> ServiceHealthItem("termux", "Termux Bridge", "OK", "Termux RUN_COMMAND ready")
                st.termuxInstalled -> ServiceHealthItem("termux", "Termux Bridge", "BLOCKED", "Termux installed but RUN_COMMAND permission or allow-external-apps needed")
                else -> ServiceHealthItem("termux", "Termux Bridge", "NOT_CONFIGURED", "Termux not installed")
            }
        }
        services += termuxHealth

        val ghReady = runCatching { hasGitHubToken() }.getOrDefault(false)
        services += ServiceHealthItem(
            "github",
            "GitHub API",
            if (ghReady) "OK" else "NOT_CONFIGURED",
            if (ghReady) "GitHub token configured in secure storage" else "No GitHub token stored yet",
        )

        val plugins = runCatching { pluginStore.load() }.getOrDefault(emptyList())
        val skills = runCatching { skillStore.load() }.getOrDefault(emptyList())
        val objectives = runCatching { persistentStore.load() }.getOrDefault(emptyList())
        val bgTasks = runCatching { backgroundStore.load() }.getOrDefault(emptyList())
        val remotes = runCatching { remoteStore.load() }.getOrDefault(emptyList())
        val recentErrors = runCatching {
            auditStore.load().filter { !it.allowed || it.detail.contains("ERROR", ignoreCase = true) }
                .takeLast(8)
                .map { "${it.category}/${it.action}: ${it.detail.take(120)}" }
        }.getOrDefault(emptyList())

        services += ServiceHealthItem(
            "remote_servers",
            "Remote SSH / Workers",
            if (remotes.isNotEmpty()) "OK" else "NOT_CONFIGURED",
            "${remotes.size} remote host(s) configured",
        )
        services += ServiceHealthItem(
            "autonomy",
            "Autonomy & Kill-Switch",
            if (autonomy.isKillSwitchActive()) "BLOCKED" else "OK",
            "level=${autonomy.config().level.name}, kill_switch=${autonomy.isKillSwitchActive()}, grants=${autonomy.config().permanentGrants.size}",
        )

        return SelfDiagnosticReport(
            appVersion = appVersion,
            applicationId = applicationId,
            autonomyLevel = autonomy.config().level.name,
            killSwitchActive = autonomy.isKillSwitchActive(),
            services = services,
            activePlugins = plugins.count { it.enabled },
            activeSkills = skills.count { it.enabled },
            persistentObjectives = objectives.size,
            backgroundTasks = bgTasks.size,
            remoteServers = remotes.size,
            recentErrors = recentErrors,
        )
    }

    /**
     * Configures authorized Nexus features directly without UI navigation.
     * Hard-blocks security core weakening or Android permission self-granting.
     */
    suspend fun configureFeature(key: String, value: String): String {
        val normKey = key.trim().lowercase()
        val forbidden = listOf("permission", "keystore", "security_guard", "allow_unrestricted", "bypass", "disable_audit")
        if (forbidden.any { it in normKey }) {
            auditStore.record("self_awareness", "configure_blocked", "Blocked attempt to modify protected setting: $key", allowed = false)
            return "DENIED: '$key' is protected by the Nexus security core and cannot be modified autonomously."
        }

        val outcome = when {
            normKey == "autonomy_level" -> {
                val lvl = runCatching { AutonomyLevel.valueOf(value.trim().uppercase()) }.getOrNull()
                    ?: return "ERROR: invalid autonomy_level '$value' (use MANUAL, SUPERVISED, AUTONOMOUS, or PROACTIVE)"
                autonomy.setLevel(lvl)
                "Updated autonomy_level=${lvl.name}"
            }
            normKey == "kill_switch" -> {
                val on = value.trim().lowercase() in setOf("true", "1", "on", "yes")
                autonomy.setKillSwitch(on, "Configured via nexus_self_configure")
                "Set kill_switch=$on"
            }
            normKey.startsWith("plugin:") -> {
                val pluginId = normKey.removePrefix("plugin:")
                val enable = value.trim().lowercase() in setOf("true", "1", "on", "enable", "enabled")
                val updated = pluginStore.setEnabled(pluginId, enable)
                if (updated) "Plugin '$pluginId' enabled=$enable" else "ERROR: plugin '$pluginId' not found"
            }
            normKey.startsWith("skill:") -> {
                val skillId = normKey.removePrefix("skill:")
                val enable = value.trim().lowercase() in setOf("true", "1", "on", "enable", "enabled")
                val updated = skillStore.setEnabled(skillId, enable)
                if (updated) "Skill '$skillId' enabled=$enable" else "ERROR: skill '$skillId' not found"
            }
            settingWriter != null -> settingWriter.invoke(normKey, value.trim())
            else -> "ERROR: unknown configurable key '$key'"
        }
        auditStore.record("self_awareness", "configure", "$normKey=$value -> $outcome", allowed = !outcome.startsWith("ERROR") && !outcome.startsWith("DENIED"))
        return outcome
    }

    /** Compact prompt guidance so ANY connected model knows Nexus self-awareness & evolution rules. */
    fun buildPromptSummary(): String {
        val cfg = autonomy.config()
        return buildString {
            append("NEXUS AI $appVersion Self-Evolving Agent Contract:\n")
            append("- Active autonomy level: ${cfg.level.name} (kill_switch=${cfg.killSwitchActive}).\n")
            append("- You can inspect your own architecture, tools, plugins, skills, services, and errors via nexus_self_inspect / nexus_self_diagnose and adjust authorized features via nexus_self_configure without UI navigation.\n")
            append("- When you lack a reusable capability, create, test, and version a dynamic extension via evolution_create_extension (no APK rebuild needed) with rollback support via evolution_rollback.\n")
            append("- Only propose native Kotlin/Android changes via evolution_native_update when dynamic extensions cannot solve the requirement; never modify protected security core files.\n")
            append("- Before installing tools, run smart_setup_check to verify Android ARM64 compatibility; route incompatible tooling to remote SSH/worker.\n")
            append("- Record verified operational fixes/procedures with operational_learn (operational memory, not model weight training).\n")
            append("- Never publish externally, send messages, execute transactions, or bypass Android permissions without explicit user authorization.\n")
        }
    }
}
