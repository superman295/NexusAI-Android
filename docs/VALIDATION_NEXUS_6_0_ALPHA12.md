# Validação NEXUS 6.0.0-alpha12

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `4e5243fb8a36794fc0f28f03ab968e4dd0fcc38f`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.580 testes, 0 falhas, 0 erros, 1 skipped** |
| `testFullDebugUnitTest` | **1.580 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=32`, `versionName=6.0.0-alpha12` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha11 (`versionCode=31`) → 6.0.0-alpha12 (`versionCode=32`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 17:05:30` |
| Interface no emulador | app abriu sem crash fatal; processo `com.nexusai.android` permaneceu ativo após o lançamento |
| Worker Python embutido | executado localmente em teste de integração JVM com arquivos/processos reais para cancelamento, recuperação, órfãos, limite de saída e identidade de PID |

Observação de reprodução: testes e lint foram executados com `--rerun-tasks` para não depender de cache; os flavors release foram montados sequencialmente para evitar contenção de memória do R8.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha12.apk` | `0e5526bcdb94b5a08b2e5cccea3b2580a20cdff1515f2095b47239fbdf1badc3` | 6.648.515 bytes |
| `NexusAI-6.0.0-alpha12-full.apk` | `86cf4c1d52c19751996233b43d5822848a8fb78bd0730201514ad2f74cb4214f` | 19.112.300 bytes |

## Cobertura funcional adicional desta etapa

- Cada job worker novo grava `.pid` com PID/início do wrapper e usa um wrapper que registra `.exitcode` ao terminar, permitindo recuperação depois de reinício do worker.
- Jobs `.running` verificáveis são recuperados: o worker reiniciado compara a linha de comando em `/proc/<pid>/cmdline`, continua timeout/cancelamento/limite de saída e finaliza com `recovered=true`.
- Jobs finalizados durante a reinicialização são concluídos pelo `.exitcode` íntegro com `recovered=true`, em vez de ficarem eternamente como execução falsa.
- Jobs legados sem metadata viram `.orphaned` com resultado `interrupted` explícito; eles não são cancelados nem declarados vivos sem prova.
- `ssh_worker_jobs` distingue `running_verified`, `pid_present_unverified`, `pid_present_no_procfs`, `no_live_process`, `untracked_legacy` e lista órfãos.
- Nova ferramenta `ssh_worker_output` lê cauda limitada de stdout/stderr enquanto o job ainda executa; o JSON final de `ssh_worker_result` continua autoritativo.
- O protocolo de cancelamento foi versionado para worker 3, falha fechado quando um processo worker antigo continua ativo e valida a linha de comando do PID do worker antes de criar marcador de cancelamento.
- Start/status/stop distinguem worker verificado, versão incompatível, PID sem `/proc`, PID reutilizado/não correspondente e pidfile stale. Stop não mata processo estranho e não declara encerramento quando um worker ignora SIGTERM.
- Cancelamento/timeout/overflow observam o grupo de processos mesmo quando o wrapper direto morre primeiro, escalando para SIGKILL somente após graça.
- `RemoteSshSupportTest` executa o script Python embutido localmente e cobre cancelamento antes do início, cancelamento durante execução, SIGKILL quando TERM é ignorado, truncamento por excesso de saída, recuperação ativa, recuperação de job finalizado na lacuna, cancelamento de job recuperado, órfão legado, start/status/stop reais e proteção contra PID errado.

## Limitações honestas do ciclo de vida worker

- Não foi feito teste live contra um servidor SSH real neste ambiente; comandos, protocolo de arquivos, execução local do worker Python embutido e integração simulada foram validados, mas comportamento real depende de rede, autenticação, shell remoto, permissões e Termux no aparelho.
- Cancelamento continua melhor esforço por grupo de processos. Descendentes que saírem do grupo/sessão podem sobreviver; o aviso da ferramenta informa isso.
- Recuperação e cancelamento dependem de `/proc`, metadata de PID gravada após spawn e correspondência de cmdline. Uma falha minúscula antes da gravação do PID, reutilização indistinguível de PID ou sistema sem `/proc` faz o protocolo falhar fechado/orfanar em vez de inventar segurança.
- O limite de saída é periódico; um processo que escreva muito rápido pode ultrapassar temporariamente antes de ser detectado. Durante uma queda do worker, o limite não pode ser aplicado até a recuperação.
- `ssh_worker_output` é uma cauda bruta limitada para inspeção ao vivo, não um canal estruturado de logs nem substituto do JSON final.
- Resultados dependem de arquivos em `~/.opua-worker`; edição manual ou concorrência externa nesse diretório não é isolada.
- `ssh_worker_stop` não mata automaticamente o job em execução. Use `ssh_worker_cancel` antes quando o job precisa parar.
- Logs de processos remotos destacados continuam indisponíveis retroativamente; use worker/results/live output ou redirecionamento explícito.
- Workers instalados antes desta alpha precisam ser reinstalados/reiniciados para usar o protocolo 3 de recuperação/cancelamento.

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

A alpha12 é instalável e atualiza a alpha11 sem desinstalar no emulador. Ela torna jobs worker SSH mais recuperáveis e observáveis: a IA pode inspecionar estado vivo/órfão, ler cauda limitada durante execução, recuperar jobs após reinício quando a identidade é verificável e evitar declarar encerramento/cancelamento sem evidência. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
