# Integração Craft Anything × NEXUS AI — arquitetura, setup e matriz real

Estado desta etapa: **núcleo alpha29 implementado e validado em emulador x86_64**. Esta página não declara a integração completa; ela separa o que já existe, o que foi provado, o que é parcial e o que ainda falta.

## 1. Licença e atribuição

Craft Anything é copyright © 2026 ArtCraft Team e contribuidores, licenciado sob `MIT OR Apache-2.0`. O nome e as marcas ArtCraft não são concedidos por essa licença. Esta integração usa o Craft Anything como motor externo/CLI/MCP, preserva atribuição e não copia o repositório inteiro para dentro do NEXUS.

Componentes externos pesados (Java, JADX, Apktool, Ghidra, navegadores, engines de jogos ou SDKs) continuam pertencendo aos respectivos projetos e licenças. Eles não são embutidos no APK do NEXUS.

## 2. Arquitetura implementada nesta etapa

```text
Usuário/chat ou Reverse Engineering Studio
        │
        ▼
ReverseEngineeringModule / ReverseEngineeringStudioScreen
        │
        ├── CraftCliBridge ──────── comandos curtos da CLI Craft
        │       │
        │       └── TermuxCommandBridge autenticado
        │
        └── CraftMcpBridge ─────── MCP stdio real do Craft
                │
                └── termux-mcp-server /craft-mcp (localhost autenticado)
                        └── craft-anything-cli mcp --restricted ...
```

O NEXUS **não** injeta centenas de ferramentas Craft diretamente no contexto do modelo. Ele expõe uma superfície curada:

- `craft_status`
- `craft_capabilities`
- `craft_setup`
- `craft_analyze`
- `craft_compare`
- `craft_evidence`
- `craft_cases`
- `craft_artifacts`
- `craft_bg_analyze`
- `craft_bg_compare`
- `craft_bg_status`
- `craft_bg_cancel`
- `craft_mcp_discover`
- `craft_mcp_call`

`craft_mcp_discover` usa a descoberta progressiva real do MCP upstream (`list_toolsets`, `enable_toolset`, `tools/list`). `craft_mcp_call` permite chamar ferramentas estáticas selecionadas por prefixo; famílias que agem na máquina ou no dispositivo continuam bloqueadas nesta etapa (`adb_`, `frida_`, `runtime_`, `browser_`, `web_`, `setup_`, `build_`, `rebuild_`, `javascript_`).

## 3. Segurança aplicada

- Clean room permanece como modo conservador; análise interna de APK/DEX/binário exige Deep.
- Deep exige confirmação no fluxo do agente.
- Arquivos enviados pelo chat são anexos binários; seus bytes não viram texto do modelo.
- Arquivos app-private são transmitidos por streaming para um workspace controlado no Termux.
- Os endpoints `/files/write-binary` e `/files/read-binary` aceitam apenas caminhos dentro de `nexus-re-cases`.
- Cópias shell são verificadas com SHA-256 antes da análise.
- Downloads/exportações de artefatos usam streaming, são finalizados atomicamente no armazenamento privado do app e só são aceitos se o SHA-256 conferir.
- Processos Craft em segundo plano usam o bridge HTTP autenticado, têm id cancelável e não executam uma segunda análise simultânea no mesmo caso.
- O servidor grava metadados/status/stdout/stderr de processos background em um journal durável; na reconciliação exige marcador de processo/PID e nunca transforma sobrevivência ausente em sucesso.
- No máximo três processos background rodam simultaneamente; comandos controlados `nexus-re-cases` excedentes entram em fila durável, enquanto comandos não controlados ou secret-like são recusados em vez de persistidos.
- O proxy MCP roda somente em `127.0.0.1` com bearer token.
- Cada caso usa id restrito e projeto `.cany` separado.
- Argumentos MCP de filesystem (`path`, `input`, `output`, `target`, `project`) precisam permanecer dentro do workspace controlado do caso.
- O binário Craft Android é baixado por URL fixa, com SHA-256 verificado antes da instalação.
- Nenhuma credencial ou chave privada é colocada no APK, nos logs ou no repositório.

Importante: isso é contenção operacional, não sandbox completo. Clean room e Deep não substituem isolamento real de sistema operacional.

## 4. Instalação assistida

A instalação inicial usa um binário Android/NDK compilado a partir do commit auditado:

- upstream: `c4412fce8bdec458df093e0e1fcd2a2090105159`
- rótulo interno: `0.7.0+c4412fce-android-ndk27`
- ARM64 SHA-256: `d162e6ad4c55830942f6c87b10dd8082be672433d61631d957f2f3f8d795a30c`
- x86_64 SHA-256: `7ab1d05990395abc6fc026e3ab09c1099c14405752950bbfadcf16b7edc6e8d0`

