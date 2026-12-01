package com.nexusai.multiagent

import kotlinx.serialization.Serializable

@Serializable
enum class AgentRole(val id: String, val displayName: String, val requiresUiControl: Boolean = false) {
    SUPERVISOR("supervisor", "Supervisor"),
    PROGRAMMER("programmer", "Programador"),
    RESEARCHER("researcher", "Pesquisador"),
    REVIEWER("reviewer", "Revisor"),
    TESTER("tester", "Testador"),
    EXECUTOR("executor", "Executor"),
    JAVASCRIPT_SPECIALIST("javascript_specialist", "Especialista JavaScript"),
    CPP_SPECIALIST("cpp_specialist", "Especialista C/C++"),
    ANDROID_SPECIALIST("android_specialist", "Especialista Android", requiresUiControl = true),
}

@Serializable
enum class AgentRunState {
    IDLE,
    RUNNING,
    WAITING_LOCK,
    COMPLETED,
    FAILED,
}

@Serializable
data class AgentProfile(
    val id: String,
    val role: AgentRole,
    val name: String,
    val providerOverride: String = "", // blank = inherit active app provider
    val modelOverride: String = "",    // blank = inherit active app model
    val instructions: String,
    val allowedTools: List<String> = emptyList(), // empty = all tools; otherwise prefix/exact match
    val maxTokensPerRun: Int = 60_000,
    /** Maximum tool calls accepted from the model in one specialist turn; extra calls are explicitly reported as not run. */
    val maxToolCallsPerTurn: Int = 4,
    /** USD budget for one delegated run; 0 disables budget enforcement. Provider prices change, so rates are explicit. */
    val maxCostUsd: Double = 0.0,
    /** User/provider-configured USD per 1M input tokens; 0 means this agent has no cost estimate. */
    val inputCostPerMillionUsd: Double = 0.0,
    /** User/provider-configured USD per 1M output tokens; 0 means this agent has no cost estimate. */
    val outputCostPerMillionUsd: Double = 0.0,
    val enabled: Boolean = true,
    val state: AgentRunState = AgentRunState.IDLE,
    val lastActionSummary: String = "",
    val tokensUsedTotal: Long = 0L,
)

@Serializable
data class AgentMessage(
    val id: String,
    val fromAgentId: String,
    val toAgentId: String,
    val taskTitle: String,
    val content: String,
    val timestampMs: Long = 0L,
)

@Serializable
data class AgentActivityEvent(
    val id: String,
    val agentId: String,
    val kind: String, // queued, started, tool, model, completed, failed, message, substitution, file_lock
    val title: String,
    val detail: String = "",
    val toolName: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val success: Boolean? = null,
    val timestampMs: Long = 0L,
)

@Serializable
data class MultiAgentSettings(
    val singleAgentMode: Boolean = false,
    val maxConcurrentAgents: Int = 3, // NEXUS supports one individual agent or up to three simultaneous specialists
    /** When a specialist fails, one bounded substitution attempts to continue with the preserved task/error context. */
    val autoSubstituteFailedAgents: Boolean = true,
    val profiles: List<AgentProfile> = defaultProfiles(),
) {
    companion object {
        fun defaultProfiles(): List<AgentProfile> = listOf(
            AgentProfile(
                id = "supervisor",
                role = AgentRole.SUPERVISOR,
                name = "Supervisor",
                instructions = "Interpret complex objectives, break work into steps, delegate to specialist agents, prevent loops, and synthesize final verified reports.",
                allowedTools = listOf("project_", "coding_", "agent_", "scoped_memory_", "bg_"),
            ),
            AgentProfile(
                id = "programmer",
                role = AgentRole.PROGRAMMER,
                name = "Programador",
                instructions = "Read, create, edit, and patch source code cleanly across Android, Python, JS/TS, Kotlin, Java, C++, Web, and Minecraft Bedrock projects.",
                allowedTools = listOf("read_", "write_", "edit_", "multi_edit", "grep_", "find_symbols", "diff_", "apply_patch", "validate_syntax", "analyze_project", "backup_", "restore_", "bedrock_", "coding_"),
            ),
            AgentProfile(
                id = "researcher",
                role = AgentRole.RESEARCHER,
                name = "Pesquisador",
                instructions = "Search repositories, codebases, web documentation, and scoped memory to produce concise factual context without wasting tokens.",
                allowedTools = listOf("read_", "grep_", "find_symbols", "analyze_project", "scoped_memory_", "github_get_file", "github_list_repos", "github_issues", "web_"),
            ),
            AgentProfile(
                id = "reviewer",
                role = AgentRole.REVIEWER,
                name = "Revisor",
                instructions = "Review diffs, architecture, security, credential hygiene, and edge cases; report concrete issues with file and line references.",
                allowedTools = listOf("read_", "diff_", "grep_", "find_symbols", "validate_syntax", "github_compare", "scoped_memory_"),
            ),
            AgentProfile(
                id = "tester",
                role = AgentRole.TESTER,
                name = "Testador",
                instructions = "Run unit tests, builds, linters, and GitHub Actions verification; never declare success without passing exit codes.",
                allowedTools = listOf("termux_", "coding_verify_", "coding_check_", "github_actions_", "read_", "validate_syntax"),
            ),
            AgentProfile(
                id = "executor",
                role = AgentRole.EXECUTOR,
                name = "Executor",
                instructions = "Execute Termux commands, manage background processes, invoke MCP servers, and operate GitHub workflows safely.",
                allowedTools = listOf("termux_", "ssh_", "mcp__", "github_", "zip_", "unzip_", "bg_"),
            ),
            AgentProfile(
                id = "javascript_specialist",
                role = AgentRole.JAVASCRIPT_SPECIALIST,
                name = "Especialista JavaScript",
                instructions = "Implement and debug JavaScript/TypeScript/Node.js projects conservatively. Inspect package.json and existing scripts before inventing commands. Prefer node --check, npm test, npm run build and ESLint only when configured; report exact exit codes and do not invent undocumented APIs.",
                allowedTools = listOf("read_", "write_", "edit_", "multi_edit", "grep_", "find_symbols", "diff_", "apply_patch", "validate_syntax", "analyze_project", "dev_", "termux_", "coding_verify_", "coding_check_"),
            ),
            AgentProfile(
                id = "cpp_specialist",
                role = AgentRole.CPP_SPECIALIST,
                name = "Especialista C/C++",
                instructions = "Implement and debug C/C++/CMake/ARM64 native code conservatively. Inspect CMakeLists, compiler output, ABI, symbols and crash evidence before changing code. Never invent LeviLauncher or Preloader SDK symbols; use only verified local documentation/source evidence.",
                allowedTools = listOf("read_", "write_", "edit_", "multi_edit", "grep_", "find_symbols", "diff_", "apply_patch", "validate_syntax", "analyze_project", "dev_", "termux_", "coding_verify_", "coding_check_"),
            ),
        )
    }
}
