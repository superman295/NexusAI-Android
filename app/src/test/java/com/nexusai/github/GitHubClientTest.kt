package com.nexusai.github

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class GitHubClientTest {
    @get:Rule val tmp = TemporaryFolder()



    @Test fun listFilesResolvesBranchAndReturnsOnlyBlobEntries() = runBlocking {
        val server = MockWebServer()
        var refRequested = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer ghp_test_token") return MockResponse().setResponseCode(401)
                return when (request.path) {
                    "/repos/o/r/git/ref/heads/nexus/test" -> {
                        refRequested = true
                        MockResponse().setBody("""{"object":{"sha":"commitsha123"}}""")
                    }
                    "/repos/o/r/git/trees/commitsha123?recursive=1" ->
                        MockResponse().setBody("""{"tree":[{"path":"src","type":"tree"},{"path":"src/A.kt","type":"blob","size":20},{"path":"README.md","type":"blob","size":12}],"truncated":false}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val (files, truncated) = gh.listFiles("o", "r", "nexus/test")
            assertTrue(refRequested)
            assertEquals(2, files.size)
            assertEquals("src/A.kt", files[0].path)
            assertEquals(20L, files[0].size)
            assertEquals(false, truncated)
        } finally {
            server.shutdown()
        }
    }


    @Test fun listFilesFiltersPrefixBeforeApplyingOutputLimit() = runBlocking {
        val server = MockWebServer()
        val entries = (1..50).joinToString(",") { """{"path":"src/file$it.kt","type":"blob","size":1}""" } +
            """,{"path":"z/late.kt","type":"blob","size":2}"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/repos/o/r/git/trees/main?recursive=1") {
                    MockResponse().setBody("""{"tree":[$entries],"truncated":false}""")
                } else MockResponse().setResponseCode(404)
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val (files, truncated) = gh.listFiles("o", "r", "main", maxEntries = 10, pathPrefix = "z")
            assertEquals(1, files.size)
            assertEquals("z/late.kt", files[0].path)
            assertEquals(false, truncated)
        } finally {
            server.shutdown()
        }
    }

    @Test fun commitFilesCreatesOneAtomicGitDataCommit() = runBlocking {
        val server = MockWebServer()
        val seenPaths = java.util.Collections.synchronizedList(mutableListOf<String>())
        val bodies = java.util.Collections.synchronizedMap(mutableMapOf<String, String>())
        var blobCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer ghp_test_token") {
                    return MockResponse().setResponseCode(401).setBody("""{"message":"Bad credentials"}""")
                }
                val path = request.path.orEmpty()
                seenPaths.add(request.method + " " + path)
                val body = request.body.readUtf8()
                if (body.isNotBlank()) bodies[request.method + " " + path] = body
                return when {
                    path == "/repos/o/r/git/ref/heads/nexus-work" && request.method == "GET" ->
                        MockResponse().setBody("""{"object":{"sha":"basecommit123"}}""")
                    path == "/repos/o/r/git/commits/basecommit123" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":{"sha":"basetree123"}}""")
                    path == "/repos/o/r/git/trees/basetree123?recursive=1" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":[{"path":"src/A.kt","type":"blob","mode":"100755"},{"path":"docs/README.md","type":"blob","mode":"120000"}],"truncated":true}""")
                    path == "/repos/o/r/git/blobs" && request.method == "POST" -> {
                        blobCount += 1
                        MockResponse().setBody("""{"sha":"blob$blobCount"}""")
                    }
                    path == "/repos/o/r/git/trees" && request.method == "POST" ->
                        MockResponse().setBody("""{"sha":"newtree123"}""")
                    path == "/repos/o/r/git/commits" && request.method == "POST" ->
                        MockResponse().setBody("""{"sha":"newcommit123456","html_url":"https://example.test/commit/newcommit123456"}""")
                    path == "/repos/o/r/git/refs/heads/nexus-work" && request.method == "PATCH" ->
                        MockResponse().setBody("""{"ref":"refs/heads/nexus-work"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val result = gh.commitFiles(
                "o", "r", "nexus-work", "feat: atomic update",
                listOf("src/A.kt" to "class A", "docs/README.md" to "updated"),
            )
            assertTrue(result.contains("newcommit123"))
            assertEquals(2, seenPaths.count { it == "POST /repos/o/r/git/blobs" })
            assertTrue(seenPaths.indexOf("POST /repos/o/r/git/trees") > seenPaths.indexOf("POST /repos/o/r/git/blobs"))
            assertTrue(seenPaths.last() == "PATCH /repos/o/r/git/refs/heads/nexus-work")
            val treeBody = bodies["POST /repos/o/r/git/trees"].orEmpty()
            assertTrue(treeBody, treeBody.contains("src/A.kt"))
            assertTrue(treeBody, treeBody.contains("docs/README.md"))
            assertTrue(treeBody, treeBody.contains("basetree123"))
            assertTrue(treeBody, treeBody.contains("\"mode\":\"100755\""))
            assertTrue(treeBody, treeBody.contains("\"mode\":\"120000\""))
        } finally {
            server.shutdown()
        }
    }


    @Test fun commitFilesFallsBackToDirectoryTreesWhenRecursiveTreeIsTruncated() = runBlocking {
        val server = MockWebServer()
        val bodies = java.util.Collections.synchronizedMap(mutableMapOf<String, String>())
        val requested = java.util.Collections.synchronizedList(mutableListOf<String>())
        var blobCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer ghp_test_token") return MockResponse().setResponseCode(401)
                val path = request.path.orEmpty()
                requested.add(request.method + " " + path)
                val body = request.body.readUtf8()
                if (body.isNotBlank()) bodies[request.method + " " + path] = body
                return when {
                    path == "/repos/o/r/git/ref/heads/work" && request.method == "GET" ->
                        MockResponse().setBody("""{"object":{"sha":"basecommit"}}""")
                    path == "/repos/o/r/git/commits/basecommit" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":{"sha":"roottree"}}""")
                    path == "/repos/o/r/git/trees/roottree?recursive=1" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":[],"truncated":true}""")
                    path == "/repos/o/r/git/trees/roottree" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":[{"path":"src","type":"tree","mode":"040000","sha":"srctree"}],"truncated":false}""")
                    path == "/repos/o/r/git/trees/srctree" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":[{"path":"A.kt","type":"blob","mode":"100755","sha":"olda"}],"truncated":false}""")
                    path == "/repos/o/r/git/blobs" && request.method == "POST" -> {
                        blobCount += 1
                        MockResponse().setBody("""{"sha":"blob$blobCount"}""")
                    }
                    path == "/repos/o/r/git/trees" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newtree"}""")
                    path == "/repos/o/r/git/commits" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newcommit123456","html_url":"https://example.test/commit/newcommit123456"}""")
                    path == "/repos/o/r/git/refs/heads/work" && request.method == "PATCH" -> MockResponse().setBody("""{"ref":"refs/heads/work"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val result = gh.commitFiles("o", "r", "work", "test", listOf("src/A.kt" to "updated", "src/New.kt" to "new"))
            assertTrue(result.contains("newcommit123"))
            assertTrue(requested.contains("GET /repos/o/r/git/trees/roottree"))
            assertTrue(requested.contains("GET /repos/o/r/git/trees/srctree"))
            val treeBody = bodies["POST /repos/o/r/git/trees"].orEmpty()
            assertTrue(treeBody, treeBody.contains("\"mode\":\"100755\""))
            assertTrue(treeBody, treeBody.contains("\"mode\":\"100644\""))
        } finally {
            server.shutdown()
        }
    }




    @Test fun branchCreateIsIdempotentAtSameBaseAndDeleteUsesGitRefs() = runBlocking {
        val server = MockWebServer()
        var featureCreated = false
        var featureSha = "base123"
        var postCount = 0
        var deleteCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/repos/o/r/git/ref/heads/main" && request.method == "GET" ->
                        MockResponse().setBody("""{"object":{"sha":"base123"}}""")
                    path == "/repos/o/r/git/ref/heads/feature" && request.method == "GET" ->
                        if (featureCreated) MockResponse().setBody("""{"object":{"sha":"$featureSha"}}""") else MockResponse().setResponseCode(404).setBody("not found")
                    path == "/repos/o/r/git/refs" && request.method == "POST" -> {
                        postCount += 1
                        featureCreated = true
                        MockResponse().setBody("""{"ref":"refs/heads/feature"}""")
                    }
                    path == "/repos/o/r/git/refs/heads/feature" && request.method == "DELETE" -> {
                        deleteCount += 1
                        MockResponse().setResponseCode(204)
                    }
                    path == "/repos/o/r/git/refs/heads/release%231" && request.method == "DELETE" -> {
                        deleteCount += 1
                        MockResponse().setResponseCode(204)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString())
            assertTrue(gh.createBranch("o", "r", "feature", "main").startsWith("Created branch"))
            assertTrue(gh.createBranch("o", "r", "feature", "main").contains("already exists"))
            assertEquals(1, postCount)
            featureSha = "other999"
            val failed = try {
                gh.createBranch("o", "r", "feature", "main")
                false
            } catch (e: IllegalStateException) {
                e.message.orEmpty().contains("different commit")
            }
            assertTrue(failed)
            assertTrue(gh.deleteBranch("o", "r", "feature").contains("Deleted branch"))
            assertTrue(gh.deleteBranch("o", "r", "release#1").contains("release#1"))
            assertEquals(2, deleteCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun commitFilesCanDeletePathsAtomicallyWithoutCreatingBlobsForThem() = runBlocking {
        val server = MockWebServer()
        val bodies = java.util.Collections.synchronizedMap(mutableMapOf<String, String>())
        var blobCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer ghp_test_token") return MockResponse().setResponseCode(401)
                val path = request.path.orEmpty()
                val body = request.body.readUtf8()
                if (body.isNotBlank()) bodies[request.method + " " + path] = body
                return when {
                    path == "/repos/o/r/git/ref/heads/work" && request.method == "GET" -> MockResponse().setBody("""{"object":{"sha":"basecommit"}}""")
                    path == "/repos/o/r/git/commits/basecommit" && request.method == "GET" -> MockResponse().setBody("""{"tree":{"sha":"basetree"}}""")
                    path == "/repos/o/r/git/trees/basetree?recursive=1" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":[{"path":"src/A.kt","type":"blob","mode":"100755"},{"path":"docs/old.md","type":"blob","mode":"120000"}],"truncated":false}""")
                    path == "/repos/o/r/git/blobs" && request.method == "POST" -> {
                        blobCount += 1
                        MockResponse().setBody("""{"sha":"blob$blobCount"}""")
                    }
                    path == "/repos/o/r/git/trees" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newtree"}""")
                    path == "/repos/o/r/git/commits" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newcommit123456","html_url":"https://example.test/commit/newcommit123456"}""")
                    path == "/repos/o/r/git/refs/heads/work" && request.method == "PATCH" -> MockResponse().setBody("""{"ref":"refs/heads/work"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val result = gh.commitFiles("o", "r", "work", "test", listOf("src/A.kt" to "updated"), listOf("docs/old.md"))
            assertTrue(result.contains("1 write(s), 1 deletion(s)"))
            assertEquals(1, blobCount)
            val treeBody = bodies["POST /repos/o/r/git/trees"].orEmpty()
            assertTrue(treeBody, treeBody.contains("\"path\":\"docs/old.md\""))
            assertTrue(treeBody, treeBody.contains("\"sha\":null"))
            assertTrue(treeBody, treeBody.contains("\"mode\":\"120000\""))
        } finally {
            server.shutdown()
        }
    }


    @Test fun commitFilesAcceptsExplicitExecutableAndSymlinkModes() = runBlocking {
        val server = MockWebServer()
        val bodies = java.util.Collections.synchronizedMap(mutableMapOf<String, String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = request.body.readUtf8()
                if (body.isNotBlank()) bodies[request.method + " " + path] = body
                return when {
                    path == "/repos/o/r/git/ref/heads/work" && request.method == "GET" -> MockResponse().setBody("""{"object":{"sha":"basecommit"}}""")
                    path == "/repos/o/r/git/commits/basecommit" && request.method == "GET" -> MockResponse().setBody("""{"tree":{"sha":"basetree"}}""")
                    path == "/repos/o/r/git/trees/basetree?recursive=1" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":[],"truncated":false}""")
                    path == "/repos/o/r/git/blobs" && request.method == "POST" -> MockResponse().setBody("""{"sha":"blob${bodies.size}"}""")
                    path == "/repos/o/r/git/trees" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newtree"}""")
                    path == "/repos/o/r/git/commits" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newcommit123456","html_url":"https://example.test/commit/newcommit123456"}""")
                    path == "/repos/o/r/git/refs/heads/work" && request.method == "PATCH" -> MockResponse().setBody("""{"ref":"refs/heads/work"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString())
            gh.commitFiles(
                "o", "r", "work", "modes",
                listOf("bin/run.sh" to "#!/bin/sh\n", "latest" to "bin/run.sh"),
                fileModes = mapOf("bin/run.sh" to "100755", "latest" to "120000"),
            )
            val treeBody = bodies["POST /repos/o/r/git/trees"].orEmpty()
            assertTrue(treeBody, treeBody.contains("\"path\":\"bin/run.sh\""))
            assertTrue(treeBody, treeBody.contains("\"mode\":\"100755\""))
            assertTrue(treeBody, treeBody.contains("\"path\":\"latest\""))
            assertTrue(treeBody, treeBody.contains("\"mode\":\"120000\""))
            val invalid = try {
                gh.commitFiles("o", "r", "work", "bad", listOf("x" to "y"), fileModes = mapOf("x" to "040000"))
                false
            } catch (e: IllegalArgumentException) {
                e.message.orEmpty().contains("100644")
            }
            assertTrue(invalid)
        } finally {
            server.shutdown()
        }
    }


    @Test fun atomicCommitPreservesWhitespaceAndAppliesModesToExactPaths() = runBlocking {
        val server = MockWebServer()
        val bodies = java.util.Collections.synchronizedMap(mutableMapOf<String, String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = request.body.readUtf8()
                if (body.isNotBlank()) bodies[request.method + " " + path] = body
                return when {
                    path == "/repos/o/r/git/ref/heads/work" && request.method == "GET" -> MockResponse().setBody("""{"object":{"sha":"basecommit"}}""")
                    path == "/repos/o/r/git/commits/basecommit" && request.method == "GET" -> MockResponse().setBody("""{"tree":{"sha":"basetree"}}""")
                    path == "/repos/o/r/git/trees/basetree?recursive=1" && request.method == "GET" ->
                        MockResponse().setBody("""{"tree":[{"path":"doc.txt","type":"blob","mode":"100644"},{"path":"doc.txt ","type":"blob","mode":"100644"}],"truncated":false}""")
                    path == "/repos/o/r/git/blobs" && request.method == "POST" -> MockResponse().setBody("""{"sha":"blob${bodies.size}"}""")
                    path == "/repos/o/r/git/trees" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newtree"}""")
                    path == "/repos/o/r/git/commits" && request.method == "POST" -> MockResponse().setBody("""{"sha":"newcommit123456","html_url":"https://example.test/c"}""")
                    path == "/repos/o/r/git/refs/heads/work" && request.method == "PATCH" -> MockResponse().setBody("""{"ref":"refs/heads/work"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString())
            gh.commitFiles(
                "o", "r", "work", "exact paths",
                files = listOf("/ latest" to "target", "latest" to "regular"),
                fileModes = mapOf("/ latest" to "120000"),
            )
            val writeTree = bodies["POST /repos/o/r/git/trees"].orEmpty()
            assertTrue(writeTree, writeTree.contains("\"path\":\" latest\""))
            assertTrue(writeTree, writeTree.contains("\"path\":\"latest\""))
            val leadingSpaceEntry = writeTree.substringAfter("\"path\":\" latest\"", "")
            assertTrue(leadingSpaceEntry, leadingSpaceEntry.contains("\"mode\":\"120000\""))
            val plainEntry = writeTree.substringAfter("\"path\":\"latest\"", "")
            assertTrue(plainEntry, plainEntry.contains("\"mode\":\"100644\""))

            bodies.clear()
            gh.commitFiles("o", "r", "work", "delete exact", emptyList(), listOf("doc.txt "))
            val deleteTree = bodies["POST /repos/o/r/git/trees"].orEmpty()
            assertTrue(deleteTree, deleteTree.contains("\"path\":\"doc.txt \""))
            assertTrue(deleteTree, deleteTree.contains("\"sha\":null"))
        } finally {
            server.shutdown()
        }
    }

    @Test fun pullRequestsAndCheckRunsUseOfficialEndpoints() = runBlocking {
        val server = MockWebServer()
        var patchBody = ""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer ghp_test_token") return MockResponse().setResponseCode(401)
                if (request.method == "PATCH" && request.path == "/repos/o/r/pulls/7") patchBody = request.body.readUtf8()
                return when (request.method + " " + request.path) {
                    "GET /repos/o/r/pulls?state=open&per_page=20" ->
                        MockResponse().setBody("""[{"number":7,"title":"Improve agent","state":"open","draft":false,"html_url":"https://example.test/pr/7","head":{"ref":"nexus/test","sha":"headsha123"},"base":{"ref":"main"}}]""")
                    "GET /repos/o/r/pulls/7" ->
                        MockResponse().setBody("""{"number":7,"title":"Improve agent","state":"open","draft":false,"mergeable":true,"html_url":"https://example.test/pr/7","body":"PR body","head":{"ref":"nexus/test","sha":"headsha123"},"base":{"ref":"main"}}""")
                    "PATCH /repos/o/r/pulls/7" ->
                        MockResponse().setBody("""{"number":7,"html_url":"https://example.test/pr/7"}""")
                    "GET /repos/o/r/commits/headsha123/check-runs?per_page=50" ->
                        MockResponse().setBody("""{"check_runs":[{"id":55,"name":"build","status":"completed","conclusion":"success","html_url":"https://example.test/check/55"}]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val listed = gh.listPullRequests("o", "r")
            assertEquals(1, listed.size)
            assertEquals("nexus/test", listed[0].headBranch)
            val viewed = gh.getPullRequest("o", "r", 7)
            assertEquals("headsha123", viewed.headSha)
            assertEquals("true", viewed.mergeable)
            val updated = gh.updatePullRequest("o", "r", 7, "New title", "New body")
            assertTrue(updated.contains("PR #7"))
            assertTrue(patchBody.contains("New title"))
            assertTrue(patchBody.contains("New body"))
            val checks = gh.listCheckRuns("o", "r", viewed.headSha)
            assertEquals(1, checks.size)
            assertEquals("success", checks[0].conclusion)
        } finally {
            server.shutdown()
        }
    }

    @Test fun githubApiReposFilesWorkflowsAndArtifacts() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer ghp_test_token") {
                    return MockResponse().setResponseCode(401).setBody("""{"message":"Bad credentials"}""")
                }
                return when {
                    request.path?.startsWith("/user/repos") == true && request.method == "GET" ->
                        MockResponse().setBody("""[{"full_name":"superman295/NEXUS AI-Advanced","description":"AI agent","default_branch":"main","private":false,"html_url":"https://github.com/superman295/NEXUS AI-Advanced"}]""")
                    request.path?.startsWith("/repos/superman295/app/contents/README.md") == true && request.method == "GET" -> {
                        val b64 = Base64.getEncoder().encodeToString("hello world".toByteArray())
                        MockResponse().setBody("""{"sha":"abc123","content":"$b64"}""")
                    }
                    request.path?.startsWith("/repos/superman295/app/contents/README.md") == true && request.method == "PUT" ->
                        MockResponse().setBody("""{"commit":{"sha":"def4567890"}}""")
                    request.path?.startsWith("/repos/superman295/app/actions/runs?") == true ->
                        MockResponse().setBody("""{"workflow_runs":[{"id":99,"name":"CI","status":"completed","conclusion":"success","head_branch":"main","html_url":"https://github.com/superman295/app/actions/runs/99"}]}""")
                    request.path == "/repos/superman295/app/actions/workflows/ci.yml/dispatches" && request.method == "POST" ->
                        MockResponse().setResponseCode(204)
                    request.path == "/repos/superman295/app/actions/jobs/55/logs" ->
                        MockResponse().setBody("BUILD SUCCESSFUL in 12s")
                    request.path == "/repos/superman295/app/actions/artifacts/77/zip" ->
                        MockResponse().setBody("PK\u0003\u0004fakezip")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val repos = gh.listRepos()
            assertEquals(1, repos.size)
            assertEquals("superman295/NEXUS AI-Advanced", repos[0].fullName)

            val (sha, text) = gh.getFile("superman295", "app", "README.md")
            assertEquals("abc123", sha)
            assertEquals("hello world", text)

            val committed = gh.putFile("superman295", "app", "README.md", "updated", "docs: update", "main", sha)
            assertTrue(committed.contains("def4567890"))

            val runs = gh.listWorkflowRuns("superman295", "app")
            assertEquals(1, runs.size)
            assertEquals("success", runs[0].conclusion)

            val trig = gh.triggerWorkflow("superman295", "app", "ci.yml", "main")
            assertTrue(trig.contains("ci.yml"))

            val logs = gh.getJobLogs("superman295", "app", 55L)
            assertTrue(logs.contains("BUILD SUCCESSFUL"))

            val dest = File(tmp.root, "apk.zip")
            val dl = gh.downloadArtifact("superman295", "app", 77L, dest)
            assertTrue(dl.contains("Downloaded artifact 77"))
            assertTrue(dest.isFile && dest.length() > 0)
        } finally {
            server.shutdown()
        }
    }
    @Test fun workflowSpecificRunsEncodeWorkflowAndBranch() = runBlocking {
        val server = MockWebServer()
        var hit = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.path == "/repos/o/r/actions/workflows/android%20ci.yml/runs?per_page=5&branch=feature%2Fx%20y") {
                    hit = true
                    MockResponse().setBody("""{"workflow_runs":[{"id":42,"name":"Android CI","status":"completed","conclusion":"success","head_branch":"feature/x y","html_url":"https://example.test/run/42","created_at":"2026-12-09T06:00:00Z"}]}""")
                } else MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString())
            val runs = gh.listWorkflowRunsForWorkflow("o", "r", "android ci.yml", "feature/x y", perPage = 5)
            assertTrue(hit)
            assertEquals(1, runs.size)
            assertEquals(42L, runs[0].id)
            assertEquals("2026-12-09T06:00:00Z", runs[0].createdAt)
        } finally {
            server.shutdown()
        }
    }


}
