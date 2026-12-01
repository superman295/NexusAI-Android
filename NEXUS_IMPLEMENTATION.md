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

## Security

- Credentials remain in Android Keystore-backed storage or provider-approved secure storage; no provider authentication restriction is bypassed.
- Sensitive operations keep confirmation/risk gates. Plugins are declarative JSON plus Termux commands and must only be installed from trusted sources.

## Remaining limitations

- Legacy visual-control classes may still exist in the source tree for compilation compatibility, but their services are absent from the manifest and their tools are not offered to the agent. They are inert in normal operation.
- Physical Galaxy A54/Termux validation, real SSH/ADB/Shizuku/LeviLauncher/provider credentials and real MCP servers still require on-device testing.
- Local AI depends on a user-installed OpenAI-compatible local server; the APK does not bundle a large offline model.
- Browser automation is isolated WebView automation, not general visual control of the phone.
