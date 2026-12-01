# NEXUS AI 4.0 — Persistent Agent Engine

## Architecture

NEXUS remains a **single-model** application. The Persistent Agent Engine does not reintroduce multiagent orchestration. It adds durable state around the existing agent runtime:

- `PersistentObjective`: permanent authorized objective, responsibilities, priority, autonomy level, interval, event triggers, environment (`LOCAL`, `REMOTE`, `HYBRID`), budgets, correction limits, state, history, tools/files/result metadata.
- `PersistentAgentStore`: atomic JSON persistence in app-private storage. It survives conversation closure, process death and app restart.
- `PersistentAgentEngine`: event/schedule-driven activation. It creates real records in the existing durable `BackgroundTaskStore` queue; it does not call the model while idle.
- `AutonomousTaskService`: existing foreground/background runner. It recovers interrupted tasks, polls GitHub Actions at a bounded interval, ticks due objectives and executes activations headlessly.
- `ScopedMemoryStore`: selective semantic retrieval plus episodic/procedural/project/decision/solved-issue memory. Only a bounded relevant subset enters activation prompts.

## Operation levels and specialist modes

The four autonomy levels are orthogonal to the existing intelligence modes:

| Level | Runtime effect |
|---|---|
| Chat normal | Lower step budget; avoids autonomous expansion; tools only when needed. |
| Agente | Normal planning/tools/execution/verification. |
| Agente Expert | Higher step budget, minimum medium reasoning effort, deeper verification and bounded self-correction. |
| Agente Persistente | Persistent instructions/checkpoint continuity and durable objectives; actual background execution occurs only through the persistent engine/background queue. |

They can be combined with Normal, Fast, Advanced Reasoning, Programmer, Programmer Expert, Research, Automation or Custom modes. Manual selection is available in chat and in the status panel.

## Model capability adaptation

`ModelCapabilityAdapter` provides conservative per-provider/model profiles for tool count, context window, reasoning control, web search and streaming. `AgentRunner` uses the profile to:

- cap offered tool schemas;
- include context-window pressure in pre-send token fitting;
- lower unsupported reasoning effort;
- disable unsupported hosted web search;
- configure streaming for compatible/local backends.

OpenAI-compatible chat-completions servers that reject SSE streaming are learned per endpoint+model and retried once as non-streaming JSON responses. ChatGPT account and ChatGPT API key remain separate connection modes.

## Persistence and recovery behavior

Real mechanisms:

1. Creating/resuming an objective stores it atomically and queues a durable background task.
2. The activation prompt includes the objective, boundaries, environment and selectively retrieved memory.
3. Background execution can save checkpoints through the existing `bg_checkpoint` tool.
4. If the process dies while an objective/task is `RUNNING`, recovery requeues it without claiming fake completion.
5. Success writes episodic memory, records result/history and schedules the next interval.
6. Failure writes solved-issue/failure memory, retries within `maxCorrections`, then becomes `BLOCKED` with the concrete blocker.
7. Event-only objectives do not loop: after completion they wait until `recordEvent` matches a trigger.
8. GitHub workflow completion/failure polling converts new workflow-run conclusions into `github.workflow.completed`/`github.workflow.failed` events, bounded to at most one poll per five minutes.

## Local/remote/hybrid execution

- `LOCAL`: Android/Termux/local files.
- `REMOTE`: configured SSH worker/server preferred; long-running shell work should be submitted through the existing worker queue so it can continue if the phone turns off.
- `HYBRID`: local coordination plus remote compile/render/download jobs where appropriate.

Important limitation: the language-model control loop itself still runs on the Android app. A remote worker can continue delegated shell jobs while the phone is off, but it does not independently run the LLM agent loop unless a future external worker agent is configured.

## Token and cost accounting

Background activations aggregate provider-reported input/output tokens when the backend returns usage. Optional user-configured USD per-million input/output prices produce local cost estimates; prices are not hardcoded because provider pricing changes and account plans differ. Without configured prices the interface truthfully shows cost as not configured.

## Security boundaries

- Objective creation/cancellation and risky execution require existing user confirmations.
- Persistent objectives cannot grant themselves additional permissions.
- Credentials remain in encrypted app settings/secret storage and are not inserted into prompts or audit logs.
- Audit events are recorded for activation, event matching and completion/failure.
- Token/duration/correction budgets are hard local constraints, but provider-side costs still depend on real provider usage.

## Android limitations

Android/One UI may delay or terminate background work because of Doze, battery optimization, network loss or process death. NEXUS uses foreground-service/work recovery where permitted, does not bypass these restrictions, and cannot promise execution with the phone powered off. Remote workers only continue jobs explicitly delegated to them.
