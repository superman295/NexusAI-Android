# Validação NEXUS 6.0.0-alpha9

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `5c560bc5be3e3fe5f634d05a916f13bcea4ddca4`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.565 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.565 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=29`, `versionName=6.0.0-alpha9` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha8 (`versionCode=28`) → 6.0.0-alpha9 (`versionCode=29`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 12:58:30` |
| Interface no emulador | app abriu sem crash fatal; processo `com.nexusai.android` permaneceu ativo após o lançamento |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha9.apk` | `f4e45cb2e13259b06b2f41bea9745ab22ac99cbdc14fb876175a375399482849` | 6.648.515 bytes |
| `NexusAI-6.0.0-alpha9-full.apk` | `895c4e5c2464aa23fa129637a0073705dcd6905a6646d62cad650952f6933d4c` | 19.095.920 bytes |

## Cobertura funcional adicional desta etapa

- `subagent_team_result` consolida evidências por `team_id`, aguarda membros ativos por tempo limitado e agrega status, tokens, ações, dependências, resultados e erros por papel sem fingir consenso automático.
- Relatórios longos truncados na consolidação agora avisam explicitamente o tamanho original e indicam qual `subagent_result` consultar; equipes com relatórios expirados do histórico são marcadas como `partial_history`, nunca como completas.
- `team_token_budget` opcional rejeita zero explícito, atualiza uso por turno, bloqueia novos turnos ao atingir o limite e cancela membros restantes da equipe.
- O uso de tokens da equipe é mantido em ledger independente do histórico limitado de relatórios; teste cobre relatório expirado sem esquecer consumo anterior.
- Quando um turno excede o orçamento, a resposta paga é preservada como evidência no relatório individual, mas ferramentas/turnos seguintes não executam; quando o turno atinge exatamente o limite e pede ferramentas, as chamadas não executam porque não resta turno de verificação.
- Cancelamentos antes mesmo de entrar na execução limpam o rastreamento interno de jobs/equipes; atualizações de registros usam transição atômica de estado para reduzir perda de atualizações concorrentes.
- `SubagentCenterTest` e `SubagentModuleWriteTest` cobrem consolidação, truncamento, histórico parcial, orçamento exato/estourado, tokens de relatórios expirados, rejeição de orçamento zero e cancelamento de dependentes.

## Limitações honestas do orçamento

- O limite usa somente tokens de entrada+saída reportados pelo provedor. Provedores/modelos que omitem `usage` não podem ser limitados com precisão.
- Chamadas paralelas já em andamento podem consumir tokens antes que o cancelamento seja observado; o mecanismo é uma proteção de melhor esforço, não uma reserva transacional de custo no provedor.
- O ledger acompanha a execução em memória do processo do app; ele não é uma garantia durable de billing nem substitui limites configurados no provedor.

## Não validado por limitação de ambiente/credenciais

- Termux real/ponte localhost autenticada no aparelho físico.
- Fluxo GitHub ponta a ponta com conta real: repositório, branch, commit multiarquivo, Actions, artifact, PR e checks.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Devin/cloud agents/containers externos continuam sem integração real porque não há API/credencial configurada no aplicativo.

## Interpretação

A alpha9 é instalável e atualiza a alpha8 sem desinstalar no emulador. Ela melhora a governança multiagente: a supervisão pode consolidar evidências por equipe sem tratá-las como consenso e pode limitar consumo agregado de tokens com falhas explícitas em vez de execução silenciosa ilimitada. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
