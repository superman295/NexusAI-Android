# Validação — NEXUS 6.0.0-alpha19

Data: 2026-12-10. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit validado antes deste documento de evidência: `ad9103d` (`Probe persisted Termux exit codes when needed`).

## Escopo validado

A alpha19 adiciona um console manual honesto de runtimes universais na aba Terminal, permitindo executar um comando em um runtime registrado sem esconder que a operação é imediata e responsabilidade do usuário. Também corrige a recuperação de códigos de saída no transporte oficial `RUN_COMMAND` do Termux: stdout é capturado antes do marcador de saída e, quando o callback do Termux omite `exitCode`, um arquivo temporário privado do Termux é consultado por um segundo comando mínimo para recuperar o código real em vez de declarar `-1`.

## Resultados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.617 testes, 0 falhas, 0 erros, 1 skipped** (247 arquivos XML) |
| `testFullDebugUnitTest` | **1.617 testes, 0 falhas, 0 erros, 1 skipped** (247 arquivos XML) |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=39`, `versionName=6.0.0-alpha19` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha18 (`versionCode=38`) → 6.0.0-alpha19 (`versionCode=39`) usando o APK final; `firstInstallTime` preservado em `2026-12-09 23:34:46` e `lastUpdateTime` atualizado para `2026-12-10 00:51:01` |
| Cold start no emulador | processo `com.nexusai.android` ativo após launcher; nenhuma exceção fatal filtrada no logcat |
| Interface em português | home, Central, busca e console manual apareceram em português brasileiro no emulador |
| Runtime automático/Termux real | comando `echo runtime_ok && hostname && whoami` executado pelo console com `runtime=termux`, `transport=run_command_intent`, **exit 0** e stdout `runtime_ok`, `localhost`, `u0_a174` |
| SSH real end-to-end | comando de teste executado com `runtime=ssh:b8944c1b`, `transport=termux-openssh`, **exit 0** e stdout `runtime_ok`, `devin-box`, `ubuntu`; transporte: OpenSSH real dentro do Termux do emulador para o servidor SSH autorizado da VM |
| Docker real end-to-end: status | operação `status` executada com `runtime=docker:b8944c1b`, `transport=ssh-docker`, **exit 0** e stdout `docker_binary=/usr/bin/docker`, `client=29.9.2 server=29.9.2` |
| Docker real end-to-end: container | operação controlada `run alpine:3.20 -- echo docker-runtime-ok` executada com `runtime=docker:b8944c1b`, `transport=ssh-docker`, **exit 0** e stdout `docker-runtime-ok` |
| Limpeza temporária observada | nenhum arquivo `nexus-rc-*`/`nexus-stdout-*` restante no tmp do Termux após as execuções observadas |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache. A validação de interface/transporte foi feita no emulador com o APK lite assinado final, Termux oficial `0.118.3`, OpenSSH e um servidor SSH autorizado da VM. O emulador é x86_64/API 30; ele valida transporte e integração, mas não substitui o Galaxy A54 ARM64 físico.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha19.apk` | `964585634ffc0fd88540d222816e11892231324c4c781c358a04cb81425068ad` | 6.796.978 bytes |
| `NexusAI-6.0.0-alpha19-full.apk` | `1756eb5543c104d4c69855febf7cf0011a5db637f0b2d3808dae28291e95f89c` | 19.247.991 bytes |

## Limitações honestas restantes

- A validação SSH/Docker foi real, mas contra um servidor autorizado de teste na VM; ainda é necessário validar no Galaxy A54 com o servidor/credenciais reais do usuário.
- O fallback de código de saída usa arquivo temporário privado do Termux e um segundo comando mínimo apenas quando o callback omite `exitCode`; comandos que nunca terminam continuam dependentes de timeout/cancelamento limitado do transporte.
- O registry técnico de runtimes e mensagens operacionais internas ainda contêm texto técnico em inglês; a interface guiada principal está em português, mas a tradução não é universal para dados técnicos/provedores.
- GitHub Device Flow, troca real de modelo entre dois provedores, MCP, GitHub Actions live, Devin Cloud live e validação física no Galaxy A54 continuam dependentes de credenciais/dispositivo reais.
