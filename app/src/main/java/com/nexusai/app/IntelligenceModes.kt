package com.nexusai.app

/** Real single-model intelligence modes. Every mode changes instructions, execution budget and/or provider parameters. */
data class ModeResolution(
    val requested: OperationMode,
    val effective: OperationMode,
    val inferred: Boolean,
)

data class ModePolicy(
    val instructions: String,
    val effort: ReasoningEffort?,
    val fast: Boolean?,
    val webSearch: Boolean?,
    val maxSteps: Int,
    val disabledFeatureGroups: Set<String>,
    val toolQueryHints: String,
)

object IntelligenceModes {
    fun resolve(requested: OperationMode, userText: String): ModeResolution {
        return if (requested == OperationMode.AUTO) {
            ModeResolution(requested, infer(userText), inferred = true)
        } else {
            ModeResolution(requested, requested, inferred = false)
        }
    }

    /** Deterministic local selection; cheap, private and available before the first model call. */
    fun infer(text: String): OperationMode {
        val q = text.lowercase()
        if (q.isBlank()) return OperationMode.NORMAL
        val programming = Regex("código|code|program|javascript|typescript|node\\.?js|npm|\\bc\\+\\+\\b|\\bcpp\\b|\\bclang\\b|cmake|android ndk|\\babi\\b|\\.so\\b|kotlin|java\\b|python|github|git\\b|bug|erro de compilação|compile|compilar|build|teste|test|minecraft|bedrock|levi|preloader|arquivo|projeto|implemente|corrija").containsMatchIn(q)
        val expert = Regex("expert|arquitet|refator|otimiz|crash|tombstone|símbol|symbols|dependênc|ndk|arm64|levi|preloader|cmake").containsMatchIn(q)
        if (expert) return OperationMode.PROGRAMMER_EXPERT
        if (programming) return OperationMode.PROGRAMMER
        if (Regex("pesquis|research|investig|compare|documentação|documentation|fontes|sources|notícias|news|analise.*web").containsMatchIn(q)) return OperationMode.RESEARCH
        if (Regex("segundo plano|background|agende|agendamento|automatize|automação|monitor|monitore|continuamente|persistent").containsMatchIn(q)) return OperationMode.AUTOMATION
        if (Regex("raciocine|raciocínio|passo a passo|planeje|planejamento|analise profundamente|complex|difícil|arquiteture|prove|verifique profundamente").containsMatchIn(q)) return OperationMode.ADVANCED_REASONING
        if (Regex("rápido|rapidinho|depressa|resuma curto|só responda|baixa latência").containsMatchIn(q)) return OperationMode.FAST
        return OperationMode.NORMAL
    }

    fun policy(mode: OperationMode): ModePolicy = when (mode) {
        OperationMode.NORMAL -> ModePolicy(
            "Operational mode NORMAL: answer as a capable single-model assistant, balancing speed, cost and verification proportionally to the task.",
            effort = null, fast = null, webSearch = null, maxSteps = 140,
            disabledFeatureGroups = emptySet(), toolQueryHints = "",
        )
        OperationMode.FAST -> ModePolicy(
            "Operational mode FAST: minimize latency and cost. Prefer direct answers, few or no tools, compact output and early stopping. Use tools only when essential to correctness.",
            effort = ReasoningEffort.LOW, fast = true, webSearch = false, maxSteps = 45,
            disabledFeatureGroups = setOf("benchmark", "browser", "vision", "local_ai"), toolQueryHints = "fast simple low-cost",
        )
        OperationMode.ADVANCED_REASONING -> ModePolicy(
            "Operational mode ADVANCED REASONING: plan before acting, decompose complex work yourself, critique intermediate decisions, verify important claims independently, revise after errors and explain confidence/limitations. Do not use or mention multiple agents.",
            effort = ReasoningEffort.HIGH, fast = false, webSearch = true, maxSteps = 230,
            disabledFeatureGroups = emptySet(), toolQueryHints = "analysis memory documentation verification",
        )
        OperationMode.PROGRAMMER -> ModePolicy(
            "Operational mode PROGRAMMER: inspect the project before editing, plan implementation, edit real files, use selective code indexing/retrieval, run available syntax checks/tests/builds, analyze exact errors and iterate within limits. Report only verified outcomes.",
            effort = ReasoningEffort.MEDIUM, fast = false, webSearch = null, maxSteps = 230,
            disabledFeatureGroups = setOf("device", "communication", "media_location"), toolQueryHints = "programming files projects git termux javascript typescript cpp cmake tests symbols diff patch",
        )
        OperationMode.PROGRAMMER_EXPERT -> ModePolicy(
            "Operational mode PROGRAMMER EXPERT: perform architecture-aware autonomous development as one model. First inspect architecture/dependencies/symbols and existing build configuration; retrieve documentation on demand; plan; implement minimal robust patches; compile/test; investigate exact compiler/test/crash evidence; correct yourself; never invent APIs, symbols, commands or LeviLauncher/Preloader contracts.",
            effort = ReasoningEffort.HIGH, fast = false, webSearch = true, maxSteps = 310,
            disabledFeatureGroups = setOf("device", "communication", "media_location"), toolQueryHints = "developer architecture documentation javascript typescript node npm eslint cpp clang cmake ndk arm64 native symbols crash minecraft bedrock levilauncher git diff tests",
        )
        OperationMode.RESEARCH -> ModePolicy(
            "Operational mode RESEARCH: investigate systematically, retrieve documentation/memory/files selectively, use web or connectors only when useful, compare evidence, separate verified facts from inference and cite sources or exact local evidence.",
            effort = ReasoningEffort.MEDIUM, fast = false, webSearch = true, maxSteps = 190,
            disabledFeatureGroups = setOf("device", "communication"), toolQueryHints = "research web documentation memory files evidence sources",
        )
        OperationMode.AUTOMATION -> ModePolicy(
            "Operational mode AUTOMATION: design durable headless execution. Prefer persistent background tasks, checkpoints, logs, notifications, pause/cancel/recovery and explicit verification. Never promise uninterrupted execution when Android may delay or stop background work.",
            effort = ReasoningEffort.MEDIUM, fast = false, webSearch = null, maxSteps = 280,
            disabledFeatureGroups = setOf("device", "communication", "media_location"), toolQueryHints = "background automation schedule persistent checkpoints termux files notifications",
        )
        OperationMode.CUSTOM -> ModePolicy(
            "Operational mode CUSTOM: respect the user's manually selected model, effort, helper, web-search, feature switches and budget. Do not infer a different mode.",
            effort = null, fast = null, webSearch = null, maxSteps = 150,
            disabledFeatureGroups = emptySet(), toolQueryHints = "",
        )
        OperationMode.AUTO -> error("AUTO must be resolved before requesting a policy")
    }
}
