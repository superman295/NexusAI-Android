package com.phoneuse.ui.advanced

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/** Lightweight deterministic syntax highlighting for common source files; no Tree-sitter/LSP claim. */
class CodeSyntaxVisualTransformation(private val extension: String) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val source = text.text
        val keywords = when (extension.lowercase()) {
            "kt", "kts", "java" -> KOTLIN_JAVA_KEYWORDS
            "py" -> PYTHON_KEYWORDS
            "js", "jsx", "ts", "tsx" -> JS_KEYWORDS
            "cpp", "cc", "cxx", "c", "h", "hpp" -> CPP_KEYWORDS
            else -> emptySet()
        }
        val out = buildAnnotatedString {
            append(source)
            val stringColor = SpanStyle(color = Color(0xFF2E7D32))
            val commentColor = SpanStyle(color = Color(0xFF6E7781))
            val keywordColor = SpanStyle(color = Color(0xFF7B1FA2))
            val numberColor = SpanStyle(color = Color(0xFF005CC5))
            var i = 0
            while (i < source.length) {
                val c = source[i]
                val lineComment = source.startsWith("//", i) || source.startsWith("#", i)
                if (lineComment) {
                    val end = source.indexOf('\n', i).let { if (it < 0) source.length else it }
                    addStyle(commentColor, i, end)
                    i = end
                    continue
                }
                if (source.startsWith("/*", i)) {
                    val end = source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
                    addStyle(commentColor, i, end)
                    i = end
                    continue
                }
                if (c == '"' || c == '\'') {
                    var end = i + 1
                    while (end < source.length) {
                        if (source[end] == '\\') end += 2 else if (source[end] == c) { end++; break } else end++
                    }
                    addStyle(stringColor, i, end.coerceAtMost(source.length))
                    i = end.coerceAtMost(source.length)
                    continue
                }
                if (c.isLetter() || c == '_') {
                    var end = i + 1
                    while (end < source.length && (source[end].isLetterOrDigit() || source[end] == '_')) end++
                    if (source.substring(i, end) in keywords) addStyle(keywordColor, i, end)
                    i = end
                    continue
                }
                if (c.isDigit()) {
                    var end = i + 1
                    while (end < source.length && (source[end].isDigit() || source[end] == '.')) end++
                    addStyle(numberColor, i, end)
                    i = end
                    continue
                }
                i++
            }
        }
        return TransformedText(out, OffsetMapping.Identity)
    }

    companion object {
        private val KOTLIN_JAVA_KEYWORDS = setOf("fun","val","var","class","object","interface","if","else","when","for","while","return","import","package","private","public","internal","protected","suspend","override","data","sealed","enum","companion","null","true","false","this","super","try","catch","finally","throw","new","static","final","void","extends","implements")
        private val PYTHON_KEYWORDS = setOf("def","class","if","elif","else","for","while","return","import","from","as","try","except","finally","raise","with","lambda","None","True","False","and","or","not","in","is","async","await","pass","break","continue")
        private val JS_KEYWORDS = setOf("function","const","let","var","class","if","else","for","while","return","import","export","from","try","catch","finally","throw","async","await","new","null","undefined","true","false","this","switch","case","break","continue")
        private val CPP_KEYWORDS = setOf("int","float","double","char","bool","void","class","struct","if","else","for","while","return","include","namespace","using","public","private","protected","virtual","override","const","static","new","delete","true","false","nullptr","try","catch","throw")
    }
}
