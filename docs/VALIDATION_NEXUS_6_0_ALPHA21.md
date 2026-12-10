# Validação — NEXUS 6.0.0-alpha21

Data: 2026-12-10. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit validado antes deste documento de evidência: `d1b6df8` (`Preparar release 6.0.0-alpha21`).

## Escopo validado

A alpha21 adiciona transferência manual real e confirmada de arquivos para runtimes universais e corrige uma falha real encontrada durante a validação live:

- nova seção `Transferência manual de arquivos` na aba Terminal da Central;
- escolha explícita de direção: `Enviar para remoto` ou `Baixar no telefone`;
- campos de arquivo local visível ao Termux e caminho remoto/URI `container://`;
- validação local antes do transporte para campos obrigatórios, caracteres de controle, URI Docker inválida e uso indevido de `container://` em SSH simples;
- confirmação manual obrigatória antes de qualquer transferência;
- correção real no download Docker: o destino local do telefone e o staging remoto estavam invertidos na chamada SCP, o que foi detectado pela validação live e corrigido antes desta release.

## Resultados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.627 testes, 0 falhas, 0 erros, 1 skipped** (250 arquivos XML) |
| `testFullDebugUnitTest` | **1.627 testes, 0 falhas, 0 erros, 1 skipped** (250 arquivos XML) |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=41`, `versionName=6.0.0-alpha21` |
| Atualização no emulador API 30 | 6.0.0-alpha20 (`versionCode=40`) → 6.0.0-alpha21 (`versionCode=41`) validada primeiro com o build alpha21 anterior à correção live; o APK final corrigido foi então instalado por atualização in-place, preservando `firstInstallTime=2026-12-09 23:34:46` e atualizando `lastUpdateTime=2026-12-10 03:23:45` |
| Processo/logcat no emulador | processo `com.nexusai.android` ativo; nenhuma exceção fatal filtrada no logcat durante a validação da UI |
| Upload live telefone→container | pela UI final, com confirmação manual, `runtime=docker:b8944c1b`, `transport=ssh-docker+termux-scp`, **exit 0**; conteúdo lido dentro do container `nexus-a21transfer` foi exatamente `nexus-a21-live-transfer-1702` |
| Download live container→telefone | arquivo local apagado no Termux, direção alterada para `Baixar no telefone`, confirmação manual feita, **exit 0** visível na UI; conteúdo restaurado no telefone foi exatamente `nexus-a21-live-transfer-1702` |
| Limpeza real | container `nexus-a21transfer` removido do host autorizado; staging `/tmp/nexus-docker-transfer-*` ausente após a transferência |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache. A validação live foi feita no emulador x86_64/API 30 com o APK lite assinado final, Termux oficial `0.118.3`, OpenSSH e o servidor SSH/Docker autorizado da VM. Ela valida transporte e integração reais, mas não substitui o Galaxy A54 ARM64 físico nem o servidor de produção do usuário.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha21.apk` | `bfa06def1167f3e6635f8c6580e37dd1a6b5be1b954e4b3a44100505a80e3939` | 6.813.362 bytes |
| `NexusAI-6.0.0-alpha21-full.apk` | `35c05f7c11a778b05475722f1c921c14cf2557bea7bb61cc6b5f33e78d6254a1` | 19.264.375 bytes |

## Limitações honestas restantes

- A validação SSH/Docker foi real, mas contra um servidor autorizado de teste na VM; ainda é necessário validar no Galaxy A54 com o servidor/credenciais reais do usuário.
- A transferência cobre arquivos individuais, não promete diretórios completos; o staging passa por `/tmp` do servidor SSH confiável e depende desse ambiente permanecer íntegro durante a operação.
- Erros retornados por `scp`, SSH, Docker ou caminhos remotos podem aparecer em inglês por precisão técnica.
- GitHub Device Flow, troca real de modelo entre dois provedores, MCP, GitHub Actions live, Devin Cloud live e validação física no Galaxy A54 continuam dependentes de credenciais/dispositivo reais.
- Esta alpha avança uma lacuna crítica de execução/transferência, mas **não** é a versão final completa da plataforma 6.0.
