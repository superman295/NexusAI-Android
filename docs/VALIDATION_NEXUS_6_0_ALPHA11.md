# Validação NEXUS 6.0.0-alpha11

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `08a4c86fcb338806fa4a3c5654a4c6b6e40085bd`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.574 testes, 0 falhas, 0 erros, 1 skipped** |
| `testFullDebugUnitTest` | **1.574 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=31`, `versionName=6.0.0-alpha11` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha10 (`versionCode=30`) → 6.0.0-alpha11 (`versionCode=31`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 15:44:38` |
| Interface no emulador | app abriu sem crash fatal; processo `com.nexusai.android` permaneceu ativo após o lançamento |
| Worker Python embutido | executado localmente em teste de integração JVM: cancelamento antes do início, cancelamento de job em execução e limite de saída foram exercitados contra arquivos/processos reais |

Observação de reprodução: testes e lint foram executados com `--rerun-tasks` para não depender de cache; os flavors release foram montados sequencialmente com heap Gradle de 6 GiB para evitar contenção de memória do R8.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha11.apk` | `7fc0cae44ccbe30b1914f4786ab3dd89cb87dccb5459c3f7c04e27666dfb3c2b` | 6.648.515 bytes |
| `NexusAI-6.0.0-alpha11-full.apk` | `7fc57afc8b5730e2b8af4207057484f23ed1374e6ee623d63043cd5bf071f68c` | 19.112.300 bytes |

## Cobertura funcional adicional desta etapa

- `ssh_worker_jobs` lista três seções reais do protocolo de arquivos: jobs ainda enfileirados (`job_*.sh`), jobs marcados como em execução (`job_*.running`) e marcadores de cancelamento existentes.
- `ssh_worker_cancel` exige confirmação DELETE e grava um marcador em `~/.opua-worker/cancel/<job_id>`; o resultado é uma solicitação de cancelamento, não uma promessa de encerramento instantâneo.
- Jobs enfileirados cancelados são removidos antes de executar e produzem resultado JSON `cancelled` com `cancellation=not_started`.
- Jobs em execução são iniciados pelo worker Python em sessão própria (`start_new_session=True`). Ao cancelar, o worker envia SIGTERM ao grupo de processos; se o processo direto não sair em 5 segundos, envia SIGKILL ao grupo e aguarda mais 3 segundos antes de reportar em vez de esperar para sempre.
- A instalação/submissão agora evita sobrescrita silenciosa de IDs existentes em fila, execução ou resultado; a escrita usa arquivo temporário seguido de rename no diretório da fila.
- Captura de stdout/stderr passou a ter limite lógico de 1 MiB combinado. Ao ultrapassar, o job é encerrado e os arquivos brutos são truncados para 64 KiB; o JSON final inclui no máximo uma cauda de 20.000 caracteres por saída.
- `worker.version` registra versão/PID do worker. O comando de cancelamento rejeita operação quando o PID vivo não corresponde a um worker novo compatível, evitando confiar em cancelamento depois de atualizar `worker.py` sem reiniciar um processo antigo.
- `ssh_worker_stop` passa a declarar explicitamente que parar o worker não limpa um job já em execução; a orientação é cancelar o job primeiro quando necessário.
- `RemoteSshSupportTest` executa o script Python embutido localmente com `HOME` temporário e valida integração real de arquivos/processos para cancelamento antes do início, cancelamento durante `sleep` e encerramento/truncamento de `yes x` por excesso de saída.
- `UniversalToolCatalog` classifica `ssh_worker_jobs` como leitura e `ssh_worker_cancel` como destrutivo com confirmação explícita.

## Limitações honestas do ciclo de vida worker

- Não foi feito teste live contra um servidor SSH real neste ambiente; comandos, protocolo de arquivos, execução do worker Python embutido e integração simulada foram validados, mas comportamento real depende de rede, autenticação, shell remoto, permissões e Termux no aparelho.
- Cancelamento é melhor esforço por grupo de processos. Descendentes que saírem do grupo/sessão podem sobreviver; o aviso da ferramenta informa isso.
- Se o worker morrer ou for parado enquanto um job executa, o arquivo `.running` pode permanecer como marca antiga. Esta etapa não implementa recuperação/reanexação de jobs órfãos nem reconsulta de PID desses processos.
- A verificação de saída é periódica; um processo que escreva muito rápido pode ultrapassar temporariamente o limite antes de ser detectado. Os arquivos são truncados depois, mas isto não é um limite rigoroso de disco em tempo real.
- Resultados dependem de arquivos em `~/.opua-worker`; edição manual ou concorrência externa nesse diretório não é isolada.
- `ssh_worker_stop` não mata automaticamente o job em execução. Use `ssh_worker_cancel` antes quando o job precisa parar.
- Logs de processos remotos destacados continuam indisponíveis retroativamente; use worker/results ou redirecionamento explícito.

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

A alpha11 é instalável e atualiza a alpha10 sem desinstalar no emulador. Ela torna o worker SSH mais operável: a IA pode listar o estado real da fila/arquivos, solicitar cancelamento confirmado de um job específico, evitar IDs duplicados e impedir crescimento ilimitado do resultado capturado. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
