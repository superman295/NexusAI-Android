# Validação NEXUS 6.0 alpha28

Data UTC: 2026-12-10T16:40:00Z
Branch: `devin/1796892277-craft-reverse-engineering`

## Escopo validado

A alpha28 amplia a integração Craft Anything × NEXUS AI com:

- execução de análises Craft como processos Termux gerenciados em segundo plano;
- listagem, atualização, abertura de status/logs e cancelamento desses processos pela interface;
- proteção contra processo duplicado no mesmo caso;
- inventário controlado de artefatos persistidos em casos `.cany`;
- exportação/compartilhamento de artefatos binários com verificação SHA-256;
- endpoint Termux `/files/read-binary` confinado a `nexus-re-cases`;
- ferramentas curadas `craft_bg_analyze`, `craft_bg_compare`, `craft_bg_status`, `craft_bg_cancel` e `craft_artifacts`;
- importação de binário pelo seletor Android até evidência real Craft.

Esta alpha continua sendo uma prerelease de engenharia reversa, não a versão estável/final 6.0.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.658 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.658 testes, 0 falhas, 0 erros, 1 skipped |
| `termux-mcp-server/test_server.py` | 6 testes, 0 falhas |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release manual local | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=48`, `versionName=6.0.0-alpha28` |
| Atualização no emulador API 30 | APK lite final instalado in-place sobre alpha27 |

Observação de build: como nas alphas anteriores, a compilação Gradle gerou APKs unsigned porque credenciais de release ficam fora do repositório. Os APKs finais foram zipalinhados e assinados localmente com a chave existente fora do repositório; nenhuma senha/chave foi registrada em logs ou no repositório.

## Evidências live no emulador

Ambiente: emulador Android API 30 x86_64, Termux, bridge HTTP localhost autenticada, servidor Termux `1.2.0`, Craft x86_64 Android/NDK em `/data/data/com.termux/files/home/craft-anything-cli`.

### Servidor Termux e endpoint binário

- `/health` respondeu `status=ok`, `version=1.2.0` e workspace `/data/data/com.termux/files/home`;
- leitura direta de binário controlado retornou HTTP 200, 18.000 bytes, `X-SHA256` válido e hash local conferido;
- tentativa de path traversal retornou HTTP 400;
- endpoint fica confinado a `/data/data/com.termux/files/home/nexus-re-cases`.

### Execução em segundo plano

Análise nativa direta em segundo plano:

- caso `native-sections-df5cb08d8e47255c`;
- processo `bb511398-4873-4db2-b289-a95244c102e1`;
- estado final `exited(0)`;
- evidência determinística `ev_5085d3a7fbcf7aef52aabf080327229522e355e31e555aacd813299cdede7788`.

A interface atualizou a lista sem reiniciar manualmente a análise e abriu status/logs do processo.

### Cancelamento efetivo

Como análises pequenas terminavam antes do toque de cancelamento, foi criada uma carga controlada repetindo a operação real `android-package-show` do Craft contra um APK autorizado. O objetivo dessa carga foi manter o processo ativo por tempo suficiente para validar especificamente o cancelamento; ela não foi usada como evidência de resultado analítico.

Fluxo observado:

1. processo `9a58bd61`, pid `4142`, caso `triage-cancelproof2`, iniciado em background;
2. a lista do Reverse Engineering Studio exibiu o processo como Craft por causa do caminho controlado do caso;
3. o botão `Cancel` foi acionado pela interface;
4. o registro do servidor passou para `running=false`, `exit_code=-15` (`SIGTERM`);
5. a UI exibiu `process 9a58bd61 · exited(-15) · pid 4142`;
6. a abertura do status mostrou `status: finished (-15)` e `Craft background process failed or was cancelled (exit -15)`;
7. nenhum resultado analítico foi reivindicado para esse processo cancelado.

Essa evidência comprova a sinalização efetiva de cancelamento do processo gerenciado. Ela não prova continuidade após encerramento completo do servidor Termux.

### Importação binária pelo seletor Android

Fluxo validado no APK lite final assinado:

1. `libdatastore_shared_counter.so` foi indexado no MediaStore em Downloads;
2. o arquivo foi escolhido pelo seletor documentos/Downloads do Android;
3. o NEXUS copiou o binário para armazenamento interno em `/data/user/0/com.nexusai.android/files/attachments/a394ec52-8cc0-4213-9841-01beac988e40.so`;
4. a análise `Native sections` transferiu o arquivo para o workspace controlado Craft com hash verificado;
5. processo `6e4bc23e-0875-4567-907d-9b8e3069af55` terminou com `exited(0)`;
6. evidência real persistida: `ev_5085d3a7fbcf7aef52aabf080327229522e355e31e555aacd813299cdede7788`;
7. caso: `native-sections-19b8d74c82b7e237`.

O ID de evidência é igual ao de outras análises do mesmo `.so` porque a operação e os dados observados são determinísticos; isso não foi tratado como evidência nova independente.

### Inventário e exportação controlada de artefatos

No caso `native-sections-19b8d74c82b7e237`, a interface listou inventário real:

- `input/target.so` — input-copy, 10.376 bytes;
- `craft.cany/evidence/50/ev_5085...json` — evidence-record, 9.190 bytes;
- `craft.cany/annotations/11bd...json` — annotation, 79 bytes;
- `craft.cany/journal/2026-12-10.jsonl` — workspace-file;
- `craft.cany/project.toml` — workspace-file;
- `unsafe/skipped entries: 0`.

A exportação de um artefato abriu a folha de compartilhamento Android e a UI reportou exportação verificada. A leitura binária passa por hash SHA-256 no servidor e verificação local antes de substituir o arquivo final. O inventário evita symlinks e limita o hash a arquivos de até 64 MiB.

## Artefatos finais locais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha28.apk` | 6.895.282 bytes | `f51f9c4e58dcb004f5680685c3d7f56de3e0496976b718e0d8317973d0295ad3` |
| `NexusAI-6.0.0-alpha28-full.apk` | 19.346.295 bytes | `c5d2343182edcd8a5194615929bdfe5d3ab3df7d3b02f9cdd563ff3b6f6880cc` |

## Limitações

- validação live feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- o binário ARM64 Craft continua compilado/pinado, mas ainda não executou em hardware ARM64 físico;
- o registro de processos do servidor Termux permanece em memória; se o servidor morrer, a continuidade dos processos não é reconstruída automaticamente e a UI não deve fingir recuperação;
- o staging/cópia inicial de um alvo grande para o workspace ainda ocorre antes da criação do processo background; o cancelamento validado cobre o processo Craft gerenciado, não uma transferência/staging síncrona já concluída;
- o teste de cancelamento usou carga repetida controlada porque análises pequenas terminam rápido demais para uma corrida confiável de UI;
- não há ainda validação de um modelo decidindo espontaneamente usar `craft_bg_*`/`craft_artifacts` em conversa real;
- progresso MCP detalhado, fila durável específica Craft, recuperação após morte do servidor e roteamento remoto permanecem pendentes;
- fluxo Study→Build→Check→Refine→Ready, agentes especializados completos, jogos/web e reconstrução profunda permanecem pendentes;
- esta alpha não deve ser tratada como versão estável/final 6.0.
