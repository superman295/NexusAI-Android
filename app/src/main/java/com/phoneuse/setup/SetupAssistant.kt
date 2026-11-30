package com.phoneuse.setup

/** Deterministic setup decision logic; UI supplies live measurements and performs user-approved actions. */
object SetupAssistant {
    enum class Status { OK, ACTION_REQUIRED, MANUAL_REQUIRED, UNKNOWN }
    data class Step(
        val id: String,
        val titleEn: String,
        val titlePt: String,
        val status: Status,
        val detailEn: String,
        val detailPt: String,
        val automaticFix: Boolean = false,
    )

    fun evaluate(input: Input): List<Step> = listOf(
        Step(
            "ai", "AI provider", "Provedor de IA",
            if (input.aiConfigured) Status.OK else Status.MANUAL_REQUIRED,
            if (input.aiConfigured) "A model backend is configured." else "Configure a provider/API key or an OpenAI-compatible local endpoint.",
            if (input.aiConfigured) "Um backend de modelo está configurado." else "Configure um provedor/chave de API ou endpoint local compatível com OpenAI.",
        ),
        Step(
            "termux", "Termux bridge", "Ponte Termux",
            when {
                !input.termuxInstalled -> Status.MANUAL_REQUIRED
                !input.termuxPermission -> Status.ACTION_REQUIRED
                input.termuxBridge -> Status.OK
                else -> Status.ACTION_REQUIRED
            },
            when {
                !input.termuxInstalled -> "Install Termux from F-Droid/GitHub, open it once, then enable allow-external-apps."
                !input.termuxPermission -> "Grant OpenPhoneUse the Termux RUN_COMMAND permission in Android settings."
                input.termuxBridge -> "Termux command execution is available."
                else -> "Termux is present, but the authenticated loopback bridge is unreachable; RUN_COMMAND fallback may still work."
            },
            when {
                !input.termuxInstalled -> "Instale o Termux pelo F-Droid/GitHub, abra uma vez e ative allow-external-apps."
                !input.termuxPermission -> "Conceda ao OpenPhoneUse a permissão RUN_COMMAND do Termux nas configurações Android."
                input.termuxBridge -> "A execução de comandos Termux está disponível."
                else -> "O Termux existe, mas a ponte loopback autenticada está inacessível; o fallback RUN_COMMAND ainda pode funcionar."
            },
        ),
        Step(
            "accessibility", "Accessibility service", "Serviço de acessibilidade",
            if (input.accessibilityConnected) Status.OK else Status.ACTION_REQUIRED,
            if (input.accessibilityConnected) "Visual Android control can coordinate while the screen is unlocked." else "Enable the service only if you want visual Android control.",
            if (input.accessibilityConnected) "O controle visual pode ser coordenado com a tela desbloqueada." else "Ative o serviço apenas se quiser controle visual do Android.",
        ),
        Step(
            "github", "GitHub integration", "Integração GitHub",
            if (input.githubConfigured) Status.OK else Status.MANUAL_REQUIRED,
            if (input.githubConfigured) "Encrypted token exists." else "Save a least-privilege GitHub token for repository/cloud-build tools.",
            if (input.githubConfigured) "O token criptografado existe." else "Salve um token GitHub de privilégio mínimo para ferramentas de repositório/compilação na nuvem.",
        ),
        Step(
            "mcp", "MCP tools", "Ferramentas MCP",
            if (input.mcpEnabled > 0) Status.OK else Status.MANUAL_REQUIRED,
            if (input.mcpEnabled > 0) "${input.mcpEnabled} enabled server(s)." else "Add at least one trusted MCP server if external tools are needed.",
            if (input.mcpEnabled > 0) "${input.mcpEnabled} servidor(es) ativo(s)." else "Adicione ao menos um servidor MCP confiável se precisar de ferramentas externas.",
        ),
        Step(
            "api", "Local API", "API local",
            if (input.apiRunning) Status.OK else Status.ACTION_REQUIRED,
            if (input.apiRunning) "Authenticated loopback API is running." else "The assistant can start the loopback-only API automatically.",
            if (input.apiRunning) "A API loopback autenticada está executando." else "O assistente pode iniciar automaticamente a API restrita a loopback.",
            automaticFix = !input.apiRunning,
        ),
    )

    data class Input(
        val aiConfigured: Boolean,
        val termuxInstalled: Boolean,
        val termuxPermission: Boolean,
        val termuxBridge: Boolean,
        val accessibilityConnected: Boolean,
        val githubConfigured: Boolean,
        val mcpEnabled: Int,
        val apiRunning: Boolean,
    )
}
