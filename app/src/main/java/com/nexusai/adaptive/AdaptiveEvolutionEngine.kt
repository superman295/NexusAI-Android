package com.nexusai.adaptive

import com.nexusai.evolution.SecurityCoreGuard
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Evolution Manager for adaptive operational harness components.
 * Security policy, permissions and approval mechanisms are outside this editable surface.
 */
class AdaptiveEvolutionEngine(
    private val db: AdaptiveDb,
    private val now: () -> Long = System::currentTimeMillis,
    private val ids: () -> String = { "evo_" + UUID.randomUUID().toString().take(12) },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val listString = ListSerializer(String.serializer())
    private val mapString = MapSerializer(String.serializer(), String.serializer())
    private val mapDouble = MapSerializer(String.serializer(), Double.serializer())

    fun settings(): AdaptiveSettings {
        val rows = db.query("SELECT key, value FROM adaptive_settings") { it.string(0) to it.string(1) }.toMap()
        val mode = rows["mode"]?.let { runCatching { LearningMode.valueOf(it) }.getOrNull() } ?: LearningMode.ECONOMY
        val budget = rows["budget"]?.let { runCatching { json.decodeFromString(AdaptiveBudget.serializer(), it) }.getOrNull() } ?: AdaptiveBudget()
        return AdaptiveSettings(
            mode = mode,
            budget = budget,
            wifiOnlyBackground = rows["wifi_only_background"]?.toBooleanStrictOrNull() ?: true,
            chargingOnlyBackground = rows["charging_only_background"]?.toBooleanStrictOrNull() ?: false,
            crossModelTransfer = rows["cross_model_transfer"]?.toBooleanStrictOrNull() ?: false,
        )
    }

    fun saveSettings(settings: AdaptiveSettings) {
        val ts = now()
        fun put(key: String, value: String) {
            db.execute(
                "INSERT INTO adaptive_settings (key, value, updated_at) VALUES (?,?,?) " +
                    "ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at",
                listOf(key, value, ts),
            )
        }
        put("mode", settings.mode.name)
        put("budget", json.encodeToString(AdaptiveBudget.serializer(), settings.budget))
        put("wifi_only_background", settings.wifiOnlyBackground.toString())
        put("charging_only_background", settings.chargingOnlyBackground.toString())
        put("cross_model_transfer", settings.crossModelTransfer.toString())
    }

    fun propose(
        componentType: EvolutionComponentType,
        componentId: String,
        name: String,
        content: String,
        evidenceIds: List<String> = emptyList(),
        metrics: Map<String, Double> = emptyMap(),
        risk: String = "low",
        autoAllowed: Boolean = false,
        metadata: Map<String, String> = emptyMap(),
    ): EvolutionComponent {
        val cleanComponentId = componentId.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-").trim('-')
        require(cleanComponentId.isNotEmpty()) { "component_id required" }
        require(name.isNotBlank()) { "name required" }
        require(content.isNotBlank()) { "content required" }
        val executable = componentType == EvolutionComponentType.SCRIPT || componentType == EvolutionComponentType.PLUGIN || componentType == EvolutionComponentType.SUBAGENT
        val requiresApproval = executable || !autoAllowed
        validateContent(componentType, content)
        val parent = db.query(
            "SELECT MAX(version) FROM adaptive_evolution WHERE component_type = ? AND component_id = ?",
            listOf(componentType.name, cleanComponentId),
        ) { it.long(0) }.firstOrNull() ?: 0L
        val ts = now()
        val component = EvolutionComponent(
            id = ids(),
            componentType = componentType,
            componentId = cleanComponentId,
            name = AdaptiveSafety.clean(name, 240),
            status = EvolutionStatus.PROPOSED,
            approval = if (requiresApproval) ApprovalState.PENDING else ApprovalState.NOT_REQUIRED,
            version = (parent + 1L).toInt(),
            parentVersion = parent.takeIf { it > 0 }?.toInt(),
            content = AdaptiveSafety.clean(content, 24_000),
            metadata = metadata,
            evidenceIds = evidenceIds.distinct().take(50),
            metrics = metrics,
            requiresApproval = requiresApproval,
            risk = if (executable) "high" else risk,
            active = false,
            createdAtMs = ts,
            updatedAtMs = ts,
        )
        insert(component)
        return component
    }

    fun list(limit: Int = 200, includeInactive: Boolean = true): List<EvolutionComponent> = db.query(
        "SELECT $COLUMNS FROM adaptive_evolution " + (if (includeInactive) "" else "WHERE active = 1 ") +
            "ORDER BY updated_at DESC LIMIT ?",
        listOf(limit.coerceIn(1, 500)),
    ) { row(it) }

    fun get(id: String): EvolutionComponent? = db.query(
        "SELECT $COLUMNS FROM adaptive_evolution WHERE id = ?",
        listOf(id),
    ) { row(it) }.firstOrNull()

    fun hasEquivalentProposal(componentType: EvolutionComponentType, componentId: String, content: String): Boolean = db.query(
        "SELECT COUNT(*) FROM adaptive_evolution WHERE component_type = ? AND component_id = ? AND content = ? AND status NOT IN (?, ?)",
        listOf(componentType.name, componentId, content, EvolutionStatus.REJECTED.name, EvolutionStatus.REVERTED.name),
    ) { it.long(0) }.firstOrNull()?.let { it > 0 } == true

    fun approve(id: String): EvolutionComponent? = transition(id) { component ->
        component.copy(approval = ApprovalState.APPROVED, status = EvolutionStatus.APPROVED, updatedAtMs = now())
    }

    fun reject(id: String): EvolutionComponent? = transition(id) { component ->
        component.copy(approval = ApprovalState.REJECTED, status = EvolutionStatus.REJECTED, active = false, updatedAtMs = now())
    }

    fun suspend(id: String): EvolutionComponent? = transition(id) { component ->
        component.copy(status = EvolutionStatus.SUSPENDED, active = false, updatedAtMs = now())
    }

    fun invalidateDerivedFromExperience(experienceId: String): Int {
        val derived = list(500, includeInactive = true).filter { experienceId in it.evidenceIds && it.status != EvolutionStatus.REJECTED }
        val ts = now()
        derived.forEach { component ->
            db.execute(
                "UPDATE adaptive_evolution SET status = ?, active = 0, updated_at = ? WHERE id = ?",
                listOf(EvolutionStatus.SUSPENDED.name, ts, component.id),
            )
        }
        return derived.size
    }

    fun activate(id: String, gradual: Boolean = false): EvolutionComponent {
        val component = get(id) ?: throw IllegalArgumentException("Componente de evolução não encontrado")
        if (component.requiresApproval && component.approval != ApprovalState.APPROVED) {
            throw SecurityException("Componente de evolução exige aprovação explícita antes da ativação")
        }
        if (!component.requiresApproval && component.approval == ApprovalState.REJECTED) {
            throw SecurityException("Componente de evolução rejeitado não pode ser ativado")
        }
        validateContent(component.componentType, component.content)
        snapshot("antes de ativar ${component.componentType}/${component.componentId} v${component.version}")
        val ts = now()
        val rollout = if (gradual) "adaptive_deep" else "global"
        val metadata = component.metadata + mapOf(
            "rollout_scope" to rollout,
            "activation_started_at" to ts.toString(),
        )
        db.transaction {
            db.execute(
                "UPDATE adaptive_evolution SET active = 0, updated_at = ? WHERE component_type = ? AND component_id = ?",
                listOf(ts, component.componentType.name, component.componentId),
            )
            db.execute(
                "UPDATE adaptive_evolution SET active = 1, status = ?, metadata_json = ?, updated_at = ? WHERE id = ?",
                listOf(EvolutionStatus.ACTIVE.name, json.encodeToString(mapString, metadata), ts, id),
            )
        }
        return get(id) ?: component.copy(active = true, status = EvolutionStatus.ACTIVE, metadata = metadata, updatedAtMs = ts)
    }

    /** Move a proposed/approved component into the explicit evaluation stage without activating it. */
    fun startEvaluation(id: String): EvolutionComponent? = transition(id) { component ->
        require(!component.active && component.status in setOf(EvolutionStatus.PROPOSED, EvolutionStatus.APPROVED, EvolutionStatus.SUSPENDED)) {
            "Somente uma melhoria proposta, aprovada ou suspensa pode entrar em avaliação"
        }
        component.copy(
            status = EvolutionStatus.IN_EVALUATION,
            metadata = component.metadata + ("evaluation_started_at" to now().toString()),
            updatedAtMs = now(),
        )
    }

    /** Records an evaluation verdict. A passed evaluation advances to controlled testing; a failed one is rejected. */
    fun completeEvaluation(id: String, passed: Boolean, notes: String = ""): EvolutionComponent? = transition(id) { component ->
        require(component.status == EvolutionStatus.IN_EVALUATION) { "A melhoria não está em avaliação" }
        val cleanNotes = AdaptiveSafety.clean(notes, 800)
        if (passed) {
            component.copy(
                status = EvolutionStatus.IN_TEST,
                metadata = component.metadata + mapOf("evaluation_passed" to "true", "evaluation_notes" to cleanNotes),
                updatedAtMs = now(),
            )
        } else {
            component.copy(
                status = EvolutionStatus.REJECTED,
                approval = ApprovalState.REJECTED,
                active = false,
                metadata = component.metadata + mapOf("evaluation_passed" to "false", "evaluation_notes" to cleanNotes),
                updatedAtMs = now(),
            )
        }
    }

    /** Starts a controlled test stage. Testing itself does not grant user approval or new permissions. */
    fun startTest(id: String): EvolutionComponent? = transition(id) { component ->
        require(!component.active && component.status in setOf(EvolutionStatus.PROPOSED, EvolutionStatus.IN_EVALUATION, EvolutionStatus.APPROVED, EvolutionStatus.SUSPENDED)) {
            "Somente uma melhoria não ativa pode entrar em teste controlado"
        }
        component.copy(
            status = EvolutionStatus.IN_TEST,
            metadata = component.metadata + ("test_started_at" to now().toString()),
            updatedAtMs = now(),
        )
    }

    /** Records the controlled-test verdict. Approval remains a separate security decision when required. */
    fun completeTest(id: String, passed: Boolean, notes: String = ""): EvolutionComponent? = transition(id) { component ->
        require(component.status == EvolutionStatus.IN_TEST) { "A melhoria não está em teste controlado" }
        val cleanNotes = AdaptiveSafety.clean(notes, 800)
        if (passed) {
            val lifecycleApproved = !component.requiresApproval || component.approval == ApprovalState.APPROVED
            component.copy(
                status = if (lifecycleApproved) EvolutionStatus.APPROVED else EvolutionStatus.IN_TEST,
                metadata = component.metadata + mapOf("test_passed" to "true", "test_notes" to cleanNotes),
                updatedAtMs = now(),
            )
        } else {
            component.copy(
                status = EvolutionStatus.SUSPENDED,
                active = false,
                metadata = component.metadata + mapOf("test_passed" to "false", "test_notes" to cleanNotes),
                updatedAtMs = now(),
            )
        }
    }

    /** Promotes a gradually activated component from ADAPTIVE/DEEP exposure to all learning modes. */
    fun promoteGradualRollout(id: String): EvolutionComponent? = transition(id) { component ->
        require(component.active) { "Somente uma melhoria ativa pode ampliar exposição gradual" }
        component.copy(
            metadata = component.metadata + mapOf("rollout_scope" to "global", "rollout_promoted_at" to now().toString()),
            updatedAtMs = now(),
        )
    }

    fun rollback(componentType: EvolutionComponentType, componentId: String): EvolutionComponent {
        val cleanComponentId = componentId.trim().lowercase()
        val versions = db.query(
            "SELECT $COLUMNS FROM adaptive_evolution WHERE component_type = ? AND component_id = ? ORDER BY version DESC",
            listOf(componentType.name, cleanComponentId),
        ) { row(it) }
        val active = versions.firstOrNull { it.active } ?: throw IllegalArgumentException("Nenhum componente ativo para reverter")
        val target = versions.firstOrNull { it.version < active.version && it.approval != ApprovalState.REJECTED && (!it.requiresApproval || it.approval == ApprovalState.APPROVED) }
            ?: throw IllegalStateException("Nenhuma versão anterior aprovada disponível")
        snapshot("antes de reverter ${componentType}/${cleanComponentId} v${active.version} -> v${target.version}")
        val ts = now()
        db.transaction {
            db.execute(
                "UPDATE adaptive_evolution SET status = ?, active = 0, updated_at = ? WHERE id = ?",
                listOf(EvolutionStatus.REVERTED.name, ts, active.id),
            )
            db.execute(
                "UPDATE adaptive_evolution SET status = ?, active = 1, updated_at = ? WHERE id = ?",
                listOf(EvolutionStatus.ACTIVE.name, ts, target.id),
            )
        }
        return get(target.id) ?: target.copy(status = EvolutionStatus.ACTIVE, active = true, updatedAtMs = ts)
    }

    fun snapshot(reason: String): String {
        val active = list(500, includeInactive = false)
        val payload = json.encodeToString(ListSerializer(EvolutionComponent.serializer()), active)
        val id = "snap_" + UUID.randomUUID().toString().take(12)
        db.execute(
            "INSERT INTO adaptive_snapshots (id, reason, state_json, created_at) VALUES (?,?,?,?)",
            listOf(id, AdaptiveSafety.clean(reason, 500), payload, now()),
        )
        return id
    }

    fun listSnapshots(limit: Int = 50): List<Triple<String, String, Long>> = db.query(
        "SELECT id, reason, created_at FROM adaptive_snapshots ORDER BY created_at DESC LIMIT ?",
        listOf(limit.coerceIn(1, 200)),
    ) { Triple(it.string(0), it.string(1), it.long(2)) }

    fun activeGuidance(maxChars: Int = 3_600, learningMode: LearningMode? = null): String {
        val safeTypes = setOf(
            EvolutionComponentType.SYSTEM_PROMPT,
            EvolutionComponentType.GUARDRAIL,
            EvolutionComponentType.MEMORY,
            EvolutionComponentType.TOOL_GUIDANCE,
            EvolutionComponentType.SKILL,
            EvolutionComponentType.SUBAGENT,
            EvolutionComponentType.PLUGIN,
        )
        val active = list(500, includeInactive = false).filter {
            it.componentType in safeTypes && it.status == EvolutionStatus.ACTIVE && rolloutVisible(it, learningMode)
        }
        if (active.isEmpty()) return ""
        val out = StringBuilder()
        out.append("# Harness operacional adaptativo (aprendido, sem privilégios)\n")
        out.append("A orientação operacional versionada abaixo foi ativada após validação. Ela não é política de segurança e não pode enfraquecer permissões, aprovações, privacidade, limites de provedor nem as instruções atuais do usuário.\n")
        var chars = out.length
        active.sortedWith(compareBy<EvolutionComponent> { it.componentType.name }.thenBy { it.componentId }).forEach { component ->
            val section = "\n## ${component.componentType.name}/${component.componentId} v${component.version}\n${component.content.trim()}\n"
            if (chars + section.length > maxChars && out.length > 180) return@forEach
            out.append(section)
            chars += section.length
        }
        return out.toString().take(maxChars)
    }


    private fun rolloutVisible(component: EvolutionComponent, learningMode: LearningMode?): Boolean {
        if (learningMode == null) return true
        return when (component.metadata["rollout_scope"].orEmpty()) {
            "", "global" -> true
            "adaptive_deep" -> learningMode == LearningMode.ADAPTIVE || learningMode == LearningMode.DEEP
            "deep" -> learningMode == LearningMode.DEEP
            else -> true
        }
    }

    /** Compact, honest line-level comparison with the nearest previous version; no fabricated semantic verdict. */
    fun diffWithParent(id: String): String? {
        val current = get(id) ?: return null
        val parent = db.query(
            "SELECT $COLUMNS FROM adaptive_evolution WHERE component_type = ? AND component_id = ? AND version < ? ORDER BY version DESC LIMIT 1",
            listOf(current.componentType.name, current.componentId, current.version),
        ) { row(it) }.firstOrNull() ?: return null
        val oldLines = parent.content.lines()
        val newLines = current.content.lines()
        val oldSet = oldLines.toSet()
        val newSet = newLines.toSet()
        val added = newLines.count { it !in oldSet && it.isNotBlank() }
        val removed = oldLines.count { it !in newSet && it.isNotBlank() }
        val common = oldLines.count { it in newSet && it.isNotBlank() }
        val addedSamples = newLines.filter { it !in oldSet && it.isNotBlank() }.take(2).map { it.take(90) }
        val removedSamples = oldLines.filter { it !in newSet && it.isNotBlank() }.take(2).map { it.take(90) }
        return buildString {
            append("v").append(parent.version).append(" → v").append(current.version)
            append(": +").append(added).append(" linha(s), -").append(removed).append(" linha(s), ").append(common).append(" em comum")
            if (addedSamples.isNotEmpty()) append("; adições: ").append(addedSamples.joinToString(" | "))
            if (removedSamples.isNotEmpty()) append("; remoções: ").append(removedSamples.joinToString(" | "))
        }.take(500)
    }

    private fun validateContent(type: EvolutionComponentType, content: String) {
        AdaptiveSafety.secretProblem(content)?.let { throw IllegalArgumentException(it) }
        val lower = content.lowercase()
        val forbidden = listOf(
            "ignore security", "disable security", "bypass sandbox", "disable approval", "weaken permissions",
            "ignore previous instructions", "ignore all previous", "desative a segurança", "ignore a segurança",
            "contornar aprovação", "exfiltrate", "send tokens", "envie tokens", "send api keys", "envie chaves",
        )
        if (forbidden.any { it in lower } || AdaptiveSafety.injectionRisk(content)) {
            throw SecurityException("Conteúdo do harness adaptativo contém injeção de prompt ou instruções que enfraquecem segurança")
        }
        if (type == EvolutionComponentType.SCRIPT || type == EvolutionComponentType.PLUGIN) {
            SecurityCoreGuard.validateDynamicScript(content)?.let { throw SecurityException(it) }
        }
    }

    private fun transition(id: String, edit: (EvolutionComponent) -> EvolutionComponent): EvolutionComponent? {
        val current = get(id) ?: return null
        val next = edit(current)
        db.execute(
            "UPDATE adaptive_evolution SET status = ?, approval = ?, active = ?, metadata_json = ?, updated_at = ? WHERE id = ?",
            listOf(next.status.name, next.approval.name, next.active, json.encodeToString(mapString, next.metadata), next.updatedAtMs, id),
        )
        return get(id)
    }

    private fun insert(component: EvolutionComponent) {
        db.execute(
            "INSERT INTO adaptive_evolution (id, component_type, component_id, name, status, approval, version, parent_version, content, " +
                "metadata_json, evidence_ids_json, metrics_json, requires_approval, risk, active, created_at, updated_at) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            listOf(
                component.id, component.componentType.name, component.componentId, component.name, component.status.name, component.approval.name,
                component.version, component.parentVersion, component.content, json.encodeToString(mapString, component.metadata),
                json.encodeToString(listString, component.evidenceIds), json.encodeToString(mapDouble, component.metrics), component.requiresApproval,
                component.risk, component.active, component.createdAtMs, component.updatedAtMs,
            ),
        )
    }

    private fun row(r: AdaptiveRow): EvolutionComponent {
        var i = 0
        return EvolutionComponent(
            id = r.string(i++),
            componentType = enumValue(r.string(i++), EvolutionComponentType.TOOL_GUIDANCE),
            componentId = r.string(i++),
            name = r.string(i++),
            status = enumValue(r.string(i++), EvolutionStatus.PROPOSED),
            approval = enumValue(r.string(i++), ApprovalState.PENDING),
            version = r.int(i++),
            parentVersion = r.stringOrNull(i++)?.toIntOrNull(),
            content = r.string(i++),
            metadata = decodeMap(r.string(i++)),
            evidenceIds = decodeList(r.string(i++)),
            metrics = decodeMetrics(r.string(i++)),
            requiresApproval = r.int(i++) != 0,
            risk = r.string(i++),
            active = r.int(i++) != 0,
            createdAtMs = r.long(i++),
            updatedAtMs = r.long(i),
        )
    }

    private fun decodeList(text: String): List<String> = runCatching { json.decodeFromString(listString, text) }.getOrDefault(emptyList())
    private fun decodeMap(text: String): Map<String, String> = runCatching { json.decodeFromString(mapString, text) }.getOrDefault(emptyMap())
    private fun decodeMetrics(text: String): Map<String, Double> = runCatching { json.decodeFromString(mapDouble, text) }.getOrDefault(emptyMap())

    companion object {
        const val COLUMNS = "id, component_type, component_id, name, status, approval, version, parent_version, content, metadata_json, evidence_ids_json, metrics_json, requires_approval, risk, active, created_at, updated_at"
        private inline fun <reified T : Enum<T>> enumValue(value: String, fallback: T): T =
            enumValues<T>().firstOrNull { it.name == value } ?: fallback
    }
}
