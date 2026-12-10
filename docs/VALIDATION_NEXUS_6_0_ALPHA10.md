# Validação NEXUS 6.0.0-alpha10

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `7f9c910c44defd5ff288d42841296e29889d27dc`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.573 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.573 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=30`, `versionName=6.0.0-alpha10` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha9 (`versionCode=29`) → 6.0.0-alpha10 (`versionCode=30`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 14:53:00` |
| Interface no emulador | app abriu sem crash fatal; processo `com.nexusai.android` permaneceu ativo após o lançamento |
| Sintaxe/semântica local do comando de cancelamento | `SIGTERM` seguido de verificação `kill -0` validado em shell local contra processo `sleep` real |

Observação de reprodução: os flavors release foram montados sequencialmente com heap Gradle de 6 GiB para evitar contenção de memória do R8 quando lite/full concorrem no mesmo daemon de 4 GiB; testes e lint permanecem válidos no mesmo commit.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha10.apk` | `03f658a50be1ff3864af4fd96a7a130c51397c07ebfa2b899384478aac62359d` | 6.648.511 bytes |
| `NexusAI-6.0.0-alpha10-full.apk` | `390b9956f2e1be08511dd224395511e28cddeb5dd9282b538aff52d574687230` | 19.095.912 bytes |

## Cobertura funcional adicional desta etapa

- `runtime_processes` em runtime SSH agora executa uma sonda real de `ps` no servidor remoto, limitada a processos pertencentes ao usuário SSH autenticado e a uma amostra limitada de saída.
- Processos remotos são identificados explicitamente como `remote:<pid>`, evitando confusão com identificadores locais da ponte Termux; processos locais `ssh`/`scp` continuam listados separadamente e filtrados por host+porta do runtime.
- A sonda remota usa `mktemp`/`trap` e verificação explícita do status de `ps`; falha de autenticação, rede ou comando remoto é reportada como erro, em vez de parecer uma lista vazia. Quando o `ps` detalhado não é compatível, o fallback varre `/proc` e compara o uid numérico do usuário SSH, evitando truncamento de nomes longos em BusyBox; saídas não reconhecidas são reportadas sem inventar processos.
- Comandos de processos passam por redaction ciente de argumentos: valores separados após opções sensíveis como `--token`/`--password` e credenciais Bearer separadas por espaços ou passadas como valor de opção sensível são ocultados antes de chegarem ao modelo, além das formas inline já protegidas.
- `runtime_cancel` aceita cancelamento remoto somente com identificador explícito válido `remote:<pid>`; antes do sinal, o comando verifica por `/proc`/`stat` que o PID pertence ao uid SSH autenticado e falha fechado se o dono não puder ser comprovado. Depois envia `SIGTERM` pelo SSH e verifica se o PID ainda existe, sem fingir encerramento garantido.
- IDs inválidos (`remote:abc`, `remote:1`, números sem prefixo e IDs locais inexistentes) são rejeitados antes de qualquer execução remota.
- `runtime_logs` para processos remotos destacados informa claramente que stdout/stderr não são recuperáveis retroativamente por `ps`; a orientação real é usar resultados do worker SSH ou redirecionar logs para arquivo no momento do lançamento.
- Confirmação de cancelamento agora avisa sobre SIGTERM, possível reuso de PID e ausência de garantia de encerramento de processos filhos.
- `UniversalRuntimeCenterTest` cobre parsing realista procps/fallback `/proc`, comando limitado de sonda com `printf` portável, validação de PID, verificação de dono antes de `kill`, integração do runtime com transporte SSH simulado, redaction de argumento separado/Bearer e ausência de execução para ID inválido.
- `SecurityTest` cobre redaction de valores sensíveis passados como argumentos separados em linhas de comando.
- `UniversalToolCatalogTest` cobre risco/timeout/dependências das ferramentas de processo remoto.

## Limitações honestas do gerenciamento remoto

- Não foi feito teste live contra um servidor SSH real neste ambiente; parser, montagem dos comandos, fallback `/proc` validado em shell local, integração com transporte simulado e sintaxe/semântica local foram validados, mas comportamento real depende do servidor, shell remoto, autenticação e Termux no aparelho.
- A verificação de dono exige um servidor Linux com `/proc` e `stat` compatíveis; quando isso não existir, o cancelamento falha fechado em vez de arriscar processo de outro usuário. O fallback `/proc` também informa elapsed como `-` quando `ps` detalhado não existe.
- Redaction de linhas de comando é melhor esforço para convenções conhecidas; aplicações que embutam segredos em formatos incomuns continuam sendo um risco inerente de qualquer saída `ps` enviada a modelos.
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
