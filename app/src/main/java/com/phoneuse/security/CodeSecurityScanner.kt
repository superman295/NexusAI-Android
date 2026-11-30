package com.phoneuse.security

import java.io.File

/** Deterministic static security audit for source trees. It reports evidence, not exploit certainty. */
object CodeSecurityScanner {
    private val TEXT_EXTENSIONS = setOf("kt","kts","java","py","js","jsx","ts","tsx","json","xml","yaml","yml","cpp","cc","c","h","hpp","sh","bash","properties","gradle","env","txt")
    private val RULES = listOf(
        Rule("HIGH", "hardcoded credential", Regex("(?i)(api[_-]?key|secret|token|password)\\s*[:=]\\s*[\"'][^\"'\\s]{8,}[\"']")),
        Rule("HIGH", "dynamic code/shell execution", Regex("(?i)(eval\\s*\\(|exec\\s*\\(|Runtime\\.getRuntime\\(\\)\\.exec|child_process\\.exec|os\\.system\\s*\\()")),
        Rule("MEDIUM", "weak cryptographic hash", Regex("(?i)(MD5|SHA-?1)(?!256|512)")),
        Rule("MEDIUM", "cleartext HTTP endpoint", Regex("http://[^\\s\"']+")),
        Rule("MEDIUM", "Android component exported", Regex("android:exported\\s*=\\s*[\"']true[\"']")),
        Rule("LOW", "world-readable/writable permission", Regex("(?i)(chmod\\s+777|MODE_WORLD_READABLE|MODE_WORLD_WRITEABLE)")),
    )

    fun scan(root: File, maxFiles: Int = 500, maxFindings: Int = 160): String {
        require(root.isDirectory) { "not a directory: ${root.path}" }
        val findings = ArrayList<String>()
        var scanned = 0
        for (file in root.walkTopDown().filter { it.isFile }.sortedBy { it.path }) {
            if (scanned >= maxFiles.coerceIn(1, 2000) || findings.size >= maxFindings) break
            if (file.extension.lowercase() !in TEXT_EXTENSIONS || file.length() > 512_000) continue
            scanned++
            val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrNull() ?: continue
            val rel = file.relativeTo(root).path
            for ((lineNo, line) in lines.withIndex()) {
                for (rule in RULES) {
                    if (rule.regex.containsMatchIn(line)) {
                        findings += "${rule.severity} $rel:${lineNo + 1} ${rule.name}: ${line.trim().take(180)}"
                        break
                    }
                }
                if (findings.size >= maxFindings) break
            }
        }
        if (findings.isEmpty()) return "security_scan: scanned $scanned files; no deterministic findings. This is not proof of security."
        return "security_scan: scanned $scanned files; ${findings.size} deterministic finding(s). Review evidence; static patterns can be false positives.\n" + findings.joinToString("\n")
    }

    private data class Rule(val severity: String, val name: String, val regex: Regex)
}
