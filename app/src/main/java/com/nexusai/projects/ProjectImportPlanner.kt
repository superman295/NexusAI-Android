package com.nexusai.projects

import java.io.File

/** Input helpers for the simple project import form. Paths themselves remain user-controlled. */
object ProjectImportPlanner {
    fun safeDirectoryName(projectName: String): String {
        val normalized = projectName.trim()
            .map { ch ->
                when {
                    ch.isLetterOrDigit() || ch == '_' || ch == '-' -> ch
                    ch.isWhitespace() -> '-'
                    else -> '-'
                }
            }
            .joinToString("")
            .trim('.', '-', '_')
            .take(60)
        return normalized.ifBlank { "NewProject" }
    }

    /**
     * The form default is the shared projects root. When it is unchanged, use a child named after
     * the project; when the user edited the path, treat it as the exact workspace directory.
     */
    fun targetDirectory(inputDir: String, projectName: String, defaultRoot: String): String {
        val dir = inputDir.trim()
        if (dir.isEmpty()) return dir
        val normalizedDir = dir.trimEnd(File.separatorChar)
        val normalizedRoot = defaultRoot.trim().trimEnd(File.separatorChar)
        if (normalizedDir != normalizedRoot) return dir
        return File(normalizedDir, safeDirectoryName(projectName)).absolutePath
    }

    fun hasControlCharacters(value: String): Boolean = value.any { it.isISOControl() }
}
