# NEXUS AI 3.0 validation report

## Automated validation performed in this environment

- Unit/regression suite: **1.347 tests completed, 0 failures, 0 errors, 1 skipped** (`:app:testDebugUnitTest`).
- Mode tests verify Auto inference for programming, expert/native work, research and automation, manual-mode precedence, and real policy differences in effort/web-search/steps/instructions/tool hints.
- Dynamic tool tests cover registries with more than 128 tools, simple conversations, relevance-based selection, MCP discovery, deduplication, controlled cap reduction and provider tool-limit errors.
- Headless scope tests verify that the manifest does not declare accessibility/voice-interaction/notification-listener services and that the active registry does not wire multiagent or visual-control modules.
- Existing Developer Engine, JavaScript/TypeScript, C/C++, native analysis, token/rate limiting, background-task and integration regression tests remain active.
- Fixture validation executed locally: `node --check`, `npm test`, `npm run build`, clang++ syntax/build/run, and a generic ARM64 ELF64/AArch64 shared object compiled with clang/lld and inspected with `readelf`.

## Static old/new comparison

| Metric | NEXUS 2.0.0 multiagent | NEXUS 3.0.0 single-model | Evidence |
|---|---:|---:|---|
| Kotlin source files | 353 | 349 | `git ls-tree` / filesystem count |
| Kotlin source lines | 61,396 | 59,926 | line count of `app/src/main/java` |
| Multiagent runtime files | present | removed | backup tag vs current tree |
| Active multiagent tools | `agent_orchestrate`, `agent_delegate`, `agent_team_benchmark`, agent management | none | registry/modules removed |
| Intelligence modes | 7 legacy broad modes, including multiagent/development/autonomous | 9 focused modes including Auto/manual selection | `IntelligenceModes.kt` |
| APK size | 18,471,412 bytes | 18,422,260 bytes | local artifact |
| Delegation/helper model | fast helper could receive delegated work | disabled; one selected model executes | `AgentRunner.kt` |
| Tool selection | dynamic >128-cap system | preserved + mode-specific ranking hints | `ToolExecutor.kt` tests |

Runtime comparison requiring the same real model/provider (time to first token, total latency, token/cost, connection stability, quality and tool success rate) cannot honestly be measured here without user credentials. RAM and battery also require the physical Galaxy A54. The app exposes usage/tool/token panels so the user can run that comparison on-device with the same provider and tasks.

## External validation still required

- Physical Samsung Galaxy A54 behavior, RAM/battery use, portrait layout and long-running background execution under One UI/Android power management.
- Real provider authentication, rate limits, streaming TTFT and model switching with user credentials.
- Real Termux installation/RUN_COMMAND permission, MCP servers, SSH servers, GitHub token and local AI backends.
- LeviLauncher/Preloader SDK compatibility with the actual SDK/ABI; the app intentionally does not invent undocumented symbols or contracts.

## Final artifact

- APK: `dist/NexusAI-v3.0.0-arm64-release.apk`
- Size: 18,422,260 bytes
- SHA-256: `9139eef553c7ca1a6445f796414e876c6e20d17e0985f9507b5810d263c7a7f4`
- versionCode/versionName: 3 / 3.0.0
- V2 signer certificate SHA-256: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`
- `lintRelease` and `assembleRelease`: successful.
