package com.phoneuse.agent

import com.phoneuse.browser.BrowserAutomation
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import kotlinx.serialization.json.JsonObject

/** Isolated on-device browser automation through Android WebView; not Chrome session/cookie sharing. */
internal class BrowserAutomationModule(
    private val browser: BrowserAutomation,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "browser_open",
            "Open an http(s) URL in the app's isolated off-screen WebView. It does not use Chrome cookies/login sessions. Navigation is confirmed because URLs can trigger state-changing GET endpoints.",
            schema(required = listOf("url"), props = mapOf("url" to prop("string", "http(s) URL to open."))),
        ),
        ToolSpec("browser_extract_text", "Extract title, URL and visible page text from the isolated browser page.", schema(props = mapOf("max_chars" to prop("integer", "Maximum chars, up to 20000.")))),
        ToolSpec("browser_links", "List up to 80 links from the current isolated browser page.", schema()),
        ToolSpec("browser_extract_html", "Extract bounded page HTML for structure analysis. Prefer browser_extract_text to save tokens.", schema(props = mapOf("max_chars" to prop("integer", "Maximum chars, up to 30000.")))),
        ToolSpec("browser_click", "Click a CSS selector in the isolated browser after user confirmation.", schema(required = listOf("selector"), props = mapOf("selector" to prop("string", "CSS selector.")))),
        ToolSpec("browser_fill", "Fill a CSS input/textarea selector in the isolated browser after confirmation. Never echo secrets in the result.", schema(required = listOf("selector", "value"), props = mapOf("selector" to prop("string", "CSS selector."), "value" to prop("string", "Value to type; not returned by the tool.")))),
        ToolSpec("browser_close", "Close and destroy the isolated WebView browser context.", schema()),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        val text = when (name) {
            "browser_open" -> {
                val url = args.requireStr("url")
                if (!gate.confirm(RiskCategory.CHANGE, "Open browser URL in isolated WebView: $url")) "DECLINED by user"
                else browser.open(url).also { audit?.record("BROWSER", "open", url) }
            }
            "browser_extract_text" -> browser.extractText(args.int("max_chars") ?: 8_000)
            "browser_extract_html" -> browser.extractHtml(args.int("max_chars") ?: 12_000)
            "browser_links" -> browser.links()
            "browser_click" -> {
                val selector = args.requireStr("selector")
                if (!gate.confirm(RiskCategory.CHANGE, "Click browser element: $selector")) "DECLINED by user"
                else browser.click(selector).also { audit?.record("BROWSER", "click", selector) }
            }
            "browser_fill" -> {
                val selector = args.requireStr("selector")
                if (!gate.confirm(RiskCategory.CHANGE, "Fill browser field: $selector (value intentionally hidden)")) "DECLINED by user"
                else browser.fill(selector, args.requireStr("value")).also { audit?.record("BROWSER", "fill", selector) }
            }
            "browser_close" -> browser.close()
            else -> "ERROR: unknown tool $name"
        }
        ToolResult(text, null, null, null)
    } catch (e: Exception) {
        ToolResult("ERROR: browser automation failed: ${e.message ?: e.toString()}", null, null, null)
    }
}
