package com.nexusai.reverse

import com.nexusai.remote.RemoteServerStore
import com.nexusai.termux.TermuxBinaryReadResult
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.termux.TermuxCommandResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

/** High-level result of one Craft Anything CLI probe or analysis. */
data class CraftRunResult(
    val success: Boolean,
    val output: String,
    val binaryPath: String = "",
    val evidenceId: String = "",
    val caseId: String = "",
    val casePath: String = "",
)

data class CraftEvidenceSummary(
    val id: String,
    val operation: String,
    val summary: String,
    val confidence: String,
    val authority: String,
    val host: String,
    val limitations: List<String>,
    val coverageStatus: String,
)

data class CraftDoctorSummary(
    val healthy: Boolean?,
    val ok: Int,
    val info: Int,
    val failed: Int,
    val messages: List<String>,
)

data class CraftCapabilitiesSummary(
    val host: String,
    val tools: Int,
    val enginesFound: Int,
    val enginesMissing: List<String>,
)

data class CraftEvidenceListItem(
    val id: String,
    val operation: String,
    val summary: String,
    val confidence: String,
    val authority: String,
    val subjectName: String,
    val subjectSha256: String,
    val coverageStatus: String,
    val limitationCount: Int,
)

data class CraftCaseEvidence(
    val caseId: String,
    val records: List<CraftEvidenceListItem>,
    val total: Int,
    val unknownCount: Int,
)

