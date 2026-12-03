# NEXUS AI 5.0.2 — validation

## Scope

NEXUS AI 5.0.2 continues the 5.0.x self-evolving implementation. It focuses on:

- optional user-controlled accessibility visual control;
- safer Termux preflight diagnostics;
- clearer audit history;
- a simpler, explanatory Advanced Hub interface;
- preserving update-in-place installation.

## Implemented accessibility model

1. Android service permission: the user must manually enable NEXUS in Android Accessibility settings. Android does not allow the app to grant this permission to itself.
2. In-app AI-use opt-in: a separate NEXUS switch decides whether the AI may use visual device-control tools. It defaults to off.
3. Feature-group hard block: the existing Phone control group can still disable the same tools even when the opt-in is enabled.
4. Sensitive actions remain subject to the existing confirmation/risk gates; secure screens may still block content or screenshots at Android level.

The service is declared with `BIND_ACCESSIBILITY_SERVICE`, `exported=false`, an official accessibility intent filter and an XML configuration enabling interactive-window retrieval, view IDs, gestures and screenshots.

## Interface restructuring

The Advanced Hub now opens in **Comece aqui / Start here** and is organized as:

- **Comece aqui** — health, diagnostics, accessibility control, security and audit;
- **Contas e conexões** — providers, integrations, plugins and local API;
- **Automação e tarefas** — Termux, SSH workers, background jobs and persistent objectives;
- **Projetos e código** — projects, IDE and GitHub;
- **Memória** — inspect/edit/delete/export memory.

Each section and tab displays a concise purpose statement so the user can identify what each part does before opening it.

## Validation evidence

Validated in this Linux/Android-emulator environment:

- **1.391 unit tests, 0 failures, 0 errors, 1 skipped** (`:app:testDebugUnitTest`).
- `lintRelease`: passed.
- `assembleRelease`: passed, signed with the same release certificate used by 5.0.x public builds.
- APK SHA-256: `48985116e48f609be10d52e16c98f61f04bd89e32f1c869bd00df0731c43a512`.
- Signer certificate SHA-256: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
- In-place update proof on emulator: installed public-lineage 5.0.1 (`versionCode=8`) was updated directly to 5.0.2 (`versionCode=9`) with `adb install -r`; Android returned `Success`, `firstInstallTime=2026-12-03 01:46:26` stayed unchanged and `lastUpdateTime=2026-12-03 02:36:51` changed.
- Accessibility proof on emulator: after manually adding `com.nexusai.android/com.nexusai.service.NexusAIAccessibilityService` to Android secure accessibility settings, `dumpsys accessibility` showed the NEXUS service in **Bound services**, proving the manifest/config/service bind correctly.
- UI proof on emulator: Advanced Hub opened in the new **Start here** section; the explanatory section card appeared; diagnostics showed **Accessibility service: connected**; the **Optional accessibility control** card rendered.

## Honest limitations

- NEXUS cannot enable Accessibility itself; the user must use Android settings.
- Some Android versions/OEMs require **Allow restricted settings** for sideloaded apps before accessibility can be enabled.
- Enabling the in-app switch alone does not grant Android accessibility permission.
- Enabling Android accessibility alone does not authorize the AI to use visual control unless the in-app switch is also on.
- Physical Galaxy A54 validation with real apps and accounts remains necessary.
