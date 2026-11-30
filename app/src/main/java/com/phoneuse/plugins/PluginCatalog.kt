package com.phoneuse.plugins

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class CatalogPlugin(
    val id: String,
    val summary: String,
    val manifestJson: String,
)

/** Built-in trusted starter extension catalog. Commands are visible, declarative, and still pass through Termux risk confirmation. */
object PluginCatalog {
    private val json = Json

    val entries: List<CatalogPlugin> = listOf(
        entry("minecraft-developer", "Minecraft Developer", "Validate Bedrock JSON/manifest files before packaging.", "manifest_validate", "Validate a JSON manifest or behavior/resource file. Input: file path.", "python3 -c 'import json; p={{input}}; json.load(open(p)); print(\"valid JSON:\",p)'"),
        entry("android-developer", "Android Developer", "Inspect Android device/build and ADB availability.", "device_info", "Show Android build, model and adb availability.", "getprop ro.build.version.release; getprop ro.product.model; command -v adb || echo adb-not-found"),
        entry("remote-computer", "Remote Computer", "Check SSH client and remote worker prerequisites.", "remote_prerequisites", "Show ssh/python versions and disk space.", "ssh -V 2>&1; python3 --version; df -h . | tail -1"),
        entry("web-developer", "Web Developer", "Check local web development runtimes.", "web_runtimes", "Show node/npm/python availability.", "node --version 2>/dev/null || echo node-not-found; npm --version 2>/dev/null || true; python3 --version"),
        entry("data-science", "Data Science", "Check Python data science package availability.", "python_data_status", "Show Python version and pandas/numpy availability.", "python3 -c 'import importlib.util,sys; print(sys.version.split()[0]); print(\"pandas\",bool(importlib.util.find_spec(\"pandas\"))); print(\"numpy\",bool(importlib.util.find_spec(\"numpy\")))'"),
        entry("local-ai", "Local AI", "Inspect installed Ollama/llama.cpp local AI runtimes.", "local_ai_probe", "Show local AI runtime binaries and OPUA local AI files.", "command -v ollama || true; command -v llama-server || command -v llama-cli || true; ls ~/.opua-local-ai 2>/dev/null || true"),
        entry("security-lab", "Security Lab", "Authorized local file permission auditing helper.", "file_permission_audit", "Show octal permissions for an authorized file. Input: file path.", "python3 -c 'import os; p={{input}}; print(oct(os.stat(p).st_mode & 0o777),p)'"),
        entry("database-manager", "Database Manager", "Check sqlite3 availability for authorized local databases.", "sqlite_status", "Show sqlite3 version or absence.", "sqlite3 --version 2>/dev/null || echo sqlite3-not-installed"),
        entry("document-generator", "Document Generator", "Check local document manipulation primitives.", "document_runtime", "Verify Python ZIP/JSON document support.", "python3 -c 'import zipfile,json; print(\"python zip/json document support available\")'"),
        entry("browser-automation", "Browser Automation", "Detect browser/URL helper binaries usable by authorized automation.", "browser_probe", "Show available browser or termux-open-url helpers.", "command -v chromium || command -v google-chrome || command -v termux-open-url || echo no-browser-helper-found"),
    )

    private fun entry(id: String, name: String, description: String, toolName: String, toolDescription: String, command: String): CatalogPlugin {
        val manifest = PluginManifest(
            id = id,
            name = name,
            version = "1.0.0",
            description = description,
            author = "OpenPhoneUse Advanced built-in catalog",
            tools = listOf(PluginToolDecl(toolName, toolDescription, command, timeoutSec = 30)),
        )
        return CatalogPlugin(id, description, json.encodeToString(manifest))
    }
}
