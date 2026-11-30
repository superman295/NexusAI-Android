package com.phoneuse.localai

/** Command construction for real local OpenAI-compatible runtimes inside Termux. */
object LocalAiSupport {
    data class RuntimeProbe(
        val ollama: Boolean,
        val llamaServer: Boolean,
        val ollamaApi: Boolean,
        val llamaApi: Boolean,
    )

    fun statusCommand(): String = """
echo ollama_bin=${'$'}(command -v ollama 2>/dev/null || true)
echo llama_server_bin=${'$'}(command -v llama-server 2>/dev/null || command -v llamafile 2>/dev/null || true)
echo ollama_process=${'$'}(pgrep -af 'ollama serve' 2>/dev/null | head -1 || true)
echo llama_process=${'$'}(pgrep -af 'llama-server' 2>/dev/null | head -1 || true)
echo ollama_api=${'$'}(curl -fsS --max-time 3 http://127.0.0.1:11434/api/tags >/dev/null 2>&1 && echo yes || echo no)
echo llama_api=${'$'}(curl -fsS --max-time 3 http://127.0.0.1:8080/v1/models >/dev/null 2>&1 && echo yes || echo no)
echo disk_free_mb=${'$'}(df -Pm ~ 2>/dev/null | awk 'NR==2{print $4}' || echo unknown)
    """.trim().replace("\n", "; ")

    fun installCommand(): String = """
if command -v ollama >/dev/null 2>&1; then echo 'ollama already installed'; exit 0; fi
if command -v llama-server >/dev/null 2>&1; then echo 'llama-server already installed'; exit 0; fi
if pkg list-all 2>/dev/null | grep -q '^ollama/'; then pkg install -y ollama && echo 'ollama installed'; exit 0; fi
echo 'ERROR: no supported local runtime package is available in the configured Termux repositories. Install Ollama or compile llama.cpp manually, then rerun local_ai_status.' >&2
exit 2
    """.trim().replace("\n", "; ")

    fun startOllamaCommand(): String = """
command -v ollama >/dev/null 2>&1 || { echo 'ERROR: ollama is not installed'; exit 2; }
mkdir -p ~/.opua-local-ai
if pgrep -f 'ollama serve' >/dev/null 2>&1; then echo 'ollama already running'; else nohup ollama serve > ~/.opua-local-ai/ollama.log 2>&1 & echo started_pid=${'$'}!; fi
for i in 1 2 3 4 5; do curl -fsS --max-time 2 http://127.0.0.1:11434/api/tags >/dev/null 2>&1 && { echo 'ollama api ready'; exit 0; }; sleep 1; done
echo 'ERROR: ollama started but API did not become ready; see ~/.opua-local-ai/ollama.log' >&2
exit 1
    """.trim().replace("\n", "; ")

    fun startLlamaCommand(modelPath: String, port: Int = 8080): String {
        require(modelPath.isNotBlank()) { "model path is required" }
        require(modelPath.endsWith(".gguf")) { "llama.cpp requires a .gguf model path" }
        require(port in 1024..65535) { "invalid port" }
        val q = quote(modelPath)
        return """
command -v llama-server >/dev/null 2>&1 || { echo 'ERROR: llama-server is not installed'; exit 2; }
[ -f $q ] || { echo 'ERROR: model file not found'; exit 2; }
mkdir -p ~/.opua-local-ai
nohup llama-server --host 127.0.0.1 --port $port -m $q > ~/.opua-local-ai/llama-server.log 2>&1 & echo started_pid=${'$'}!
for i in 1 2 3 4 5 6 7 8; do curl -fsS --max-time 2 http://127.0.0.1:$port/v1/models >/dev/null 2>&1 && { echo 'llama api ready'; exit 0; }; sleep 1; done
echo 'ERROR: llama-server started but API did not become ready; see ~/.opua-local-ai/llama-server.log' >&2
exit 1
        """.trim().replace("\n", "; ")
    }

    fun pullOllamaModelCommand(model: String): String {
        require(MODEL.matches(model)) { "invalid model name" }
        return "command -v ollama >/dev/null 2>&1 || { echo 'ERROR: ollama is not installed'; exit 2; }; ollama pull ${quote(model)}"
    }

    fun testEndpointCommand(baseUrl: String): String {
        require(baseUrl.startsWith("http://127.0.0.1:") || baseUrl.startsWith("http://localhost:")) { "only loopback local endpoints are supported" }
        return "curl -fsS --max-time 5 ${quote(baseUrl.trimEnd('/') + "/models")}"
    }

    fun parseStatus(output: String): RuntimeProbe {
        fun yes(key: String) = Regex("^$key=yes$", RegexOption.MULTILINE).containsMatchIn(output)
        return RuntimeProbe(
            ollama = Regex("^ollama_bin=\\S+", RegexOption.MULTILINE).containsMatchIn(output),
            llamaServer = Regex("^llama_server_bin=\\S+", RegexOption.MULTILINE).containsMatchIn(output),
            ollamaApi = yes("ollama_api"),
            llamaApi = yes("llama_api"),
        )
    }

    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
    private val MODEL = Regex("^[A-Za-z0-9._:/-]{1,120}$")
}
