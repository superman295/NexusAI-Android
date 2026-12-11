# Validação NEXUS 6.0 alpha29

Data UTC: 2026-12-10T17:41:00Z
Branch: `devin/1796892277-craft-reverse-engineering`

## Escopo validado

A alpha29 amplia a integração Craft Anything × NEXUS AI com:

- registro durável de processos Termux em segundo plano;
- stdout/stderr persistidos em arquivos com limite de journal;
- status de saída gravado de forma atômica;
- reconciliação após reinício do servidor por PID + marcador específico do processo;
- distinção honesta de conclusão desconhecida, cancelamento, timeout e parada por limite de saída;
- fila durável controlada quando já existem três processos background ativos;
- recusa de comandos não controlados ou secret-like em vez de persistência insegura;
- estados `queued`, `recovered`, `timed out`, `completion unknown` e `output limit stopped` no Reverse Engineering Studio;
- logs de processos em fila incluindo `queued` para o status detalhado.

Esta alpha continua sendo uma prerelease de engenharia reversa, não a versão estável/final 6.0.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.658 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.658 testes, 0 falhas, 0 erros, 1 skipped |
| `termux-mcp-server/test_server.py` | 9 testes, 0 falhas |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release manual local | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=49`, `versionName=6.0.0-alpha29` |
| Atualização no emulador API 30 | APK lite final instalado in-place sobre alpha29 anterior da mesma chave |

Observação de build: como nas alphas anteriores, a compilação Gradle gerou APKs unsigned porque credenciais de release ficam fora do repositório. Os APKs finais foram zipalinhados e assinados localmente com a chave existente fora do repositório; nenhuma senha/chave foi registrada em logs ou no repositório.

## Evidências live no emulador

Ambiente: emulador Android API 30 x86_64, Termux, bridge HTTP localhost autenticada, servidor Termux `1.3.0`, Craft x86_64 Android/NDK em `/data/data/com.termux/files/home/craft-anything-cli`.

### Recuperação após reinício real do servidor

A validação anterior deste ciclo, já repetida com o servidor 1.3.0 no emulador, observou:

- processo `recovdone2` permaneceu `running` após morte/reinício real do servidor e depois finalizou `exit_code=0` com log `repeated-craft-analysis-complete`;
- processo recuperado `recovcraft` foi cancelado depois do reinício e finalizou `exit_code=-15`;
- processo wrapper Craft `craftwrap1` terminou `exit_code=0` com evidência JSON persistida.

Esses resultados provam reconciliação/cancelamento de processos gerenciados. Eles não provam checkpoints internos das ferramentas Craft.

### Fila durável controlada

Validação terminal/live do servidor:

1. `qlocc0`, `qlocc1` e `qlocc2` ocuparam os três slots background;
2. `qlqueued` foi aceito como `queued=true`, `pid=null`, posição 1;
3. comando não controlado `sleep 1` foi recusado com `exit_code=125` e mensagem explícita de limite de concorrência/persistência segura;
4. o servidor foi morto e reiniciado;
5. `qlqueued` continuou `queued=true` após o restart;
6. quando os três ocupantes terminaram, `qlqueued` iniciou e finalizou `exit_code=0`;
7. log final: `queued-live-ran`.

Validação no APK lite final alpha29:

1. `fq2occ0`, `fq2occ1` e `fq2occ2` ocuparam os três slots;
2. `fq2queued` ficou em fila;
3. o Reverse Engineering Studio exibiu `process fq2queued · queued · pid unknown`, sem marcador incorreto de recuperação;
4. os ocupantes foram cancelados pelo endpoint gerenciado;
5. `fq2queued` saiu da fila, executou e finalizou `exit_code=0`;
6. log final: `final2-queue-ran`;
7. os ocupantes cancelados finalizaram `exit_code=-15`.

Captura local da evidência visual: `/home/ubuntu/releases/alpha29/queue-ui-alpha29.png` na máquina de validação. A captura é evidência auxiliar, não um artefato de release.

### Estado recuperado exibido pela interface

No APK final, a lista também exibiu processos anteriores como `exited(...)` com marcador `recovered after bridge restart` somente para registros realmente restaurados do journal após reinício. O estado `recovered` deixou de ser inferido incorretamente de qualquer processo persistente ainda não iniciado.

## Artefatos finais locais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha29.apk` | 6.895.282 bytes | `bd3dac0e0d8c9a96737df037305f4ce07257366af228032b2d4bed0a738060d4` |
| `NexusAI-6.0.0-alpha29-full.apk` | 19.346.295 bytes | `d24e7f53110aa41dab4339aeb94871f74eaef22bc5b859162a3508eeaaa3acff` |

Os tamanhos permanecem iguais aos da alpha28 por alinhamento/compressão, mas os hashes finais são diferentes e correspondem aos APKs alpha29 assinados.

## Limitações

- validação live feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- o binário ARM64 Craft continua compilado/pinado, mas ainda não executou em hardware ARM64 físico;
- o servidor Termux precisa ser atualizado/reinstalado no dispositivo para usar a versão 1.3.0; o APK não atualiza automaticamente um daemon já instalado;
- recuperação cobre processos gerenciados pelo wrapper do servidor; comandos iniciados fora desse wrapper não são reconstruídos;
- descendentes que escapem do grupo de processos continuam fora da garantia de cancelamento;
- o limite de journal interrompe saída excessiva, mas não é checkpoint semântico das ferramentas Craft;
- o staging/cópia inicial de um alvo grande para o workspace ainda ocorre antes da criação do processo background;
- fila durável é deliberadamente limitada a comandos controlados `nexus-re-cases` sem texto secret-like nem env overrides; comandos fora dessa política são recusados quando os slots estão cheios;
- não há ainda validação de um modelo decidindo espontaneamente usar `craft_bg_*` em conversa real;
- progresso MCP detalhado, checkpoints internos por ferramenta Craft e roteamento remoto permanecem pendentes;
- fluxo Study→Build→Check→Refine→Ready, agentes especializados completos, jogos/web e reconstrução profunda permanecem pendentes;
- esta alpha não deve ser tratada como versão estável/final 6.0.