data class CraftArtifact(
    val name: String,
    val relativePath: String,
    val path: String,
    val kind: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class CraftArtifactInventory(
    val artifacts: List<CraftArtifact>,
    val total: Int,
    val skipped: Int,
)

data class CraftBackgroundJob(
    val processId: String,
    val pid: Int?,
    val caseId: String,
    val casePath: String,
    val command: String,
)

data class CraftBackgroundJobSummary(
    val processId: String,
    val pid: Int?,
    val caseId: String,
    val running: Boolean,
    val exitCode: Int?,
    val startedAtMs: Long,
    val recovered: Boolean = false,
    val completionUnknown: Boolean = false,
    val timedOut: Boolean = false,
    val journalLimited: Boolean = false,
    val queued: Boolean = false,
)

data class CraftBackgroundStatus(
    val processId: String,
    val caseId: String,
    val running: Boolean,
    val exitCode: Int?,
    val result: CraftRunResult?,
    val stdoutTail: String,
    val stderrTail: String,
    val queued: Boolean = false,
    val recovered: Boolean = false,
)

data class CraftAiBackend(
    val name: String,
    val kind: String,
    val model: String,
    val baseUrl: String,
    val enabled: Boolean,
    val keyStored: Boolean,
    val sshHost: String,
)

data class CraftAiBackendReport(
    val configured: List<CraftAiBackend>,
    val detected: List<CraftAiBackend>,
)

data class CraftRebuildCheck(
    val round: Int,
    val check: String,
    val passed: Boolean,
    val skipped: Boolean,
    val similarity: Double?,
    val note: String,
)

data class CraftRebuildManifest(
    val status: String,
    val note: String,
    val request: String,
    val stack: String,
    val targetKind: String,
    val checks: List<CraftRebuildCheck>,
    val lastReply: String,
    val updatedMs: Long,
)

/** Provider/key material copied only after explicit user approval; never put in shell command text. */
data class CraftBackendConfig(
    val name: String,
    val kind: String,
    val model: String,
    val baseUrl: String,
    val apiKey: String,
)

/** Builds the fixed shell commands used by the NEXUS→Craft bridge. Kept pure so quoting is unit-tested. */
object CraftCliCommands {
    const val TERMUX_HOME = "/data/data/com.termux/files/home"
    const val WORKSPACE_ROOT = "$TERMUX_HOME/nexus-re-cases"
    private val CASE_ID = Regex("^[a-z0-9][a-z0-9_.-]{0,80}$")

    fun detectCommand(): String = """
craft=""
if [ -x ${q("$TERMUX_HOME/craft-anything-cli")} ]; then
  craft=${q("$TERMUX_HOME/craft-anything-cli")}
elif command -v craft-anything-cli >/dev/null 2>&1; then
  craft="${'$'}(command -v craft-anything-cli)"
fi
if [ -z "${'$'}craft" ]; then
  echo "Craft Anything CLI not found in Termux. Expected $TERMUX_HOME/craft-anything-cli or craft-anything-cli on PATH." >&2
  exit 2
fi
printf '%s\n' "${'$'}craft"
""".trimIndent()

    fun listCasesCommand(): String = """
root=${q(WORKSPACE_ROOT)}
if [ ! -d "${'$'}root" ]; then
  exit 0
fi
for project in "${'$'}root"/*/craft.cany; do
  [ -d "${'$'}project" ] || continue
  case_dir=${'$'}{project%/craft.cany}
  case_id=${'$'}{case_dir##*/}
  printf '%s\n' "${'$'}case_id"
done
""".trimIndent()

    fun listArtifactsCommand(caseId: String): String {
        requireValidCaseId(caseId)
        return """
pybin=""
if command -v python3 >/dev/null 2>&1; then
  pybin="${'$'}(command -v python3)"
elif [ -x /data/data/com.termux/files/usr/bin/python3 ]; then
  pybin=/data/data/com.termux/files/usr/bin/python3
fi
if [ -z "${'$'}pybin" ]; then
  echo "python3 is required in Termux to inventory controlled case artifacts." >&2
  exit 2
fi
"${'$'}pybin" - ${q(casePath(caseId))} <<'PY'
import hashlib
import json
import os
import sys

root = os.path.realpath(sys.argv[1])
entries = []
skipped = 0
hash_limit = 64 * 1024 * 1024
for dirpath, dirnames, filenames in os.walk(root, followlinks=False):
    dirnames[:] = [d for d in dirnames if not os.path.islink(os.path.join(dirpath, d))]
    for name in filenames:
        path = os.path.join(dirpath, name)
        if os.path.islink(path) or not os.path.isfile(path):
            skipped += 1
            continue
        rel = os.path.relpath(path, root).replace(os.sep, "/")
        size = os.path.getsize(path)
        sha = ""
        if size <= hash_limit:
            h = hashlib.sha256()
            with open(path, "rb") as src:
                while True:
                    chunk = src.read(256 * 1024)
                    if not chunk:
                        break
                    h.update(chunk)
            sha = h.hexdigest()
        lower = rel.lower()
        if lower.startswith("input/"):
            kind = "input-copy"
        elif lower.startswith("craft.cany/evidence/"):
            kind = "evidence-record"
        elif lower.startswith("craft.cany/annotations/"):
            kind = "annotation"
        elif any(part in lower for part in ("export", "output", "report", "generated", "artifact")):
            kind = "produced-artifact"
        else:
            kind = "workspace-file"
        entries.append({"name": name, "relative_path": rel, "path": os.path.realpath(path), "kind": kind, "size_bytes": size, "sha256": sha})
entries.sort(key=lambda item: item["relative_path"])
print(json.dumps({"artifacts": entries[:200], "total": len(entries), "skipped": skipped}, separators=(",", ":")))
PY
""".trimIndent()
    }

    fun simpleCommand(binaryArgs: List<String>): String = detectPrefix() +
        "\nexec \"${'$'}craft\" " + binaryArgs.joinToString(" ") { q(it) }

    fun projectCommand(caseId: String, deep: Boolean, args: List<String>): String {
        requireValidCaseId(caseId)
        val project = projectPath(caseId)
        val full = listOf(if (deep) "--deep" else "--clean-room", "--project", project) + args
        return detectPrefix() + "\nexec \"${'$'}craft\" " + full.joinToString(" ") { q(it) }
    }

    fun aiListCommand(): String = detectPrefix() + "\nexec \"${'$'}craft\" ai list --format json"

    fun aiDetectCommand(): String = detectPrefix() + "\nexec \"${'$'}craft\" ai detect --format json"

    fun aiAddCommand(config: CraftBackendConfig): String {
        requireShortField(config.name, "backend name")
        requireShortField(config.kind, "backend kind")
        if (config.model.isNotBlank()) requireShortField(config.model, "backend model")
        if (config.baseUrl.isNotBlank()) requireValidRemoteUrl(config.baseUrl)
        val args = mutableListOf("ai", "add", config.name, "--kind", config.kind)
        if (config.model.isNotBlank()) args += listOf("--model", config.model)
        if (config.baseUrl.isNotBlank()) args += listOf("--base-url", config.baseUrl)
        args += listOf("--key-env", KEY_ENV_NAME)
        return detectPrefix() + "\nexec \"${'$'}craft\" " + args.joinToString(" ") { q(it) }
    }

    fun aiRemoveCommand(name: String): String {
        requireShortField(name, "backend name")
        return detectPrefix() + "\nexec \"${'$'}craft\" ai remove " + q(name)
    }

    fun aiReplaceKeyCommand(name: String): String {
        requireShortField(name, "backend name")
        return detectPrefix() + "\nexec \"${'$'}craft\" ai key " + q(name) + " --key-env " + KEY_ENV_NAME
    }

    fun aiModelCommand(name: String, model: String): String {
        requireShortField(name, "backend name")
        requireShortField(model, "backend model")
        return detectPrefix() + "\nexec \"${'$'}craft\" ai model " + q(name) + " " + q(model)
    }

    fun aiBuilderCommand(name: String): String {
        requireShortField(name, "backend name")
        return detectPrefix() + "\nexec \"${'$'}craft\" ai builder " + q(name)
    }

    /**
     * Rebuild command whose target and request are read from controlled files at execution time.
     * This keeps user request text and URL query strings out of the durable process journal.
     */
    fun rebuildCommand(
        caseId: String,
        targetControlPath: String,
        requestControlPath: String,
        deep: Boolean,
        rounds: Int,
        backend: String = "",
        buildWith: String = "",
    ): String {
        requireValidCaseId(caseId)
        requireControlledPath(targetControlPath, caseId, "target control file")
        requireControlledPath(requestControlPath, caseId, "request control file")
        if (backend.isNotBlank()) requireShortField(backend, "backend")
        if (buildWith.isNotBlank()) requireShortField(buildWith, "build stack")
        val caseDir = casePath(caseId)
        val rebuildDir = "$caseDir/rebuild"
        val args = buildString {
            append(if (deep) "--deep" else "--clean-room")
            append(" --project ").append(q(projectPath(caseId)))
            append(" rebuild")
            append(" \"${'$'}(cat ").append(q(targetControlPath)).append(")\"")
            append(" \"${'$'}(cat ").append(q(requestControlPath)).append(")\"")
            append(" --project-folder ").append(q(rebuildDir))
            append(" --rounds ").append(rounds.coerceIn(0, 6))
            append(" --unattended")
            if (backend.isNotBlank()) append(" --backend ").append(q(backend))
            if (buildWith.isNotBlank()) append(" --build-with ").append(q(buildWith))
        }
        return detectPrefix() + """

target_ctl=${q(targetControlPath)}
request_ctl=${q(requestControlPath)}
[ -s "${'$'}target_ctl" ] || { echo "Controlled rebuild target file is missing." >&2; exit 3; }
[ -s "${'$'}request_ctl" ] || { echo "Controlled rebuild request file is missing." >&2; exit 3; }
mkdir -p ${q(rebuildDir)} || exit 4
exec "${'$'}craft" $args
""".trimIndent()
    }

    fun rebuildManifestCommand(caseId: String): String {
        requireValidCaseId(caseId)
        val manifest = "${casePath(caseId)}/rebuild/craft.json"
        return """
manifest=${q(manifest)}
if [ ! -f "${'$'}manifest" ]; then
  echo "No rebuild manifest exists for this case yet." >&2
  exit 3
fi
cat "${'$'}manifest"
""".trimIndent()
    }

    fun singleTargetCommand(caseId: String, targetPath: String, deep: Boolean, argsForTarget: (destPath: String) -> List<String>): String {
        requireValidCaseId(caseId)
        requireValidAbsolutePath(targetPath, "target")
        val caseDir = casePath(caseId)
        val inputDir = "$caseDir/input"
        val project = projectPath(caseId)
        val dest = "$inputDir/" + targetFileName(targetPath)
        val analysisArgs = listOf(if (deep) "--deep" else "--clean-room", "--project", project) + argsForTarget(dest)
        val copyBlock = if (targetPath == dest) {
            "# target was already streamed and hash-verified into the controlled input path"
        } else {
            """
src_hash="${'$'}(sha256sum ${q(targetPath)} 2>/dev/null | awk '{print ${'$'}1}')"
if [ -z "${'$'}src_hash" ]; then
  echo "Unable to hash target before copying it into the controlled case workspace." >&2
  exit 4
fi
cp ${q(targetPath)} ${q(dest)} || { echo "Unable to copy target into the controlled case workspace." >&2; exit 5; }
dst_hash="${'$'}(sha256sum ${q(dest)} 2>/dev/null | awk '{print ${'$'}1}')"
if [ "${'$'}src_hash" != "${'$'}dst_hash" ]; then
  echo "Controlled copy hash mismatch; analysis refused." >&2
  exit 6
fi
""".trimIndent()
        }
        return detectPrefix() + """

case_dir=${q(caseDir)}
input_dir=${q(inputDir)}
mkdir -p "${'$'}input_dir" ${q(project)} || exit 3
$copyBlock
exec "${'$'}craft" ${analysisArgs.joinToString(" ") { q(it) }}
""".trimIndent()
    }

    fun compareCommand(caseId: String, leftPath: String, rightPath: String, deep: Boolean, maxRows: Int): String {
        requireValidCaseId(caseId)
        requireValidAbsolutePath(leftPath, "left target")
        requireValidAbsolutePath(rightPath, "right target")
        val caseDir = casePath(caseId)
        val inputDir = "$caseDir/input"
        val project = projectPath(caseId)
        val leftDest = "$inputDir/left-" + targetFileName(leftPath)
        val rightDest = "$inputDir/right-" + targetFileName(rightPath)
        val args = listOf(
            if (deep) "--deep" else "--clean-room", "--project", project,
            "core-archives-compare", "--left", leftDest, "--right", rightDest,
            "--max-rows", maxRows.coerceIn(1, 500).toString(), "--json",
        )
        return detectPrefix() + """

input_dir=${q(inputDir)}
mkdir -p "${'$'}input_dir" ${q(project)} || exit 3
copy_verified() {
  src="${'$'}1"
  dst="${'$'}2"
  src_hash="${'$'}(sha256sum "${'$'}src" 2>/dev/null | awk '{print ${'$'}1}')"
  [ -n "${'$'}src_hash" ] || { echo "Unable to hash comparison input." >&2; exit 4; }
  cp "${'$'}src" "${'$'}dst" || { echo "Unable to copy comparison input into the controlled case workspace." >&2; exit 5; }
  dst_hash="${'$'}(sha256sum "${'$'}dst" 2>/dev/null | awk '{print ${'$'}1}')"
  [ "${'$'}src_hash" = "${'$'}dst_hash" ] || { echo "Controlled comparison copy hash mismatch; analysis refused." >&2; exit 6; }
}
${if (leftPath == leftDest) "# left target already staged and hash-verified" else "copy_verified " + q(leftPath) + " " + q(leftDest)}
${if (rightPath == rightDest) "# right target already staged and hash-verified" else "copy_verified " + q(rightPath) + " " + q(rightDest)}
exec "${'$'}craft" ${args.joinToString(" ") { q(it) }}
""".trimIndent()
    }

    fun casePath(caseId: String): String {
        requireValidCaseId(caseId)
        return "$WORKSPACE_ROOT/$caseId"
    }

    fun projectPath(caseId: String): String = casePath(caseId) + "/craft.cany"

    fun stableCaseId(kind: String, vararg paths: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((kind + "\n" + paths.joinToString("\n")).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        val prefix = kind.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "case" }.take(24)
        return "$prefix-$digest"
    }

    fun targetFileName(path: String): String {
        val lower = path.lowercase()
        val ext = when {
            lower.endsWith(".apk") -> ".apk"
            lower.endsWith(".dex") -> ".dex"
            lower.endsWith(".so") -> ".so"
            lower.endsWith(".zip") -> ".zip"
            lower.endsWith(".jar") -> ".jar"
            lower.endsWith(".aab") -> ".aab"
            lower.contains('.') -> "." + lower.substringAfterLast('.').take(16).replace(Regex("[^a-z0-9]"), "")
            else -> ""
        }
        return "target$ext"
    }

    fun requireValidAbsolutePath(path: String, label: String) {
        require(path.startsWith("/")) { "$label must be an absolute path" }
        require(path.length <= 1000) { "$label path is too long" }
        require(path.none { it == '\u0000' || it == '\n' || it == '\r' }) { "$label path contains unsupported control characters" }
    }

    fun requireValidCaseId(caseId: String) {
        require(CASE_ID.matches(caseId)) { "invalid reverse-engineering case id" }
    }

    fun caseIdFromCommand(command: String): String? =
        Regex("""nexus-re-cases/([a-z0-9][a-z0-9_.-]{0,80})/craft\.cany""")
            .find(command)
            ?.groupValues
            ?.get(1)

    const val KEY_ENV_NAME = "NEXUS_CRAFT_BUILDER_KEY"

    private fun requireControlledPath(path: String, caseId: String, label: String) {
        val root = casePath(caseId) + "/"
        require(path.startsWith(root)) { "$label must stay inside the controlled case workspace" }
        require(path.length <= 1000 && !path.contains('\u0000') && !path.contains('\n') && !path.contains('\r')) { "$label is invalid" }
    }

    private fun requireShortField(value: String, label: String) {
        require(value.isNotBlank() && value.length <= 160) { "$label is required and must be at most 160 chars" }
        require(value.none { it == '\u0000' || it == '\n' || it == '\r' }) { "$label contains unsupported control characters" }
    }

    private fun requireValidRemoteUrl(url: String) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "backend base URL must be http(s)" }
        require(url.length <= 500 && url.none { it == '\u0000' || it == '\n' || it == '\r' || it.isWhitespace() }) { "backend base URL is invalid" }
    }

    private fun detectPrefix(): String = """
if [ -d /data/data/com.termux/files/usr/bin ]; then
  PATH="/data/data/com.termux/files/usr/bin:${'$'}PATH"
  export PATH
fi
craft=""
if [ -x ${q("$TERMUX_HOME/craft-anything-cli")} ]; then
  craft=${q("$TERMUX_HOME/craft-anything-cli")}
elif command -v craft-anything-cli >/dev/null 2>&1; then
  craft="${'$'}(command -v craft-anything-cli)"
fi
if [ -z "${'$'}craft" ]; then
  echo "Craft Anything CLI not found in Termux. Expected $TERMUX_HOME/craft-anything-cli or craft-anything-cli on PATH." >&2
  exit 2
fi
""".trimIndent()

    private fun q(value: String): String = RemoteServerStore.shellQuote(value)
}

