# NEXUS AI 4.0.0 validation report

Date: 2026-12-01
Environment: Linux x86_64 build/validation VM, Android SDK, JDK 17. The target physical Samsung Galaxy A54 was not available.

## Automated code validation

- Kotlin debug/test compilation: passed.
- Full unit suite: **1,365 tests, 0 failures, 0 errors, 1 skipped**.
- Release validation commands are recorded below in this report after the final signed build.

## Persistent Agent Engine tests

The unit suite includes deterministic tests covering:

- due-objective activation for queued and recurring objectives;
- persistent store recovery after reinitialization;
- interrupted active objectives being re-queued by `recoverInterrupted`;
- completion history, selective episodic/procedural memory and recurring scheduling;
- event matching and GitHub repository parsing;
- the regression preventing event-only `intervalMinutes = 0` objectives from endlessly reactivating without a real event;
- release-code review fix: timer recovery now evaluates persistent objectives before deciding no background work exists, preventing scheduled objectives from sleeping past their due time when the task queue is empty;
- operation-level policies for Chat, Agent, Agent Expert and Persistent operation;
- conservative model capability profiles and context-window adaptation;
- non-streaming fallback parsing for compatible chat-completions endpoints.

These tests validate the durable state machine and recovery logic. They are not simulated network autonomy: actual model calls require real provider credentials and an Android runtime.

## Universal Tools / Agent Skills validation

Real local evidence in `docs/validation/`:

- `remotion-render.log`: real Remotion render, 90/90 frames encoded.
- `remotion-ffprobe.txt`: generated MP4 duration 3.000000 seconds, size 11,802 bytes.
- `ffmpeg-convert.log`: real FFmpeg conversion completed with exit 0.
- `validation-remotion-example.mp4`: GitHub release asset demonstrating generated media output (not committed to `docs/validation/`).
- `skill-js.log`: JavaScript fixture passed `node --check`, `npm test` and `npm run build` through the generated catalog script.
- `skill-cpp.log`: C++ fixture passed clang++ `-fsyntax-only` through the generated catalog script.
- `skill-minecraft.log`: Minecraft Bedrock manifest/module fixture passed with zero validation errors.
- `remotion-official-docs-SKILL.md`: downloaded official-format Remotion documentation skill used as parser compatibility evidence.

Unit tests cover SKILL.md frontmatter parsing, local/zip installation, enablement state, zip traversal blocking, catalog generation and GitHub source resolution.

MCP initialize/tools-list loopback tests already exist in the suite. Real MCP servers, OAuth providers, SSH workers and authenticated REST APIs require user credentials and therefore were not contacted from this environment.

## Token/cost validation

- Token/context tests cover context-window-aware compaction and budget behavior.
- Streaming client tests cover fallback to non-streaming completion parsing.
- Background completion paths propagate provider-reported usage when available; costs are only estimated after the user configures USD-per-million rates. The app does not invent provider prices.

## Final release build evidence

- `lintRelease`: passed.
- `assembleRelease`: passed.
- ARM64 APK signed with the preserved release certificate.
- `apksigner verify --print-certs`: passed.
- APK SHA-256: `edbfed03cc7191d1a98a9cb7a838a5549ce6c18ac7683ed06efd267fc9722449`
- Signer certificate SHA-256: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`

## Environment-specific limitations

- Physical Galaxy A54 behavior, Android 17/One UI background throttling, real Termux package availability and sensor/battery behavior are not validated here.
- Chromium/Playwright/Blender may be unavailable or restricted in Android/Termux even though scripts are real. Remote SSH workers are the intended supported fallback; they must be configured and validated by the user.
- Remote workers can continue delegated shell jobs while the phone is off, but the LLM control loop currently remains on Android. This is explicit in the persistent-agent activation prompt.
- API/account authentication restrictions are not bypassed. ChatGPT account and API modes remain separate.
- Direct GitHub tree imports can fetch a concrete SKILL.md path; very large monorepos with adjacent resource directories may still require zip/repository import or manual package layout.
