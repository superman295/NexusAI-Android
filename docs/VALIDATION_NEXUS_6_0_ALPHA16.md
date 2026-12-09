# Validação NEXUS 6.0.0-alpha16

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código/documentação de release validado: `584768b` (os APKs foram gerados da árvore desse conteúdo, antes deste documento de evidência).

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.609 testes, 0 falhas, 0 erros, 1 skipped** |
| `testFullDebugUnitTest` | **1.609 testes, 0 falhas, 0 erros, 1 skipped** |
| Testes focados Docker/runtime | `DockerRuntimeTest`, `UniversalRuntimeCenterTest` e `RuntimeModuleFeatureGateTest` aprovados |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=36`, `versionName=6.0.0-alpha16` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha15 (`versionCode=35`) → 6.0.0-alpha16 (`versionCode=36`), `firstInstallTime` preservado em `2026-12-09 18:06:12` e `lastUpdateTime` atualizado para `2026-12-09 21:38:19` |
| Cold start no emulador | processo `com.nexusai.android` ativo após launcher; nenhuma exceção fatal filtrada no logcat |
| Docker CLI/daemon real da VM | `docker version` respondeu `client=29.9.2 server=29.9.2` |
| Comando `run` efêmero equivalente | executou `alpine:3.20` com `--cap-drop=ALL`, `no-new-privileges`, `--pids-limit=256`, label NEXUS, `mem=512m`, `cpus=1.5`, `network=none`; saída esperada `hello` e `/` |
| Ciclo destacado equivalente | `start` criou `nexus-alpha16-check`, `logs` retornou `start`, `stop` e `remove` terminaram com exit 0 |
| Formato real de `ps` | `docker ps -a --format` retornou campos `id|nome|imagem|status|label` com label `true` para container NEXUS |
| Controle negativo de propriedade | container `unmanaged-nexus-check` sem label `com.nexusai.managed=true` foi recusado com exit 1 e permaneceu rodando até limpeza manual fora da superfície NEXUS |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache. Os comandos Docker foram validados contra o daemon real da VM Linux usando a mesma forma de comando gerada pela superfície; isso valida a semântica Docker/quoting/limites, mas **não** valida transporte SSH real nem comportamento no Android/Termux.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha16.apk` | `239d659cbe097f88c833ec486604ed4e165958213d3e4c1917799849c022d212` | 6.681.279 bytes |
| `NexusAI-6.0.0-alpha16-full.apk` | `3f6063b1c73c0140ef49ec958ce7db63cb96aa0d5bb159677d41a9afee26d730` | 19.145.064 bytes |

## Cobertura funcional desta etapa

- Cada servidor SSH confiável configurado passa a registrar também um runtime `docker:<server-id>` do tipo `CONTAINER`.
- Docker nunca é escolhido automaticamente como shell genérico; o agente precisa selecionar explicitamente `runtime_id=docker:<server-id>`.
- A superfície controlada aceita `status`, `images`, `ps`, `run`, `start`, `logs`, `stop` e `remove`, rejeitando sintaxe inválida antes de tocar no transporte SSH.
- `run`/`start` passam o comando do usuário como argumento único para `sh -lc` e aplicam `--cap-drop=ALL`, `no-new-privileges`, `--pids-limit=256` e label `com.nexusai.managed=true` por padrão.
- Opções controladas permitem `mem=...`, `cpus=...` e `network=none|bridge`; volumes, flags arbitrárias, modo privilegiado e rede host são rejeitados.
- Containers destacados gerenciáveis precisam usar nomes `nexus-*`; `logs`, `stop` e `remove` verificam a label `com.nexusai.managed=true` antes de controlar ciclo de vida.
- `remove` usa `docker rm` sem `-f`, então um container em execução precisa ser parado explicitamente antes de remoção.
- `runtime_processes` lista containers reais como `container:<nome>` e marca containers sem gerenciamento NEXUS como não gerenciáveis; `runtime_logs` usa `docker logs`; `runtime_cancel` usa `docker stop` após confirmação DELETE.
- A aba Terminal/Runtimes descreve containers Docker controlados como um dos ambientes reais disponíveis quando há SSH configurado.

## Limitações honestas

- Não houve servidor SSH real autorizado com Docker neste ambiente; a integração Android → Termux/OpenSSH → servidor Docker continua pendente de validação live no dispositivo/servidor do usuário.
- A validação Docker live usou o daemon Linux da VM de desenvolvimento, não o daemon remoto final nem o Android.
- Transferência de arquivos para dentro/fora de containers não é simulada: use o runtime SSH subjacente; `docker cp` e montagem de volumes do host não são expostos nesta superfície inicial.
- Containers usam a rede Docker padrão `bridge` quando `network=none` não é informado; isolamento de capabilities não substitui avaliação de segurança da imagem executada.
- Um `run` síncrono longo depende da sessão SSH permanecer viva até terminar; para trabalho longo/telefone-independent use `start` e acompanhe por `logs`/`ps`.
- Containers não NEXUS são apenas listados para diagnóstico; não recebem controle de ciclo de vida por esta superfície.
- Nenhuma nova validação live contra Devin Cloud, GitHub, provedores pagos, MCP ou Termux físico foi feita nesta alpha.
- Validação física no Galaxy A54/One UI continua pendente e depende do aparelho do usuário.

## Interpretação

A alpha16 é instalável e atualiza a alpha15 sem desinstalar no emulador. Ela fecha uma lacuna real de execução avançada ao registrar containers Docker controlados em servidores SSH confiáveis, com comandos reais, isolamento conservador, propriedade verificada e ciclo de vida explícito. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
