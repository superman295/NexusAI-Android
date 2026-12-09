package com.nexusai.runtime

import com.nexusai.remote.RemoteServerStore
import com.nexusai.security.SecretRedactor
import java.util.UUID

internal data class DockerContainerRow(val id: String, val name: String, val image: String, val status: String, val managedLabel: String = "") {
    val manageable: Boolean get() = DockerRuntime.CONTAINER_NAME.matches(name) && managedLabel == "true"
}

internal data class DockerRunSpec(
    val image: String,
    val command: String,
    val name: String = "",
    val memory: String = "",
    val cpus: String = "",
    val network: String = "",
)

internal data class DockerContainerPath(val name: String, val path: String)

internal object DockerCommandSupport {
    const val USAGE = "Use docker operations: status; images; ps; run <image> [mem=512m] [cpus=1] [network=none] -- <command>; start <nexus-name> <image> [mem=512m] [cpus=1] [network=none] -- <command>; logs <nexus-name>; stop <nexus-name>; remove <nexus-name> after it stops."

    private val IMAGE = Regex("""^[A-Za-z0-9][A-Za-z0-9._/:@+-]{1,255}$""")
    private val MEMORY = Regex("""^[1-9][0-9]{0,4}[KMGkmg]?$""")

    fun validateImage(image: String) {
        require(IMAGE.matches(image)) { "container image must be a Docker reference without whitespace or shell control characters" }
    }

    fun validateName(name: String) {
        require(DockerRuntime.CONTAINER_NAME.matches(name)) { "container name must start with nexus- and contain only letters, digits, dot, underscore or dash" }
    }

    fun parseRun(commandLine: String, detached: Boolean): DockerRunSpec {
        val verb = if (detached) "start" else "run"
        val split = Regex("""\s+--\s+""").find(commandLine)
            ?: throw IllegalArgumentException("$verb requires ' -- ' before the command inside the container")
        val before = commandLine.substring(0, split.range.first).trim()
        val inner = commandLine.substring(split.range.last + 1).trim()
        require(inner.isNotBlank()) { "container command is required" }
        val tokens = before.split(Regex("""\s+""")).filter { it.isNotBlank() }
        val expected = if (detached) 3 else 2
        require(tokens.size >= expected && tokens.firstOrNull() == verb) { "invalid docker $verb syntax" }
        var index = 1
        val name = if (detached) {
            val value = tokens.getOrNull(index++) ?: throw IllegalArgumentException("container name is required")
            validateName(value)
            value
        } else {
            ""
        }
        val image = tokens.getOrNull(index++) ?: throw IllegalArgumentException("container image is required")
        validateImage(image)
        var memory = ""
        var cpus = ""
        var network = ""
        tokens.drop(index).forEach { token ->
            val parts = token.split('=', limit = 2)
            require(parts.size == 2) { "docker options must be mem=..., cpus=... or network=none/bridge" }
            val value = parts[1]
            when (parts[0]) {
                "mem" -> {
                    require(memory.isEmpty()) { "mem option can only be used once" }
                    require(MEMORY.matches(value)) { "mem must be a positive integer optionally suffixed with K, M or G" }
                    memory = value
                }
                "cpus" -> {
                    require(cpus.isEmpty()) { "cpus option can only be used once" }
                    val n = value.toDoubleOrNull() ?: throw IllegalArgumentException("cpus must be numeric")
                    require(n in 0.1..64.0) { "cpus must be between 0.1 and 64" }
                    cpus = value
                }
                "network" -> {
                    require(network.isEmpty()) { "network option can only be used once" }
                    require(value == "bridge" || value == "none") { "network must be bridge or none; host networking is not allowed" }
                    network = value
                }
                else -> throw IllegalArgumentException("unsupported docker option ${parts[0]}; volumes, privileged mode and host networking are intentionally not exposed")
            }
        }
        return DockerRunSpec(image = image, command = inner, name = name, memory = memory, cpus = cpus, network = network)
    }

