package com.nexusai.adaptive

import com.nexusai.memory.MemorySecrets
import com.nexusai.security.PromptInjectionGuard
import com.nexusai.security.SecretRedactor

/** Admission control for learned content: redact secrets, quarantine injected instructions, cap size. */
object AdaptiveSafety {
    private val passwordAssignment = Regex(
        """(?i)\b(?:senha|password|passwd|pwd|pin|token|secret|api[_ -]?key)\b\s*(?:[:=]|é|is)\s*(\S+)""",
    )

    fun clean(text: String, maxChars: Int = 12_000): String {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
            .lines().joinToString("\n") { it.replace(Regex("[\\t ]+"), " ").trimEnd() }
            .trim()
        return SecretRedactor.redact(normalized).take(maxChars)
    }

    fun secretProblem(text: String): String? {
        val memoryCheck = text.replace("[REDACTED]", "x")
        MemorySecrets.refusal(memoryCheck)?.let { return it }
        val exposedAssignment = passwordAssignment.findAll(text).any { match ->
            val value = match.groupValues.getOrNull(1).orEmpty().trim('"', '\'', ',', ';')
            value.length >= 4 && value != "[REDACTED]" && value != "x"
        }
        return if (exposedAssignment) {
            "Possible credential assignment in adaptive content"
        } else {
            null
        }
    }

    fun injectionRisk(text: String): Boolean = PromptInjectionGuard.isSuspicious(text)

    fun sanitizeFields(fields: Iterable<String>): Pair<List<String>, Boolean> {
        var quarantined = false
        val cleaned = fields.map { field ->
            val redacted = clean(field)
            if (injectionRisk(redacted)) quarantined = true
            redacted
        }
        return cleaned to quarantined
    }

    fun validateNoSecrets(fields: Iterable<String>) {
        fields.forEach { field ->
            secretProblem(field)?.let { throw IllegalArgumentException(it) }
        }
    }
}
