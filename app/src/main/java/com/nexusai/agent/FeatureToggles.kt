package com.nexusai.agent

/** User-controllable AI capability groups shown in the chat side panel. Automatic mode still uses relevance-based dynamic selection. */
object FeatureToggles {
    data class Group(
        val id: String,
        val labelEn: String,
        val labelPt: String,
        val prefixes: List<String>,
        val exact: Set<String> = emptySet(),
    )

    val groups = listOf(
        Group("device", "Phone control", "Controle do celular", listOf(), setOf("tap", "long_press", "type_text", "scroll", "swipe", "pinch", "rotate", "two_finger_swipe", "press_key", "open_app", "open_route", "open_uri", "batch", "get_screen", "screenshot", "wait", "list_apps", "flashlight", "set_volume", "set_wallpaper", "media_control", "battery_status", "device_status", "nexus_doctor_fix")),
        Group("communication", "Calls, SMS and notifications", "Chamadas, SMS e notificações", listOf(), setOf("call", "send_sms", "sms_search", "find_contact", "notifications_recent", "dismiss_notifications")),
        Group("productivity", "Calendar, alarms and routines", "Calendário, alarmes e rotinas", listOf(), setOf("calendar_add", "calendar_list", "remind_at", "make_routine", "set_alarm", "set_timer", "next_alarm")),
        Group("media_location", "Photos and location", "Fotos e localização", listOf("photos_"), setOf("geocode", "get_location")),
        Group("memory", "Memory", "Memória", listOf("scoped_memory_"), setOf("remember", "forget", "recall", "search_conversations")),
        Group("termux", "Termux and SSH", "Termux e SSH", listOf("termux_", "ssh_"), setOf("studio_timeline_render", "studio_produce_video", "studio_analyze_media")),
        Group("studio", "Creative Studio", "Estúdio criativo", listOf("studio_")),
        Group("social", "Social media", "Redes sociais", listOf("social_")),
        Group("mcp", "MCP connectors", "Conectores MCP", listOf("mcp__", "mcp_catalog_")),
        Group("github", "GitHub", "GitHub", listOf("github_")),
        Group("projects", "Projects and IDE", "Projetos e IDE", listOf("project_", "coding_", "code_index_", "workspace_", "nexus_code_", "file_lock_")),
        Group("files", "Advanced files", "Arquivos avançados", listOf("read_", "write_", "edit_", "grep_", "find_symbols", "diff_", "apply_patch", "validate_syntax", "analyze_project", "backup_", "restore_", "zip_", "unzip_", "list_dir", "search_files", "file_info", "mkdir", "move_file", "move_files", "copy_file", "rename_file", "trash_files")),
        Group("documents", "Documents", "Documentos", listOf("document_")),
        Group("browser", "Browser automation", "Automação de navegador", listOf("browser_")),
        Group("vision", "Intelligent vision", "Visão inteligente", listOf("vision_", "ocr_")),
        Group("plugins", "Plugins", "Plugins", listOf("plugin_", "skill_", "extension_")),
        Group("local_ai", "Local offline AI", "IA local offline", listOf("local_ai_")),
        Group("api", "Local API and webhooks", "API local e webhooks", listOf("local_api_", "webhook_")),
        Group("security", "Security scans", "Verificações de segurança", listOf("security_scan")),
        Group("reverse", "Reverse engineering", "Engenharia reversa", listOf("craft_")),
        Group("minecraft", "Minecraft and LeviLauncher", "Minecraft e LeviLauncher", listOf("minecraft_", "bedrock_", "levilauncher_")),
        Group("background", "Background autonomous tasks", "Tarefas autônomas em segundo plano", listOf("bg_")),
        Group("workflows", "Workflow Builder", "Workflow Builder", listOf("workflow_")),
        Group("agents", "Multi-agent collaboration", "Colaboração multiagente", listOf("subagent_", "devin_cloud_")),
        Group("benchmark", "Benchmarks", "Benchmarks", listOf("model_benchmark"), setOf("reasoning_benchmark")),
    )

    fun matches(group: Group, toolName: String): Boolean =
        toolName in group.exact || group.prefixes.any { toolName.startsWith(it) }

    fun isDisabled(toolName: String, disabledGroups: Set<String>): Boolean =
        disabledGroups.isNotEmpty() && groups.any { it.id in disabledGroups && matches(it, toolName) }
}
