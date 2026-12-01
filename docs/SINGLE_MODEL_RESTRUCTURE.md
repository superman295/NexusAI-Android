# NEXUS AI 3.0 — Single-model restructure

## Implemented architecture

NEXUS 3.0 is a focused single-model client. The active runtime no longer creates, configures or delegates to specialist subagents. The multiagent coordinator, collective orchestrator, specialist executor, team benchmark and multiagent tests/modules were removed from the source tree. Scoped memory remains available through `ScopedMemoryModule` because it is useful to the one selected model.

The backup tag `nexus-2.0.0-multiagent-backup` preserves the previous multiagent implementation.

## Intelligence modes

Modes are defined in `app/src/main/java/com/nexusai/app/IntelligenceModes.kt` and are selectable in the chat header or in Status. They are not cosmetic:

- **Auto**: deterministic local selection before the first model call; no extra API request.
- **Normal**: balanced default conversation.
- **Fast**: low reasoning effort, web search off, fast path forced, small step budget, low-cost instructions and reduced feature exposure.
- **Advanced reasoning**: high effort, web search on, larger verification budget and explicit self-critique instructions.
- **Programmer**: medium effort, code/project/tool-oriented instructions, increased budget, and ranking hints for files/projects/Git/Termux/JS/TS/C++/CMake/tests.
- **Programmer Expert**: high effort, web/documentation retrieval on, largest budget, architecture/symbol/docs/build/crash workflow instructions, and explicit prohibition against inventing APIs or LeviLauncher/Preloader contracts.
- **Research**: web/documentation/memory/evidence-oriented policy.
- **Automation**: persistent headless/checkpoint/notification/recovery-oriented policy.
- **Custom**: user-controlled parameters are not overridden.

Each mode contributes `toolQueryHints` to dynamic tool ranking, while simple-conversation detection still uses only the user's real message so hints cannot make a simple chat tool-heavy.

## Simplification performed

Removed active multiagent runtime/configurations and the Agents tab. Removed accessibility setup as a requirement. The active registry already did not offer screen-control modules; legacy visual-control classes remain in the codebase only as inactive compatibility code and are not registered as model tools. The shared fast helper/delegate model is disabled; all decisions and tool execution remain in the selected model.

## Performance and connection changes

- Shared `OkHttpClient` now uses an explicit connection pool (12 idle connections, 5 minutes) and `retryOnConnectionFailure(true)` with shorter connect timeout.
- Existing streaming clients, token budgeting, shared minute/day counters, compaction, cache keys, economy mode, dynamic `search_tools`, provider/model tool caps and controlled tool-limit retry are preserved.
- Mode-specific effort/web-search/max-steps/disabled feature groups are applied before model construction.

## Validation scope

Automated validation covers the mode resolver/policies, dynamic tool selection with >128 registered tools, simple-conversation minimization, MCP discovery, headless manifest/registry invariants, Developer Engine fixtures, token/rate-limit behavior and the existing regression suite.

A real provider benchmark using the same credentials/tasks could not be executed in this environment because no user provider credentials are available. RAM, battery, physical Termux behavior, MCP/SSH servers and Galaxy A54 performance still require on-device validation.
