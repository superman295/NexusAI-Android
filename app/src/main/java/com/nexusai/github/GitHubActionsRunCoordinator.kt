package com.nexusai.github

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import java.time.Instant

/** Observed result of a real GitHub Actions workflow run. [timedOut] means NEXUS stopped waiting; it does not mean the run failed. */
data class GitHubActionsRunObservation(
    val runId: Long,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String,
    val timedOut: Boolean,
    val jobs: String,
    val artifacts: List<GitHubArtifact>,
) {
    fun render(): String = buildString {
        if (runId <= 0) {
            append("No matching workflow run appeared before the wait timeout. status=not_found")
            return@buildString
        }
        append("run=").append(runId)
            .append(" status=").append(status)
            .append(" conclusion=").append(conclusion ?: "-")
            .append(" timedOut=").append(timedOut)
            .append('\n')
            .append(htmlUrl).append('\n')
        if (jobs.isNotBlank()) append("jobs:\n").append(jobs).append('\n')
        if (artifacts.isNotEmpty()) {
            append("artifacts:\n")
            artifacts.forEach { append("artifact=").append(it.id).append(" name=").append(it.name).append(" bytes=").append(it.sizeInBytes).append(" expired=").append(it.expired).append('\n') }
        }
        if (timedOut) append("NEXUS stopped waiting; the remote run may still be active. Use github_actions_wait with this run_id, or cancel it explicitly if appropriate.")
    }.trimEnd()
}

/**
 * Coordinates workflow_dispatch -> workflow-specific run discovery -> completion observation using only official APIs.
 * GitHub does not return a run id from dispatch, so discovery is necessarily the newest run for that workflow+branch
 * created after the dispatch; concurrent manual dispatches of the same workflow/branch remain a documented ambiguity.
 */
class GitHubActionsRunCoordinator(
    private val client: GitHubClient,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val sleepMs: suspend (Long) -> Unit = { delay(it) },
    private val pollMs: Long = 2_500,
) {
    suspend fun dispatchAndWait(
        owner: String,
        repo: String,
        workflowFile: String,
        ref: String,
        inputs: JsonObject?,
        waitSeconds: Int,
    ): GitHubActionsRunObservation {
        val waitMs = waitSeconds.coerceIn(5, 1_800) * 1_000L
        val startedEpochSeconds = nowMs() / 1_000
        client.triggerWorkflow(owner, repo, workflowFile, ref, inputs)
        val deadline = nowMs() + waitMs
        while (true) {
            val candidates = client.listWorkflowRunsForWorkflow(owner, repo, workflowFile, ref, perPage = 10)
                .filter { it.event == "workflow_dispatch" && it.createdAtEpochSeconds() >= startedEpochSeconds - 2 }
                .sortedByDescending { it.createdAtEpochSeconds() }
            val newest = candidates.firstOrNull()
            if (newest != null) return waitForRun(owner, repo, newest.id, deadlineMs = deadline)
            if (nowMs() >= deadline) return GitHubActionsRunObservation(0, "not_found", null, "", timedOut = true, jobs = "", artifacts = emptyList())
            sleepMs(pollMs)
        }
    }

    suspend fun waitForRun(owner: String, repo: String, runId: Long, waitSeconds: Int = 600): GitHubActionsRunObservation =
        waitForRun(owner, repo, runId, nowMs() + waitSeconds.coerceIn(5, 1_800) * 1_000L)

    private suspend fun waitForRun(owner: String, repo: String, runId: Long, deadlineMs: Long): GitHubActionsRunObservation {
        while (true) {
            val run = client.getWorkflowRun(owner, repo, runId)
            if (run.status.equals("completed", ignoreCase = true)) return observe(owner, repo, run, timedOut = false)
            if (nowMs() >= deadlineMs) return observe(owner, repo, run, timedOut = true)
            sleepMs(pollMs)
        }
    }

    private suspend fun observe(owner: String, repo: String, run: GitHubWorkflowRun, timedOut: Boolean): GitHubActionsRunObservation {
        val jobs = runCatching { client.getWorkflowJobs(owner, repo, run.id) }.getOrElse { "jobs unavailable: ${it.message}" }
        val artifacts = runCatching { client.listArtifacts(owner, repo, run.id) }.getOrElse { emptyList() }
        return GitHubActionsRunObservation(run.id, run.status, run.conclusion, run.htmlUrl, timedOut, jobs, artifacts)
    }

    private fun GitHubWorkflowRun.createdAtEpochSeconds(): Long = runCatching { Instant.parse(createdAt).epochSecond }.getOrDefault(0L)
}
