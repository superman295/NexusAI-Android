package com.nexusai.setup

import com.nexusai.autonomy.AutonomyController
import com.nexusai.remote.RemoteServerStore
import kotlinx.serialization.Serializable

@Serializable
data class ToolRecipe(
    val id: String,
    val displayName: String,
    val checkCommand: String,
    val termuxInstallCommand: String,
    val smokeTestCommand: String,
    val arm64TermuxCompatible: Boolean,
    val remoteFallbackReason: String = "",
)

@Serializable
data class ToolProbeResult(
    val id: String,
    val displayName: String,
    val status: String, // INSTALLED, INSTALLABLE_LOCAL, REQUIRES_REMOTE
    val detail: String,
    val recommendedAction: String,
)

/**
 * Discovers, probes, installs (when authorized), and verifies developer/media tools across
 * Android ARM64 Termux, automatically recommending Remote SSH/Workers when a tool is incompatible
 * with Android ARM64 (e.g., Chromium Playwright, Remotion, heavy desktop Android NDK builds).
 */
class SmartEnvironmentSetup(
    private val autonomy: AutonomyController,
    private val remoteStore: RemoteServerStore,
    private val commandRunner: suspend (command: String) -> Pair<Int, String>,
) {
    val catalog: List<ToolRecipe> = listOf(
        ToolRecipe("python", "Python 3", "python3 --version", "pkg install -y python", "python3 -c 'print(1+1)'", true),
        ToolRecipe("node", "Node.js LTS", "node --version", "pkg install -y nodejs-lts", "node -e 'console.log(1+1)'", true),
        ToolRecipe("git", "Git", "git --version", "pkg install -y git", "git --version", true),
        ToolRecipe("clang", "Clang C/C++", "clang++ --version", "pkg install -y clang make", "clang++ --version", true),
        ToolRecipe("cmake", "CMake & Ninja", "cmake --version", "pkg install -y cmake ninja", "cmake --version", true),
        ToolRecipe("ffmpeg", "FFmpeg Media Engine", "ffmpeg -version", "pkg install -y ffmpeg", "ffmpeg -version | head -n 1", true),
        ToolRecipe(
            "android-ndk",
            "Android NDK",
            "test -n \"\$ANDROID_NDK_HOME\" && echo \$ANDROID_NDK_HOME",
            "",
            "",
            false,
            "Official Android NDK is x86_64/Linux hosted; compile native C++/.so on a Remote Linux SSH/Worker or GitHub Actions.",
        ),
        ToolRecipe(
            "remotion",
            "Remotion Video Framework",
            "npx --no-install remotion --version",
            "",
            "",
            false,
            "Remotion requires headless Chromium desktop binaries not supported natively on Android ARM64 Termux; use a Remote Linux Worker or local FFmpeg Creative Studio.",
        ),
        ToolRecipe(
            "playwright",
            "Playwright Browser Automation",
            "npx --no-install playwright --version",
            "",
            "",
            false,
            "Playwright desktop browsers do not run natively on Android ARM64 Termux; use NEXUS isolated WebView or a Remote Linux SSH/Worker.",
        ),
    )

    suspend fun probeTool(toolId: String): ToolProbeResult {
        val recipe = catalog.firstOrNull { it.id.equals(toolId.trim(), ignoreCase = true) }
            ?: return ToolProbeResult(toolId, toolId, "REQUIRES_REMOTE", "Unknown tool '$toolId'", "Check manually via termux_exec or remote_ssh_exec")

        if (!recipe.arm64TermuxCompatible) {
            val remotes = runCatching { remoteStore.load() }.getOrDefault(emptyList())
            val remoteHint = if (remotes.isNotEmpty()) {
                "Configured remote host(s): ${remotes.joinToString { it.name }}. Run via remote_ssh_exec."
            } else {
                "No remote Linux/SSH host configured yet; configure one in Connections -> Remote Servers or use GitHub Actions."
            }
            return ToolProbeResult(
                recipe.id,
                recipe.displayName,
                "REQUIRES_REMOTE",
                recipe.remoteFallbackReason,
                remoteHint,
            )
        }

        val (code, out) = commandRunner(recipe.checkCommand)
        return if (code == 0) {
            ToolProbeResult(recipe.id, recipe.displayName, "INSTALLED", out.lines().firstOrNull()?.trim().orEmpty(), "Ready to use")
        } else {
            ToolProbeResult(
                recipe.id,
                recipe.displayName,
                "INSTALLABLE_LOCAL",
                "Not installed locally (${out.take(120)})",
                "Install with smart_setup_install(tool='${recipe.id}') -> `${recipe.termuxInstallCommand}`",
            )
        }
    }

    suspend fun installAndVerify(toolId: String, userApproved: Boolean = false): String {
        autonomy.checkAllowed("environment_setup", "install:$toolId", userApproved = userApproved)?.let { return it }
        val recipe = catalog.firstOrNull { it.id.equals(toolId.trim(), ignoreCase = true) }
            ?: return "ERROR: unknown tool '$toolId'"
        if (!recipe.arm64TermuxCompatible) {
            return "REQUIRES_REMOTE: ${recipe.remoteFallbackReason}"
        }
        val probe = probeTool(recipe.id)
        if (probe.status == "INSTALLED") {
            val (tCode, tOut) = commandRunner(recipe.smokeTestCommand)
            return if (tCode == 0) "ALREADY_INSTALLED & VERIFIED [${recipe.displayName}]: ${probe.detail} | test=${tOut.trim().take(120)}"
            else "ERROR: installed but smoke test failed (exit=$tCode): ${tOut.take(200)}"
        }
        val (iCode, iOut) = commandRunner(recipe.termuxInstallCommand)
        if (iCode != 0) return "ERROR: install failed (exit=$iCode): ${iOut.take(400)}"
        val (tCode, tOut) = commandRunner(recipe.smokeTestCommand)
        return if (tCode == 0) "INSTALLED & VERIFIED [${recipe.displayName}]: ${tOut.trim().take(200)}"
        else "ERROR: installed but verification failed (exit=$tCode): ${tOut.take(300)}"
    }
}
