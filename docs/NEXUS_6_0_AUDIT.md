# Auditoria NEXUS 6.0 — baseline 5.8.0

Data: 2026-12-08. Commit auditado: `73b99d2` na `main` (merge do PR #7). Escopo: código Kotlin, documentação, dependências, permissões, testes e validação publicada da 5.8.0.

## Veredito executivo

A 5.8.0 não é um aplicativo vazio nem uma interface de demonstração: existe uma base agêntica real com loop de ferramentas, fila durável, workflows checkpointados, memória local, Termux, MCP, GitHub REST, voz, Studio e conectores sociais. Ao mesmo tempo, ainda não é uma “plataforma universal” completa: o núcleo depende de adaptadores de modelo fixos, a continuidade entre modelos é limitada, GitHub exige token manual, o diagnóstico é fragmentado, o runtime não é uma abstração única e os multiagentes são subagentes supervisionados — não uma equipe completa com executor/auditor independentes.

## Inventário técnico confirmado

- Kotlin/Jetpack Compose, DataStore, SQLite em memória legada/coroutines/WorkManager.
- Variantes `lite` e `full` para OCR; `abiFilters` limitado a ARM64.
- Assinatura release externa ao repositório; segredos não estão no código.
- AndroidManifest inclui acessibilidade, notificações, microfone, Termux `RUN_COMMAND`, serviços foreground, calendário, localização, Bluetooth, boot e `MANAGE_EXTERNAL_STORAGE`.
- 408 arquivos Kotlin principais e 224 arquivos de teste; a 5.8.0 validou 1.468 testes por flavor, 0 falhas, 0 erros e 1 skipped, além de lint/build release e atualização in-place.

## Funcionalidades realmente operacionais

| Área | Evidência operacional |
|---|---|
| Loop agêntico | `AgentRunner`, `AgentLoop`, `ToolExecutor` executam ferramentas reais e bloqueiam finalização sem revisão em tarefas multi-etapas. |
| Planejamento | `AgenticCognitionModule` mantém objetivo/critérios/etapas/evidências persistentes. |
| Workflows | `WorkflowStore/Executor` validam grafo, executam etapas, gravam checkpoints, retomam após morte do processo e usam idempotência. |
| Fila durável | `BackgroundTaskStore` possui estados, dependências, recorrência, checkpoints, recuperação e cancelamento. |
| Memória | `ScopedMemoryStore` tem escopos, busca local semântica determinística, deduplicação, importação e consolidação. |
| Ferramentas dinâmicas | `ToolSelection` escolhe ferramentas relevantes e expõe `search_tools`, evitando enviar tudo sempre. |
| Termux | `TermuxCommandBridge` suporta HTTP localhost autenticado e `RUN_COMMAND`, com processos, cancelamento e histórico. |
| MCP | `McpClient` implementa Streamable HTTP/SSE legado, sessões, tools/resources/prompts e OAuth/refresh em conectores. |
| GitHub | `GitHubClient` implementa REST real para repositórios, arquivos, branches, PRs, issues, Actions e artifacts — mas com token manual. |
| Segurança | `KeystoreSecretBox` usa Android Keystore AES-GCM; gates de risco, taint e confirmações existem. |
| Social/Studio | Conectores oficiais REST e operações FFmpeg reais existem; protocolos foram testados com MockWebServer. |
| Voz | SpeechRecognizer/TTS/wake word/perfis existem, com limitações documentadas. |
| SSH/remoto | Perfis SSH e worker submission existem sem armazenar senhas. |

## Funcionalidades parciais ou lacunas centrais para a 6.0

| Área | Lacuna verificada |
|---|---|
| Model Gateway | Provedores são um enum fixo (`CHATGPT`, `API_KEY`, `CLAUDE`, `GROK`, `GEMINI`, `VERTEX`, `COMPATIBLE`). OpenRouter, Groq, DeepSeek, Qwen e Mistral só funcionam indiretamente por endpoint compatível manual. Não há catálogo unificado de capacidades/custos/janela/contexto. |
| Continuidade entre modelos | O histórico contém itens de reasoning específicos do provedor; não existe snapshot operacional neutro suficientemente completo para trocar Gemini→Qwen→Claude→OpenAI preservando plano, evidências, arquivos e decisões de forma estrutural. |
| Conexões | ChatGPT, Google e MCP têm fluxos OAuth/PKCE em partes; GitHub ainda pede Personal Access Token manual. Chaves de API são manuais e a validação não é uniforme. |
| Doctor | `NexusSelfAwarenessEngine` e `AuthDiagnostics` existem, mas não formam uma central única com testes de provedores/modelos/permissões e ações de correção. |
| Ferramentas universais | `ToolSpec` só carrega nome/descrição/schema. Não há metadados uniformes de permissões, custo, timeout, dependências, risco e ambiente para todas as ferramentas. |
| Multiagentes | `SubagentCenter` executa trabalhadores headless supervisionados no mesmo modelo, com `maxParallel=2`. Não há agente executor/auditor independente com modelos diferentes, lock semântico de arquivos ou revisão cruzada real. |
| Runtime universal | Termux, SSH, GitHub Actions e Android são caminhos separados. Não há interface única de capacidades/ambiente nem seleção automática de runtime. |
| NEXUS Code | Existem indexação, arquivos avançados, patches, GitHub e validação de dev engine, mas não um ambiente integrado de projeto/terminal/diff/testes com UX de Claude Code/OpenCode. |
| Bridge multiplataforma | Não há protocolo autenticado Android↔computador nem separação formal multiplataforma. |
| Execução remota externa | GitHub Actions/SSH existem; Devin/cloud agents/containers remotos não estão integrados. |
| Interface | A Central NEXUS é densa e contém textos mistos; não há navegação simples em Chat/Projetos/Agentes/Tarefas/Conexões/Ferramentas/Arquivos/Terminal/Memória/Configurações. |
| Creative Studio | FFmpeg e pipeline por cenas existem, mas animação/3D/renderização remota modular continuam limitadas pela configuração externa. |
| Escritório virtual | Ausente; corretamente não foi fingido. |

## Problemas de documentação e inconsistências

- `ADVANCED_HARNESS_AUDIT.md` descreve “real multiagents”, arquivos com locks e orquestração coletiva que não correspondem ao `SubagentCenter` atual; parece documentação antiga ou aspiracional e precisa ser corrigida.
- `ARCHITECTURE.md` mostra `ToolRegistry` como lista simples, mas `AgentRunner` monta muitos módulos fora dessa visão; a documentação arquitetural está desatualizada.
- Parte das traduções pt-BR é gerada e contém português europeu/artificial (“tu”, “carta”, “peça”); ainda há strings hardcoded em inglês em telas novas.
- Vários arquivos são grandes demais (`AdvancedHubScreen.kt` ≈160 KB, `ToolExecutor.kt` ≈79 KB, `SettingsScreen.kt` ≈76 KB), aumentando risco de regressões.

## Riscos de segurança e Android

- `MANAGE_EXTERNAL_STORAGE` é poderoso e deve continuar explicado/gated; não remover funcionalidades sem alternativa.
- O fluxo de publicação social foi endurecido, mas continua dependente de concessões permanentes e credenciais reais; precisa permanecer atrás de confirmação.
- A ponte Termux local usa localhost autenticado; nunca expor sem autenticação.
- Execução 24/7 continua limitada por Doze/OEM/bateria; WorkManager/checkpoints mitigam, não eliminam.
- Não há evidência de vazamento de segredos no repositório; manter verificação antes de cada release.

## Dependências e desempenho

- Dependências principais são razoáveis para Android atual; Anthropic SDK e `kotlin-reflect` aumentam superficie/tamanho, mas suportam Claude real.
- OCR full aumenta APK; a variante lite deve continuar recomendada no Galaxy A54.
- Modelos locais grandes não são viáveis no A54 sem quantização e orçamento explícito; priorizar modelos pequenos/remotos.

## Plano de implementação derivado da auditoria

1. **Fase inicial 6.0:** Model Gateway + snapshot de continuidade + Doctor unificado + GitHub Device Flow preparado/configurável + metadados de ferramentas.
2. **Depois:** runtime abstraction para Android/Termux/SSH/GitHub Actions, ambiente Code integrado e multiagentes executor/auditor.
3. **Somente então:** interface completa, automações pessoais ampliadas, Creative Studio avançado e preparação desktop.
4. **Não implementar como prioritário:** escritório virtual animado, porque o roadmap o marca como posterior e o núcleo ainda tem lacunas reais.

## Critérios de não regressão

- Manter assinatura e `applicationId`.
- Manter flavors lite/full.
- Não quebrar workflows/background/memory/Termux/MCP/voice/Studio existentes.
- Não introduzir botões fictícios; toda nova entrada precisa executar uma ação real ou mostrar estado honesto de configuração.
- Não prometer desktop, 24/7 garantido, tela bloqueada ou integração externa sem API oficial.
