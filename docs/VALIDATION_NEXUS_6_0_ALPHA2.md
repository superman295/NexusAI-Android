# Validação NEXUS 6.0.0-alpha2

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `564be1e`; documentação posterior não altera bytecode.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.516 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.516 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintVitalFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha1 (`versionCode=21`) → 6.0.0-alpha2 (`versionCode=22`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 04:52:38` |
| Interface no emulador | app abriu; NEXUS Hub reorganizado renderizou as ações guiadas; selecionar `Português` aplicou imediatamente textos pt-BR |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha2.apk` | `4871ffb685f75d8824447bd9f1fef515f7d0cb0cfc7562a09c702a9f8fa67027` | 6.599.363 bytes |
| `NexusAI-6.0.0-alpha2-full.apk` | `9ea33c92bdba0406a1f776fb9319f2bed230be29f3126e90d6a2f3531c568aeb` | 19.046.764 bytes |

## Cobertura funcional adicional desta etapa

- Runtime GitHub Actions testado por superfície unitária e revisão independente; chamadas reais dependem de token/repositório com workflows.
- NEXUS Code testado com repositório Git real criado em teste: diff combinado inclui alteração staged e unstaged usando o orçamento completo.
- Validação Bedrock executada em teste contra scaffold válido e manifesto com UUID inválido, incluindo execução pelo mesmo aninhamento de shell usado no Termux.
- Locks semânticos cobrem conflito hierárquico, caminho relativo começando com `lock_` e preservação de lease explícita durante proteção automática.
- Bloqueio de runtime/projeto por grupos de recursos desativados coberto por testes.

## Não validado por limitação de ambiente/credenciais

- Login GitHub real pelo navegador usando OAuth App do usuário.
- GitHub Actions real com `workflow_dispatch`, artifact e cancelamento em repositório do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- Termux real, MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Creative Studio/social/APIs com custo ou cotas reais.

## Interpretação

A alpha2 é instalável e atualiza a alpha1 sem desinstalar no emulador. Ela é uma etapa funcional da plataforma 6.0, não a versão final completa: cenários que exigem contas, provedores, GitHub/Termux/SSH reais ou o Galaxy A54 físico continuam pendentes de validação do usuário.
