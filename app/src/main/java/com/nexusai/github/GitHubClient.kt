package com.nexusai.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.Base64
import java.net.URLEncoder

@Serializable
data class GitHubRepoInfo(
    val fullName: String,
    val description: String = "",
    val defaultBranch: String = "main",
    val isPrivate: Boolean = false,
    val htmlUrl: String = "",
)


@Serializable
data class GitHubTreeEntry(
    val path: String,
    val type: String,
    val size: Long = 0L,
)

@Serializable
data class GitHubWorkflowInfo(
    val id: Long,
    val name: String,
    val path: String,
    val state: String,
    val htmlUrl: String,
)

@Serializable
data class GitHubWorkflowRun(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val branch: String,
    val htmlUrl: String,
    val createdAt: String = "",
    val event: String = "",
)

@Serializable
data class GitHubPullRequestInfo(
    val number: Int,
    val title: String,
    val state: String,
    val headBranch: String,
    val headSha: String,
    val baseBranch: String,
    val htmlUrl: String,
    val body: String = "",
    val draft: Boolean = false,
    val mergeable: String = "",
)

@Serializable
data class GitHubCheckRunInfo(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String,
)

@Serializable
data class GitHubArtifact(
    val id: Long,
    val name: String,
    val sizeInBytes: Long,
    val expired: Boolean,
)

class GitHubApiException(val status: Int, message: String) : RuntimeException(message)

/** Git refs keep slash hierarchy in API paths, but every segment still needs percent-encoding for spaces, #, ? and %. */
private fun encodeGitRefName(ref: String): String = ref.split('/').joinToString("/") { segment ->
    URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")
}

