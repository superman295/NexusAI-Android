package com.nexusai.agent

import com.nexusai.app.SubagentCenter
import com.nexusai.app.SubagentStatus
import com.nexusai.background.BackgroundTaskStatus
import com.nexusai.background.BackgroundTaskStore
import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.model.ToolSpec
import com.nexusai.projects.ProjectWorkspaceStore
import com.nexusai.workflow.WorkflowStore
import kotlinx.serialization.json.JsonObject

/** Integrated operational workspace: projects, durable tasks, workflows, subagents and scoped memory in one resumable view. */
internal class WorkspaceModule(
    private val projects: ProjectWorkspaceStore,
    private val backgroundTasks: BackgroundTaskStore,
    private val workflows: WorkflowStore,
    private val subagents: SubagentCenter,
    private val memory: ScopedMemoryStore,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "workspace_status" -> ok(status())
            "workspace_resume_context" -> ok(resumeContext(args.requireStr("project_id")))
            "computer_use_route" -> ok(ExecutionSurfacePlanner.plan(ExecutionSurfacePlanner.Input(
                goal = args.requireStr("goal"),
                preferOfficialApi = args.bool("prefer_official_api") ?: true,
                needsVisual = args.bool("needs_visual") ?: false,
                longRunning = args.bool("long_running") ?: false,
                recurring = args.bool("recurring") ?: false,
                distributed = args.bool("distributed") ?: false,
            )))
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: e.toString())
    }

    private suspend fun status(): String {
        val projectList = projects.load()
        val tasks = backgroundTasks.load()
        val workflowList = workflows.load()
        val workflowRuns = workflows.history()
        val subagentList = subagents.list()
        val activeTasks = tasks.filter { it.status in setOf(BackgroundTaskStatus.QUEUED, BackgroundTaskStatus.RUNNING, BackgroundTaskStatus.WAITING_NETWORK, BackgroundTaskStatus.WAITING_SCREEN_UNLOCK) }
        return buildString {
            append("NEXUS Workspace status\n")
            append("projects=${projectList.size}; background active=${activeTasks.size}; workflows=${workflowList.count { it.enabled }}/${workflowList.size} enabled; subagents active=").append(subagents.activeOrQueued()).append('\n')
            append("Projects:\n")
            if (projectList.isEmpty()) append("- none\n") else projectList.take(6).forEach { p ->
                val openTasks = p.tasks.count { it.status != "completed" }
                append("- [").append(p.id).append("] ").append(p.name).append(" type=").append(p.type).append(" tasksOpen=").append(openTasks)
                    .append(" checkpoints=").append(p.checkpoints.size).append(" modified=").append(p.updatedAtMs).append('\n')
            }
            append("Background tasks:\n")
            if (activeTasks.isEmpty()) append("- none active\n") else activeTasks.take(8).forEach { t ->
                append("- [").append(t.id).append("] ").append(t.status).append(" p").append(t.priority).append(": ").append(t.title)
                t.progressPercent?.let { append(" progress=").append(it).append('%') }
                if (t.checkpoints.isNotEmpty()) append(" checkpoints=").append(t.checkpoints.size)
                append('\n')
            }
            append("Workflows:\n")
            if (workflowList.isEmpty()) append("- none\n") else workflowList.take(6).forEach { w ->
                append("- [").append(w.id).append("] ").append(w.name).append(' ').append(w.trigger).append(" enabled=").append(w.enabled).append(" last=").append(w.lastRunStatus.ifBlank { "-" }).append('\n')
            }
            val lastRun = workflowRuns.firstOrNull()
            if (lastRun != null) append("last workflow run: ").append(lastRun.workflowId).append(' ').append(lastRun.status).append(" steps=").append(lastRun.stepResults.size).append('\n')
            append("Subagents:\n")
            if (subagentList.isEmpty()) append("- none") else subagentList.take(5).forEach { s ->
                append("- [").append(s.id).append("] ").append(s.role).append(' ').append(s.status).append(" tokens=").append(s.inputTokens + s.outputTokens).append('\n')
            }
        }.trimEnd()
    }

    private suspend fun resumeContext(projectId: String): String {
        val p = projects.get(projectId) ?: return "ERROR: project not found: $projectId"
        val memories = memory.retrieveRelevant(p.name + " " + p.description + " " + p.type, scope = null, scopeId = projectId, maxResults = 5, maxChars = 1_800)
        val tasks = backgroundTasks.load().filter { it.projectId == projectId && it.status != BackgroundTaskStatus.COMPLETED }.take(5)
        return buildString {
            append("Resume context for project [").append(p.id).append("] ").append(p.name).append('\n')
            append("dir=").append(p.localDir).append(" type=").append(p.type).append(" languages=").append(p.languages.joinToString(",")).append('\n')
            append("build=").append(p.buildConfig.buildCommand.ifBlank { "-" }).append(" test=").append(p.buildConfig.testCommand.ifBlank { "-" }).append('\n')
            append("open project tasks:\n")
            val open = p.tasks.filter { it.status != "completed" }
            if (open.isEmpty()) append("- none\n") else open.take(8).forEach { append("- ").append(it.id).append(' ').append(it.status).append(": ").append(it.title).append('\n') }
            append("latest checkpoints:\n")
            if (p.checkpoints.isEmpty()) append("- none\n") else p.checkpoints.takeLast(4).reversed().forEach { append("- ").append(it.label).append(": ").append(it.summary.take(240)).append('\n') }
            append("recent modifications:\n")
            if (p.modifications.isEmpty()) append("- none\n") else p.modifications.takeLast(6).reversed().forEach { append("- ").append(it.action).append(' ').append(it.path).append(" — ").append(it.summary.take(140)).append('\n') }
            append("associated background tasks:\n")
            if (tasks.isEmpty()) append("- none\n") else tasks.forEach { t ->
                append("- [").append(t.id).append("] ").append(t.status).append(": ").append(t.title)
                t.checkpoints.lastOrNull()?.let { append(" | latest checkpoint: ").append(it.summary.take(180)) }
                append('\n')
            }
            append("relevant durable memory:\n")
            if (memories.isEmpty()) append("- none") else memories.forEach { append("- [").append(it.id).append("] ").append(it.title).append(": ").append(it.content.take(320).replace('\n', ' ')).append('\n') }
        }.trimEnd()
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        val SPECS = listOf(
            ToolSpec("workspace_status", "Show the integrated operational workspace: projects, durable background checkpoints, workflow health, active subagents and execution state.", obj()),
            ToolSpec("workspace_resume_context", "Build a compact resumable context for one project from persistent tasks, checkpoints, modifications, background jobs and scoped memory.", obj("project_id" to str("Project id."), required = listOf("project_id"))),
            ToolSpec("computer_use_route", "Choose the least risky capable execution surface before acting: official API/MCP, Termux, SSH worker, isolated browser, visual accessibility, background task or workflow. Returns evidence and exact tool family; it does not execute by itself.", obj("goal" to str("Task goal to route."), "prefer_official_api" to prop("boolean", "Prefer official provider APIs when available."), "needs_visual" to prop("boolean", "Whether visual app interaction appears necessary."), "long_running" to prop("boolean", "Whether this is long-running."), "recurring" to prop("boolean", "Whether this repeats or reacts to events."), "distributed" to prop("boolean", "Whether remote execution is useful."), required = listOf("goal"))),
        )
    }
}