O binário oficial Linux ARM64 do upstream **não** é usado porque é glibc (`/lib/ld-linux-aarch64.so.1`), enquanto Android/Termux usa Bionic (`/system/bin/linker64`).

## 5. Como o binário Android foi compilado

Ambiente de prova:

- Rust `1.99.1`
- Android NDK `27.2.12479018`
- targets Rust `aarch64-linux-android` e `x86_64-linux-android`
- linkers `aarch64-linux-android34-clang` e `x86_64-linux-android34-clang` do NDK

Comandos conceituais:

```sh
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=/path/to/aarch64-linux-android34-clang
cargo build -p craft-anything-cli --target aarch64-linux-android
llvm-strip target/aarch64-linux-android/debug/craft-anything-cli
```

```sh
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER=/path/to/x86_64-linux-android34-clang
cargo build -p craft-anything-cli --target x86_64-linux-android
llvm-strip target/x86_64-linux-android/debug/craft-anything-cli
```

`cargo check` não é evidência suficiente: o build só passou depois que o linker Android correto foi configurado.

## 6. Evidências reais já obtidas

### VM Linux

- CLI Craft compilada.
- 336 comandos/capacidades descobertos.
- MCP stdio inicializou como `craft-anything` `0.7.0`.
- `enable_toolset android` elevou a lista visível de 40 para 54 ferramentas.
- APK real do NEXUS analisado em Deep mode com evidência persistida.

### Emulador Android x86_64 + Termux

- Binário Android x86_64 executou como usuário Termux.
- `doctor` respondeu saudável.
- APK real `NexusAI-6.0.0-alpha25.apk` analisado com evidência.
- Biblioteca ARM64 `libdatastore_shared_counter.so` teve seções e funções analisadas estaticamente.
- Endpoint autenticado de transferência binária transmitiu 45.057.616 bytes com SHA-256 idêntico.
- Servidor Termux 1.2.0 leu artefato binário controlado por streaming com SHA-256 idêntico e bloqueou caminho `../` com HTTP 400.
- Servidor Termux 1.3.0 recuperou processos após reinício real do bridge no emulador: processo continuou visível com comando controlado, finalizou com exit 0 depois da morte do servidor anterior e outro processo recuperado foi cancelado com exit -15.
- Fila controlada validada no emulador: três processos ocupantes, quarto `qlqueued` permaneceu `queued` após reinício do servidor, iniciou quando uma vaga abriu e terminou exit 0 com log `queued-live-ran`; comando não controlado foi recusado com exit 125.
- Proxy `/craft-mcp` no Termux executou MCP real contra o Craft:
  - `initialize` retornou `craft-anything`/`0.7.0`;
  - `list_toolsets` retornou 17 toolsets;
  - `enable_toolset android` retornou sucesso;
  - `android_package_show` retornou evidência `ev_0700935907cf4d2091529d5c1009f9c250bb682f392f4b45d3e9474fae9f3e08` para o APK real.
- Reverse Engineering Studio no APK release alpha26 exibiu status `Ready · craft-anything-cli 0.7.0` e analisou um APK real com evidência `ev_295a43d40116ac8ecba212887ca1b292f929cd4790451dc6d568ea922507db84`.
- Comparação alpha24→alpha25 executada no Termux retornou evidência `ev_e21a762590fa0fa16817bb0e4a4250076cee560c05e5bf47c4c63c8171f63195` (5 adicionados, 5 removidos, 8 alterados, 1.368 inalterados).


### Pipeline de reconstrução alpha30

A alpha30 adiciona uma integração inicial real do workflow upstream `rebuild`:

- a UI/agente podem inspecionar backends (`ai list`/`ai detect`) sem exibir chaves;
- a cópia da chave ativa do NEXUS para o armazenamento owner-only do Craft exige confirmação explícita e usa somente o mapa de ambiente da bridge HTTP autenticada;
- o alvo e o pedido são gravados em `control/rebuild-target.txt` e `control/rebuild-request.txt` dentro do caso controlado, evitando embutir esses textos no comando shell durável;
- o processo roda na fila/journal gerenciados do Termux com timeout de 10 minutos;
- o resultado final é lido de `rebuild/craft.json`; a UI não infere `ready` apenas porque o processo saiu;
- ids estáveis incluem backend/stack porque o upstream não permite trocar `--build-with` em um projeto já criado.

Evidência controlada no emulador x86_64: um alvo `.so` autorizado executou Study (`core target triage`), Build e Checks em modo Deep, terminando `ready` upstream com a ressalva explícita de que a mecânica/comportamento não foi medida. Separadamente, um processo iniciado pela UI do APK final terminou exit 0 com manifest `ready`, stack Python e checks `build`/`app-screenshot` aprovados. Ambos usaram o backend determinístico controlado `MockLocal`; isso prova orquestração/integração, não qualidade de reconstrução por modelo real.

