# NEXUS AI 5.1.0 validation — reasoning intelligence

Date: 2026-12-03
Scope: real provider-aware reasoning effort selection, adaptive escalation, diagnostics, token-budget integration and reasoning benchmarks.

## Implemented evidence

- Static unit-test validation: **1,407 tests, 0 failures, 0 errors, 1 skipped** on the final debug test run before release validation.
- `compileDebugKotlin`: successful.
- Mocked HTTP transport tests verify the exact serialized payloads:
  - OpenAI Responses sends `reasoning.effort` only when a real value is selected.
  - OpenAI-compatible Chat Completions sends `reasoning_effort` only when supported/configured.
  - Claude sends Anthropic `output_config.effort`.
  - Empty effort means no parameter is sent.
  - Invalid/unsupported effort falls back to a lower real level when possible, or omits the parameter for non-configurable connections.
- `ReasoningIntelligenceTest` verifies provider/model-specific capability matrices, endpoint detection for Groq/OpenRouter/local compatible endpoints, adaptive local resolution and unsupported omission.
- `ModelBenchmarkerTest` verifies the JavaScript, C++17, multi-step problem-solving and Minecraft Bedrock LeviLauncher/Preloader SDK validators, plus a real client-call benchmark harness run using fake in-process model clients.
- `TokenBudgetTest` verifies effort-aware output reservation and that the internal benchmark tool is controlled by the Benchmarks toggle.
- `NexusScopeTest` verifies the architectural wiring: per-model settings keys, real client payload fields, diagnostics initialization and internal reasoning tools.


## Release/build/device validation

- Final `lintRelease assembleRelease`: successful.
- Signed release APK: `NexusAI-v5.1.0-arm64-release.apk`.
- SHA-256: `29d1b5eeed49defdcf919ca6668f2aba8901c438314e61d459f9cafc593cd5fd`.
- `apksigner verify --print-certs`: signer certificate SHA-256 matches the project's public release certificate `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
- `aapt2 dump badging`: `com.nexusai.android`, `versionCode=10`, `versionName=5.1.0`.
- Emulator in-place update proof: installed over 5.0.2 with `adb install -r`; Android returned `Success`, `versionCode=10`, `versionName=5.1.0`, `firstInstallTime` stayed `2026-12-03 01:46:26`, and `lastUpdateTime` changed to `2026-12-03 04:17:48`.
- Visual UI smoke validation on the emulator: GPT-6.1 Terra shows Adaptive/Low/Medium/High/Extra high/Max; switching to GPT-6.1 Sol immediately reduces the visible choices to Adaptive/Low/Medium/High, proving model-specific filtering.

## User-visible behavior verified by implementation review

- The reasoning selector defaults to Adaptive.
- Choices are stored independently for each provider and exact model.
- The selector only renders levels declared as supported by the active provider/model.
- For connections with unknown or unsupported reasoning control, the UI states that no provider reasoning parameter is sent.
- The model instructions include the actual selected level, the actual provider parameter for the request and explicit instructions to use `reasoning_status` rather than claim an unsent level.
- The Advanced Hub status panel records requested/returned model, requested/sent effort, provider support, notes, tokens, latency, status and error details when available.

## Benchmark semantics

`reasoning_benchmark` performs real API calls through configured providers when run inside the app. It compares latency, token usage and static answer validation for:

1. JavaScript `sumPrimesBelow` implementation — expected observable result `77`.
2. C++17 Fibonacci implementation — expected observable result `88`.
3. Multi-step project scheduling — expected answer `9`.
4. Minecraft Bedrock LeviLauncher/Preloader SDK design — requires ARM64, hook/JNI and loader-aware constraints.

The benchmark statically validates model output; it does **not** execute generated JavaScript or C++ code on-device. Levels are requested only when supported by each configured provider/model; unsupported levels are mapped to the nearest supported real level for the benchmark client construction.

## Rate-limit/token optimization

- Effort-aware output reservations are passed to `TokenBudgetManager`: higher efforts reserve more output/reasoning-token budget before sending.
- Per-model/per-provider fallback clients resolve reasoning independently instead of blindly reusing the primary provider effort.
- Context fitting, old reasoning dropping, cache keys and ITPM/TPM/RPM/RPD accounting from previous versions remain active.

## Honest external limitations

- This development environment has no OpenAI, Anthropic, Google, Groq, OpenRouter or customer endpoint credentials. Therefore external live-provider benchmark results are not fabricated here.
- Provider behavior is validated locally through exact mocked request/response transport tests and static capability rules derived from official provider documentation.
- Final account-backed verification must be performed on the Galaxy A54 after entering authorized provider credentials. The in-app benchmark is explicitly money-gated because live benchmark calls may consume paid tokens.
- Provider catalogs are necessarily conservative. If a provider deploys a new level before NEXUS knows it, the app reports the currently known support rather than inventing unsupported values.

## 5.1.1 hotfix validation

- `compileDebugKotlin`, full unit tests (**1,407 tests, 0 failures, 0 errors, 1 skipped**) and final `lintRelease assembleRelease` passed for 5.1.1.
- Signed release APK: `NexusAI-v5.1.1-arm64-release.apk`.
- SHA-256: `9d782548a038591b2e9b7b9a0586c190fa9c4f4b4a3f91020ef47283d0f0ceb7`.
- `apksigner verify --print-certs`: same release certificate SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
- `aapt2 dump badging`: `com.nexusai.android`, `versionCode=11`, `versionName=5.1.1`.
- Emulator in-place update proof over 5.1.0: `adb install -r` returned `Success`; `firstInstallTime` stayed `2026-12-03 01:46:26`, `lastUpdateTime` became `2026-12-03 04:28:11`.
- Visual smoke validation after the hotfix: Advanced Hub diagnostic label/value rows render side by side in portrait without the one-character vertical compression seen in 5.1.0.
