# Validação — NEXUS 6.0.0-alpha20

Data: 2026-12-10. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit validado antes deste documento de evidência: `75b1d89` (`Prepare 6.0.0-alpha20 release`).

## Escopo validado

A alpha20 endurece o console manual de runtimes e melhora sua compreensão em português:

- comandos normais continuam executando imediatamente;
- comandos destrutivos ou alterações de pacotes passam a abrir um diálogo explícito antes de executar;
- mutações controladas Docker (`stop`/`remove`) também exigem confirmação no console manual, mesmo que já sejam operações delimitadas da superfície Docker;
- o registry de runtimes deixa de exibir o dump técnico `available=...` e passa a mostrar um guia rápido, nomes compreensíveis (`Termux neste telefone`, `Docker em ...`), disponibilidade, capacidades, uso recomendado e limite real em português;
- a busca da Central agora associa `docker`, `container`, `runtime` e `execução manual` às áreas reais de terminal/execução;
- o relatório de runtimes é regenerado quando o idioma muda.

## Resultados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.623 testes, 0 falhas, 0 erros, 1 skipped** (249 arquivos XML) |
| `testFullDebugUnitTest` | **1.623 testes, 0 falhas, 0 erros, 1 skipped** (249 arquivos XML) |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=40`, `versionName=6.0.0-alpha20` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha19 (`versionCode=39`) → 6.0.0-alpha20 (`versionCode=40`) usando o APK final; `firstInstallTime` preservado em `2026-12-09 23:34:46` e `lastUpdateTime` atualizado para `2026-12-10 02:09:15` |
| Processo/logcat no emulador | processo `com.nexusai.android` ativo; nenhuma exceção fatal filtrada no logcat |
| Busca da Central em português | pesquisa por `docker` exibiu `Terminal local` e `Terminal remoto` |
| Registry simplificado/localizado | verificado no emulador: `Guia rápido`, `Termux neste telefone`, `Docker em ...`; ausência do formato técnico `available=` |
| Docker real: status | operação `status` executada pela UI final com `runtime=docker:b8944c1b`, `transport=ssh-docker`, **exit 0** e stdout `docker_binary=/usr/bin/docker`, `client=29.9.2 server=29.9.2` |
| Docker real: start/ps/logs | `start nexus-a20 alpine:3.20 -- sleep 300` retornou **exit 0**; `ps` mostrou `nexus-a20` `alpine:3.20` `Up` com label `true`; `logs nexus-a20` retornou **exit 0** |
| Confirmação Docker destrutiva | `stop nexus-a20` e `remove nexus-a20` abriram o diálogo `Confirmar comando sensível no runtime`; após toque explícito em `Executar mesmo assim`, ambos retornaram **exit 0** |
| Limpeza Docker real | após `remove`, o host Docker autorizado da VM não continha mais `nexus-a20` |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache. A validação live foi feita no emulador x86_64/API 30 com o APK lite assinado final, Termux oficial `0.118.3`, OpenSSH e o servidor SSH/Docker autorizado da VM. Ela valida transporte e integração reais, mas não substitui o Galaxy A54 ARM64 físico nem o servidor de produção do usuário.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha20.apk` | `e0d391f54213f1e616cb22cf3371d4b82d4cfda8d340c80258f861c9678be147` | 6.697.667 bytes |
| `NexusAI-6.0.0-alpha20-full.apk` | `6091ad79da78a9461f832f96057734b6369842c21165134cb289bdfd5a2c7365` | 19.161.452 bytes |

## Limitações honestas restantes

- A validação SSH/Docker foi real, mas contra um servidor autorizado de teste na VM; ainda é necessário validar no Galaxy A54 com o servidor/credenciais reais do usuário.
- A transferência telefone↔container implementada na alpha17 ainda não foi validada live end-to-end pela interface nesta alpha; a validação live desta etapa cobriu ciclo controlado Docker.
- A confirmação manual reduz risco de toque acidental, mas não torna comandos destrutivos seguros nem substitui revisão humana; comandos shell arbitrários ainda podem ter efeitos não previstos pelo classificador conservador.
- Mensagens técnicas retornadas por provedores, comandos, identificadores e limitações incomuns de runtimes customizados podem permanecer em inglês por precisão/segurança.
- GitHub Device Flow, troca real de modelo entre dois provedores, MCP, GitHub Actions live, Devin Cloud live e validação física no Galaxy A54 continuam dependentes de credenciais/dispositivo reais.
