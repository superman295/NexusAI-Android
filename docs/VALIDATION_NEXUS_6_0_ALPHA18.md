# Validação — NEXUS 6.0.0-alpha18

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit validado antes deste documento de evidência: `aefbb61` (`Hide hub quick actions while searching`).

## Escopo validado

A alpha18 amplia a tradução portuguesa de textos dinâmicos/interpolados que não podiam ser resolvidos pelo catálogo exato, corrige prompts/rotulagem de briefing e clima, melhora plural de durações e torna a busca da Central mais direta: o campo fica no topo e as ações rápidas são ocultadas enquanto há consulta, reduzindo distração visual.

## Resultados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.614 testes, 0 falhas, 0 erros, 1 skipped** (247 arquivos XML) |
| `testFullDebugUnitTest` | **1.614 testes, 0 falhas, 0 erros, 1 skipped** (247 arquivos XML) |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=38`, `versionName=6.0.0-alpha18` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha17 (`versionCode=37`) → 6.0.0-alpha18 (`versionCode=38`) usando o APK final; `firstInstallTime` preservado em `2026-12-09 23:34:46` e `lastUpdateTime` atualizado para `2026-12-09 23:34:47` |
| Cold start no emulador | processo `com.nexusai.android` ativo após launcher (`pidof` retornou `16404`); nenhuma exceção fatal filtrada no logcat |
| Interface Central no emulador | campo de busca visível no topo; ao digitar `ssh`, as ações rápidas ficam ocultas e o resultado “Terminal remoto” aparece com explicação em português |
| Regressão de tradução dinâmica | `PortugueseDynamicTextTest` cobre plural de durações, prompt/corpo de briefing e rótulos de clima em português |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache. A validação de interface foi feita no emulador com o APK lite assinado final.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha18.apk` | `6054b7540dd7ba6d677b8e4525a01360f85dbb1a9a66d3c28283aecaa934a748` | 6.796.978 bytes |
| `NexusAI-6.0.0-alpha18-full.apk` | `0fc9ef5e4dc4e831193d72d352828083a255ced53d488ba8afea58866217083f` | 19.247.991 bytes |

## Limitações honestas restantes

- A cobertura pt-BR foi ampliada nas strings auditadas e dinâmicas simples, mas erros retornados por provedores, comandos técnicos, valores operacionais e strings legadas fora do padrão `tr` auditado ainda podem aparecer no idioma original.
- A busca encontra áreas cadastradas na Central; ela não cria uma interface dedicada nova para cada runtime/ferramenta interna.
- Emulator não possui Termux/SSH reais nem credenciais de provedores; validação física no Galaxy A54 continua pendente.
