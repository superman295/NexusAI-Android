# NEXUS AI 2.0 — Advanced Agent Harness audit

This audit maps the requested harness requirements to implemented evidence. It distinguishes working automated validation from items that still require a physical Galaxy A54, real provider credentials, real MCP/SSH servers, or LeviLauncher/Preloader SDK material supplied by the user.

## Implemented in the app

### Operational intelligence

- Dynamic tool selection already respects provider/model tool caps, relevance, token cost, disabled feature groups and runtime `search_tools` discovery.
- Token estimation/compaction, economy mode, shared rate accounting, provider/model ITPM/TPM/RPM/RPD controls and fallback are inherited from the audited 3.x base.
- Persistent scoped memory, operational lessons, collective memory, code indexing and selective documentation retrieval avoid sending whole projects or documents to the model.
- Collective orchestration uses complexity-aware specialist selection, independent review and one bounded correction round.

### Real multiagents

- Up to three simultaneous specialists, bounded concurrency and file locks.
- Independent provider/model/instructions/tool/token/cost settings per profile.
- Optional shared authenticated connection when supported by the configured provider; no authentication restriction is bypassed.
- Direct `agent_send_message`, message history, scoped agent memory, substitution after failure with continuation context, cross-review and collective memory.
- Agents tab now shows real-time activity events: queued/started/model/tool/completed/failed/message/submission events, token usage when reported, errors and result digests.
- New JavaScript/TypeScript and C/C++ specialist roles are available to the orchestrator.

### Developer Engine

New native tools are registered in both the main agent and specialist module factories:

- `dev_architecture_analyze`: bounded local architecture report with languages, build files, dependencies, entrypoints and symbol samples.
- `dev_environment_probe`: honest detection of Node/npm/tsc/ESLint/clang/CMake/Ninja/readelf/nm/tree-sitter/LSP executables and versions in Termux.
- `dev_js_validate`: validates JavaScript/TypeScript using only existing project configuration (`node --check`, local `tsc`, ESLint only when configured, npm test/build only when scripts exist); it never installs dependencies automatically.
- `dev_cpp_validate`: syntax-only C++ validation with clang++/g++ and real CMake/Ninja or Make builds when CMakeLists exists.
- `dev_native_so_info`: file/sha256/ELF machine/type/NEEDED libraries/relevant symbols for native binaries.
- `dev_native_crash_analyze`: extracts signal, fault address, native frames, implicated `.so` names and PC offsets without inventing a root cause.
- `dev_docs_index`, `dev_docs_search`, `dev_docs_stats`: persistent selective technical-documentation retrieval.
- `dev_specialist_knowledge`: conservative validated procedures and documentation entry points for JavaScript, TypeScript, C/C++, CMake, Bedrock and LeviLauncher caution.

Existing advanced file tools, diffs/patches/checkpoints, project scaffolding, code indexing, terminal execution, GitHub, SSH/workers, plugins and MCP remain integrated.

### Benchmark

`agent_team_benchmark` now compares three modes on the same user-supplied real task:

1. conventional direct model request with no tools/memory/review;
2. enhanced single specialist;
3. collective team.

It reports deterministic keyword/evidence quality, latency, direct baseline input/output tokens, specialist token deltas, output size and visible error counts. It requires confirmation because it can use substantial paid API tokens. Scores are comparative evidence, not a universal intelligence measurement.

## Automated validation available in this environment

- Full JVM unit-test suite: 1,355 tests, 0 failures, 0 errors, 1 skipped.

- JavaScript fixture: `node --check`, `npm test` and `npm run build` passed locally with Node v12.22.9.
- C++ fixture: clang++ syntax-only validation, CMake configure and Ninja build passed locally.
- ARM64 native sample: clang++ `aarch64-linux-gnu` + LLD produced an ELF64 shared object; readelf verified `Machine: AArch64` and exported `opua_native_mod_name` / `opua_native_mod_entry` symbols.
- Bedrock packaging/scaffolding is covered by existing unit tests.
- Multiagent substitution, direct messages/activity, parallel file locking and three simultaneous agents are covered by unit tests.
- Developer-engine command generation, architecture analysis, documentation retrieval and crash extraction are covered by unit tests.

## Requires physical device/user-supplied material

- Real provider benchmark quality/cost and reduced-limit API behavior require valid provider credentials; no credentials are embedded.
- Termux integration, notifications, long background execution and battery behavior require the Galaxy A54.
- Real MCP/SSH/GitHub operations require user servers/tokens.
- In-game Bedrock behavior requires Minecraft Bedrock on the device.
- LeviLauncher/Preloader compatibility cannot be claimed from the generic ARM64 sample. The loader SDK/ABI contract was not present in this environment; NEXUS intentionally refuses to invent loader symbols or APIs.
- LSP and Tree-sitter servers are probed when installed. Full editor-integrated LSP sessions are not yet implemented; syntax validation and local static analysis are implemented instead.

## Security boundaries

- No package installation is performed automatically by validation tools.
- Build modes ask confirmation because they execute existing project scripts/write build outputs.
- No credentials, SSH keys or provider secrets are placed in source, logs, fixtures or the APK.
