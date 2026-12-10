# Validação NEXUS 6.0.0-alpha14

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `953576c` (os APKs foram gerados exatamente da árvore desse commit, antes deste documento).

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.597 testes, 0 falhas, 0 erros, 1 skipped** |
| `testFullDebugUnitTest` | **1.597 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=34`, `versionName=6.0.0-alpha14` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha13 (`versionCode=33`) → 6.0.0-alpha14 (`versionCode=34`), `firstInstallTime` preservado em `2026-12-09 18:06:12` e `lastUpdateTime` atualizado para `2026-12-09 19:49:25` |
| Interface no emulador | app abriu em cold start sem crash fatal; processo `com.nexusai.android` permaneceu ativo após navegação |
| Descobribilidade da aba | busca da Central por `nuvem` mostrou `Conexões` → `Agentes na nuvem` com a descrição honesta da integração |
| Aba Agentes na nuvem | UI tree confirmou `Devin Cloud não configurado`, aviso de API oficial/não shell, permissões recomendadas, campos de org/key e botão de delegação guiada desativado sem configuração |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache; os flavors release foram montados sequencialmente, com parada do daemon Gradle entre lite e full, para evitar contenção de memória do R8.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha14.apk` | `a0f5cbd0933e255e36a8cbdab5db2e4f7895c5b9c429a4388d11fb3256f9c690` | 6.681.283 bytes |
| `NexusAI-6.0.0-alpha14-full.apk` | `1a4e170e0eaaf21d18a331a04cb73bfa72a1fa1e91ad8a33c97da29b12f16a0d` | 19.145.068 bytes |

## Cobertura funcional desta etapa

- Novo cliente oficial Devin Cloud API v3 usando Bearer token e endpoints `/v3/self`, `/v3/organizations/{org}/sessions`, mensagens, repositórios e terminate/archive; a paginação usa `first`/`after` conforme a documentação de migração v3.
- Ferramentas `devin_cloud_status/test/list/repos/create/get/messages/send/terminate/disconnect` integradas ao catálogo universal e à seleção dinâmica, sem enviar token em argumentos de chat.
- Repositórios reais disponíveis na organização podem ser listados por `devin_cloud_repos`; o fluxo guiado pede identificadores exatos em vez de presumir nomes.
- Criação de sessão suporta título, repositórios, tags, `max_acu_limit` inteiro positivo, modo Devin documentado, `memory_enabled` e `resumable`; criação/follow-up/terminate/disconnect exigem confirmação explícita.
- Mensagens lidas passam por redaction de padrões de segredos, preservam quebras de linha úteis e são limitadas para proteger contexto; cursores opacos de paginação são URL-encoded.
- Runtime `devin-cloud` declarado como `CLOUD_AGENT` real: persistente fora do telefone e cancelável, mas `canShell=false`, `canTransferFiles=false`, sem VM/computador de nuvem inventado. `runtime_exec` bloqueia uso indevido como shell.
- Aba `Agentes na nuvem` orienta permissões oficiais, valida credencial antes de salvar, armazena org/token pelo mecanismo criptografado existente, permite testar/listar/desconectar e delegação guiada pelo chat.
- Aba Status passa a indicar se Devin Cloud está ou não configurado criptografado, sem exibir segredo.

## Limitações honestas

- Nenhuma chamada live contra a API real Devin Cloud foi possível neste ambiente porque não há credencial organizacional do usuário. A validação usou documentação oficial e MockWebServer para paths, headers, payloads, parsing, permissões, confirmação e erros.
- A validação da organização no app é probatória por listagem de sessões; se a credencial for válida mas não tiver `ViewOrgSessions`, o app salva após `/v3/self` e informa que a listagem não foi confirmada.
- Upload/download/listagem de anexos, playbooks, knowledge IDs, structured output, secrets de sessão, security profiles, automations, schedules e insights da API Devin ainda não foram expostos.
- Devin Cloud continua sem shell arbitrário/transferência direta por esta integração. A existência de fluxos externos como Devin CLI/SSH não foi incorporada ao app Android.
- Não foi feito teste live novo contra Termux, servidor SSH, GitHub real, MCP ou provedores pagos nesta alpha; limitações das alphas anteriores permanecem.
- Esta alpha implementa a integração inicial real de agente externo, mas não completa sozinha a plataforma 6.0 nem a revisão editorial/interface final.

## Não validado por limitação de ambiente/credenciais

- Credencial real Devin Cloud, criação de sessão real, consumo de ACUs, mensagens reais e cancelamento real.
- Termux real/ponte localhost autenticada no aparelho físico.
- Servidor SSH real configurado pelo usuário.
- Fluxo GitHub ponta a ponta com conta real: repositório, branch, commit multiarquivo, Actions, artifact, PR e checks.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- MCP real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.

## Interpretação

A alpha14 é instalável e atualiza a alpha13 sem desinstalar no emulador. Ela adiciona uma integração externa real e honestamente delimitada com Devin Cloud, com interface de configuração segura, ferramentas auditáveis e runtime sem simulação de shell. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
