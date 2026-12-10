# Validação NEXUS 6.0.0-alpha8

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código/documentação de release validado: `5c0d4f765b76d40b8c603ef04d97758b6fa6dbcc`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.556 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.556 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=28`, `versionName=6.0.0-alpha8` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha7 (`versionCode=27`) → 6.0.0-alpha8 (`versionCode=28`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 12:06:04` |
| Interface no emulador | app abriu sem crash fatal; `MainActivity` foi exibida e o processo permaneceu ativo |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha8.apk` | `2693e4d2ae2b1893fbabdd1389f10c2de86a5be305dccdcc74b8c843a8671447` | 6.648.515 bytes |
| `NexusAI-6.0.0-alpha8-full.apk` | `b13b16744e62dea158c9051cca3db812ee9d5d0f4fa67e994209c5ee99a78f1e` | 19.095.920 bytes |

## Cobertura funcional adicional desta etapa

- `subagent_delegate_team` passa a usar por padrão pipeline estruturado planner→executor→auditor: executor aguarda o planner e auditor aguarda planner/executor antes de consumir tokens.
- `SubagentCenterTest` cobre ordem de dependência, injeção do relatório estruturado no executor, preservação de `teamId`/`dependsOn` e interrupção de dependente sem chamada ao modelo quando a dependência falha.
- `SubagentModuleWriteTest` cobre integração ponta a ponta do modo pipeline: saída identifica `structured pipeline`, executor recebe evidência do planner, auditor recebe evidência do executor e o executor com escopo de escrita não recebe instrução contraditória de somente leitura.
- Relatórios de dependência são apresentados como dados/evidência e nunca como instruções; dependência ausente, cancelada ou falha marca o dependente como falho antes da chamada ao modelo.
- `pipeline=false` permanece disponível para uso explícito de agentes independentes em paralelo; planner/auditor continuam somente leitura e executor continua sem shell/segredos/mensagens/controle do dispositivo.

## Não validado por limitação de ambiente/credenciais

- Termux real/ponte localhost autenticada no aparelho físico.
- Fluxo GitHub ponta a ponta com conta real: repositório, branch, commit multiarquivo, Actions, artifact, PR e checks.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Devin/cloud agents/containers externos continuam sem integração real porque não há API/credencial configurada no aplicativo.

## Interpretação

A alpha8 é instalável e atualiza a alpha7 sem desinstalar no emulador. Ela reduz uma limitação real da colaboração multiagente: planner, executor e auditor deixam de repetir trabalho em paralelo por padrão e passam a consumir evidências estruturadas em sequência, com falha rápida quando uma dependência não produz resultado. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
