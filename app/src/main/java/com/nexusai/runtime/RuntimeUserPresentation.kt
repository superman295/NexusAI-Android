package com.nexusai.runtime

/** User-facing runtime registry rendering: concise, localized and honest without pretending unsupported shell/file capabilities exist. */
object RuntimeUserPresentation {
    fun render(items: List<RuntimeCapabilities>, portuguese: Boolean): String = buildString {
        if (portuguese) {
            append("Guia rápido: use termux para comandos no telefone; ssh:<id> para um servidor Linux confiável; docker:<id> somente para operações Docker controladas; github-actions executa workflows, não shell arbitrário.\n\n")
        } else {
            append("Quick guide: use termux for commands on this phone; ssh:<id> for a trusted Linux server; docker:<id> only for controlled Docker operations; github-actions runs workflows, not an arbitrary shell.\n\n")
        }
        items.forEach { c ->
            append("- ").append(label(c, portuguese)).append(" (").append(c.id).append(")\n")
            append("  ").append(if (portuguese) "disponível" else "available").append(": ")
                .append(if (c.available) yesNo(true, portuguese) else yesNo(false, portuguese))
                .append(" · ").append(if (portuguese) "verificado" else "verified").append(": ").append(yesNo(c.verified, portuguese)).append('\n')
            append("  shell: ").append(yesNo(c.canShell, portuguese))
                .append(" · ").append(if (portuguese) "arquivos" else "files").append(": ").append(yesNo(c.canTransferFiles, portuguese))
                .append(" · ").append(if (portuguese) "cancelar" else "cancel").append(": ").append(yesNo(c.canCancel, portuguese))
                .append(" · ").append(if (portuguese) "sem depender do telefone" else "phone-independent").append(": ").append(yesNo(c.canPersistAfterPhoneSleeps, portuguese)).append('\n')
            append("  ").append(if (portuguese) "uso" else "use").append(": ").append(useHint(c.type, portuguese)).append('\n')
            append("  ").append(if (portuguese) "limite real" else "real limit").append(": ").append(limitation(c.limitations, portuguese)).append('\n')
        }
    }.trimEnd()

    private fun yesNo(value: Boolean, portuguese: Boolean): String = if (value) {
        if (portuguese) "sim" else "yes"
    } else {
        if (portuguese) "não" else "no"
    }

    private fun label(c: RuntimeCapabilities, portuguese: Boolean): String {
        if (!portuguese) return c.label
        return when (c.type) {
            RuntimeType.ANDROID_LOCAL -> "Sandbox do app Android"
            RuntimeType.TERMUX_LOCAL -> "Termux neste telefone"
            RuntimeType.SSH_REMOTE -> c.label.replaceFirst("SSH ", "Servidor SSH ")
            RuntimeType.GITHUB_ACTIONS -> "Workflows na nuvem do GitHub Actions"
            RuntimeType.CLOUD_AGENT -> if (c.label == "Devin Cloud coding agent") "Agente de código Devin Cloud" else c.label
            RuntimeType.CONTAINER -> c.label.replaceFirst("Docker on ", "Docker em ")
            RuntimeType.CUSTOM_REMOTE -> c.label
        }
    }

    private fun useHint(type: RuntimeType, portuguese: Boolean): String = when (type) {
        RuntimeType.ANDROID_LOCAL -> if (portuguese) "recursos do próprio app; não execute shell aqui" else "app-owned features; do not execute shell here"
        RuntimeType.TERMUX_LOCAL -> if (portuguese) "comandos locais, builds pequenos e scripts no telefone" else "local commands, small builds and scripts on the phone"
        RuntimeType.SSH_REMOTE -> if (portuguese) "comandos, builds e arquivos em um servidor Linux confiável" else "commands, builds and files on a trusted Linux server"
        RuntimeType.GITHUB_ACTIONS -> if (portuguese) "disparar, acompanhar, inspecionar e cancelar workflows oficiais" else "trigger, watch, inspect and cancel official workflows"
        RuntimeType.CLOUD_AGENT -> if (portuguese) "delegar trabalho a um agente externo autorizado; não é shell" else "delegate work to an authorized external agent; not a shell"
        RuntimeType.CONTAINER -> if (portuguese) "status, run/start/logs/stop/remove e transferência controlada em containers nexus-*" else "status, run/start/logs/stop/remove and controlled transfer for nexus-* containers"
        RuntimeType.CUSTOM_REMOTE -> if (portuguese) "ambiente remoto personalizado, conforme a implementação registrada" else "custom remote environment, as registered"
    }

    private fun limitation(raw: String, portuguese: Boolean): String {
        if (!portuguese) return raw
        return when {
            raw == "No general shell, no root, no promise of background execution while Android/OEM policy suspends the app." ->
                "Sem shell geral, sem root e sem promessa de execução em segundo plano quando o Android/OEM suspender o app."
            raw == "Status probe failed." -> "Falha ao consultar o status."
            raw == "Termux is not installed." -> "O Termux não está instalado."
            raw == "RUN_COMMAND/allow-external-apps permission is missing." -> "Falta a permissão RUN_COMMAND/permitir apps externos."
            raw == "RUN_COMMAND fallback works, but process cancellation/log streaming need the authenticated localhost bridge." ->
                "O fallback RUN_COMMAND funciona, mas cancelamento de processos/streaming de logs precisa da ponte local autenticada."
            raw == "No root; Android can still suspend or kill long-running local work." ->
                "Sem root; o Android ainda pode suspender ou encerrar trabalhos locais longos."
            raw.startsWith("Configured but not probed; requires network, trusted host key") ->
                "Configurado, mas ainda não sondado; exige rede, chave de host confiável e autenticação por chave/agente. Processos remotos podem ser listados/terminados como remote:<pid>; stdout de processos destacados só existe se o comando/worker redirecionar a saída."
            raw.startsWith("Official workflow API only; no arbitrary shell") ->
                "Somente API oficial de workflows; sem shell arbitrário nem transferência genérica de arquivos. Use operações workflows/runs/trigger/run/wait/jobs/logs/artifacts/cancel."
            raw.startsWith("No arbitrary shell, no direct file transfer") ->
                "Sem shell arbitrário, sem transferência direta de arquivos e sem VM inventada. Sessões externas podem consumir ACUs pagos."
            raw.startsWith("Docker availability is probed on demand with status.") ->
                "A disponibilidade do Docker é sondada sob demanda com status. Somente operações controladas: sem flags arbitrárias, volumes, containers privilegiados ou rede host. Containers gerenciáveis precisam usar nomes nexus-*. Transferência usa staging SCP temporário e docker cp apenas para container://nexus-nome/caminho/absoluto."
            else -> raw
        }
    }
}
