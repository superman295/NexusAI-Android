# Validação NEXUS 6.0 alpha27

Data UTC: 2026-12-10T11:02:28Z
Branch: `devin/1796892277-craft-reverse-engineering`

## Escopo validado

A alpha27 adiciona persistência navegável à integração Craft Anything × NEXUS AI:

- listagem automática de investigações persistentes `.cany` no Reverse Engineering Studio;
- abertura de caso anterior sem repetir análise;
- registros de evidência navegáveis com operação, resumo, confiança, autoridade quando reportada, cobertura e hash;
- acesso ao detalhe resumido da evidência persistida;
- ferramenta curada `craft_cases` para o agente verificar investigações anteriores antes de repetir trabalho;
- fallback explícito `not reported`/`não informado` quando o resumo upstream não informa autoridade.

Esta alpha continua sendo uma prerelease de engenharia reversa, não a versão estável/final 6.0.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.655 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.655 testes, 0 falhas, 0 erros, 1 skipped |
| `termux-mcp-server/test_server.py` | 5 testes, 0 falhas |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release manual local | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=47`, `versionName=6.0.0-alpha27` |
| Atualização no emulador API 30 | 6.0.0-alpha26 (`versionCode=46`) → 6.0.0-alpha27 (`versionCode=47`) instalada in-place; artefato final alpha27 também instalado in-place |

Observação de build: como nas alphas anteriores, a compilação Gradle gerou APKs unsigned porque credenciais de release ficam fora do repositório. Os APKs finais foram zipalinhados e assinados localmente com a chave existente fora do repositório; nenhuma senha/chave foi registrada em logs ou no repositório.

## Evidências live no emulador

Ambiente: emulador Android API 30 x86_64, Termux, bridge HTTP localhost autenticada, Craft x86_64 Android/NDK em `/data/data/com.termux/files/home/craft-anything-cli`.

### Navegador persistente de investigações no APK final

Fluxo validado no APK lite final assinado:

1. atualização alpha26→alpha27 e instalação do artefato final preservaram a instalação;
2. Reverse Engineering Studio abriu pelo hub;
3. status automático exibiu `Ready · craft-anything-cli 0.7.0` e `/data/data/com.termux/files/home/craft-anything-cli`;
4. o cartão `Persistent investigations` listou automaticamente `Saved cases: 10`;
5. casos existentes incluíam `apk-49d062319c9fe354`, `apk-testgenerated`, `compare-bb498da6ae176e8d` e `compare-live-validation`;
6. ao abrir `apk-49d062319c9fe354`, a UI recuperou evidência persistida sem repetir análise;
7. o resultado exibiu `Persisted evidence for case apk-49d062319c9fe354`, `records: 1`, `unknowns: 0`, operação `android_package_show`, resumo do APK alpha25 e hash `955e8914b6abb875…`;
8. o cartão de evidência exibiu `confidence: observed`, `coverage: complete` e `authority: not reported`, porque o resumo upstream retornado por `core-evidence-show --detail summary --json` não incluiu autoridade; a UI não inventou o dado.

### Análise nativa no APK final alpha27

Com Deep mode ativado, target `/data/data/com.termux/files/home/libdatastore_shared_counter.so` e operação `Native sections`, a UI retornou `OK` com evidência real:

`ev_5085d3a7fbcf7aef52aabf080327229522e355e31e555aacd813299cdede7788`

Valores observados:

- operação: `native_sections_list`;
- resumo: `4 segments and 23 sections.`;
- confiança: `observed`;
- autoridade: `original-files`;
- host: `android-x86_64`;
- cobertura: `complete`;
- caso: `native-6260b1ac9b7af032`;
- limitações: nenhuma reportada pela ferramenta.

Antes de ativar Deep mode, a mesma tentativa falhou corretamente com `feature_missing`/`clean_room`, confirmando que a política Clean room continua ativa.

### Comparação pela UI

A comparação já tinha sido validada pela UI release alpha26 no emulador e produziu evidência real:

`ev_1b8dedd3536b676261e8b4039152d0a88650a1cf142840fa80f215a5a061194d`

Resumo observado: `left-target.so → right-target.apk: 5 added, 5 removed, 8 changed, 0 moved, 1368 unchanged.`, confidence `derived`, authority `original-files`, host `android-x86_64`, coverage `unknown`, caso `compare-bb498da6ae176e8d`.

A alpha27 não alterou o motor de comparação; ela adicionou persistência navegável e validou novamente a abertura de casos/evidências no APK final.

## Artefatos finais locais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha27.apk` | 6.862.514 bytes | `9ef87a65c99a45210aad23a44132a302c71c5043e5e36f1050c245bac4724c68` |
| `NexusAI-6.0.0-alpha27-full.apk` | 19.329.911 bytes | `34f8bb1809504b8b44fd55cdcd2f9875107f4ca74729b228f3165d5ed7cf2fbf` |

## Limitações

- validação live feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- o binário ARM64 Craft continua compilado/pinado, mas ainda não executou em hardware ARM64 físico;
- comparação pela UI foi validada na release alpha26 e documentada novamente aqui; a alpha27 validou nativo e navegador persistente no artefato final;
- o seletor Android ainda não provou importação de `.so` arbitrário pelo picker;
- nenhuma credencial real de provedor/GitHub foi usada nesta etapa;
- não há ainda validação de um modelo decidindo espontaneamente usar `craft_cases`/`craft_*` em conversa real;
- a recuperação visual de artefatos exportados/grafos continua limitada;
- cancelamento/progresso MCP e fila durável específica Craft ainda não estão completamente integrados;
- fluxo Study→Build→Check→Refine→Ready, agentes especializados completos, jogos/web e roteamento remoto dedicado permanecem pendentes;
- esta alpha não deve ser tratada como versão estável/final 6.0.