private fun encodeUrlPathSegment(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

/**
 * Official GitHub REST API v3 client for autonomous coding, version control,
 * and cloud compilation via GitHub Actions without relying on phone CPU.
 */
class GitHubClient(
    private val http: OkHttpClient,
    private val tokenProvider: suspend () -> String?,
    private val baseUrl: String = "https://api.github.com",
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private suspend fun request(
        method: String,
        path: String,
        body: JsonObject? = null,
        accept: String = "application/vnd.github+json",
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val token = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw GitHubApiException(401, "GitHub token not configured. Save a Personal Access Token in Hub -> GitHub.")
        val url = "${baseUrl.trimEnd('/')}$path"
        val reqBody = body?.toString()?.toRequestBody(jsonMedia)
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "NEXUS AI-Advanced/1.0")
            .method(method, if (method in listOf("POST", "PUT", "PATCH")) (reqBody ?: "{}".toRequestBody(jsonMedia)) else null)
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) {
                throw GitHubApiException(resp.code, "GitHub API HTTP ${resp.code}: ${text.take(400)}")
            }
            resp.code to text
        }
    }

    suspend fun getRepo(owner: String, repo: String): GitHubRepoInfo {
        val (_, text) = request("GET", "/repos/$owner/$repo")
        val o = json.parseToJsonElement(text).jsonObject
        return GitHubRepoInfo(
            fullName = o["full_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            description = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            defaultBranch = o["default_branch"]?.jsonPrimitive?.contentOrNull ?: "main",
            isPrivate = o["private"]?.jsonPrimitive?.contentOrNull == "true",
            htmlUrl = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    suspend fun listRepos(perPage: Int = 20): List<GitHubRepoInfo> {
        val (_, text) = request("GET", "/user/repos?sort=updated&per_page=${perPage.coerceIn(1, 100)}")
        return json.parseToJsonElement(text).jsonArray.map { el ->
            val o = el.jsonObject
            GitHubRepoInfo(
                fullName = o["full_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                description = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                defaultBranch = o["default_branch"]?.jsonPrimitive?.contentOrNull ?: "main",
                isPrivate = o["private"]?.jsonPrimitive?.contentOrNull == "true",
                htmlUrl = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    suspend fun createRepo(name: String, description: String = "", isPrivate: Boolean = true): GitHubRepoInfo {
        val payload = buildJsonObject {
            put("name", JsonPrimitive(name))
            put("description", JsonPrimitive(description))
            put("private", JsonPrimitive(isPrivate))
            put("auto_init", JsonPrimitive(true))
        }
        val (_, text) = request("POST", "/user/repos", payload)
        val o = json.parseToJsonElement(text).jsonObject
        return GitHubRepoInfo(
            fullName = o["full_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            description = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            defaultBranch = o["default_branch"]?.jsonPrimitive?.contentOrNull ?: "main",
            isPrivate = o["private"]?.jsonPrimitive?.contentOrNull == "true",
            htmlUrl = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    suspend fun createBranch(owner: String, repo: String, newBranch: String, fromBranch: String = "main"): String {
        val (_, refText) = request("GET", "/repos/$owner/$repo/git/ref/heads/${encodeGitRefName(fromBranch)}")
        val sha = json.parseToJsonElement(refText).jsonObject["object"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull
            ?: throw GitHubApiException(500, "Could not resolve SHA for branch $fromBranch")
        val existingSha = try {
            val (_, existingText) = request("GET", "/repos/$owner/$repo/git/ref/heads/${encodeGitRefName(newBranch)}")
            json.parseToJsonElement(existingText).jsonObject["object"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull
        } catch (e: GitHubApiException) {
            if (e.status == 404) null else throw e
        }
        if (existingSha != null) {
            if (existingSha == sha) return "Branch $newBranch already exists at the requested base $fromBranch ($sha)"
            throw IllegalStateException("Branch $newBranch already exists at a different commit; choose another name or inspect it before reusing")
        }
        val payload = buildJsonObject {
            put("ref", JsonPrimitive("refs/heads/$newBranch"))
            put("sha", JsonPrimitive(sha))
        }
        request("POST", "/repos/$owner/$repo/git/refs", payload)
        return "Created branch $newBranch from $fromBranch ($sha)"
    }

    suspend fun deleteBranch(owner: String, repo: String, branch: String): String {
        require(branch.isNotBlank()) { "branch is required" }
        request("DELETE", "/repos/$owner/$repo/git/refs/heads/${encodeGitRefName(branch)}")
        return "Deleted branch $branch from $owner/$repo"
    }

    suspend fun getFile(owner: String, repo: String, path: String, ref: String? = null): Pair<String, String> {
        val suffix = ref?.takeIf { it.isNotBlank() }?.let { "?ref=$it" }.orEmpty()
        val (_, text) = request("GET", "/repos/$owner/$repo/contents/${path.trimStart('/')}$suffix")
        val o = json.parseToJsonElement(text).jsonObject
        val sha = o["sha"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val encoded = o["content"]?.jsonPrimitive?.contentOrNull.orEmpty().replace("\n", "")
        val decoded = String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        return sha to decoded
    }

    suspend fun putFile(
        owner: String,
        repo: String,
        path: String,
        content: String,
        message: String,
        branch: String = "main",
        sha: String? = null,
    ): String {
        val existingSha = sha ?: runCatching { getFile(owner, repo, path, branch).first }.getOrNull()
        val b64 = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))
        val payload = buildJsonObject {
            put("message", JsonPrimitive(message))
            put("content", JsonPrimitive(b64))
            put("branch", JsonPrimitive(branch))
            if (!existingSha.isNullOrBlank()) put("sha", JsonPrimitive(existingSha))
        }
        val (_, text) = request("PUT", "/repos/$owner/$repo/contents/${path.trimStart('/')}", payload)
        val commitSha = json.parseToJsonElement(text).jsonObject["commit"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull.orEmpty()
        return "Committed $path on $branch (commit ${commitSha.take(10)})"
    }



    /** Lists repository files through the official recursive Git Tree API, resolving branch names to commits when needed. */
    suspend fun listFiles(owner: String, repo: String, ref: String = "main", maxEntries: Int = 500, pathPrefix: String = ""): Pair<List<GitHubTreeEntry>, Boolean> {
        val cleanRef = ref.ifBlank { "main" }
        val treeRef = if (Regex("[0-9a-fA-F]{7,40}").matches(cleanRef)) {
            cleanRef
        } else {
            runCatching {
                val (_, refText) = request("GET", "/repos/$owner/$repo/git/ref/heads/${encodeGitRefName(cleanRef)}")
                json.parseToJsonElement(refText).jsonObject["object"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull
            }.getOrNull() ?: cleanRef
        }
        val (_, text) = request("GET", "/repos/$owner/$repo/git/trees/$treeRef?recursive=1")
        val root = json.parseToJsonElement(text).jsonObject
        val entries = root["tree"]?.jsonArray?.mapNotNull { el ->
            val o = el.jsonObject
            val path = o["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (path.isBlank() || type != "blob") null else GitHubTreeEntry(
                path = path,
                type = type,
                size = o["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
        }.orEmpty()
        val prefix = pathPrefix.trim().trim('/')
        val filtered = if (prefix.isBlank()) entries else entries.filter { it.path == prefix || it.path.startsWith("$prefix/") }
        val limited = filtered.take(maxEntries.coerceIn(1, 2_000))
        val truncated = root["truncated"]?.jsonPrimitive?.contentOrNull == "true" || filtered.size > limited.size
        return limited to truncated
    }

    /**
     * Creates one atomic Git commit containing multiple file writes through the official Git Data API.
     * This avoids the inconsistent intermediate states caused by one Contents API commit per file.
     */
    suspend fun commitFiles(
        owner: String,
        repo: String,
        branch: String,
        message: String,
        files: List<Pair<String, String>>,
        deletePaths: List<String> = emptyList(),
        fileModes: Map<String, String> = emptyMap(),
    ): String {
        require(files.isNotEmpty() || deletePaths.isNotEmpty()) { "at least one file write or deletion is required" }
        fun cleanRepoPath(path: String): String {
            val normalized = path.trimStart('/')
            require(normalized.isNotBlank()) { "file path must not be blank" }
            require(normalized.split('/').all { it.isNotBlank() && it != "." && it != ".." }) {
                "file path must be a clean repository-relative file path: $path"
            }
            return normalized
        }
        val cleanFiles = files.map { (path, content) -> cleanRepoPath(path) to content }.distinctBy { it.first }
        require(cleanFiles.size == files.size) { "duplicate file paths are not allowed in one atomic commit" }
        val cleanDeletes = deletePaths.map(::cleanRepoPath).distinct()
        require(cleanDeletes.size == deletePaths.size) { "duplicate delete paths are not allowed in one atomic commit" }
        require(cleanFiles.map { it.first }.none { it in cleanDeletes }) { "the same path cannot be written and deleted in one atomic commit" }
        require(cleanFiles.size + cleanDeletes.size <= 100) { "at most 100 file operations per atomic commit" }
        require(cleanFiles.sumOf { it.second.length } <= 500_000) { "atomic commit content is limited to 500000 characters" }
        val cleanModes = fileModes.mapKeys { (path, _) -> cleanRepoPath(path) }
        require(cleanModes.size == fileModes.size) { "duplicate mode paths are not allowed in one atomic commit" }
        require(cleanModes.keys.all { key -> cleanFiles.any { it.first == key } }) { "fileModes entries must correspond to written file paths" }
        require(cleanModes.values.all { it in setOf("100644", "100755", "120000") }) { "file mode must be 100644, 100755 or 120000" }
        val (_, refText) = request("GET", "/repos/$owner/$repo/git/ref/heads/${encodeGitRefName(branch)}")
        val baseCommitSha = json.parseToJsonElement(refText).jsonObject["object"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull
            ?: throw GitHubApiException(500, "Could not resolve commit SHA for branch $branch")
        val (_, commitText) = request("GET", "/repos/$owner/$repo/git/commits/$baseCommitSha")
        val baseTreeSha = json.parseToJsonElement(commitText).jsonObject["tree"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull
            ?: throw GitHubApiException(500, "Could not resolve tree SHA for commit $baseCommitSha")
        val (_, baseTreeText) = request("GET", "/repos/$owner/$repo/git/trees/$baseTreeSha?recursive=1")
        val baseTreeRoot = json.parseToJsonElement(baseTreeText).jsonObject
        val baseEntries = baseTreeRoot["tree"]?.jsonArray?.mapNotNull { el ->
            val o = el.jsonObject
            val path = o["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (path.isBlank()) null else Triple(
                path,
                o["type"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                o["mode"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.orEmpty()
        val existingTypes = baseEntries.associate { it.first to it.second }.toMutableMap()
        val existingModes = baseEntries.mapNotNull { (path, type, mode) ->
            if (type == "blob" && mode in setOf("100644", "100755", "120000")) path to mode else null
        }.toMap().toMutableMap()
        if (baseTreeRoot["truncated"]?.jsonPrimitive?.contentOrNull == "true") {
            data class DirectTreeEntry(val path: String, val type: String, val mode: String, val sha: String)
            val directTrees = mutableMapOf<String, Pair<List<DirectTreeEntry>, Boolean>>()
            suspend fun directTree(treeSha: String): Pair<List<DirectTreeEntry>, Boolean> {
                directTrees[treeSha]?.let { return it }
                val (_, text) = request("GET", "/repos/$owner/$repo/git/trees/$treeSha")
                val root = json.parseToJsonElement(text).jsonObject
                val entries = root["tree"]?.jsonArray?.mapNotNull { el ->
                    val o = el.jsonObject
                    val path = o["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (path.isBlank()) null else DirectTreeEntry(
                        path = path,
                        type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        mode = o["mode"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        sha = o["sha"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                }.orEmpty()
                val result = entries to (root["truncated"]?.jsonPrimitive?.contentOrNull == "true")
                directTrees[treeSha] = result
                return result
            }

            suspend fun directExistingMode(path: String): String? {
                val segments = path.split('/')
                var treeSha = baseTreeSha
                segments.forEachIndexed { index, segment ->
                    val (entries, truncated) = directTree(treeSha)
                    if (truncated) throw IllegalStateException("A directory tree needed to verify $path is too large for safe atomic commits")
                    val entry = entries.firstOrNull { it.path == segment } ?: return null
                    if (index == segments.lastIndex) {
                        if (entry.type == "blob" && entry.mode in setOf("100644", "100755", "120000")) return entry.mode
                        throw IllegalStateException("Cannot atomically overwrite non-file GitHub path $path (type ${entry.type})")
                    }
                    if (entry.type != "tree" || entry.sha.isBlank()) {
                        throw IllegalStateException("Cannot create $path because $segment already exists as ${entry.type}")
                    }
                    treeSha = entry.sha
                }
                return null
            }

            val affectedPaths = (cleanFiles.map { it.first } + cleanDeletes).distinct()
            for (path in affectedPaths.filter { it !in existingTypes }) {
                directExistingMode(path)?.let {
                    existingTypes[path] = "blob"
                    existingModes[path] = it
                }
            }
        }
        cleanFiles.map { it.first }.forEach { path ->
            val type = existingTypes[path]
            if (type != null && type != "blob") throw IllegalStateException("Cannot atomically overwrite non-file GitHub path $path (type $type)")
        }
        cleanDeletes.forEach { path ->
            val type = existingTypes[path]
            if (type == null) throw IllegalStateException("Cannot delete $path because it does not exist in the base tree")
            if (type != "blob") throw IllegalStateException("Cannot delete non-file GitHub path $path (type $type)")
        }
        val blobs = cleanFiles.map { (path, content) ->
            val blobPayload = buildJsonObject {
                put("content", JsonPrimitive(content))
                put("encoding", JsonPrimitive("utf-8"))
            }
            val (_, blobText) = request("POST", "/repos/$owner/$repo/git/blobs", blobPayload)
            val sha = json.parseToJsonElement(blobText).jsonObject["sha"]?.jsonPrimitive?.contentOrNull
                ?: throw GitHubApiException(500, "GitHub did not return a blob SHA for $path")
            path to sha
        }
        val treePayload = buildJsonObject {
            put("base_tree", JsonPrimitive(baseTreeSha))
            put("tree", buildJsonArray {
                blobs.forEach { (path, sha) ->
                    add(buildJsonObject {
                        put("path", JsonPrimitive(path))
                        put("mode", JsonPrimitive(cleanModes[path] ?: existingModes[path] ?: "100644"))
                        put("type", JsonPrimitive("blob"))
                        put("sha", JsonPrimitive(sha))
                    })
                }
                cleanDeletes.forEach { path ->
                    add(buildJsonObject {
                        put("path", JsonPrimitive(path))
                        put("mode", JsonPrimitive(existingModes[path] ?: "100644"))
                        put("type", JsonPrimitive("blob"))
                        put("sha", JsonNull)
                    })
                }
            })
        }
        val (_, treeText) = request("POST", "/repos/$owner/$repo/git/trees", treePayload)
        val newTreeSha = json.parseToJsonElement(treeText).jsonObject["sha"]?.jsonPrimitive?.contentOrNull
            ?: throw GitHubApiException(500, "GitHub did not return a tree SHA")
        val newCommitPayload = buildJsonObject {
            put("message", JsonPrimitive(message))
            put("tree", JsonPrimitive(newTreeSha))
            put("parents", buildJsonArray { add(JsonPrimitive(baseCommitSha)) })
        }
        val (_, newCommitText) = request("POST", "/repos/$owner/$repo/git/commits", newCommitPayload)
        val newCommitObject = json.parseToJsonElement(newCommitText).jsonObject
        val newCommitSha = newCommitObject["sha"]?.jsonPrimitive?.contentOrNull
            ?: throw GitHubApiException(500, "GitHub did not return a commit SHA")
        val refPayload = buildJsonObject {
            put("sha", JsonPrimitive(newCommitSha))
            put("force", JsonPrimitive(false))
        }
        request("PATCH", "/repos/$owner/$repo/git/refs/heads/${encodeGitRefName(branch)}", refPayload)
        val url = newCommitObject["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val operationSummary = "${cleanFiles.size} write(s)" + if (cleanDeletes.isNotEmpty()) ", ${cleanDeletes.size} deletion(s)" else ""
        return "Committed $operationSummary atomically on $branch (commit ${newCommitSha.take(10)})" +
            if (url.isNotBlank()) "\n$url" else ""
    }


    private fun parsePullRequest(o: JsonObject): GitHubPullRequestInfo = GitHubPullRequestInfo(
        number = o["number"]?.jsonPrimitive?.intOrNull ?: 0,
        title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        state = o["state"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        headBranch = o["head"]?.jsonObject?.get("ref")?.jsonPrimitive?.contentOrNull.orEmpty(),
        headSha = o["head"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull.orEmpty(),
        baseBranch = o["base"]?.jsonObject?.get("ref")?.jsonPrimitive?.contentOrNull.orEmpty(),
        htmlUrl = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        body = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        draft = o["draft"]?.jsonPrimitive?.contentOrNull == "true",
        mergeable = o["mergeable"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )

    suspend fun listPullRequests(owner: String, repo: String, state: String = "open", perPage: Int = 20): List<GitHubPullRequestInfo> {
        val cleanState = state.takeIf { it in setOf("open", "closed", "all") } ?: "open"
        val (_, text) = request("GET", "/repos/$owner/$repo/pulls?state=$cleanState&per_page=${perPage.coerceIn(1, 100)}")
        return json.parseToJsonElement(text).jsonArray.map { parsePullRequest(it.jsonObject) }
    }

    suspend fun getPullRequest(owner: String, repo: String, number: Int): GitHubPullRequestInfo {
        require(number > 0) { "pull request number must be positive" }
        val (_, text) = request("GET", "/repos/$owner/$repo/pulls/$number")
        return parsePullRequest(json.parseToJsonElement(text).jsonObject)
    }

    suspend fun updatePullRequest(owner: String, repo: String, number: Int, title: String?, body: String?): String {
        require(number > 0) { "pull request number must be positive" }
        require(title != null || body != null) { "title or body is required" }
        val payload = buildJsonObject {
            title?.let { put("title", JsonPrimitive(it)) }
            body?.let { put("body", JsonPrimitive(it)) }
        }
        val (_, text) = request("PATCH", "/repos/$owner/$repo/pulls/$number", payload)
        val o = json.parseToJsonElement(text).jsonObject
        return "Updated PR #${o["number"]?.jsonPrimitive?.intOrNull ?: number}: ${o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
    }

    suspend fun listCheckRuns(owner: String, repo: String, ref: String, perPage: Int = 50): List<GitHubCheckRunInfo> {
        val cleanRef = ref.ifBlank { "main" }
        val (_, text) = request("GET", "/repos/$owner/$repo/commits/$cleanRef/check-runs?per_page=${perPage.coerceIn(1, 100)}")
        val arr = json.parseToJsonElement(text).jsonObject["check_runs"]?.jsonArray ?: return emptyList()
        return arr.map { el ->
            val o = el.jsonObject
            GitHubCheckRunInfo(
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                conclusion = o["conclusion"]?.jsonPrimitive?.contentOrNull,
                htmlUrl = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    suspend fun compareRefs(owner: String, repo: String, base: String, head: String): String {
        val (_, text) = request("GET", "/repos/$owner/$repo/compare/$base...$head")
        val o = json.parseToJsonElement(text).jsonObject
        val status = o["status"]?.jsonPrimitive?.contentOrNull ?: "unknown"
        val ahead = o["ahead_by"]?.jsonPrimitive?.intOrNull ?: 0
        val behind = o["behind_by"]?.jsonPrimitive?.intOrNull ?: 0
        val files = o["files"]?.jsonArray?.mapNotNull { it.jsonObject["filename"]?.jsonPrimitive?.contentOrNull }.orEmpty()
        return "Compare $base...$head: $status (ahead $ahead, behind $behind), ${files.size} file(s):\n" +
            files.take(50).joinToString("\n") { " - $it" }
    }

    suspend fun createPullRequest(
        owner: String,
        repo: String,
        title: String,
        body: String,
        head: String,
        base: String = "main",
    ): String {
        val payload = buildJsonObject {
            put("title", JsonPrimitive(title))
            put("body", JsonPrimitive(body))
            put("head", JsonPrimitive(head))
            put("base", JsonPrimitive(base))
        }
        val (_, text) = request("POST", "/repos/$owner/$repo/pulls", payload)
        val o = json.parseToJsonElement(text).jsonObject
        val num = o["number"]?.jsonPrimitive?.intOrNull ?: 0
        val url = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return "Created PR #$num: $url"
    }

    suspend fun listIssues(owner: String, repo: String, state: String = "open"): String {
        val (_, text) = request("GET", "/repos/$owner/$repo/issues?state=$state&per_page=20")
        val arr = json.parseToJsonElement(text).jsonArray
        if (arr.isEmpty()) return "No $state issues."
        return arr.joinToString("\n") { el ->
            val o = el.jsonObject
            "#${o["number"]?.jsonPrimitive?.intOrNull} [${o["state"]?.jsonPrimitive?.contentOrNull}] ${o["title"]?.jsonPrimitive?.contentOrNull}"
        }
    }

    suspend fun createIssue(owner: String, repo: String, title: String, body: String): String {
        val payload = buildJsonObject {
            put("title", JsonPrimitive(title))
            put("body", JsonPrimitive(body))
        }
        val (_, text) = request("POST", "/repos/$owner/$repo/issues", payload)
        val o = json.parseToJsonElement(text).jsonObject
        return "Created issue #${o["number"]?.jsonPrimitive?.intOrNull}: ${o["html_url"]?.jsonPrimitive?.contentOrNull}"
    }


    suspend fun listWorkflows(owner: String, repo: String, perPage: Int = 30): List<GitHubWorkflowInfo> {
        val (_, text) = request("GET", "/repos/$owner/$repo/actions/workflows?per_page=${perPage.coerceIn(1, 100)}")
        val arr = json.parseToJsonElement(text).jsonObject["workflows"]?.jsonArray ?: return emptyList()
        return arr.map { el ->
            val o = el.jsonObject
            GitHubWorkflowInfo(
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                path = o["path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                state = o["state"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                htmlUrl = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    private fun parseWorkflowRun(o: JsonObject): GitHubWorkflowRun = GitHubWorkflowRun(
        id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
        name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        conclusion = o["conclusion"]?.jsonPrimitive?.contentOrNull,
        branch = o["head_branch"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        htmlUrl = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        event = o["event"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )

    suspend fun listWorkflowRuns(owner: String, repo: String, perPage: Int = 10): List<GitHubWorkflowRun> {
        val (_, text) = request("GET", "/repos/$owner/$repo/actions/runs?per_page=${perPage.coerceIn(1, 50)}")
        val arr = json.parseToJsonElement(text).jsonObject["workflow_runs"]?.jsonArray ?: return emptyList()
        return arr.map { parseWorkflowRun(it.jsonObject) }
    }

    /** Workflow-specific runs, optionally constrained to a branch. This is the official way to find the run created after workflow_dispatch. */
    suspend fun listWorkflowRunsForWorkflow(owner: String, repo: String, workflowFile: String, branch: String? = null, perPage: Int = 10): List<GitHubWorkflowRun> {
        val branchQuery = branch?.takeIf { it.isNotBlank() }?.let { "&branch=" + URLEncoder.encode(it, Charsets.UTF_8.name()).replace("+", "%20") }.orEmpty()
        val (_, text) = request("GET", "/repos/$owner/$repo/actions/workflows/${encodeUrlPathSegment(workflowFile)}/runs?per_page=${perPage.coerceIn(1, 50)}$branchQuery")
        val arr = json.parseToJsonElement(text).jsonObject["workflow_runs"]?.jsonArray ?: return emptyList()
        return arr.map { parseWorkflowRun(it.jsonObject) }
    }

    suspend fun getWorkflowRun(owner: String, repo: String, runId: Long): GitHubWorkflowRun {
        require(runId > 0) { "run id must be positive" }
        val (_, text) = request("GET", "/repos/$owner/$repo/actions/runs/$runId")
        return parseWorkflowRun(json.parseToJsonElement(text).jsonObject)
    }

    suspend fun triggerWorkflow(owner: String, repo: String, workflowFile: String, ref: String = "main", inputs: JsonObject? = null): String {
        if (inputs != null) {
            require(inputs.all { (_, value) -> value is JsonPrimitive && value != JsonNull }) {
                "workflow_dispatch inputs must contain only string, number or boolean values"
            }
        }
        val payload = buildJsonObject {
            put("ref", JsonPrimitive(ref))
            inputs?.let { put("inputs", it) }
        }
        request("POST", "/repos/$owner/$repo/actions/workflows/${encodeUrlPathSegment(workflowFile)}/dispatches", payload)
        return "Triggered workflow '$workflowFile' on $owner/$repo@$ref"
    }


    suspend fun cancelWorkflowRun(owner: String, repo: String, runId: Long): String {
        request("POST", "/repos/$owner/$repo/actions/runs/$runId/cancel")
        return "Requested cancellation of GitHub Actions run $runId on $owner/$repo"
    }

    suspend fun getWorkflowJobs(owner: String, repo: String, runId: Long): String {
        val (_, text) = request("GET", "/repos/$owner/$repo/actions/runs/$runId/jobs")
        val jobs = json.parseToJsonElement(text).jsonObject["jobs"]?.jsonArray ?: return "No jobs found."
        return jobs.joinToString("\n") { el ->
            val o = el.jsonObject
            "job=${o["id"]?.jsonPrimitive?.longOrNull} name=${o["name"]?.jsonPrimitive?.contentOrNull} status=${o["status"]?.jsonPrimitive?.contentOrNull} conclusion=${o["conclusion"]?.jsonPrimitive?.contentOrNull}"
        }
    }

    suspend fun getJobLogs(owner: String, repo: String, jobId: Long, tailChars: Int = 16_000): String {
        val (_, text) = request("GET", "/repos/$owner/$repo/actions/jobs/$jobId/logs", accept = "*/*")
        return if (text.length > tailChars) "...(truncated)...\n" + text.takeLast(tailChars) else text
    }

    suspend fun listArtifacts(owner: String, repo: String, runId: Long): List<GitHubArtifact> {
        val (_, text) = request("GET", "/repos/$owner/$repo/actions/runs/$runId/artifacts")
        val arr = json.parseToJsonElement(text).jsonObject["artifacts"]?.jsonArray ?: return emptyList()
        return arr.map { el ->
            val o = el.jsonObject
            GitHubArtifact(
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                sizeInBytes = o["size_in_bytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                expired = o["expired"]?.jsonPrimitive?.contentOrNull == "true",
            )
        }
    }

    suspend fun downloadArtifact(owner: String, repo: String, artifactId: Long, destFile: File): String = withContext(Dispatchers.IO) {
        val token = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw GitHubApiException(401, "GitHub token not configured.")
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/repos/$owner/$repo/actions/artifacts/$artifactId/zip")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "NEXUS AI-Advanced/1.0")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw GitHubApiException(resp.code, "Artifact download HTTP ${resp.code}")
            destFile.parentFile?.mkdirs()
            resp.body.byteStream().use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        "Downloaded artifact $artifactId to ${destFile.absolutePath} (${destFile.length()} bytes)"
    }

    companion object {
        const val SECRET_NAME = "github_pat"
    }
}
