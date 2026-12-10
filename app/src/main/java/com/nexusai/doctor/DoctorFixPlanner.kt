package com.nexusai.doctor

import com.nexusai.i18n.tr

/** A safe guided remediation. It opens the official surface where the user can act; Android permissions themselves are never silently granted. */
data class DoctorFixPlan(
    val id: String,
    val titleEn: String,
    val titlePt: String,
    val summaryEn: String,
    val summaryPt: String,
) {
    val title: String get() = tr(titleEn, titleEn, titlePt)
    val summary: String get() = tr(summaryEn, summaryEn, summaryPt)
}

object DoctorFixPlanner {
    const val OPEN_NOTIFICATION_SETTINGS = "open_notification_settings"
    const val OPEN_ACCESSIBILITY_SETTINGS = "open_accessibility_settings"
    const val OPEN_BATTERY_SETTINGS = "open_battery_optimization_settings"
    const val OPEN_WIRELESS_SETTINGS = "open_wireless_settings"
    const val OPEN_TERMUX_APP = "open_termux_app"
    const val OPEN_TERMUX_DOWNLOAD = "open_termux_download"

    val plans: List<DoctorFixPlan> = listOf(
        DoctorFixPlan(
            OPEN_NOTIFICATION_SETTINGS,
            "Open notification settings",
            "Abrir configurações de notificação",
            "Opens NEXUS notification settings so the user can allow notifications. The app does not toggle the permission by itself.",
            "Abre as configurações de notificação do NEXUS para o usuário permitir notificações. O app não altera a permissão sozinho.",
        ),
        DoctorFixPlan(
            OPEN_ACCESSIBILITY_SETTINGS,
            "Open accessibility settings",
            "Abrir configurações de acessibilidade",
            "Opens Android accessibility settings. The user must explicitly enable NEXUS; control with a locked screen is not promised.",
            "Abre as configurações de acessibilidade do Android. O usuário precisa ativar o NEXUS explicitamente; controle com tela bloqueada não é prometido.",
        ),
        DoctorFixPlan(
            OPEN_BATTERY_SETTINGS,
            "Open battery optimization settings",
            "Abrir configurações de otimização de bateria",
            "Opens Android battery optimization settings so the user can choose unrestricted background operation. OEM limits can still apply.",
            "Abre as configurações de otimização de bateria do Android para o usuário escolher execução irrestrita. Limites do fabricante ainda podem existir.",
        ),
        DoctorFixPlan(
            OPEN_WIRELESS_SETTINGS,
            "Open network settings",
            "Abrir configurações de rede",
            "Opens Android network settings so the user can check Wi‑Fi, mobile data, airplane mode or VPN/captive portal issues.",
            "Abre as configurações de rede do Android para o usuário verificar Wi‑Fi, dados móveis, modo avião ou VPN/portal cativo.",
        ),
        DoctorFixPlan(
            OPEN_TERMUX_APP,
            "Open Termux",
            "Abrir o Termux",
            "Launches the installed Termux app so its first-run setup and external-app permission state can be completed.",
            "Abre o Termux instalado para concluir a primeira execução e a configuração de apps externos.",
        ),
        DoctorFixPlan(
            OPEN_TERMUX_DOWNLOAD,
            "Open official Termux download",
            "Abrir download oficial do Termux",
            "Opens the official Termux release page. NEXUS does not install or modify another app silently.",
            "Abre a página oficial de releases do Termux. O NEXUS não instala nem modifica outro app silenciosamente.",
        ),
    )

    fun byId(id: String): DoctorFixPlan? = plans.firstOrNull { it.id == id }

    fun availableFor(report: DoctorReport): List<DoctorFixPlan> =
        report.checks.mapNotNull { check -> check.automaticFixId.takeIf { it.isNotBlank() }?.let(::byId) }.distinctBy { it.id }
}
