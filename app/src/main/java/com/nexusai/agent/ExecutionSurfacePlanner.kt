package com.nexusai.agent

/** Deterministic Computer Use routing evidence: choose the least risky capable execution surface before acting. */
object ExecutionSurfacePlanner {
    data class Input(
        val goal: String,
        val preferOfficialApi: Boolean = true,
        val needsVisual: Boolean = false,
        val longRunning: Boolean = false,
        val recurring: Boolean = false,
        val distributed: Boolean = false,
    )

    fun plan(input: Input): String {
        val goal = input.goal.lowercase()
        val ranked = mutableListOf<Pair<Int, String>>()
        fun add(score: Int, text: String) { ranked += score to text }

        val apiLike = listOf("github", "gmail", "drive", "youtube", "instagram", "facebook", "telegram", "whatsapp", "tiktok", "api", "mcp").any { it in goal }
        val shellLike = listOf("build", "compile", "test", "ffmpeg", "python", "node", "git ", "arquivo", "file", "termux", "shell").any { it in goal }
        val webLike = listOf("browser", "site", "web", "login", "página", "page", "formulário", "form").any { it in goal }

        if (input.recurring) add(100, "workflow_create/workflow_run — durable schedule/event automation with checkpointed evidence")
        if (input.longRunning) add(95, "bg_task_enqueue — durable background task with checkpoints, cancellation and recovery")
        if (input.distributed) add(90, "ssh_worker_submit/jobs/output/result/cancel — persistent remote worker lifecycle for compatible shell jobs after SSH trust/setup")
        if (input.preferOfficialApi && apiLike) add(88, "official API/MCP connector tool — highest fidelity and lowest UI fragility when credentials/scopes exist")
        if (shellLike) add(78, "termux_exec — local shell/build/media pipeline with explicit risk confirmation")
        if (webLike) add(68, "browser_* — isolated WebView DOM interaction for web pages without an official API")
        if (input.needsVisual) add(60, "vision/accessibility/device-control tools — last resort for real app UI, screen-state dependent and user supervised")
        add(20, "direct reasoning/answer — use no execution surface when the request is only analysis or writing")

        val ordered = ranked.sortedByDescending { it.first }.distinctBy { it.second.substringBefore('—').trim() }
        return buildString {
            append("Computer Use execution route (least risky capable surface first):\n")
            ordered.take(4).forEachIndexed { index, (score, text) -> append(index + 1).append(". [score ").append(score).append("] ").append(text).append('\n') }
            append("Rules: prefer official APIs over UI automation; use visual interaction only when APIs/browser/terminal cannot complete the task; never bypass provider or Android restrictions.")
        }.trimEnd()
    }
}
