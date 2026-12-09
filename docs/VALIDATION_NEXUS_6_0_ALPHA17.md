# Validação — NEXUS 6.0.0-alpha17

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit validado antes deste documento de evidência: `97c3a03` (`Prepare alpha17 container transfer release`).

## Escopo validado

A alpha17 adiciona transferência real de arquivos individuais entre telefone e containers Docker gerenciáveis usando SCP para staging no servidor SSH confiável e `docker cp` verificado por label. A superfície não expõe caminhos arbitrários do host, volumes, flags arbitrárias, modo privilegiado ou rede host.

## Resultados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.612 testes, 0 falhas, 0 erros, 1 skipped** (246 arquivos XML) |
| `testFullDebugUnitTest` | **1.612 testes, 0 falhas, 0 erros, 1 skipped** (246 arquivos XML) |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=37`, `versionName=6.0.0-alpha17` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha16 (`versionCode=36`) → 6.0.0-alpha17 (`versionCode=37`), `firstInstallTime` preservado em `2026-12-09 18:06:12` e `lastUpdateTime` atualizado para `2026-12-09 22:26:59` |
| Cold start no emulador | processo `com.nexusai.android` ativo após launcher (`pidof` retornou `14350`); nenhuma exceção fatal filtrada no logcat |
| Semântica `docker cp` em daemon real da VM | upload de arquivo para `nexus-alpha17-transfer-check`, leitura dentro do container, download para staging e conteúdo final idêntico `container-transfer-ok` |
| Cleanup de staging | comandos cobertos por testes de unidade em sucesso, falha de SCP e destino inválido; ramificações de exceção têm implementação de cleanup, mas não foram exercidas com transporte SSH real |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache. A validação `docker cp` usou daemon Docker real da VM Linux e confirma semântica local de cópia/staging; **não** valida transporte SSH real nem comportamento no Android/Termux.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha17.apk` | `39605c53726c2f8d28c0438787dc093b8e4441dd437b7809b55011bd007c9b3e` | 6.796.978 bytes |
| `NexusAI-6.0.0-alpha17-full.apk` | `bddd8fab7b7f3e2597efb2a4559361fab362bad2e992c0d2733fb09900723ae9` | 19.247.991 bytes |

## Limitações honestas restantes

- Nenhum servidor SSH real com Docker foi usado nesta validação; o comportamento live depende de servidor autorizado, Termux/OpenSSH no aparelho, rede e credenciais do usuário.
- Transferência cobre arquivos individuais, não diretórios recursivos.
- O arquivo existe temporariamente em `/tmp` do servidor confiável durante transferência. A limpeza é tentada em sucesso/falha/exceção, mas queda de SSH no meio pode impossibilitar confirmar remoção; erros/incerteza são reportados.
- `docker cp` depende do container existir e estar acessível pelo daemon do servidor; containers sem label NEXUS são recusados.
- Emulator não possui Termux/SSH reais nem credenciais de provedores; validação física no Galaxy A54 continua pendente.
