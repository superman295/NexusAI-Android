package com.nexusai.skills

import kotlinx.serialization.Serializable

@Serializable
data class AgentSkillManifest(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val description: String = "",
    val author: String = "",
    val source: String = "",
    val dependencies: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val testCommand: String = "sh check.sh",
    val remoteRecommended: Boolean = false,
)

@Serializable
data class InstalledAgentSkill(
    val manifest: AgentSkillManifest,
    val enabled: Boolean = true,
    val instructions: String = "",
    val files: List<String> = emptyList(),
    val installedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)
