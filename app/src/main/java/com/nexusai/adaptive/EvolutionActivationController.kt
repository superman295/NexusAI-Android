package com.nexusai.adaptive

import com.nexusai.evolution.SelfEvolutionEngine
import com.nexusai.skills.AgentSkillStore

/** Materializes executable/skill evolution consistently for chat tools and Evolution Center. */
class EvolutionActivationController(
    private val evolution: AdaptiveEvolutionEngine,
    private val skillStore: AgentSkillStore?,
    private val selfEvolution: SelfEvolutionEngine?,
) {
    suspend fun activate(id: String, gradual: Boolean = false): Pair<EvolutionComponent, String> {
        val existing = evolution.get(id) ?: throw IllegalArgumentException("Componente de evolução não encontrado")
        if (existing.requiresApproval && existing.approval != ApprovalState.APPROVED) {
            throw SecurityException("Componente de evolução exige aprovação explícita antes da materialização/ativação")
        }
        if (!existing.requiresApproval && existing.approval == ApprovalState.REJECTED) {
            throw SecurityException("Componente de evolução rejeitado não pode ser materializado/ativado")
        }
        var materialized = ""
        if (existing.componentType == EvolutionComponentType.SKILL) {
            val store = skillStore ?: throw IllegalStateException("registro de skills indisponível; evolução SKILL não pode ser materializada")
            val installed = runCatching { store.installMarkdown(existing.content, "adaptive-evolution:" + existing.id) }
                .getOrElse { throw IllegalArgumentException("Conteúdo SKILL não é um pacote SKILL.md instalável válido: " + (it.message ?: it.toString())) }
            materialized = "; skill instalada/ativada no registro como " + installed.manifest.id + " (uso/execução continuam permissionados)"
        }
        if (existing.componentType == EvolutionComponentType.SCRIPT) {
            val engine = selfEvolution ?: throw IllegalStateException("motor de scripts de autoevolução indisponível; SCRIPT não pode ser materializado")
            val commandTemplate = existing.metadata["command_template"].orEmpty()
            val testCommand = existing.metadata["test_command"].orEmpty()
            if (commandTemplate.isBlank() || testCommand.isBlank()) throw IllegalArgumentException("Versão SCRIPT não possui metadados command_template/test_command")
            runCatching {
                engine.createOrUpgradeExtension(
                    id = existing.componentId,
                    name = existing.name,
                    kind = "script",
                    description = "SCRIPT adaptativo v${existing.version}: " + existing.content.lines().firstOrNull().orEmpty().take(180),
                    commandTemplate = commandTemplate,
                    scriptContent = existing.content,
                    scriptFileName = existing.metadata["script_file_name"].orEmpty(),
                    testCommand = testCommand,
                )
            }.getOrElse { throw SecurityException("validação/segurança do script rejeitou materialização: " + (it.message ?: it.toString())) }
            val (passed, output) = runCatching { engine.testExtension(existing.componentId) }
                .getOrElse { throw IllegalStateException("validação do script não pôde executar: " + (it.message ?: it.toString())) }
            if (!passed) throw IllegalStateException("validação do script falhou; a versão adaptativa não foi ativada. Evidência: " + output.take(700))
            materialized += "; script validado e materializado como extensão dinâmica " + existing.componentId
        }
        return evolution.activate(id, gradual = gradual) to materialized
    }

    suspend fun rollback(componentType: EvolutionComponentType, componentId: String): Pair<EvolutionComponent, String> {
        val cleanId = componentId.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-").trim('-')
        val before = evolution.list(500, includeInactive = true).firstOrNull { it.componentType == componentType && it.componentId == cleanId && it.active }
        val rolled = evolution.rollback(componentType, cleanId)
        var note = if (before != null) " (anterior ativa v${before.version})" else ""
        if (componentType == EvolutionComponentType.SCRIPT) {
            val engine = selfEvolution ?: throw IllegalStateException("rollback adaptativo alterou a orientação, mas o motor de scripts de autoevolução está indisponível para reverter a materialização executável")
            runCatching { engine.rollbackExtension(cleanId) }.getOrElse {
                throw IllegalStateException("versão adaptativa revertida para v${rolled.version}, mas o rollback executável falhou: " + (it.message ?: it.toString()))
            }
            note += "; extensão executável revertida"
        }
        if (componentType == EvolutionComponentType.SKILL) {
            val store = skillStore ?: throw IllegalStateException("rollback adaptativo alterou a orientação, mas o registro de skills está indisponível para restaurar a SKILL.md alvo")
            runCatching { store.installMarkdown(rolled.content, "adaptive-evolution-rollback:" + rolled.id) }.getOrElse {
                throw IllegalStateException("versão adaptativa revertida para v${rolled.version}, mas a restauração da SKILL.md falhou na validação: " + (it.message ?: it.toString()))
            }
            note += "; SKILL.md anterior restaurada"
        }
        return rolled to note
    }
}
