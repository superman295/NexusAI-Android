# NEXUS AI — implementation status

NEXUS AI is an independent Android application derived from the audited OpenPhoneUse Advanced 3.1.3 codebase. The original repository and application are preserved; NEXUS uses applicationId `com.nexusai.android`, its own name and a violet/cyan visual identity.

## Implemented focus changes

- The accessibility service, voice-interaction service, notification-listener service, assistant activity and home-screen widgets are no longer exported entry points in the NEXUS manifest.
- The main agent registry no longer offers visual phone-control modules (`tap`, gestures, automatic screenshots, screen reading, contacts/phone UI control or Android visual specialist delegation).
- User-supplied image attachments remain multimodal model input; image analysis is not the removed automatic screen-capture path.
- NEXUS keeps the non-visual tooling inherited from the base: Termux, localhost MCP connectors, GitHub, SSH/worker support, plugins, advanced files, coding plans, checkpoints, code indexing, document generation, local AI configuration, browser automation in an isolated WebView, security scanning, webhooks/local API and Minecraft project tooling.

## Multiagent operation

- Supports one agent or up to three simultaneous specialists.
- Profiles keep independent provider/model/instructions/tool allowlists/token and cost budgets.
- `Compartilhar conexão com os agentes` is a real setting. Enabled: a profile without a provider override reuses the app's authenticated provider while retaining an optional different model. Disabled: delegated agents must have explicit provider configuration.
- Collective orchestration, scoped persistent memory, independent review and one bounded correction round are preserved.
- The visual `android_specialist` is not part of the default NEXUS team and migrated installs disable it.

## Workspace and background execution

- The workspace is organized around Chat plus Projetos, Agentes, Automações, Conexões, Memória e Configurações.
- Existing project checkpoints, coding plans, code indexing, terminal execution, file diffs, tests, persistent background queue, notifications, pause/cancel/resume, boot/network/delay recovery and scheduling are preserved.
- Android may still delay or stop background work. Locked-screen UI automation is not promised or used because NEXUS is intentionally headless.

## Intelligence and efficiency

- Dynamic tool selection, runtime `search_tools`, provider/model tool caps, token estimation/compaction, shared rate accounting, economy mode, cost budgets and fallback controls are inherited from the audited 3.1.3 implementation.


## NEXUS 2.0 Advanced Agent Harness additions

- Real-time Agents-tab operational telemetry exposes delegated agent lifecycle, direct messages, tool calls, reported token usage, errors, substitutions and result digests.
- Failed specialists can be substituted once with continuation context when enabled, preserving useful progress instead of restarting blindly.
- JavaScript/TypeScript and C/C++ specialist profiles participate in automatic orchestration.
- The Developer Engine adds bounded architecture analysis, environment probing, documentation indexing/search, JavaScript/TypeScript validation, C/C++/CMake validation, native `.so` inspection, crash evidence extraction and conservative specialist procedures.
- `agent_team_benchmark` compares conventional direct-model execution, an enhanced single agent and a collective team on the same real task, with quality evidence, latency, tokens, output size and visible error counts.
- These systems are registered in the main and specialist tool registries; they are not standalone demo screens.

See `docs/ADVANCED_HARNESS_AUDIT.md` for the requirement matrix, validation evidence and remaining physical-device limitations.

## NEXUS 5.0 — Self-Evolving Autonomous Agent

- **Self-Awareness Engine (`NexusSelfAwarenessEngine`, `SelfAwarenessModule`)**: exposes live architecture overview, subsystem health diagnostics (Termux, GitHub, Autonomy/Kill-Switch, Plugins, Skills, Persistent Objectives, Background Tasks, Remote Servers, recent errors), safe runtime feature configuration (`autonomy_level`, `kill_switch`, `daily_budget_usd`), and injects a compact self-awareness summary into the main agent prompt for any connected provider/model.
- **Self-Improvement Engine (`SelfEvolutionEngine`, `SelfEvolutionModule`, `SecurityCoreGuard`)**:
  - *Non-APK evolution*: creates, versions, runs real shell tests, installs into `PluginStore`, and rolls back dynamic tools/skills/scripts without rebuilding the APK.
  - *Native GitHub evolution*: validates repo-relative paths against immutable `SecurityCoreGuard` (blocking `security/`, `auth/`, `risk/`, `autonomy/`, `AndroidManifest.xml`, `SettingsStore.kt`, `SecretBox`, `keystore`, `proguard`, path traversal, and privilege-escalation commands), creates a branch, commits files, and triggers CI for user-authorized APK installation.
- **Autonomy & Operational Learning (`AutonomyController`, `AutonomyControlModule`)**: levels `MANUAL`, `SUPERVISED`, `AUTONOMOUS`, `PROACTIVE`, immediate kill-switch, daily USD budget tracking, permanent category grants with cost/schedule bounds, mandatory gates on external actions (`social_publish`, `external_message`, `financial_transaction`, `apk_install`), and operational experience/solution memory (`operational_learn` / `operational_recall`) without modifying model weights.
- **Smart Environment Setup (`SmartEnvironmentSetup`)**: probes and installs compatible tools (`python`, `node`, `git`, `clang`, `cmake`, `ffmpeg`) on Termux ARM64, and directs incompatible tools (`android-ndk`, `remotion`, `playwright`) to remote SSH/worker or GitHub Actions execution.
- **Official Social/Commercial Connectors (`SocialCommercialConnectors`)**: official REST endpoints for YouTube Data API v3, Instagram Graph API (publish gated by `AutonomyController`), Gmail API, Google Drive API, and TikTok Open API; credentials read via secure secret lookup only.
- **Creative Studio (`CreativeStudioEngine`)**: produces real persistent assets — SVG images, SRT subtitles, 16-bit PCM WAV audio, and H.264/AAC MP4 videos rendered via FFmpeg.

## Security

- Credentials remain in Android Keystore-backed storage or provider-approved secure storage; no provider authentication restriction is bypassed.
- Sensitive operations keep confirmation/risk gates. Plugins are declarative JSON plus Termux commands and must only be installed from trusted sources.

## Remaining limitations

- Legacy visual-control classes may still exist in the source tree for compilation compatibility, but their services are absent from the manifest and their tools are not offered to the agent. They are inert in normal operation.
- Physical Galaxy A54/Termux validation, real SSH/ADB/Shizuku/LeviLauncher/provider credentials and real MCP servers still require on-device testing.
- Local AI depends on a user-installed OpenAI-compatible local server; the APK does not bundle a large offline model.
- Browser automation is isolated WebView automation, not general visual control of the phone.