    fun parseSingleName(commandLine: String, verb: String): String {
        val tokens = commandLine.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
        require(tokens.size == 2 && tokens[0] == verb) { "invalid docker $verb syntax" }
        validateName(tokens[1])
        return tokens[1]
    }

    private fun q(value: String): String = RemoteServerStore.shellQuote(value)

    fun statusCommand(): String =
        "if command -v docker >/dev/null 2>&1; then echo docker_binary=${'$'}(command -v docker); docker version --format ${q("client={{.Client.Version}} server={{.Server.Version}}")}; else echo 'ERROR: docker CLI not found on the remote host' >&2; exit 1; fi"

    fun imagesCommand(): String = "docker images --format ${q("{{.Repository}}|{{.Tag}}|{{.ID}}|{{.Size}}")}"

    fun psCommand(): String = "docker ps -a --format ${q("{{.ID}}|{{.Names}}|{{.Image}}|{{.Status}}|{{.Label \"com.nexusai.managed\"}}")}"

    fun runCommand(spec: DockerRunSpec, detached: Boolean): String {
        validateImage(spec.image)
        val args = mutableListOf("docker", "run")
        if (detached) {
            validateName(spec.name)
            args += listOf("-d", "--name", spec.name)
        } else {
            args += "--rm"
        }
        // Containers created through this controlled surface get conservative isolation by default.
        args += listOf("--cap-drop=ALL", "--security-opt", "no-new-privileges", "--pids-limit=256", "--label", "com.nexusai.managed=true")
        if (spec.memory.isNotBlank()) args += listOf("--memory", spec.memory)
        if (spec.cpus.isNotBlank()) args += listOf("--cpus", spec.cpus)
        if (spec.network.isNotBlank()) args += listOf("--network", spec.network)
        args += listOf(spec.image, "sh", "-lc", spec.command)
        return args.joinToString(" ") { q(it) }
    }

    private fun managedVerification(name: String): String {
        validateName(name)
        val template = q("""{{index .Config.Labels "com.nexusai.managed"}}""")
        return "managed=${'$'}(docker inspect -f $template ${q(name)} 2>/dev/null || true); " +
            "if [ \"${'$'}managed\" != 'true' ]; then echo 'ERROR: container is not labeled as NEXUS-managed; refusing lifecycle control' >&2; exit 1; fi; "
    }

    fun logsCommand(name: String, tailLines: Int = 200): String {
        validateName(name)
        val tail = tailLines.coerceIn(1, 1000)
        return managedVerification(name) + "docker logs --tail $tail ${q(name)}"
    }

    fun stopCommand(name: String): String {
        validateName(name)
        return managedVerification(name) + "docker stop ${q(name)}"
    }

    fun removeCommand(name: String): String {
        validateName(name)
        return managedVerification(name) + "docker rm ${q(name)}"
    }

    fun parseContainerUri(uri: String): DockerContainerPath {
        require(uri.startsWith("container://")) { "container transfer target must use container://nexus-name/absolute/path" }
        val rest = uri.removePrefix("container://")
        val slash = rest.indexOf('/')
        require(slash > 0) { "container transfer target must include an absolute container path" }
        val name = rest.substring(0, slash)
        validateName(name)
        val path = rest.substring(slash)
        validateContainerPath(path)
        return DockerContainerPath(name, path)
    }

    private fun validateContainerPath(path: String) {
        require(path.startsWith("/")) { "container path must be absolute" }
        require(path.length <= 4096) { "container path is too long" }
        require(path.none { it == '\u0000' || it == '\n' || it == '\r' }) { "container path cannot contain control characters" }
    }

    fun copyToContainerCommand(target: DockerContainerPath, stagePath: String): String =
        managedVerification(target.name) +
            "docker cp ${q(stagePath)} ${q(target.name + ":" + target.path)}; rc=${'$'}?; rm -rf -- ${q(stagePath)}; clean=${'$'}?; " +
            "if [ \"${'$'}clean\" -ne 0 ]; then echo 'WARNING: remote staging cleanup failed after docker cp' >&2; fi; exit ${'$'}rc"