## 7. Matriz de compatibilidade atual

| Capacidade | Android nativo no APK | Termux local | Computador/servidor remoto | Estado |
|---|---:|---:|---:|---|
| Anexar APK/binário sem enviar bytes ao modelo | parcial | sim | não necessário | implementado; bytes ficam em arquivo local |
| Transferência para workspace controlado | não | sim | opcional | implementado via endpoint autenticado |
| CLI Craft estática básica | não embutida | sim | sim | provado no emulador x86_64 |
| Instalação assistida por hash pinado | não | sim | não | validada end-to-end no emulador x86_64 com asset publicado |
| MCP stdio real | não direto | sim | opcional | provado no emulador x86_64 |
| Descoberta dinâmica de toolsets | não direto | sim | opcional | implementada |
| Análise estática de APK/Manifest/permissões/componentes/classes | não | sim | sim | núcleo provado |
| Análise estática ELF/seções/funções | não | sim | sim | núcleo provado em ARM64 analisado e x86_64 host |
| Comparação de arquivos | não | sim | sim | provada no Termux emulador e pela UI alpha26/27 |
| Análise Unity/Unreal/archives | não | parcial | sim | ferramentas upstream existem; allowlist MCP inicial inclui `game_`, mas fluxo completo ainda não validado |
| JADX/Apktool | não garantido | não validado | recomendado | depende de Java/ambiente externo |
| Ghidra/pseudocódigo pesado | não | não recomendado | sim | remoto recomendado |
| adb/device runtime | não nesta etapa | não validado | opcional | bloqueado na allowlist inicial |
| Frida/runtime dinâmico | não | não validado | depende | bloqueado; upstream não verificado |
| Web/browser avançado | WebView NEXUS separado | não | recomendado | ainda não integrado ao Craft |
| Reconstrução Study→Build→Check→Refine→Ready | não | sim, integrado | sim | alpha30 implementa fluxo NEXUS background/manifest; validado com backend determinístico controlado, ainda sem prova de modelo real |
| Execução persistente longa | fila NEXUS existente | processos Termux gerenciados/recuperáveis e fila controlada | workers SSH existentes | alpha29 implementa journal durável, reconciliação por marcador/PID, cancelamento recuperado, timeout e fila limitada a 3; checkpoints internos específicos Craft ainda não existem |
| Galaxy A54 ARM64 físico | — | pendente | — | validação física obrigatória pendente |

## 8. Limitações honestas atuais

1. Não é ainda a plataforma completa de engenharia reversa pedida na especificação final.
2. A validação física no Galaxy A54 ARM64 ainda não aconteceu.
3. O emulador é x86_64; ele prova Android/Bionic/Termux, mas não prova desempenho nem execução ARM64 do binário.
4. Artefatos controlados já podem ser inventariados/exportados, mas grafos/relatórios ricos e navegação semântica ainda são limitados.
5. Cancelamento/progresso MCP existem no protocolo upstream e no proxy, mas progresso MCP ainda não está completamente mapeado para UI/fila durável do NEXUS.
6. Investigações longas usam processos reais gerenciados pelo servidor Termux com journal durável. A reconciliação recupera processos vivos/resultados por marcador/PID e arquivos de saída, mas se o PID/marcador ou status não conferir a UI reporta conclusão desconhecida em vez de inventar recuperação. Evidências `.cany` persistem; ainda não há checkpoint interno específico por ferramenta Craft.
7. JADX/Apktool/Ghidra/Frida/adb/browser avançado não devem ser anunciados como prontos.
8. Ferramentas upstream não verificadas permanecem não verificadas no NEXUS.
9. A reconstrução autônoma existe como fluxo inicial real, mas ainda é limitada pelo backend configurado, pelas ferramentas disponíveis no dispositivo e pelas ressalvas do próprio Craft; não há promessa de reconstrução perfeita.
10. O modo remoto já pode ser montado com SSH/worker existentes, mas ainda não possui uma ferramenta `craft_remote_*` dedicada.

## 9. Próximas etapas necessárias

1. Validar `craft_mcp_call` por uma conversa real do agente, além das provas já obtidas por UI/debug e terminal.
2. Implementar grafos/relatórios mais ricos e recuperação semântica de artefatos.
3. Integrar progresso MCP detalhado à UI/fila e investigar checkpoints internos por ferramenta Craft.
4. Implementar roteamento remoto dedicado para ferramentas pesadas.
5. Validar o fluxo Study→Build→Check→Refine→Ready com provedor/modelo real e alvos representativos autorizados, incluindo custo/tempo e qualidade das reconstruções.
6. Validar tudo no Galaxy A54 físico antes de qualquer declaração estável/final.
