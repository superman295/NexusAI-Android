# Validação NEXUS 6.0.0-alpha10

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `5e241409d3a31c712738c2a3f9497c50c0b428dd`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.571 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.571 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=30`, `versionName=6.0.0-alpha10` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha9 (`versionCode=29`) → 6.0.0-alpha10 (`versionCode=30`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 13:54:30` |
| Interface no emulador | app abriu sem crash fatal; processo `com.nexusai.android` permaneceu ativo após o lançamento |
| Sintaxe/semântica local do comando de cancelamento | `SIGTERM` seguido de verificação `kill -0` validado em shell local contra processo `sleep` real |

Observação de reprodução: a primeira tentativa local de compilar `assembleLiteRelease` e `assembleFullRelease` no mesmo daemon Gradle de 4 GiB falhou por `OutOfMemoryError` do R8 durante a minificação Full. Os artefatos finais foram construídos e verificados por flavor com heap Gradle de 6 GiB; testes e lint permanecem válidos no mesmo commit.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha10.apk` | `69d93d3743613cedf711a1821f4359b9899acaae529d18b4ca23d757225e7081` | 6.648.511 bytes |
| `NexusAI-6.0.0-alpha10-full.apk` | `261938b2ee45408b54696e275d63c6c55c3161da9d09dd69335a045cce0d8b70` | 19.095.912 bytes |

## Cobertura funcional adicional desta etapa

- `runtime_processes` em runtime SSH agora executa uma sonda real de `ps` no servidor remoto, limitada a processos pertencentes ao usuário SSH autenticado e a uma amostra limitada de saída.
- Processos remotos são identificados explicitamente como `remote:<pid>`, evitando confusão com identificadores locais da ponte Termux; processos locais `ssh`/`scp` continuam listados separadamente e filtrados por host+porta do runtime.
- A sonda remota usa `mktemp`/`trap` e verificação explícita do status de `ps`; falha de autenticação, rede ou comando remoto é reportada como erro, em vez de parecer uma lista vazia.
- `runtime_cancel` aceita cancelamento remoto somente com identificador explícito válido `remote:<pid>`; o comando envia `SIGTERM` pelo SSH e verifica depois se o PID ainda existe, sem fingir encerramento garantido.
- IDs inválidos (`remote:abc`, `remote:1`, números sem prefixo e IDs locais inexistentes) são rejeitados antes de qualquer execução remota.
- `runtime_logs` para processos remotos destacados informa claramente que stdout/stderr não são recuperáveis retroativamente por `ps`; a orientação real é usar resultados do worker SSH ou redirecionar logs para arquivo no momento do lançamento.
- Confirmação de cancelamento agora avisa sobre SIGTERM, possível reuso de PID e ausência de garantia de encerramento de processos filhos.
- `UniversalRuntimeCenterTest` cobre parsing realista de `ps`, comando limitado de sonda, validação de PID, geração do comando `kill`, integração do runtime com transporte SSH simulado e ausência de execução para ID inválido.
- `UniversalToolCatalogTest` cobre risco/timeout/dependências das ferramentas de processo remoto.

## Limitações honestas do gerenciamento remoto

- Não foi feito teste live contra um servidor SSH real neste ambiente; parser, montagem dos comandos, integração com transporte simulado e sintaxe/semântica local foram validados, mas comportamento real depende do servidor, shell remoto, autenticação e Termux no aparelho.
- O cancelamento usa `SIGTERM`, não `SIGKILL`; processos podem ignorar o sinal, permanecer zumbis ou deixar filhos vivos.
- O sistema operacional pode reutilizar PIDs; por isso a confirmação orienta verificar o comando exibido antes de cancelar.
- Logs de processos remotos destacados não aparecem magicamente: é necessário worker SSH ou redirecionamento explícito para arquivo remoto.
- Execuções pela intent `RUN_COMMAND` do Termux continuam sem expor handles locais de processo; processos remotos `remote:<pid>` são gerenciáveis porque a própria consulta/cancelamento executa novos comandos SSH autenticados.

## Não validado por limitação de ambiente/credenciais

- Termux real/ponte localhost autenticada no aparelho físico.
- Servidor SSH real configurado pelo usuário.
- Fluxo GitHub ponta a ponta com conta real: repositório, branch, commit multiarquivo, Actions, artifact, PR e checks.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- MCP real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Devin/cloud agents/containers externos continuam sem integração real porque não há API/credencial configurada no aplicativo.

## Interpretação

A alpha10 é instalável e atualiza a alpha9 sem desinstalar no emulador. Ela torna o runtime SSH mais real e mais seguro operacionalmente: a IA pode observar processos remotos do próprio usuário SSH e solicitar cancelamento confirmado por PID explícito, enquanto limitações de logs, PID, sinais e processos filhos ficam explícitas em vez de simuladas. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
