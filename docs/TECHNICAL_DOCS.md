# Technical Architecture — OpenPhoneUse Advanced 1.0

## Overview
**OpenPhoneUse Advanced 1.0** extends `joungminsung/OpenPhoneUse` (`v0.0.8` / `54a3ef0`, MIT) into a modular autonomous Android AI agent and coding environment while preserving 100% of upstream features and tests.

## Package & Module Map
| Package | Core Classes | Responsibility |
| --- | --- | --- |
| `com.phoneuse.termux` | `TermuxCommandBridge`, `TermuxResultReceiver`, `TermuxModels`, `TermuxRiskClassifier` | Direct Termux shell execution (loopback HTTP bridge + `RUN_COMMAND` fallback), process management, risk classification. |
| `com.phoneuse.files` | `AdvancedFileTools` | Multi-file I/O, regex grep, symbol search, diff, unified patch, Zip-Slip-safe archive creation/extraction, backups, syntax check, project & Bedrock analysis. |
| `com.phoneuse.mcp` / `com.phoneuse.connectors` | `McpClient`, `McpServer`, `Connectors` | Streamable HTTP + legacy SSE fallback, localhost loopback support, per-server timeout, custom headers, Termux preset. |
| `com.phoneuse.projects` | `ProjectWorkspaceStore`, `CodingSessionEngine` | Managed projects, checkpoints, coding plans, infinite-loop guard, completion gate, Bedrock `.mcaddon` scaffold & packager. |
| `com.phoneuse.github` | `GitHubClient` | Official GitHub REST API v3 (repos, branches, contents, compare, PRs, issues, Actions runs/dispatch/logs/artifacts). |
| `com.phoneuse.background` | `AutonomousTaskService`, `BackgroundTaskWorker`, `BackgroundTaskStore` | Persistent queue, Foreground Service (`dataSync`), WorkManager recovery, checkpoints, battery/network/screen-lock guards. |
| `com.phoneuse.multiagent` | `MultiAgentCoordinator`, `AgentProfile`, `MultiAgentSettings` | 7 specialist agents, bounded parallel execution, single-agent mode, per-file locks, exclusive visual UI mutex. |
| `com.phoneuse.memory` | `ScopedMemoryStore` | Global/Project/Agent/Decision/Solved-Issue memory with selective keyword retrieval and JSON export/import. |
| `com.phoneuse.security` | `SecretRedactor`, `PromptInjectionGuard`, `AuditLogStore` | Secret redaction, prompt-injection tagging on untrusted outputs, persistent audit trail. |
| `com.phoneuse.agent` | `TermuxModule`, `AdvancedFileModule`, `CodingModule`, `GitHubModule`, `BackgroundTaskModule`, `MultiAgentAndMemoryModule` | 53 new agent tools injected into `ToolExecutor` via `AgentRunner` without altering upstream `ToolSpecsPinTest`. |
| `com.phoneuse.ui.advanced` | `AdvancedHubScreen` | 7-tab Jetpack Compose UI wired directly to `AppGraph`. |
| `termux-mcp-server/` | `server.py`, `install.sh`, `test_server.py` | Zero-dependency Python 3 loopback-only (`127.0.0.1`) MCP & shell bridge server for Termux ARM64. |

## Security & Android Constraints
- **No Root Required**: Uses standard Android `AccessibilityService`, `ForegroundService(dataSync)`, `WorkManager`, Android Keystore (`SecretBox`), and authenticated `127.0.0.1` IPC with Termux.
- **Credential Hygiene**: All API keys, Termux Bearer tokens, and GitHub PATs are stored encrypted via `SettingsStore` (`SecretBox`) and scrubbed by `SecretRedactor` before logging. Release signing keys stay strictly outside git.
- **Screen-Lock Reality**: Android blocks visual AccessibilityService automation when the device is locked. `AutonomousTaskService` enforces `TaskExecutionMode.HEADLESS` vs `UI_DEPENDENT` so headless tasks run with screen off while UI tasks pause safely to `WAITING_SCREEN_UNLOCK`.
- **STDIO MCP on Android**: Direct cross-app STDIO spawning of Termux binaries is restricted by Android SELinux app sandboxing; `termux-mcp-server` provides the secure, standards-compliant authenticated `127.0.0.1` Streamable HTTP bridge instead.
