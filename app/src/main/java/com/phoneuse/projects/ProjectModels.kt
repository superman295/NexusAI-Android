package com.phoneuse.projects

import kotlinx.serialization.Serializable

@Serializable
enum class ProjectType {
    ANDROID,
    PYTHON,
    JAVASCRIPT,
    TYPESCRIPT,
    JAVA,
    KOTLIN,
    CPP,
    WEB,
    MINECRAFT_BEDROCK,
    CUSTOM,
}

@Serializable
data class ProjectBuildConfig(
    val buildCommand: String = "",
    val testCommand: String = "",
    val runCommand: String = "",
    val cloudWorkflow: String = "",
)

@Serializable
data class ProjectTask(
    val id: String,
    val title: String,
    val status: String = "pending", // pending, in_progress, completed, failed
    val notes: String = "",
    val updatedAtMs: Long = 0L,
)

@Serializable
data class ProjectCheckpoint(
    val id: String,
    val label: String,
    val summary: String,
    val backupId: String? = null,
    val createdAtMs: Long = 0L,
)

@Serializable
data class ProjectModification(
    val path: String,
    val action: String, // create, edit, delete, patch
    val summary: String = "",
    val timestampMs: Long = 0L,
)

@Serializable
data class ProjectRecord(
    val id: String,
    val name: String,
    val description: String = "",
    val localDir: String,
    val githubRepo: String = "",
    val type: ProjectType = ProjectType.CUSTOM,
    val languages: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val assignedAgents: List<String> = listOf("supervisor", "programmer", "tester"),
    val buildConfig: ProjectBuildConfig = ProjectBuildConfig(),
    val tasks: List<ProjectTask> = emptyList(),
    val checkpoints: List<ProjectCheckpoint> = emptyList(),
    val modifications: List<ProjectModification> = emptyList(),
    val generatedFiles: List<String> = emptyList(),
    val recentLogs: List<String> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class CodingPlanStep(
    val id: String,
    val title: String,
    val files: List<String> = emptyList(),
    val status: String = "pending", // pending, in_progress, completed, failed
    val verificationOutput: String = "",
)

@Serializable
data class CodingSessionState(
    val projectId: String,
    val goal: String,
    val steps: List<CodingPlanStep> = emptyList(),
    val consecutiveFailures: Int = 0,
    val lastErrorSignature: String = "",
    val repeatedErrorCount: Int = 0,
    val lastBuildPassed: Boolean = false,
    val lastTestPassed: Boolean = false,
    val buildVerificationRequired: Boolean = false,
    val updatedAtMs: Long = 0L,
)
