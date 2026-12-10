package com.nexusai.runtime

import com.nexusai.termux.CommandRiskLevel
import com.nexusai.termux.TermuxRiskClassifier

/** Extra confirmation policy for commands typed directly by the user in the manual runtime console. */
object RuntimeManualSafety {
    data class Assessment(
        val requiresConfirmation: Boolean,
        val destructive: Boolean,
        val installOrPackageChange: Boolean,
    )

    private val explicitDestructivePatterns = listOf(
        Regex("""(?i)(^|[\s;&|])rm\s+"""),
        Regex("""(?i)\b(shred|truncate\s+-s\s*0|wipefs|mkfs)\b|\bdd\s+if="""),
        Regex("""(?i)\b(kill|pkill|killall)\s+"""),
        Regex("""(?i)\b(reboot|poweroff|shutdown)\b"""),
        Regex("""(?i)\bdocker\s+(stop|kill|rm|volume\s+rm|system\s+prune)\b"""),
    )

    fun assess(command: String, runtimeId: String = ""): Assessment {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return Assessment(requiresConfirmation = false, destructive = false, installOrPackageChange = false)
        val baseRisk = TermuxRiskClassifier.classify(trimmed)
        val controlledDockerMutation = runtimeId.startsWith("docker:") &&
            trimmed.lowercase().matches(Regex("^(stop|remove)\\s+\\S+.*"))
        val explicitlyDestructive = explicitDestructivePatterns.any { it.containsMatchIn(trimmed) }
        val destructive = baseRisk == CommandRiskLevel.DESTRUCTIVE || controlledDockerMutation || explicitlyDestructive
        val installOrPackageChange = baseRisk == CommandRiskLevel.INSTALL
        return Assessment(
            requiresConfirmation = destructive || installOrPackageChange,
            destructive = destructive,
            installOrPackageChange = installOrPackageChange,
        )
    }
}
