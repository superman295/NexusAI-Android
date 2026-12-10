package com.nexusai.agent

import com.nexusai.github.GitHubClient
import com.nexusai.github.GitHubActionsRunCoordinator
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * Exposes full GitHub REST API v3 & GitHub Actions cloud compilation workflows as native agent tools.
 */
internal class GitHubModule(
    private val client: GitHubClient,
    private val artifactsDir: File,
    private val gate: UserGate,
) : ToolModule {
    private val runCoordinator = GitHubActionsRunCoordinator(client)
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "github_list_repos" -> {
                    val repos = client.listRepos(args.int("per_page") ?: 20)
                    if (repos.isEmpty()) ok("No repositories found.")
                    else ok(repos.joinToString("\n") { "${it.fullName} [${if (it.isPrivate) "private" else "public"}] (${it.defaultBranch}) ${it.description}" })
                }
                "github_create_repo" -> {
                    val repoName = args.requireStr("name")
                    val desc = args.str("description") ?: ""
                    val private = args.bool("private") ?: true
                    val summary = "Create GitHub repository\nname: $repoName\nprivate: $private\ndescription: $desc"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else {
                        val repo = client.createRepo(repoName, desc, private)
                        ok("Created repo ${repo.fullName}: ${repo.htmlUrl}")
                    }
                }
                "github_create_branch" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val branch = args.requireStr("branch")
                    val from = args.str("from_branch") ?: defaultBranch(owner, repo)
                    val summary = "Create GitHub branch\nrepo: $owner/$repo\nbranch: $branch\nfrom: $from"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else ok(client.createBranch(owner, repo, branch, from))
                }
                "github_delete_branch" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val branch = args.requireStr("branch")
                    val summary = "Delete GitHub branch\nrepo: $owner/$repo\nbranch: $branch\nThis cannot affect the default branch unless GitHub permits it; recovery may require the previous commit SHA."
                    if (!gate.confirm(RiskCategory.DELETE, summary)) declined() else ok(client.deleteBranch(owner, repo, branch))
                }
                "github_list_files" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val prefix = args.str("path_prefix").orEmpty().trim().trim('/')
                    val (files, truncated) = client.listFiles(
                        owner = owner,
                        repo = repo,
                        ref = args.str("ref") ?: defaultBranch(owner, repo),
                        maxEntries = args.int("max_entries") ?: 500,
                        pathPrefix = prefix,
                    )
                    if (files.isEmpty()) ok(
                        if (truncated) "No files found in the portion returned by GitHub; the repository tree is truncated, so this prefix cannot be ruled out."
                        else "No files found in this repository/ref/path prefix.",
                    )
                    else ok(buildString {
                        append("files: ").append(files.size)
                        if (truncated) append(" (truncated; use path_prefix or raise max_entries)")
                        append('\n')
                        files.forEach { append(it.path).append(" (").append(it.size).append(" bytes)\n") }
                    }.trimEnd())
                }
                "github_get_file" -> {
                    val (sha, content) = client.getFile(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        path = args.requireStr("path"),
                        ref = args.str("ref"),
                    )
                    val shown = content.take(24_000)
                    val truncation = if (content.length > shown.length) "\n[file truncated: showing ${shown.length} of ${content.length} characters; use narrower reads/patches rather than assuming this is the full file]" else ""
                    ok("sha=$sha\n---\n$shown$truncation")
                }
                "github_put_file" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val path = args.requireStr("path")
                    val content = args.requireStr("content")
                    val message = args.requireStr("message")
                    val branch = args.str("branch") ?: defaultBranch(owner, repo)
                    val summary = "Write GitHub file\nrepo: $owner/$repo\nbranch: $branch\npath: $path\ncommit: $message\ncontent preview:\n${preview(content)}"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else ok(
                        client.putFile(owner, repo, path, content, message, branch, args.str("sha")),
                    )
                }
                "github_commit_files" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val branch = args.str("branch") ?: defaultBranch(owner, repo)
                    val message = args.requireStr("message")
                    val files = args["files"]?.jsonArray?.map { el ->
                        val o = el.jsonObject
                        val path = (o["path"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        val content = (o["content"] as? JsonPrimitive)?.contentOrNull
                            ?: throw IllegalArgumentException("each file object must include string content")
                        path to content
                    }.orEmpty()
                    val fileModes = args["files"]?.jsonArray?.mapNotNull { el ->
                        val o = el.jsonObject
                        val path = (o["path"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        val mode = (o["mode"] as? JsonPrimitive)?.contentOrNull
                        if (path.isBlank() || mode.isNullOrBlank()) null else path.trim().trimStart('/') to mode
                    }?.toMap().orEmpty()
                    val deletePaths = args["delete_paths"]?.jsonArray?.map { (it as? JsonPrimitive)?.content.orEmpty() }.orEmpty()
                    if (files.isEmpty() && deletePaths.isEmpty()) return fail("files or delete_paths must contain at least one repository-relative path")
                    val summary = "Commit ${files.size} write(s) and ${deletePaths.size} deletion(s) atomically to GitHub\nrepo: $owner/$repo\nbranch: $branch\ncommit: $message\nfiles:\n" +
                        files.take(30).joinToString("\n") { "- ${it.first} (${it.second.length} chars)" } +
                        if (deletePaths.isEmpty()) "" else "\ndelete (${deletePaths.size} path(s), all listed):\n" + deletePaths.joinToString("\n") { "- $it" }
                    val category = if (deletePaths.isEmpty()) RiskCategory.CHANGE else RiskCategory.DELETE
                    if (!gate.confirm(category, summary)) declined() else ok(client.commitFiles(owner, repo, branch, message, files, deletePaths, fileModes))
                }
                "github_compare" -> ok(
                    client.compareRefs(
                        owner = args.requireStr("owner"),
                        repo = args.requireStr("repo"),
                        base = args.requireStr("base"),
                        head = args.requireStr("head"),
                    ),
                )
                "github_create_pr" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val title = args.requireStr("title")
                    val body = args.str("body") ?: ""
                    val head = args.requireStr("head")
                    val base = args.str("base") ?: defaultBranch(owner, repo)
                    val summary = "Create GitHub pull request\nrepo: $owner/$repo\nhead: $head\nbase: $base\ntitle: $title\nbody preview:\n${preview(body, 1200)}"
                    if (!gate.confirm(RiskCategory.SEND, summary)) declined() else ok(
                        client.createPullRequest(owner, repo, title, body, head, base),
                    )
                }
                "github_pr" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    when (args.str("action") ?: "list") {
                        "list" -> {
                            val prs = client.listPullRequests(owner, repo, args.str("state") ?: "open", args.int("per_page") ?: 20)
                            if (prs.isEmpty()) ok("No pull requests found.")
                            else ok(prs.joinToString("\n") { "#${it.number} [${it.state}${if (it.draft) "/draft" else ""}] ${it.title} (${it.headBranch} -> ${it.baseBranch}) ${it.htmlUrl}" })
                        }
                        "view" -> {
                            val pr = client.getPullRequest(owner, repo, args.int("number") ?: return fail("number is required for action=view"))
                            ok("PR #${pr.number} [${pr.state}${if (pr.draft) "/draft" else ""}] ${pr.title}\n${pr.headBranch} -> ${pr.baseBranch}\nhead_sha=${pr.headSha}\nmergeable=${pr.mergeable.ifBlank { "unknown" }}\n${pr.htmlUrl}\n---\n${pr.body.take(4_000)}${if (pr.body.length > 4_000) "\n[body truncated: showing 4000 of ${pr.body.length} characters]" else ""}")
                        }
                        "checks" -> {
                            val explicitRef = args.str("ref").orEmpty()
                            val ref = if (explicitRef.isNotBlank()) {
                                explicitRef
                            } else {
                                val number = args.int("number") ?: return fail("Provide ref or number for action=checks")
                                client.getPullRequest(owner, repo, number).headSha
                            }
                            val checks = client.listCheckRuns(owner, repo, ref, args.int("per_page") ?: 50)
                            if (checks.isEmpty()) ok("No check runs found for $ref.")
                            else ok(buildString {
                                append("checks for ").append(ref).append(':').append('\n')
                                checks.forEach { append(it.name).append(" [").append(it.status).append('/').append(it.conclusion ?: "-").append("] ").append(it.htmlUrl).append('\n') }
                            }.trimEnd())
                        }
                        "update" -> {
                            val number = args.int("number") ?: return fail("number is required for action=update")
                            val title = args.str("title")
                            val body = args.str("body")
                            if (title == null && body == null) return fail("title or body is required for action=update")
                            val summary = "Update GitHub pull request\nrepo: $owner/$repo\nPR: #$number\ntitle: ${title ?: "(unchanged)"}\nbody preview:\n${preview(body ?: "", 1200)}"
                            if (!gate.confirm(RiskCategory.SEND, summary)) declined() else ok(client.updatePullRequest(owner, repo, number, title, body))
                        }
                        else -> fail("action must be list, view, checks or update")
                    }
                }
                "github_issues" -> {
                    val action = args.str("action") ?: "list"
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    if (action == "create") {
                        val title = args.requireStr("title")
                        val body = args.str("body") ?: ""
                        val summary = "Create GitHub issue\nrepo: $owner/$repo\ntitle: $title\nbody preview:\n${preview(body, 1200)}"
                        if (!gate.confirm(RiskCategory.SEND, summary)) declined() else ok(client.createIssue(owner, repo, title, body))
                    } else {
                        ok(client.listIssues(owner, repo, args.str("state") ?: "open"))
                    }
                }
                "github_actions_runs" -> {
                    val runs = client.listWorkflowRuns(args.requireStr("owner"), args.requireStr("repo"), args.int("per_page") ?: 10)
                    if (runs.isEmpty()) ok("No workflow runs found.")
                    else ok(runs.joinToString("\n") { "run=${it.id} ${it.name} [${it.status}/${it.conclusion ?: "-"}] branch=${it.branch} ${it.htmlUrl}" })
                }
                "github_actions_trigger" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val workflow = args.requireStr("workflow_file")
                    val ref = args.str("ref") ?: defaultBranch(owner, repo)
                    val inputsJson = args.str("inputs_json").orEmpty()
                    val inputs = if (inputsJson.isBlank()) {
                        null
                    } else {
                        Json.parseToJsonElement(inputsJson) as? JsonObject
                            ?: return fail("inputs_json must be a JSON object")
                    }
                    val inputNote = if (inputsJson.isBlank()) "" else "\ninputs: $inputsJson"
                    val summary = "Run GitHub Actions workflow\nrepo: $owner/$repo\nworkflow: $workflow\nref: $ref$inputNote"
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else ok(client.triggerWorkflow(owner, repo, workflow, ref, inputs))
                }
                "github_actions_run" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val workflow = args.requireStr("workflow_file")
                    val ref = args.str("ref") ?: defaultBranch(owner, repo)
                    val waitSeconds = args.int("wait_seconds") ?: 600
                    val inputsJson = args.str("inputs_json").orEmpty()
                    val inputs = if (inputsJson.isBlank()) {
                        null
                    } else {
                        Json.parseToJsonElement(inputsJson) as? JsonObject
                            ?: return fail("inputs_json must be a JSON object")
                    }
                    val inputNote = if (inputsJson.isBlank()) "" else "\ninputs: $inputsJson"
                    val summary = "Run and watch GitHub Actions workflow\nrepo: $owner/$repo\nworkflow: $workflow\nref: $ref\nwait: up to ${waitSeconds}s$inputNote\nThis consumes GitHub Actions runner time according to the repository/account plan."
                    if (!gate.confirm(RiskCategory.CHANGE, summary)) declined() else {
                        val observed = runCoordinator.dispatchAndWait(owner, repo, workflow, ref, inputs, waitSeconds)
                        ok("workflow dispatch accepted; matched newest run for this workflow/branch created after dispatch\n" + observed.render())
                    }
                }
                "github_actions_wait" -> {
                    val runId = args.str("run_id")?.toLongOrNull() ?: return fail("numeric run_id is required")
                    val observed = runCoordinator.waitForRun(
                        args.requireStr("owner"),
                        args.requireStr("repo"),
                        runId,
                        args.int("wait_seconds") ?: 600,
                    )
                    ok(observed.render())
                }
                "github_actions_logs" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val jobId = args.str("job_id")?.toLongOrNull()
                    val runId = args.str("run_id")?.toLongOrNull()
                    when {
                        jobId != null -> ok(client.getJobLogs(owner, repo, jobId))
                        runId != null -> ok(client.getWorkflowJobs(owner, repo, runId))
                        else -> fail("Provide run_id (to list jobs) or job_id (to fetch logs).")
                    }
                }
                "github_actions_artifacts" -> {
                    val owner = args.requireStr("owner")
                    val repo = args.requireStr("repo")
                    val artifactId = args.str("artifact_id")?.toLongOrNull()
                    if (artifactId != null) {
                        val destName = args.str("filename") ?: "artifact_$artifactId.zip"
                        val dest = File(artifactsDir, destName)
                        ok(client.downloadArtifact(owner, repo, artifactId, dest))
                    } else {
                        val runId = args.str("run_id")?.toLongOrNull() ?: return fail("run_id or artifact_id is required")
                        val list = client.listArtifacts(owner, repo, runId)
                        if (list.isEmpty()) ok("No artifacts for run $runId.")
                        else ok(list.joinToString("\n") { "artifact=${it.id} name=${it.name} bytes=${it.sizeInBytes} expired=${it.expired}" })
                    }
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "GitHub request failed")
        }
    }

    private suspend fun defaultBranch(owner: String, repo: String): String =
        client.getRepo(owner, repo).defaultBranch.ifBlank { "main" }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun preview(text: String, max: Int = 1600): String =
        if (text.length <= max) text else text.take(max) + "\n… truncated ${text.length - max} characters"

    companion object {
        private fun boolProp(desc: String) = buildJsonObject {
            put("type", JsonPrimitive("boolean"))
            put("description", JsonPrimitive(desc))
        }

        private fun intProp(desc: String) = buildJsonObject {
            put("type", JsonPrimitive("integer"))
            put("description", JsonPrimitive(desc))
        }

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "github_list_repos",
                "List GitHub repositories accessible with the configured PAT.",
                obj("per_page" to intProp("Max repos to list (default 20).")),
            ),
            ToolSpec(
                "github_create_repo",
                "Create a new GitHub repository.",
                obj(
                    "name" to str("Repository name."),
                    "description" to str("Repository description."),
                    "private" to boolProp("Private repo (default true)."),
                    required = listOf("name"),
                ),
            ),
            ToolSpec(
                "github_create_branch",
                "Create a new branch on a GitHub repository.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "branch" to str("New branch name."),
                    "from_branch" to str("Base branch (default: repository default branch)."),
                    required = listOf("owner", "repo", "branch"),
                ),
            ),
            ToolSpec(
                "github_delete_branch",
                "Delete a GitHub branch after explicit DELETE confirmation. Does not delete commits unreachable only because of this branch.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "branch" to str("Branch to delete."),
                    required = listOf("owner", "repo", "branch"),
                ),
            ),
            ToolSpec(
                "github_list_files",
                "List files in a GitHub repository/ref through the official recursive Git Tree API so the agent can inspect project structure before choosing files.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "ref" to str("Branch, tag or commit SHA (default: repository default branch)."),
                    "max_entries" to intProp("Maximum file entries to return, default 500."),
                    "path_prefix" to str("Optional repository-relative directory/file prefix used to focus the returned list."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_get_file",
                "Read a file directly from a GitHub repository.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "path" to str("File path in repo."),
                    "ref" to str("Optional branch/tag/SHA."),
                    required = listOf("owner", "repo", "path"),
                ),
            ),
            ToolSpec(
                "github_put_file",
                "Create or update a file and commit it directly to a GitHub branch.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "path" to str("File path in repo."),
                    "content" to str("Full file text content."),
                    "message" to str("Commit message."),
                    "branch" to str("Target branch (default: repository default branch)."),
                    "sha" to str("Optional existing file SHA."),
                    required = listOf("owner", "repo", "path", "content", "message"),
                ),
            ),
            ToolSpec(
                "github_commit_files",
                "Create one atomic GitHub commit with multiple file writes and/or deletions through the official Git Data API. Prefer this over repeated github_put_file calls for multi-file changes.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "branch" to str("Target branch (default: repository default branch)."),
                    "message" to str("Commit message."),
                    "files" to buildJsonObject {
                        put("type", JsonPrimitive("array"))
                        put("description", JsonPrimitive("Files to write atomically; each item needs path and full text content. Optional mode is 100644, 100755 or 120000; 120000 creates/updates a symlink whose content is the target path. Maximum 100 files / 500000 total chars."))
                        put("items", buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put("properties", buildJsonObject {
                                put("path", str("Repository-relative file path."))
                                put("content", str("Full UTF-8 file content."))
                                put("mode", str("Optional Git file mode: 100644 normal, 100755 executable, or 120000 symlink."))
                            })
                            put("required", kotlinx.serialization.json.buildJsonArray {
                                add(JsonPrimitive("path"))
                                add(JsonPrimitive("content"))
                            })
                        })
                    },
                    "delete_paths" to buildJsonObject {
                        put("type", JsonPrimitive("array"))
                        put("description", JsonPrimitive("Optional repository-relative files to delete atomically. Deletions require DELETE confirmation."))
                        put("items", str("Repository-relative file path."))
                    },
                    required = listOf("owner", "repo", "message"),
                ),
            ),
            ToolSpec(
                "github_compare",
                "Compare two GitHub refs (branches/tags/SHAs) and list changed files.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "base" to str("Base ref."),
                    "head" to str("Head ref."),
                    required = listOf("owner", "repo", "base", "head"),
                ),
            ),
            ToolSpec(
                "github_create_pr",
                "Open a GitHub Pull Request.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "title" to str("PR title."),
                    "body" to str("PR description."),
                    "head" to str("Source branch."),
                    "base" to str("Target branch (default: repository default branch)."),
                    required = listOf("owner", "repo", "title", "head"),
                ),
            ),
            ToolSpec(
                "github_pr",
                "List, view or update GitHub pull requests, or inspect check-runs for a ref/PR head so CI status can guide fixes.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "action" to str("list (default), view, checks or update."),
                    "state" to str("PR state filter for list: open, closed or all."),
                    "number" to intProp("Pull request number for view/update, or for checks when ref is omitted."),
                    "ref" to str("Branch/tag/SHA for action=checks; PR head SHA is used when omitted with number."),
                    "title" to str("New title for action=update."),
                    "body" to str("New body for action=update."),
                    "per_page" to intProp("Maximum items, default 20 for PRs and 50 for checks."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_issues",
                "List or create GitHub issues.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "action" to str("'list' (default) or 'create'."),
                    "state" to str("Issue state filter (open/closed/all)."),
                    "title" to str("Issue title (when action=create)."),
                    "body" to str("Issue body (when action=create)."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_actions_runs",
                "List recent GitHub Actions workflow runs (cloud builds/tests).",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "per_page" to intProp("Max runs to list (default 10)."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_actions_trigger",
                "Trigger a GitHub Actions workflow_dispatch build in the cloud.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "workflow_file" to str("Workflow filename, e.g. ci.yml."),
                    "ref" to str("Branch/tag to build (default: repository default branch)."),
                    "inputs_json" to str("Optional JSON object of workflow_dispatch inputs, for example {\"platform\":\"android\"}."),
                    required = listOf("owner", "repo", "workflow_file"),
                ),
            ),
            ToolSpec(
                "github_actions_run",
                "Trigger a workflow_dispatch build, find the new run for that workflow/branch, wait for completion within a bounded timeout, then report status, jobs and artifacts. GitHub does not return a run id from dispatch, so simultaneous manual dispatches of the same workflow/branch can be ambiguous.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "workflow_file" to str("Workflow filename, e.g. ci.yml."),
                    "ref" to str("Branch/tag to build (default: repository default branch)."),
                    "inputs_json" to str("Optional JSON object of scalar workflow_dispatch inputs."),
                    "wait_seconds" to intProp("Maximum wait for completion, 5-1800 seconds (default 600). Timeout does not cancel the remote run."),
                    required = listOf("owner", "repo", "workflow_file"),
                ),
            ),
            ToolSpec(
                "github_actions_wait",
                "Wait for an existing GitHub Actions run_id to complete within a bounded timeout, then report status, jobs and artifacts. Does not cancel the run on timeout.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "run_id" to str("Numeric workflow run id."),
                    "wait_seconds" to intProp("Maximum wait, 5-1800 seconds (default 600)."),
                    required = listOf("owner", "repo", "run_id"),
                ),
            ),
            ToolSpec(
                "github_actions_logs",
                "Inspect GitHub Actions jobs for a run_id, or fetch raw build logs for a job_id.",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "run_id" to str("Workflow run ID to list jobs."),
                    "job_id" to str("Job ID to download raw logs."),
                    required = listOf("owner", "repo"),
                ),
            ),
            ToolSpec(
                "github_actions_artifacts",
                "List artifacts for a run_id or download a specific artifact_id (e.g. compiled APK zip).",
                obj(
                    "owner" to str("Repo owner."),
                    "repo" to str("Repo name."),
                    "run_id" to str("Workflow run ID to list artifacts."),
                    "artifact_id" to str("Artifact ID to download."),
                    "filename" to str("Optional local filename for downloaded zip."),
                    required = listOf("owner", "repo"),
                ),
            ),
        )
    }
}
