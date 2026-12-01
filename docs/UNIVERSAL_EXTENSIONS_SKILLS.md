# NEXUS AI 4.0 — Universal Tools, Plugins & Agent Skills

## Progressive extension architecture

The extension system is real and functional without APK recompilation:

- Existing declarative JSON plugins expose Termux command tools dynamically.
- `SKILL.md` Agent Skills are installable packages copied into app-private storage.
- MCP servers remain dynamically discovered through the existing connector system.
- REST/webhooks/OAuth remain available through the local API/webhook system, MCP OAuth and Google connector infrastructure.
- SSH servers/workers provide remote execution for tools that Android/Termux cannot run.

Agent Skills are deliberately **progressive**: the model receives only small management/discovery tools. `skill_list` returns compact ids/summaries; `skill_use` loads one relevant skill's full instructions/file list on demand. This avoids sending every extension description in every request.

## SKILL.md support

Supported inputs:

- local `SKILL.md` file or package directory;
- HTTPS raw `SKILL.md`;
- HTTPS zip archive containing `SKILL.md` (25 MB safety cap);
- direct GitHub repository URL for archives within the cap;
- direct GitHub `tree` URL to a concrete skill directory (resolved to raw `SKILL.md` rather than downloading an oversized monorepo);
- custom skills authored inside the app.

Packages are validated for size/path traversal, copied atomically enough for app data use, indexed and can be enabled/disabled/tested/deleted. Instructions and scripts are treated as untrusted input. Scripts cannot grant permissions to themselves; execution passes through Termux risk classification and user confirmation.

## Built-in catalog

The initial catalog includes operational packages for:

- Remotion video/MP4 rendering;
- FFmpeg media conversion/inspection;
- Playwright browser testing;
- Blender;
- ElevenLabs voice generation;
- GitHub/GitHub Actions;
- Google Drive/productivity APIs;
- Supabase;
- JavaScript/TypeScript;
- C/C++ ARM64/CMake/NDK;
- Minecraft Bedrock/LeviLauncher/Preloader verification.

These packages are not decorative entries: each has a real `SKILL.md`, dependency check script and, where applicable, executable operational scripts. They still truthfully report missing dependencies. Remotion/Playwright/Blender commonly require a conventional Linux worker because Android/Termux may lack Chromium, desktop libraries, GPU or sufficient RAM.

## Validated examples in this environment

- Official Remotion `docs` SKILL.md was downloaded from `remotion-dev/remotion` and accepted by the production SKILL.md parser compatibility test.
- FFmpeg catalog conversion script was extracted from the built-in catalog source and used to convert a generated media file into a real MP4.
- Remotion catalog render script was extracted from the built-in catalog source and rendered a real 3-second MP4 using Node 20, npm and the Remotion CLI in this Linux VM.
- MCP initialize/tools-list behavior is covered by loopback protocol tests.
- Skill install/enable/disable/delete/path-traversal/catalog tests are part of the unit suite.
- JavaScript/TypeScript catalog validation script ran `node --check`, `npm test` and `npm run build` successfully on a real fixture.
- C/C++ catalog validation script ran clang++ syntax validation successfully on a real C++ fixture.
- Minecraft Bedrock catalog validator accepted a real manifest/module fixture with zero validation errors.

Raw evidence logs are stored under `docs/validation/`.

## Honest limitations

- Termux execution cannot be fully validated without the physical Galaxy A54, Termux installation and RUN_COMMAND permission.
- ElevenLabs, Google Drive, Supabase, GitHub write operations and OAuth require user credentials; no credential was invented or embedded.
- Blender/Playwright/Remotion are not claimed to run on every Android/Termux installation; dependency checks and remote workers are the supported path.
- Direct GitHub tree imports currently fetch the concrete `SKILL.md` but do not recursively fetch every adjacent resource in large monorepos. Zip/raw/local package imports preserve bundled files.
- Skill text is instruction context, not a security boundary. Dangerous scripts still require confirmation and can access only what the underlying tool/user permits.
