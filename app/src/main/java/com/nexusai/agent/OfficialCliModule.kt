package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.remote.RemoteServerStore
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.termux.TermuxRiskClassifier
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * Authorized official CLI integrations. Credentials stay inside the official CLI/Termux/remote environment;
 * NEXUS never extracts cookies, tokens or keychain material.
 */
internal class OfficialCliModule(
    private val termux: TermuxCommandBridge,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "official_cli_catalog" -> ok(catalogText())
            "official_cli_guide" -> ok(guide(cli(args)))
            "official_cli_status" -> status(cli(args))
            "official_cli_exec" -> exec(args)
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: ${e.message}")
    } catch (e: Exception) {
        fail(e.message ?: e.javaClass.simpleName)
    }

    private fun cli(args: JsonObject): OfficialCli {
        val id = args.requireStr("cli").trim().lowercase()
        return OfficialCli.entries.firstOrNull { it.id == id } ?: throw IllegalArgumentException("unknown official cli $id")
    }

    private suspend fun status(c: OfficialCli): ToolResult {
        val command = "if command -v ${c.binary} >/dev/null 2>&1; then echo installed=yes; ${c.binary} --version 2>&1 | head -3 || true; else echo installed=no; fi"
        val result = termux.execute(TermuxCommandRequest(command = command, timeoutMs = 20_000))
        audit?.record("CLI", "status", c.id)
        return ok(result.formatForAgent() + "\nAuth: use the official interactive login in Termux/worker; NEXUS does not read or export the credential store.")
    }

    private suspend fun exec(args: JsonObject): ToolResult {
        val c = cli(args)
        val argv = args["arguments"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        require(argv.size <= 40) { "too many arguments" }
        require(argv.all { it.length <= 4_000 && !it.contains('\u0000') }) { "invalid argument" }
        val rendered = (listOf(c.binary) + argv).joinToString(" ") { RemoteServerStore.shellQuote(it) }
        val risk = TermuxRiskClassifier.classify(rendered)
        val category = if (risk == com.nexusai.termux.CommandRiskLevel.DESTRUCTIVE) RiskCategory.DELETE else RiskCategory.CHANGE
        val desc = "Run official ${c.name} CLI in Termux with ${argv.size} shell-quoted argument(s). Review because CLI agents can edit/run project commands according to their own permissions."
        if (!gate.confirm(category, desc)) return declined()
        val timeout = ((args.int("timeout_sec") ?: 120).toLong() * 1000L).coerceIn(1_000L, TermuxCommandRequest.MAX_TIMEOUT_MS)
        val result = termux.execute(
            TermuxCommandRequest(
                command = rendered,
                workingDir = args.str("working_dir").orEmpty(),
                timeoutMs = timeout,
                background = args.bool("background") ?: false,
            ),
        )
        audit?.record("CLI", "exec", c.id)
        return ok(result.formatForAgent())
    }

    private fun catalogText(): String = OfficialCli.entries.joinToString("\n\n") { c ->
        "${c.id}: ${c.name}\npackage: ${c.packageName}\nbinary: ${c.binary}\nlogin: ${c.loginHint}\ncapabilities: ${c.capabilities}"
    }

    private fun guide(c: OfficialCli): String = buildString {
        append(c.name).append(" official CLI integration\n")
        append("Install in Termux/worker only if the user authorizes it: ").append(c.installCommand).append('\n')
        append("Authenticate only through the official client: ").append(c.loginHint).append('\n')
        append("Usage through NEXUS: call official_cli_status, then official_cli_exec with separate arguments; NEXUS shell-quotes arguments and asks confirmation before execution.\n")
        append("Capabilities/limits: ").append(c.capabilities).append('\n')
        append("Billing: subscription or API usage is determined by the provider/account inside the official CLI; NEXUS does not switch to paid services automatically.")
    }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    enum class OfficialCli(val id: String, val displayName: String, val binary: String, val packageName: String, val installCommand: String, val loginHint: String, val capabilities: String) {
        CODEX("codex", "OpenAI Codex", "codex", "@openai/codex", "npm install -g @openai/codex", "run `codex login` interactively in Termux/worker", "programming, patches, tests and shell workflows; actual model/tools depend on the signed-in official client"),
        CLAUDE_CODE("claude_code", "Anthropic Claude Code", "claude", "@anthropic-ai/claude-code", "npm install -g @anthropic-ai/claude-code", "run `claude` interactively and complete the official Anthropic login", "programming, repository inspection, patches and tests; subscription/API billing is owned by Anthropic account configuration"),
        GEMINI_CLI("gemini_cli", "Google Gemini CLI", "gemini", "@google/gemini-cli", "npm install -g @google/gemini-cli", "run `gemini` interactively and complete the official Google sign-in", "programming, shell/tools and multimodal-capable workflows depending on the signed-in Google account"),
    }

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("official_cli_catalog", "List official CLI integrations for OpenAI Codex, Anthropic Claude Code and Google Gemini CLI, with auth/billing capability notes. Relevant when the user asks to use an account-based coding CLI in Termux or a remote worker.", schema()),
            ToolSpec("official_cli_guide", "Show install/login/use instructions for one official CLI. Does not install or authenticate by itself.", schema(required = listOf("cli"), props = mapOf("cli" to str("codex, claude_code or gemini_cli.")))),
            ToolSpec("official_cli_status", "Check whether an official CLI is installed and callable in Termux. Authentication remains inside the official CLI environment.", schema(required = listOf("cli"), props = mapOf("cli" to str("codex, claude_code or gemini_cli.")))),
            ToolSpec(
                "official_cli_exec",
                "Run an official coding CLI in Termux with a JSON array of independently shell-quoted arguments. Requires confirmation. Examples: codex exec --help; claude --help; gemini --help. Use only after official interactive login when required.",
                schema(
                    required = listOf("cli"),
                    props = mapOf(
                        "cli" to str("codex, claude_code or gemini_cli."),
                        "arguments" to arr(str("One CLI argument; pass options and values as separate array entries."), "Arguments passed without shell interpolation."),
                        "working_dir" to str("Optional project working directory."),
                        "timeout_sec" to prop("integer", "Timeout seconds, default 120."),
                        "background" to prop("boolean", "Run in background and return process id."),
                    ),
                ),
            ),
        )
    }
}