/** Parses the JSON emitted by Craft Anything evidence/doctor/capabilities commands. */
object CraftJsonParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun evidence(text: String): CraftEvidenceSummary? {
        val obj = jsonObject(text) ?: return null
        val env = obj["environment"] as? JsonObject
        val coverage = obj["coverage"] as? JsonObject
        val limitations = (obj["limitations"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { el ->
            ((el as? JsonObject)?.get("message") ?: (el as? JsonObject)?.get("code"))?.jsonPrimitive?.contentOrNull
        }.orEmpty()
        return CraftEvidenceSummary(
            id = obj.str("id"),
            operation = obj.str("operation"),
            summary = obj.str("summary"),
            confidence = obj.str("confidence"),
            authority = obj.str("authority"),
            host = env.str("host"),
            limitations = limitations,
            coverageStatus = coverage.str("status"),
        )
    }

    fun evidenceList(text: String, caseId: String): CraftCaseEvidence? {
        val root = jsonObject(text) ?: return null
        val result = (root["result"] as? JsonObject) ?: root
        val records = (result["records"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { el ->
            val rec = el as? JsonObject ?: return@mapNotNull null
            val subject = rec["subject"] as? JsonObject
            val coverage = rec["coverage"] as? JsonObject
            CraftEvidenceListItem(
                id = rec.str("evidence_id").ifBlank { rec.str("id") },
                operation = rec.str("operation"),
                summary = rec.str("summary"),
                confidence = rec.str("confidence"),
                authority = rec.str("authority"),
                subjectName = subject.str("name"),
                subjectSha256 = subject.str("sha256"),
                coverageStatus = coverage.str("status"),
                limitationCount = (rec["limitations"] as? kotlinx.serialization.json.JsonArray)?.size ?: 0,
            )
        }.orEmpty()
        return CraftCaseEvidence(
            caseId = caseId,
            records = records,
            total = result["total"]?.jsonPrimitive?.intOrNull ?: records.size,
            unknownCount = (result["unknowns"] as? kotlinx.serialization.json.JsonArray)?.size ?: 0,
        )
    }

    fun artifactList(text: String): CraftArtifactInventory? {
        val root = jsonObject(text) ?: return null
        val artifacts = (root["artifacts"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            CraftArtifact(
                name = item.str("name"),
                relativePath = item.str("relative_path"),
                path = item.str("path"),
                kind = item.str("kind"),
                sizeBytes = item["size_bytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                sha256 = item.str("sha256"),
            ).takeIf { it.path.startsWith(CraftCliCommands.WORKSPACE_ROOT + "/") && it.relativePath.isNotBlank() }
        }.orEmpty()
        return CraftArtifactInventory(
            artifacts = artifacts,
            total = root["total"]?.jsonPrimitive?.intOrNull ?: artifacts.size,
            skipped = root["skipped"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }

    fun doctor(text: String): CraftDoctorSummary? {
        val obj = jsonObject(text) ?: return null
        val checks = (obj["checks"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        return CraftDoctorSummary(
            healthy = obj["healthy"]?.jsonPrimitive?.booleanOrNull,
            ok = checks.count { it.str("status") == "ok" },
            info = checks.count { it.str("status") == "info" },
            failed = checks.count { it.str("status") !in setOf("ok", "info") },
            messages = checks.mapNotNull { c ->
                val msg = c.str("message")
                val status = c.str("status")
                if (msg.isBlank()) null else "$status: $msg"
            }.take(12),
        )
    }

    fun capabilities(text: String): CraftCapabilitiesSummary? {
        val obj = jsonObject(text) ?: return null
        val engines = (obj["engines"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        return CraftCapabilitiesSummary(
            host = obj.str("host"),
            tools = obj["tools"]?.jsonPrimitive?.intOrNull ?: 0,
            enginesFound = engines.count { it["found"]?.jsonPrimitive?.booleanOrNull == true },
            enginesMissing = engines.filter { it["found"]?.jsonPrimitive?.booleanOrNull != true }.mapNotNull { it.str("id").ifBlank { null } }.take(20),
        )
    }

    fun backendList(text: String, detected: Boolean): List<CraftAiBackend> {
        val root = jsonArray(text) ?: return emptyList()
        return root.mapNotNull { el ->
            val outer = el as? JsonObject ?: return@mapNotNull null
            val item = if (detected) (outer["suggestion"] as? JsonObject) ?: outer else outer
            val name = item.str("name")
            if (name.isBlank()) return@mapNotNull null
            CraftAiBackend(
                name = name,
                kind = item.str("kind"),
                model = item.str("model"),
                baseUrl = item.str("base_url"),
                enabled = item["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                keyStored = item["key_stored"]?.jsonPrimitive?.booleanOrNull ?: false,
                sshHost = item.str("ssh_host"),
            )
        }
    }

    fun rebuildManifest(text: String): CraftRebuildManifest? {
        val root = jsonObject(text) ?: return null
        val target = root["target"] as? JsonObject
        val checks = (root["checks"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            CraftRebuildCheck(
                round = item["round"]?.jsonPrimitive?.intOrNull ?: 0,
                check = item.str("check"),
                passed = item["passed"]?.jsonPrimitive?.booleanOrNull == true,
                skipped = item["skipped"]?.jsonPrimitive?.booleanOrNull == true,
                similarity = item["similarity"]?.jsonPrimitive?.doubleOrNull,
                note = item.str("note"),
            )
        }.orEmpty()
        return CraftRebuildManifest(
            status = root.str("status"),
            note = root.str("note"),
            request = root.str("request"),
            stack = root.str("stack"),
            targetKind = target.str("kind"),
            checks = checks,
            lastReply = root.str("last_reply"),
            updatedMs = root["updated_ms"]?.jsonPrimitive?.longOrNull ?: 0L,
        )
    }

    private fun jsonArray(text: String): kotlinx.serialization.json.JsonArray? = runCatching {
        json.parseToJsonElement(text.trim()).jsonArray
    }.getOrNull()

    private fun jsonObject(text: String): JsonObject? = runCatching {
        json.parseToJsonElement(text.trim()).jsonObject
    }.getOrNull()

    private fun JsonObject?.str(key: String): String =
        this?.get(key)?.jsonPrimitive?.contentOrNull.orEmpty()
}

/** Pinned Android/NDK Craft CLI distribution built from the audited upstream commit. */
object CraftAndroidDistribution {
    const val UPSTREAM_COMMIT = "c4412fce8bdec458df093e0e1fcd2a2090105159"
    const val VERSION_LABEL = "0.7.0+c4412fce-android-ndk27"
    private const val RELEASE_BASE = "https://github.com/superman295/NexusAI-Android/releases/download/v6.0.0-alpha26"

    data class Asset(val abi: String, val fileName: String, val sha256: String) {
        val url: String get() = "$RELEASE_BASE/$fileName"
    }

    val assets = listOf(
        Asset("aarch64", "craft-anything-cli-0.7.0-c4412fce-android-arm64", "d162e6ad4c55830942f6c87b10dd8082be672433d61631d957f2f3f8d795a30c"),
        Asset("x86_64", "craft-anything-cli-0.7.0-c4412fce-android-x86_64", "7ab1d05990395abc6fc026e3ab09c1099c14405752950bbfadcf16b7edc6e8d0"),
    )

    fun assetForAbi(abi: String): Asset? {
        val normalized = abi.trim().lowercase()
        return assets.firstOrNull { it.abi == normalized }
            ?: if (normalized == "arm64") assets.firstOrNull { it.abi == "aarch64" } else null
    }

    fun installCommand(asset: Asset): String {
        val url = RemoteServerStore.shellQuote(asset.url)
        val expected = RemoteServerStore.shellQuote(asset.sha256)
        return """
set -eu
out="${'$'}HOME/craft-anything-cli"
tmp="${'$'}out.download"
if command -v curl >/dev/null 2>&1; then
  curl -fL --retry 2 --connect-timeout 15 -o "${'$'}tmp" $url
elif command -v wget >/dev/null 2>&1; then
  wget -O "${'$'}tmp" $url
else
  echo "curl or wget is required in Termux to download the pinned Craft Anything Android build." >&2
  exit 10
fi
printf '%s  %s\n' $expected "${'$'}tmp" | sha256sum -c - >/dev/null || {
  echo "Pinned Craft Anything download hash mismatch; refusing to install it." >&2
  rm -f "${'$'}tmp"
  exit 11
}
mv "${'$'}tmp" "${'$'}out"
chmod 700 "${'$'}out"
"${'$'}out" --version
""".trimIndent()
    }
}

/** Executes pinned Craft Anything CLI commands through the existing authenticated Termux bridge. */
class CraftCliBridge(private val termux: TermuxCommandBridge) {
    private fun renderFailure(result: TermuxCommandResult): String =
        "Craft command failed (exit ${result.exitCode}${if (result.timedOut) ", timed out" else ""}).\n" +
            (if (result.stderr.isNotBlank()) result.stderr.take(2400) else result.stdout.take(1600))

    suspend fun detectBinary(): String? {
        val res = termux.execute(TermuxCommandRequest(CraftCliCommands.detectCommand(), timeoutMs = 10_000))
        if (!res.isSuccess) return null
        return res.stdout.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
    }

    suspend fun detectAbi(): String? {
        val res = termux.execute(TermuxCommandRequest("uname -m", timeoutMs = 10_000))
        if (!res.isSuccess) return null
        return res.stdout.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
    }

    suspend fun installPinnedBinary(): CraftRunResult {
        detectBinary()?.let { existing ->
            return CraftRunResult(true, "Craft Anything CLI is already installed at $existing. Run craft_status for health/capabilities.", existing)
        }
        val abi = detectAbi() ?: return CraftRunResult(false, "Could not detect the Termux CPU architecture with uname -m.")
        val asset = CraftAndroidDistribution.assetForAbi(abi)
            ?: return CraftRunResult(false, "No pinned Craft Anything Android/NDK build exists for Termux architecture '$abi'. Supported: aarch64, x86_64.")
        val res = termux.execute(TermuxCommandRequest(CraftAndroidDistribution.installCommand(asset), timeoutMs = 600_000))
        if (!res.isSuccess) return CraftRunResult(false, renderFailure(res))
        val binary = detectBinary() ?: return CraftRunResult(false, "Installer exited 0 but the pinned Craft Anything CLI is still not detectable. Output: " + res.stdout.take(800))
        val out = buildString {
            append("Pinned Craft Anything Android/NDK CLI installed.\n")
            append("abi: ").append(abi).append('\n')
            append("binary: ").append(binary).append('\n')
            append("version output: ").append(res.stdout.trim()).append('\n')
            append("upstream commit: ").append(CraftAndroidDistribution.UPSTREAM_COMMIT).append('\n')
            append("sha256 verified: ").append(asset.sha256).append('\n')
            append("license: MIT OR Apache-2.0; preserve Craft Anything notices.\n")
        }.trimEnd()
        return CraftRunResult(true, out, binary)
    }

    suspend fun status(includeCapabilities: Boolean): CraftRunResult {
        val binary = detectBinary() ?: return CraftRunResult(false, "Craft Anything CLI is not installed in Termux. Install a verified Android/NDK build first; the official Linux ARM64 release is not Android/Bionic-compatible.")
        val version = runSimple(binary, listOf("--version"), 10_000)
        if (!version.isSuccess) return CraftRunResult(false, renderFailure(version), binary)
        val doctor = runSimple(binary, listOf("doctor", "--json"), 45_000)
        val doctorSummary = if (doctor.isSuccess) CraftJsonParser.doctor(doctor.stdout) else null
        val capabilities = if (includeCapabilities) runSimple(binary, listOf("--deep", "capabilities", "--json"), 60_000) else null
        val caps = capabilities?.takeIf { it.isSuccess }?.let { CraftJsonParser.capabilities(it.stdout) }
        val out = buildString {
            append("Craft Anything bridge status\n")
            append("binary: ").append(binary).append('\n')
            append("version: ").append(version.stdout.trim()).append('\n')
            if (doctorSummary != null) {
                append("doctor: healthy=").append(doctorSummary.healthy).append(" ok=").append(doctorSummary.ok)
                    .append(" optional/info=").append(doctorSummary.info).append(" failed=").append(doctorSummary.failed).append('\n')
                if (doctorSummary.messages.isNotEmpty()) {
                    append("doctor checks:\n")
                    doctorSummary.messages.forEach { append("- ").append(it).append('\n') }
                }
            } else {
                append("doctor: unavailable").append(if (doctor.stderr.isNotBlank()) " — " + doctor.stderr.take(300) else "").append('\n')
            }
            if (caps != null) {
                append("capabilities: host=").append(caps.host).append(" tools=").append(caps.tools)
                    .append(" optional_engines_found=").append(caps.enginesFound).append('\n')
                if (caps.enginesMissing.isNotEmpty()) append("missing optional engines: ").append(caps.enginesMissing.joinToString(", ")).append('\n')
            } else if (includeCapabilities) {
                append("capabilities: unavailable")
                if (capabilities != null && capabilities.stderr.isNotBlank()) append(" — ").append(capabilities.stderr.take(300))
                append('\n')
            }
        }.trimEnd()
        return CraftRunResult(doctorSummary?.healthy != false, out, binary)
    }

    suspend fun analyze(caseId: String, targetPath: String, analysis: String, deep: Boolean, query: String, limit: Int, timeoutMs: Long): CraftRunResult {
        val argsForTarget: (String) -> List<String> = when (analysis) {
            "triage" -> { dest -> listOf("core-target-triage", "--path", dest, "--json") }
            "apk" -> { dest -> listOf("android-package-show", "--path", dest, "--json") }
            "components" -> { dest -> listOf("android-components-list", "--path", dest, "--limit", limit.coerceIn(1, 500).toString(), "--json") }
            "classes" -> { dest -> listOf("android-classes-find", "--path", dest, "--query", query, "--limit", limit.coerceIn(1, 500).toString(), "--json") }
            "native_sections" -> { dest -> listOf("native-sections-list", dest, "--json") }
            "native_functions" -> { dest -> listOf("native-functions-list", dest, "--limit", limit.coerceIn(1, 500).toString(), "--json") }
            else -> return CraftRunResult(false, "Unknown analysis '$analysis'. Use triage, apk, components, classes, native_sections or native_functions.")
        }
        val stagedTarget = stageTargetIfNeeded(caseId, targetPath, CraftCliCommands.targetFileName(targetPath))
        val cmd = CraftCliCommands.singleTargetCommand(caseId, stagedTarget, deep, argsForTarget)
        val res = termux.execute(TermuxCommandRequest(cmd, timeoutMs = timeoutMs.coerceIn(10_000, 600_000)))
        if (!res.isSuccess) return CraftRunResult(false, renderFailure(res), caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
        val ev = CraftJsonParser.evidence(res.stdout)
            ?: return CraftRunResult(false, "Craft exited 0 but did not return valid evidence JSON. First output: " + res.stdout.take(800), caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
        return CraftRunResult(true, renderEvidence(ev, caseId), evidenceId = ev.id, caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
    }

    suspend fun compare(caseId: String, leftPath: String, rightPath: String, deep: Boolean, maxRows: Int, timeoutMs: Long): CraftRunResult {
        val stagedLeft = stageTargetIfNeeded(caseId, leftPath, "left-" + CraftCliCommands.targetFileName(leftPath))
        val stagedRight = stageTargetIfNeeded(caseId, rightPath, "right-" + CraftCliCommands.targetFileName(rightPath))
        val cmd = CraftCliCommands.compareCommand(caseId, stagedLeft, stagedRight, deep, maxRows)
        val res = termux.execute(TermuxCommandRequest(cmd, timeoutMs = timeoutMs.coerceIn(10_000, 600_000)))
        if (!res.isSuccess) return CraftRunResult(false, renderFailure(res), caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
        val ev = CraftJsonParser.evidence(res.stdout)
            ?: return CraftRunResult(false, "Craft exited 0 but did not return valid comparison evidence JSON. First output: " + res.stdout.take(800), caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
        return CraftRunResult(true, renderEvidence(ev, caseId), evidenceId = ev.id, caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
    }

    suspend fun startAnalysisBackground(caseId: String, targetPath: String, analysis: String, deep: Boolean, query: String, limit: Int): CraftBackgroundJob {
        val argsForTarget: (String) -> List<String> = when (analysis) {
            "triage" -> { dest -> listOf("core-target-triage", "--path", dest, "--json") }
            "apk" -> { dest -> listOf("android-package-show", "--path", dest, "--json") }
            "components" -> { dest -> listOf("android-components-list", "--path", dest, "--limit", limit.coerceIn(1, 500).toString(), "--json") }
            "classes" -> { dest -> listOf("android-classes-find", "--path", dest, "--query", query, "--limit", limit.coerceIn(1, 500).toString(), "--json") }
            "native_sections" -> { dest -> listOf("native-sections-list", dest, "--json") }
            "native_functions" -> { dest -> listOf("native-functions-list", dest, "--limit", limit.coerceIn(1, 500).toString(), "--json") }
            else -> throw IllegalArgumentException("Unknown analysis '$analysis'. Use triage, apk, components, classes, native_sections or native_functions.")
        }
        val stagedTarget = stageTargetIfNeeded(caseId, targetPath, CraftCliCommands.targetFileName(targetPath))
        val cmd = CraftCliCommands.singleTargetCommand(caseId, stagedTarget, deep, argsForTarget)
        return startBackgroundCommand(caseId, cmd)
    }

    suspend fun startCompareBackground(caseId: String, leftPath: String, rightPath: String, deep: Boolean, maxRows: Int): CraftBackgroundJob {
        val stagedLeft = stageTargetIfNeeded(caseId, leftPath, "left-" + CraftCliCommands.targetFileName(leftPath))
        val stagedRight = stageTargetIfNeeded(caseId, rightPath, "right-" + CraftCliCommands.targetFileName(rightPath))
        return startBackgroundCommand(caseId, CraftCliCommands.compareCommand(caseId, stagedLeft, stagedRight, deep, maxRows))
    }

    suspend fun listBackgroundJobs(): List<CraftBackgroundJobSummary> =
        termux.listProcesses().mapNotNull { process ->
            val caseId = CraftCliCommands.caseIdFromCommand(process.command) ?: return@mapNotNull null
            CraftBackgroundJobSummary(
                processId = process.id,
                pid = process.pid,
                caseId = caseId,
                running = process.running,
                exitCode = process.exitCode,
                startedAtMs = process.startedAtMs,
                recovered = process.recovered,
                completionUnknown = process.completionUnknown,
                timedOut = process.timedOut,
                journalLimited = process.journalLimited,
                queued = process.queued,
            )
        }

    suspend fun backgroundStatus(processId: String): CraftBackgroundStatus {
        val info = termux.listProcesses().firstOrNull { it.id == processId }
        val log = termux.processLog(processId, 500)
            ?: return CraftBackgroundStatus(processId, "", false, null, CraftRunResult(false, "Craft background process $processId is not known to the authenticated Termux bridge. If the bridge restarted, inspect the persisted case/evidence instead of assuming the process survived."), "", "")
        val caseId = info?.command?.let(CraftCliCommands::caseIdFromCommand).orEmpty()
        val result = if (log.running || log.queued) {
            null
        } else if (log.completionUnknown) {
            CraftRunResult(false, "Craft background process disappeared without a durable exit-status record (bridge-reported exit ${log.exitCode}). The process is not assumed to have completed successfully; inspect persisted case/evidence before retrying.", caseId = caseId, casePath = if (caseId.isBlank()) "" else CraftCliCommands.casePath(caseId))
        } else if (log.journalLimited) {
            CraftRunResult(false, "Craft background process was stopped because its durable output journal exceeded the server safety bound (exit ${log.exitCode}). No result is claimed.", caseId = caseId, casePath = if (caseId.isBlank()) "" else CraftCliCommands.casePath(caseId))
        } else if (log.exitCode == 0) {
            val ev = CraftJsonParser.evidence(log.stdout)
            if (ev != null && caseId.isNotBlank()) {
                CraftRunResult(true, renderEvidence(ev, caseId), evidenceId = ev.id, caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
            } else {
                CraftRunResult(false, "Craft background process exited 0 but did not return valid evidence JSON. Output tail: " + log.stdout.takeLast(800), caseId = caseId, casePath = if (caseId.isBlank()) "" else CraftCliCommands.casePath(caseId))
            }
        } else {
            CraftRunResult(false, "Craft background process failed or was cancelled (exit ${log.exitCode}).\n" + (log.stderr.ifBlank { log.stdout }).takeLast(1600), caseId = caseId, casePath = if (caseId.isBlank()) "" else CraftCliCommands.casePath(caseId))
        }
        return CraftBackgroundStatus(
            processId = processId,
            caseId = caseId,
            running = log.running,
            exitCode = log.exitCode,
            result = result,
            stdoutTail = log.stdout.takeLast(1200),
            stderrTail = log.stderr.takeLast(1200),
            queued = log.queued,
            recovered = log.recovered,
        )
    }

    suspend fun cancelBackground(processId: String): String = termux.cancelProcess(processId)

    private suspend fun startBackgroundCommand(caseId: String, command: String, timeoutMs: Long = 15_000): CraftBackgroundJob {
        CraftCliCommands.requireValidCaseId(caseId)
        val existing = listBackgroundJobs().firstOrNull { it.caseId == caseId && (it.running || it.queued) }
        if (existing != null) {
            throw IllegalStateException("A Craft background process is already running or queued for case $caseId (process ${existing.processId}). Open or cancel it before starting another analysis in the same case.")
        }
        if (!termux.pingHttpBridge()) {
            throw IllegalStateException("Background Craft execution requires the authenticated Termux HTTP bridge; the fallback RUN_COMMAND transport cannot expose a cancellable process id.")
        }
        val res = termux.execute(TermuxCommandRequest(command, timeoutMs = timeoutMs, background = true))
        if (!res.isSuccess || res.transport != "http_bridge") {
            throw IllegalStateException("Could not start Craft in the managed Termux background queue: " + renderFailure(res))
        }
        return CraftBackgroundJob(
            processId = res.id,
            pid = res.backgroundPid,
            caseId = caseId,
            casePath = CraftCliCommands.casePath(caseId),
            command = command,
        )
    }

    suspend fun backendReport(): CraftAiBackendReport {
        val list = termux.execute(TermuxCommandRequest(CraftCliCommands.aiListCommand(), timeoutMs = 20_000))
        if (!list.isSuccess) throw IllegalStateException(renderFailure(list))
        val detect = termux.execute(TermuxCommandRequest(CraftCliCommands.aiDetectCommand(), timeoutMs = 45_000))
        return CraftAiBackendReport(
            configured = CraftJsonParser.backendList(list.stdout, detected = false),
            detected = if (detect.isSuccess) CraftJsonParser.backendList(detect.stdout, detected = true) else emptyList(),
        )
    }

    /**
     * Configures Craft's own backend store through `ai add`/`ai key`. The key travels only in the
     * authenticated bridge's environment map and is never inserted into shell text; this requires HTTP bridge.
     */
    suspend fun configureBackend(config: CraftBackendConfig): CraftRunResult {
        if (config.apiKey.isBlank()) return CraftRunResult(false, "The selected NEXUS provider has no saved API key. Configure the provider key in NEXUS settings first.")
        if (!termux.pingHttpBridge()) return CraftRunResult(false, "Secure Craft backend configuration requires the authenticated Termux HTTP bridge; the RUN_COMMAND fallback would expose environment material in shell text and is refused.")
        val existing = backendReport().configured.firstOrNull { it.name.equals(config.name, ignoreCase = true) }
        val env = mapOf(CraftCliCommands.KEY_ENV_NAME to config.apiKey)
        var incompatible = false
        if (existing != null) {
            val existingBase = existing.baseUrl.trimEnd('/')
            val configBase = config.baseUrl.trimEnd('/')
            incompatible = !existing.kind.equals(config.kind, ignoreCase = true) || existingBase != configBase
        }
        if (incompatible && existing != null) {
            val removed = termux.execute(TermuxCommandRequest(CraftCliCommands.aiRemoveCommand(existing.name), timeoutMs = 30_000))
            if (!removed.isSuccess) return CraftRunResult(false, "Existing Craft backend has a different kind/endpoint and could not be replaced.\n" + renderFailure(removed))
        }
        val firstCommand = if (existing == null || incompatible) {
            CraftCliCommands.aiAddCommand(config)
        } else {
            CraftCliCommands.aiReplaceKeyCommand(existing.name)
        }
        val first = termux.execute(TermuxCommandRequest(firstCommand, timeoutMs = 60_000, env = env))
        if (!first.isSuccess) return CraftRunResult(false, "Craft backend key/configuration failed.\n" + renderFailure(first))
        if (config.model.isNotBlank()) {
            val model = termux.execute(TermuxCommandRequest(CraftCliCommands.aiModelCommand(config.name, config.model), timeoutMs = 30_000))
            if (!model.isSuccess) return CraftRunResult(false, "Craft backend was saved but model selection failed.\n" + renderFailure(model))
        }
        val builder = termux.execute(TermuxCommandRequest(CraftCliCommands.aiBuilderCommand(config.name), timeoutMs = 30_000))
        if (!builder.isSuccess) return CraftRunResult(false, "Craft backend was saved but selecting it as builder failed.\n" + renderFailure(builder))
        return CraftRunResult(
            true,
            "Craft rebuild backend configured without exposing the key in shell commands or logs.\n" +
                "backend: ${config.name}\nkind: ${config.kind}\nmodel: ${config.model.ifBlank { "backend default" }}\n" +
                (if (config.baseUrl.isNotBlank()) "base_url: ${config.baseUrl}\n" else "") +
                "The key is stored by Craft Anything in its owner-only backend store; use Craft's ai key --forget flow to remove it.",
        )
    }

    suspend fun startRebuildBackground(
        caseId: String,
        target: String,
        request: String,
        deep: Boolean,
        rounds: Int,
        backend: String = "",
        buildWith: String = "",
    ): CraftBackgroundJob {
        CraftCliCommands.requireValidCaseId(caseId)
        val cleanTarget = target.trim()
        val cleanRequest = request.trim()
        require(cleanRequest.isNotBlank() && cleanRequest.length <= 4000) { "rebuild request is required and must be at most 4000 chars" }
        val isUrl = cleanTarget.startsWith("https://") || cleanTarget.startsWith("http://")
        require(isUrl || cleanTarget == "-" || cleanTarget.startsWith("/")) { "rebuild target must be an http(s) URL, '-' or an absolute local path" }
        if (cleanTarget.startsWith("/")) CraftCliCommands.requireValidAbsolutePath(cleanTarget, "rebuild target")
        val effectiveTarget = if (cleanTarget.startsWith("/")) {
            stageTargetIfNeeded(caseId, cleanTarget, CraftCliCommands.targetFileName(cleanTarget))
        } else {
            cleanTarget
        }
        val targetControl = stageControlText(caseId, "rebuild-target.txt", effectiveTarget)
        val requestControl = stageControlText(caseId, "rebuild-request.txt", cleanRequest)
        val cmd = CraftCliCommands.rebuildCommand(caseId, targetControl, requestControl, deep, rounds, backend, buildWith)
        return startBackgroundCommand(caseId, cmd, timeoutMs = 600_000)
    }

    suspend fun rebuildManifest(caseId: String): CraftRebuildManifest {
        CraftCliCommands.requireValidCaseId(caseId)
        val res = termux.execute(TermuxCommandRequest(CraftCliCommands.rebuildManifestCommand(caseId), timeoutMs = 15_000))
        if (!res.isSuccess) throw IllegalStateException(renderFailure(res))
        return CraftJsonParser.rebuildManifest(res.stdout)
            ?: throw IllegalStateException("Rebuild manifest exists but is not valid Craft JSON. First output: " + res.stdout.take(800))
    }

    fun renderRebuildManifest(manifest: CraftRebuildManifest, caseId: String): String = buildString {
        append("Craft rebuild pipeline\n")
        append("case: ").append(caseId).append('\n')
        append("status: ").append(manifest.status.ifBlank { "unknown" }).append('\n')
        if (manifest.note.isNotBlank()) append("note: ").append(manifest.note).append('\n')
        if (manifest.stack.isNotBlank()) append("stack: ").append(manifest.stack).append('\n')
        if (manifest.targetKind.isNotBlank()) append("target_kind: ").append(manifest.targetKind).append('\n')
        if (manifest.checks.isNotEmpty()) {
            append("checks:\n")
            manifest.checks.takeLast(8).forEach { check ->
                append("- round ").append(check.round).append(": ").append(check.check.ifBlank { "check" })
                    .append(if (check.passed) " passed" else if (check.skipped) " skipped" else " failed")
                check.similarity?.let { append(" similarity=").append(it.toInt()).append('%') }
                if (check.note.isNotBlank()) append(" — ").append(check.note.take(240))
                append('\n')
            }
        } else {
            append("checks: none recorded yet\n")
        }
        if (manifest.lastReply.isNotBlank()) append("last_reply: ").append(manifest.lastReply.take(600)).append('\n')
        append("Stages are produced by Craft Anything's real Study → Build → Check → Refine → Ready workflow. Ready is reported only from the persisted manifest, never inferred by NEXUS.")
    }.trimEnd()

    /** Writes small control files through the authenticated binary endpoint so request/target text is not embedded in durable shell commands. */
    private suspend fun stageControlText(caseId: String, name: String, text: String): String {
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        require(safeName.isNotBlank()) { "invalid control file name" }
        val remote = CraftCliCommands.casePath(caseId) + "/control/" + safeName
        val tmp = File.createTempFile("nexus-craft-control", ".txt")
        try {
            tmp.writeText(text, Charsets.UTF_8)
            val result = termux.writeBinaryFile(tmp, remote)
            if (!result.success) {
                throw IllegalStateException("Could not stage controlled rebuild input through the authenticated bridge: " + result.error.ifBlank { "unknown transfer error" })
            }
            return result.path.ifBlank { remote }
        } finally {
            tmp.delete()
        }
    }

    suspend fun listCases(): List<String> {
        val res = termux.execute(TermuxCommandRequest(CraftCliCommands.listCasesCommand(), timeoutMs = 15_000))
        if (!res.isSuccess) throw IllegalStateException(renderFailure(res))
        return res.stdout.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .toList()
    }

    suspend fun evidenceItems(caseId: String): CraftCaseEvidence {
        CraftCliCommands.requireValidCaseId(caseId)
        val cmd = CraftCliCommands.projectCommand(caseId, deep = false, listOf("core-evidence-show", "--detail", "summary", "--json"))
        val res = termux.execute(TermuxCommandRequest(cmd, timeoutMs = 45_000))
        if (!res.isSuccess) throw IllegalStateException(renderFailure(res))
        return CraftJsonParser.evidenceList(res.stdout, caseId)
            ?: throw IllegalStateException("Craft exited 0 but did not return valid evidence-list JSON. First output: " + res.stdout.take(800))
    }

    suspend fun artifacts(caseId: String): CraftArtifactInventory {
        CraftCliCommands.requireValidCaseId(caseId)
        val res = termux.execute(TermuxCommandRequest(CraftCliCommands.listArtifactsCommand(caseId), timeoutMs = 60_000))
        if (!res.isSuccess) throw IllegalStateException(renderFailure(res))
        return CraftJsonParser.artifactList(res.stdout)
            ?: throw IllegalStateException("Artifact inventory exited 0 but did not return valid JSON. First output: " + res.stdout.take(800))
    }

    suspend fun exportArtifact(artifact: CraftArtifact, localFile: File): TermuxBinaryReadResult {
        val expectedRoot = CraftCliCommands.WORKSPACE_ROOT + "/"
        if (!artifact.path.startsWith(expectedRoot)) {
            return TermuxBinaryReadResult(false, error = "Refused artifact outside controlled Craft workspace: ${artifact.path}")
        }
        return termux.readBinaryFile(artifact.path, localFile)
    }

    suspend fun evidence(caseId: String, evidenceId: String, detail: String): CraftRunResult {
        val args = mutableListOf("core-evidence-show", "--detail", detail)
        if (evidenceId.isNotBlank()) {
            args += listOf("--evidence-id", evidenceId)
        }
        args += "--json"
        val cmd = CraftCliCommands.projectCommand(caseId, deep = true, args)
        val res = termux.execute(TermuxCommandRequest(cmd, timeoutMs = 45_000))
        if (!res.isSuccess) return CraftRunResult(false, renderFailure(res), caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
        val text = res.stdout.trim()
        val compact = if (text.length <= 12_000) text else text.take(11_000) + "\n… [truncated; use core-evidence-browse in a later MCP integration for paging]"
        return CraftRunResult(true, compact, evidenceId = evidenceId, caseId = caseId, casePath = CraftCliCommands.casePath(caseId))
    }

    /**
     * Files already inside Termux's private home can be copied by the shell. Anything else may be app-private or
     * otherwise inaccessible to Termux, so stream it through the authenticated loopback binary-transfer endpoint.
     */
    suspend fun stageTargetIfNeeded(caseId: String, sourcePath: String, fileName: String): String {
        val caseRoot = CraftCliCommands.casePath(caseId)
        if (sourcePath.startsWith(caseRoot + "/")) return sourcePath
        if (!File(sourcePath).exists()) return sourcePath // already inside Termux or otherwise shell-readable; the generated script copies and verifies it
        val staged = "$caseRoot/input/$fileName"
        val result = termux.writeBinaryFile(File(sourcePath), staged)
        if (!result.success) {
            throw IllegalStateException(
                "Target is app-private or inaccessible to Termux and could not be transferred through the authenticated bridge: " +
                    result.error.ifBlank { "unknown transfer error" },
            )
        }
        return result.path.ifBlank { staged }
    }

    private suspend fun runSimple(binary: String, args: List<String>, timeoutMs: Long): TermuxCommandResult {
        val quotedBinary = RemoteServerStore.shellQuote(binary)
        val command = "exec $quotedBinary " + args.joinToString(" ") { RemoteServerStore.shellQuote(it) }
        return termux.execute(TermuxCommandRequest(command, timeoutMs = timeoutMs))
    }

    private fun renderEvidence(ev: CraftEvidenceSummary, caseId: String): String = buildString {
        append("Craft analysis evidence\n")
        append("evidence_id: ").append(ev.id).append('\n')
        append("operation: ").append(ev.operation).append('\n')
        if (ev.summary.isNotBlank()) append("summary: ").append(ev.summary).append('\n')
        append("confidence: ").append(ev.confidence).append(" | authority: ").append(ev.authority)
        if (ev.host.isNotBlank()) append(" | host: ").append(ev.host)
        append('\n')
        if (ev.coverageStatus.isNotBlank()) append("coverage: ").append(ev.coverageStatus).append('\n')
        append("case: ").append(caseId).append(" | project: ").append(CraftCliCommands.projectPath(caseId)).append('\n')
        if (ev.limitations.isNotEmpty()) {
            append("limitations:\n")
            ev.limitations.take(8).forEach { append("- ").append(it).append('\n') }
        } else {
            append("limitations: none reported by the tool\n")
        }
    }.trimEnd()
}
