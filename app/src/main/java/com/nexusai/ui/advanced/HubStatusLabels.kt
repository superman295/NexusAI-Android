package com.nexusai.ui.advanced

import com.nexusai.background.BackgroundTaskStatus
import com.nexusai.projects.ProjectType

/** User-facing Portuguese labels for technical states shown in the simplified hub. */
object HubStatusLabels {
    fun background(status: BackgroundTaskStatus): String = when (status) {
        BackgroundTaskStatus.QUEUED -> "na fila"
        BackgroundTaskStatus.RUNNING -> "em execução"
        BackgroundTaskStatus.PAUSED -> "pausada"
        BackgroundTaskStatus.WAITING_NETWORK -> "aguardando internet"
        BackgroundTaskStatus.WAITING_SCREEN_UNLOCK -> "aguardando desbloqueio"
        BackgroundTaskStatus.COMPLETED -> "concluída"
        BackgroundTaskStatus.FAILED -> "falhou"
        BackgroundTaskStatus.CANCELLED -> "cancelada"
    }

    fun generic(status: String): String = when (status.lowercase()) {
        "queued" -> "na fila"
        "running" -> "em execução"
        "paused" -> "pausada"
        "waiting_network" -> "aguardando internet"
        "waiting_screen_unlock" -> "aguardando desbloqueio"
        "completed", "success" -> "concluída"
        "failed", "failure", "error" -> "falhou"
        "cancelled", "canceled" -> "cancelada"
        else -> status
    }

    fun projectType(type: ProjectType): String = when (type) {
        ProjectType.ANDROID -> "Android"
        ProjectType.PYTHON -> "Python"
        ProjectType.JAVASCRIPT -> "JavaScript"
        ProjectType.TYPESCRIPT -> "TypeScript"
        ProjectType.JAVA -> "Java"
        ProjectType.KOTLIN -> "Kotlin"
        ProjectType.CPP -> "C/C++"
        ProjectType.WEB -> "Web"
        ProjectType.MINECRAFT_BEDROCK -> "Minecraft Bedrock"
        ProjectType.CUSTOM -> "Tipo ainda não identificado"
    }
}