    fun copyFromContainerCommand(target: DockerContainerPath, stagePath: String): String =
        managedVerification(target.name) +
            "docker cp ${q(target.name + ":" + target.path)} ${q(stagePath)}"

    fun cleanupStageCommand(stagePath: String): String = "rm -rf -- ${q(stagePath)}"

    fun parseContainerRows(output: String, limit: Int = 60): List<DockerContainerRow> = output.lineSequence()
        .map { it.trimEnd() }
        .filter { it.isNotBlank() }
        .mapNotNull { line ->
            val parts = line.split('|', limit = 5)
            if (parts.size < 4) return@mapNotNull null
            DockerContainerRow(parts[0].trim(), parts[1].trim(), parts[2].trim(), parts[3].trim(), parts.getOrNull(4)?.trim().orEmpty())
        }
        .take(limit)
        .toList()
}

/**
 * Real Docker surface mediated by an already configured/trusted SSH server. It deliberately exposes a small
 * operation language instead of pretending Docker is a general local runtime or allowing privileged host access.
 */
class DockerRuntime(
    private val serverId: String,
    private val serverLabel: String,
    private val sshTransfer: (suspend (localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long) -> RuntimeExecutionResult)? = null,
    private val remoteExecute: suspend (command: String, timeoutMs: Long) -> RuntimeExecutionResult,
) : UniversalRuntime {
    private val id = "docker:$serverId"

    override suspend fun capabilities() = RuntimeCapabilities(
        id = id,
        type = RuntimeType.CONTAINER,
        label = "Docker on $serverLabel",
        available = true,
        verified = false,
        canShell = false,
        canTransferFiles = sshTransfer != null,
        canCancel = true,
        canPersistAfterPhoneSleeps = true,
        resourceClass = "Docker containers on the configured remote Linux server, subject to that host's Docker daemon/resources",
        limitations = "Docker availability is probed on demand with status. Controlled operations only: no arbitrary docker CLI flags, volumes, privileged containers or host networking. Long-running manageable containers must use nexus-* names. File transfer uses SCP staging through the underlying SSH runtime plus docker cp only for container://nexus-name/absolute/path targets; no host path mutation beyond a generated /tmp staging file.",
    )

    override suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult {
        val line = request.command.trim()
        if (line.isBlank()) return error(request.command, "empty docker operation")
        return try {
            val remoteCommand = when {
                line == "status" -> DockerCommandSupport.statusCommand()
                line == "images" -> DockerCommandSupport.imagesCommand()
                line == "ps" -> DockerCommandSupport.psCommand()
                line.startsWith("run ") -> DockerCommandSupport.runCommand(DockerCommandSupport.parseRun(line, detached = false), detached = false)
                line.startsWith("start ") -> DockerCommandSupport.runCommand(DockerCommandSupport.parseRun(line, detached = true), detached = true)
                line.startsWith("logs ") -> DockerCommandSupport.logsCommand(DockerCommandSupport.parseSingleName(line, "logs"))
                line.startsWith("stop ") -> DockerCommandSupport.stopCommand(DockerCommandSupport.parseSingleName(line, "stop"))
                line.startsWith("remove ") -> DockerCommandSupport.removeCommand(DockerCommandSupport.parseSingleName(line, "remove"))
                else -> return error(request.command, DockerCommandSupport.USAGE)
            }
            val remote = remoteExecute(remoteCommand, request.timeoutMs)
            RuntimeExecutionResult(id, request.command, remote.exitCode, remote.stdout, remote.stderr, "ssh-docker", remote.cancelled)
        } catch (e: IllegalArgumentException) {
            error(request.command, "${e.message}\n${DockerCommandSupport.USAGE}")
        }
    }

    private fun error(command: String, message: String) = RuntimeExecutionResult(id, command, -1, "", message, "ssh-docker")

    override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long): RuntimeExecutionResult {
        val backend = sshTransfer ?: return RuntimeExecutionResult(
            id, "container file transfer", -1, "",
            "This Docker runtime has no SSH transfer backend; configure the underlying SSH runtime instead of simulating cloud storage.",
            "ssh-docker",
        )
        val target = try {
            DockerCommandSupport.parseContainerUri(remotePath)
        } catch (e: IllegalArgumentException) {
            return RuntimeExecutionResult(id, "container file transfer", -1, "", "${e.message}", "ssh-docker")
        }
        val stage = "/tmp/nexus-docker-transfer-" + UUID.randomUUID().toString().replace("-", "").take(20)
        return if (upload) {
            uploadThroughStage(localPath, target, stage, backend, timeoutMs)
        } else {
            downloadThroughStage(localPath, target, stage, backend, timeoutMs)
        }
    }

    private suspend fun uploadThroughStage(
        localPath: String,
        target: DockerContainerPath,
        stage: String,
        backend: suspend (String, String, Boolean, Long) -> RuntimeExecutionResult,
        timeoutMs: Long,
    ): RuntimeExecutionResult {
        val staged = try {
            backend(localPath, stage, true, timeoutMs)
        } catch (e: Exception) {
            val cleanupNote = attemptStageCleanup(stage)
            return RuntimeExecutionResult(
                id, "upload $localPath -> container://${target.name}${target.path}", -1, "",
                "SCP staging raised before docker cp: ${SecretRedactor.redact(e.message ?: "unknown scp exception")}; $cleanupNote",
                "termux-scp+ssh-docker",
            )
        }
        if (!staged.success) {
            val cleanupNote = attemptStageCleanup(stage)
            return RuntimeExecutionResult(
                id, "upload $localPath -> container://${target.name}${target.path}", staged.exitCode, staged.stdout,
                "SCP staging to the trusted SSH host failed before docker cp: ${staged.stderr.ifBlank { "unknown scp error" }}; $cleanupNote",
                "termux-scp+ssh-docker",
            )
        }
        val copied = try {
            remoteExecute(DockerCommandSupport.copyToContainerCommand(target, stage), timeoutMs)
        } catch (e: Exception) {
            val cleanupNote = attemptStageCleanup(stage)
            return RuntimeExecutionResult(
                id, "upload $localPath -> container://${target.name}${target.path}", -1, staged.stdout,
                "SSH/docker cp transport raised after SCP staging: ${SecretRedactor.redact(e.message ?: "unknown ssh exception")}; $cleanupNote",
                "termux-scp+ssh-docker",
            )
        }
        return RuntimeExecutionResult(
            id, "upload $localPath -> container://${target.name}${target.path}", copied.exitCode,
            combineOutput(staged.stdout, copied.stdout), combineOutput(staged.stderr, copied.stderr), "termux-scp+ssh-docker",
        )
    }

    private suspend fun downloadThroughStage(
        localPath: String,
        target: DockerContainerPath,
        stage: String,
        backend: suspend (String, String, Boolean, Long) -> RuntimeExecutionResult,
        timeoutMs: Long,
    ): RuntimeExecutionResult {
        val copied = try {
            remoteExecute(DockerCommandSupport.copyFromContainerCommand(target, stage), timeoutMs)
        } catch (e: Exception) {
            val cleanupNote = attemptStageCleanup(stage)
            return RuntimeExecutionResult(
                id, "download container://${target.name}${target.path} -> $localPath", -1, "",
                "SSH/docker cp transport raised before download: ${SecretRedactor.redact(e.message ?: "unknown ssh exception")}; $cleanupNote",
                "ssh-docker",
            )
        }
        if (!copied.success) {
            val cleanupNote = attemptStageCleanup(stage)
            return RuntimeExecutionResult(
                id, "download container://${target.name}${target.path} -> $localPath", copied.exitCode, copied.stdout,
                copied.stderr + "\n" + cleanupNote, "ssh-docker",
            )
        }
        val downloaded = try {
            backend(stage, localPath, false, timeoutMs)
        } catch (e: Exception) {
            val cleanupNote = attemptStageCleanup(stage)
            return RuntimeExecutionResult(
                id, "download container://${target.name}${target.path} -> $localPath", -1, copied.stdout,
                "SCP download raised after docker cp staging: ${SecretRedactor.redact(e.message ?: "unknown scp exception")}; $cleanupNote",
                "ssh-docker+termux-scp",
            )
        }
        val cleanupNote = attemptStageCleanup(stage)
        val cleanupWarning = if (cleanupNote.startsWith("remote staging cleanup succeeded")) "" else "\n$cleanupNote"
        return RuntimeExecutionResult(
            id, "download container://${target.name}${target.path} -> $localPath", downloaded.exitCode,
            combineOutput(copied.stdout, downloaded.stdout), combineOutput(copied.stderr, downloaded.stderr) + cleanupWarning,
            "ssh-docker+termux-scp",
        )
    }

    private suspend fun attemptStageCleanup(stage: String): String {
        val cleanup = runCatching { remoteExecute(DockerCommandSupport.cleanupStageCommand(stage), 10_000) }
        return cleanup.fold(
            onSuccess = { result ->
                if (result.success) {
                    "remote staging cleanup succeeded"
                } else {
                    "remote staging cleanup failed: ${SecretRedactor.redact(result.stderr.ifBlank { result.stdout }.ifBlank { "unknown cleanup error" }).take(300)}"
                }
            },
            onFailure = { e ->
                "remote staging cleanup could not be attempted: ${SecretRedactor.redact(e.message ?: "unknown cleanup exception").take(300)}"
            },
        )
    }

    private fun combineOutput(first: String, second: String): String = listOf(first, second).filter { it.isNotBlank() }.joinToString("\n")

    override suspend fun listProcesses(): String {
        val result = execute(RuntimeExecutionRequest("ps", timeoutMs = 25_000))
        if (!result.success) {
            return "Docker process probe failed on $serverLabel: ${SecretRedactor.redact((result.stderr.ifBlank { result.stdout }).ifBlank { "unknown docker error" }).take(600)}"
        }
        val rows = DockerCommandSupport.parseContainerRows(result.stdout)
        if (rows.isEmpty()) return "No Docker containers were returned by the remote daemon on $serverLabel."
        return rows.joinToString("\n") { row ->
            val manageable = if (row.manageable) "yes" else "no"
            "process=container:${row.name} id=${row.id} image=${row.image} status=${row.status} nexus_manageable=$manageable"
        }
    }

    override suspend fun processLogs(processId: String, tailLines: Int): String {
        val name = processId.trim().removePrefix("container:")
        return try {
            DockerCommandSupport.validateName(name)
            val result = remoteExecute(DockerCommandSupport.logsCommand(name, tailLines), 30_000)
            if (result.success) {
                val combined = result.stdout + if (result.stderr.isNotBlank()) (if (result.stdout.isBlank()) "" else "\n") + result.stderr else ""
                combined.ifBlank { "container:$name produced no captured log output" }
            } else {
                "ERROR: docker logs failed for container:$name: ${SecretRedactor.redact(result.stderr.ifBlank { result.stdout }).take(500)}"
            }
        } catch (e: IllegalArgumentException) {
            "ERROR: ${e.message}; only nexus-* containers created through this controlled surface expose logs here"
        }
    }

    override suspend fun cancelProcess(processId: String): String {
        val name = processId.trim().removePrefix("container:")
        return try {
            DockerCommandSupport.validateName(name)
            val result = remoteExecute(DockerCommandSupport.stopCommand(name), 30_000)
            val detail = SecretRedactor.redact((result.stdout + if (result.stderr.isNotBlank()) "\n" + result.stderr else "").trim())
            if (result.success) "container:$name stop requested through Docker; docker stop may escalate after its timeout. ${detail.take(400)}".trim() else {
                "ERROR: docker stop failed for container:$name: ${detail.ifBlank { "unknown docker error" }.take(500)}"
            }
        } catch (e: IllegalArgumentException) {
            "ERROR: refusing to stop $processId: ${e.message}"
        }
    }

    companion object {
        val CONTAINER_NAME = Regex("""^nexus-[A-Za-z0-9][A-Za-z0-9_.-]{0,80}$""")
    }
}
