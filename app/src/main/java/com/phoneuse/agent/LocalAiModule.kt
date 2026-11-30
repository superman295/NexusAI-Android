package com.phoneuse.agent

import com.phoneuse.app.AuthMode
import com.phoneuse.app.CompatibleEndpoints
import com.phoneuse.app.SettingsStore
import com.phoneuse.localai.LocalAiSupport
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import com.phoneuse.termux.TermuxCommandBridge
import com.phoneuse.termux.TermuxCommandRequest
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject

/** Real local/offline model runtime management through Termux; no model output is simulated. */
internal class LocalAiModule(
    private val settings: SettingsStore,
    private val termux: TermuxCommandBridge,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec("local_ai_status", "Detect Ollama/llama.cpp binaries, processes, loopback APIs, and disk space in Termux. Returns honest errors when absent.", schema()),
        ToolSpec("local_ai_install_runtime", "Attempt a real runtime install from configured Termux repositories. Fails honestly if Android/Termux repositories do not provide one.", schema()),
        ToolSpec("local_ai_start_ollama", "Start an installed Ollama server bound to localhost and wait for readiness.", schema()),
        ToolSpec("local_ai_start_llama", "Start llama-server with a user-supplied local .gguf model path bound to localhost.", schema(required = listOf("model_path"), props = mapOf("model_path" to prop("string", "Absolute Termux path to a .gguf model."), "port" to prop("integer", "Loopback port, default 8080.")))),
        ToolSpec("local_ai_pull_ollama_model", "Download/pull an Ollama model after explicit confirmation. Requires internet once; inference afterward is local/offline.", schema(required = listOf("model"), props = mapOf("model" to prop("string", "Ollama model name, e.g. qwen2.5:1.5b.")))),
        ToolSpec("local_ai_test_endpoint", "Test a loopback OpenAI-compatible /models endpoint without exposing credentials.", schema(required = listOf("base_url"), props = mapOf("base_url" to prop("string", "Loopback base URL such as http://127.0.0.1:11434/v1/.")))),
        ToolSpec("local_ai_configure_provider", "Configure OpenPhoneUse to use a validated loopback OpenAI-compatible endpoint as the COMPATIBLE provider after confirmation.", schema(required = listOf("base_url"), props = mapOf("base_url" to prop("string", "Loopback base URL."), "model" to prop("string", "Optional exact local model id.")))),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "local_ai_status" -> exec(LocalAiSupport.statusCommand())
            "local_ai_install_runtime" -> {
                if (!gate.confirm(RiskCategory.CHANGE, "Install a local AI runtime from configured Termux repositories if available? This may download packages.")) declined()
                else exec(LocalAiSupport.installCommand(), 600)
            }
            "local_ai_start_ollama" -> {
                if (!gate.confirm(RiskCategory.CHANGE, "Start Ollama on 127.0.0.1:11434?")) declined()
                else exec(LocalAiSupport.startOllamaCommand(), 30)
            }
            "local_ai_start_llama" -> {
                val path = args.requireStr("model_path")
                val port = args.int("port") ?: 8080
                if (!gate.confirm(RiskCategory.CHANGE, "Start llama-server using local model $path on 127.0.0.1:$port?")) declined()
                else exec(LocalAiSupport.startLlamaCommand(path, port), 40)
            }
            "local_ai_pull_ollama_model" -> {
                val model = args.requireStr("model")
                if (!gate.confirm(RiskCategory.CHANGE, "Download Ollama model $model? This can use significant network/storage. Inference afterward is local.")) declined()
                else exec(LocalAiSupport.pullOllamaModelCommand(model), 1800)
            }
            "local_ai_test_endpoint" -> exec(LocalAiSupport.testEndpointCommand(args.requireStr("base_url")), 15)
            "local_ai_configure_provider" -> configure(args)
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: ${e.message}")
    } catch (e: Exception) {
        fail(e.message ?: "local ai error")
    }

    private suspend fun configure(args: JsonObject): ToolResult {
        val parsed = CompatibleEndpoints.parse(args.requireStr("base_url"))
        val base = when (parsed) {
            is CompatibleEndpoints.Parsed.Ok -> parsed.baseUrl
            else -> return fail("invalid or non-loopback-compatible base URL")
        }
        if (!base.startsWith("http://127.0.0.1:") && !base.startsWith("http://localhost:")) {
            return fail("local_ai_configure_provider only accepts loopback endpoints")
        }
        val probe = termux.execute(TermuxCommandRequest(LocalAiSupport.testEndpointCommand(base), timeoutMs = 10_000))
        if (probe.exitCode != 0) return fail("endpoint test failed; start the local runtime first. Output: ${probe.stderr.ifBlank { probe.stdout }.take(600)}")
        val model = args.str("model").orEmpty()
        if (!gate.confirm(RiskCategory.CHANGE, "Configure OpenPhoneUse to use local provider $base${if (model.isNotBlank()) " model=$model" else ""}? Any saved compatible-provider API key will be removed so it is not sent to the local server.")) return declined()
        settings.setCompatibleBaseUrl(base)
        settings.setProviderKey(AuthMode.COMPATIBLE, "")
        settings.setAuthMode(AuthMode.COMPATIBLE)
        if (model.isNotBlank()) settings.setModel(model)
        audit?.record("LOCAL_AI", "configure_provider", base)
        return ok("Configured local offline provider $base${if (model.isNotBlank()) " with model $model" else ""}. Verify the selected model supports tool calling; otherwise visual/agent tools may not work.")
    }

    private suspend fun exec(command: String, timeoutSec: Int = 30): ToolResult {
        val result = termux.execute(TermuxCommandRequest(command = command, timeoutMs = timeoutSec * 1000L))
        audit?.record("LOCAL_AI", "exec", "exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
}
