package com.nexusai.projects

import com.nexusai.files.AdvancedFileTools
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class ProjectAlreadyExistsException(val existing: ProjectRecord) : IllegalArgumentException(
    "project directory is already imported as '${existing.name}' (id=${existing.id})",
)

/**
 * Persistent JSON-backed store for managed software projects, checkpoints, tasks, logs, and modification history.
 */
class ProjectWorkspaceStore(
    private val storeFile: File,
    private val fileTools: AdvancedFileTools? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val _projects = MutableStateFlow<List<ProjectRecord>>(emptyList())
    val projects: StateFlow<List<ProjectRecord>> = _projects.asStateFlow()

    private var loaded = false

    suspend fun load(): List<ProjectRecord> = mutex.withLock {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    _projects.value = json.decodeFromString<List<ProjectRecord>>(storeFile.readText())
                }
            }
            loaded = true
        }
        _projects.value
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_projects.value))
        tmp.renameTo(storeFile)
    }

    private fun directoryKey(file: File): String = runCatching {
        file.canonicalFile.absolutePath
    }.getOrElse {
        file.absoluteFile.absolutePath
    }.trimEnd(File.separatorChar)

    suspend fun createOrImport(
        name: String,
        localDir: String,
        description: String = "",
        githubRepo: String = "",
        type: ProjectType? = null,
    ): ProjectRecord = mutex.withLock {
        ensureLoadedLocked()
        val dirFile = File(localDir)
        val dirKey = directoryKey(dirFile)
        _projects.value.firstOrNull { directoryKey(File(it.localDir)) == dirKey }?.let { existing ->
            throw ProjectAlreadyExistsException(existing)
        }
        dirFile.mkdirs()

        val analysis = fileTools?.let { runCatching { it.analyzeProject(localDir) }.getOrNull() }
        val langList = analysis?.languages?.keys?.toList().orEmpty()
        val inferredType = type ?: inferType(langList, analysis?.buildSystems.orEmpty(), analysis?.isMinecraftBedrockAddon == true)
        val buildCfg = defaultBuildConfig(inferredType)
        val ts = now()

        val record = ProjectRecord(
            id = UUID.randomUUID().toString().take(8),
            name = name.trim().ifEmpty { dirFile.name },
            description = description.trim(),
            localDir = dirFile.absolutePath,
            githubRepo = githubRepo.trim(),
            type = inferredType,
            languages = langList,
            dependencies = analysis?.dependencies.orEmpty(),
            buildConfig = buildCfg,
            createdAtMs = ts,
            updatedAtMs = ts,
        )
        _projects.value = _projects.value + record
        saveLocked()
        record
    }

    suspend fun get(projectId: String): ProjectRecord? = mutex.withLock {
        ensureLoadedLocked()
        _projects.value.firstOrNull { it.id == projectId }
    }

    suspend fun update(projectId: String, transform: (ProjectRecord) -> ProjectRecord): ProjectRecord? = mutex.withLock {
        ensureLoadedLocked()
        var updated: ProjectRecord? = null
        _projects.value = _projects.value.map { p ->
            if (p.id == projectId) {
                transform(p).copy(updatedAtMs = now()).also { updated = it }
            } else {
                p
            }
        }
        if (updated != null) saveLocked()
        updated
    }

    suspend fun delete(projectId: String): Boolean = mutex.withLock {
        ensureLoadedLocked()
        val before = _projects.value.size
        _projects.value = _projects.value.filterNot { it.id == projectId }
        val removed = _projects.value.size < before
        if (removed) saveLocked()
        removed
    }

    suspend fun recordModification(projectId: String, path: String, action: String, summary: String = "") {
        update(projectId) { p ->
            val mod = ProjectModification(path, action, summary, now())
            val gen = if (action == "create" && path !in p.generatedFiles) p.generatedFiles + path else p.generatedFiles
            p.copy(
                modifications = (p.modifications + mod).takeLast(200),
                generatedFiles = gen.takeLast(200),
            )
        }
    }

    suspend fun appendLog(projectId: String, line: String) {
        update(projectId) { p ->
            p.copy(recentLogs = (p.recentLogs + line).takeLast(200))
        }
    }

    suspend fun addCheckpoint(projectId: String, label: String, summary: String, backupId: String? = null): ProjectCheckpoint? {
        val cp = ProjectCheckpoint(
            id = "cp_${now()}",
            label = label,
            summary = summary,
            backupId = backupId,
            createdAtMs = now(),
        )
        val ok = update(projectId) { p ->
            p.copy(checkpoints = (p.checkpoints + cp).takeLast(50))
        }
        return if (ok != null) cp else null
    }

    suspend fun upsertTask(projectId: String, taskId: String?, title: String, status: String, notes: String = ""): ProjectTask? {
        val id = taskId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().take(8)
        val task = ProjectTask(id = id, title = title, status = status, notes = notes, updatedAtMs = now())
        val ok = update(projectId) { p ->
            val exists = p.tasks.any { it.id == id }
            val next = if (exists) p.tasks.map { if (it.id == id) task else it } else p.tasks + task
            p.copy(tasks = next)
        }
        return if (ok != null) task else null
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    _projects.value = json.decodeFromString<List<ProjectRecord>>(storeFile.readText())
                }
            }
            loaded = true
        }
    }

    companion object {
        fun inferType(languages: List<String>, buildSystems: List<String>, isBedrock: Boolean): ProjectType {
            if (isBedrock || "Minecraft Bedrock Add-on" in buildSystems) return ProjectType.MINECRAFT_BEDROCK
            if ("Gradle" in buildSystems && ("Kotlin" in languages || "Java" in languages)) return ProjectType.ANDROID
            if ("Python" in languages || "Python (pyproject)" in buildSystems || "Python (pip)" in buildSystems) return ProjectType.PYTHON
            if ("TypeScript" in languages) return ProjectType.TYPESCRIPT
            if ("JavaScript" in languages || "Node.js" in buildSystems) return ProjectType.JAVASCRIPT
            if ("C/C++" in languages || "CMake" in buildSystems) return ProjectType.CPP
            if ("Kotlin" in languages) return ProjectType.KOTLIN
            if ("Java" in languages) return ProjectType.JAVA
            if ("HTML" in languages || "CSS" in languages) return ProjectType.WEB
            return ProjectType.CUSTOM
        }

        private val bedrockValidationCommand = """
            python3 - <<'PY'
            import glob, json, re, sys
            uuid_re = re.compile(r'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$')
            errors = []
            files = sorted(glob.glob('**/manifest.json', recursive=True))
            if not files:
                errors.append('missing manifest.json')
            def valid_version(value):
                return isinstance(value, list) and len(value) == 3 and all(isinstance(x, int) and x >= 0 for x in value)
            for path in files:
                try:
                    with open(path, encoding='utf-8') as fh:
                        data = json.load(fh)
                except Exception as exc:
                    errors.append(path + ': invalid JSON: ' + str(exc))
                    continue
                header = data.get('header')
                if not isinstance(header, dict):
                    errors.append(path + ': missing header object')
                    continue
                if not isinstance(header.get('uuid'), str) or not uuid_re.match(header.get('uuid', '')):
                    errors.append(path + ': header uuid missing or not UUID format')
                if not valid_version(header.get('version')):
                    errors.append(path + ': header version must be three non-negative integers')
                modules = data.get('modules')
                if not isinstance(modules, list) or not modules:
                    errors.append(path + ': modules missing or empty')
                    continue
                for index, module in enumerate(modules):
                    if not isinstance(module, dict):
                        errors.append(path + ': module ' + str(index) + ' is not an object')
                        continue
                    if not isinstance(module.get('type'), str) or not module.get('type'):
                        errors.append(path + ': module ' + str(index) + ' missing type')
                    if not isinstance(module.get('uuid'), str) or not uuid_re.match(module.get('uuid', '')):
                        errors.append(path + ': module ' + str(index) + ' uuid missing or not UUID format')
                    if not valid_version(module.get('version')):
                        errors.append(path + ': module ' + str(index) + ' version must be three non-negative integers')
            print('bedrock manifests:', len(files), 'validation errors:', len(errors))
            for error in errors:
                print('ERROR', error)
            sys.exit(1 if errors else 0)
            PY
        """.trimIndent()

        fun defaultBuildConfig(type: ProjectType): ProjectBuildConfig = when (type) {
            ProjectType.ANDROID -> ProjectBuildConfig(
                buildCommand = "./gradlew assembleDebug --console=plain",
                testCommand = "./gradlew testDebugUnitTest --console=plain",
            )
            ProjectType.PYTHON -> ProjectBuildConfig(
                buildCommand = "python3 -m py_compile $(find . -name '*.py' -not -path './.venv/*')",
                testCommand = "pytest",
            )
            ProjectType.TYPESCRIPT -> ProjectBuildConfig(
                buildCommand = "npm run build",
                testCommand = "npm test",
            )
            ProjectType.JAVASCRIPT -> ProjectBuildConfig(
                buildCommand = "node --check index.js",
                testCommand = "npm test",
            )
            ProjectType.CPP -> ProjectBuildConfig(
                buildCommand = "cmake -B build && cmake --build build",
                testCommand = "ctest --test-dir build --output-on-failure",
            )
            ProjectType.MINECRAFT_BEDROCK -> ProjectBuildConfig(
                buildCommand = bedrockValidationCommand,
                testCommand = bedrockValidationCommand,
            )
            else -> ProjectBuildConfig()
        }
    }
}
