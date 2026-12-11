# Validação NEXUS 6.0 alpha26

Data UTC: 2026-12-10T10:05:00Z
Branch: `devin/1796892277-craft-reverse-engineering`

## Escopo validado

A alpha26 implementa o **núcleo inicial real** da integração Craft Anything × NEXUS AI. Ela não é a plataforma final completa de engenharia reversa; ela prova um caminho funcional e auditável:

- CLI Craft Anything Android/NDK executada a partir do Termux;
- descoberta MCP progressiva real, sem cadastro manual de centenas de ferramentas;
- proxy localhost autenticado no `termux-mcp-server` 1.1.0;
- workspaces controlados `nexus-re-cases` e evidências `.cany`;
- transferência binária streaming com verificação SHA-256;
- anexos binários locais sem injeção de bytes no contexto do modelo;
- superfície curada `craft_*` para o agente, com confirmação para Deep mode;
- Reverse Engineering Studio simples/avançado integrado ao hub;
- instalação assistida preparada para binários Android pinados por hash;
- documentação de arquitetura, licença e limitações.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.653 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.653 testes, 0 falhas, 0 erros, 1 skipped |
| `termux-mcp-server/test_server.py` | 5 testes, 0 falhas |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release manual local | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=46`, `versionName=6.0.0-alpha26` |
| Atualização no emulador API 30 | 6.0.0-alpha25 (`versionCode=45`) → 6.0.0-alpha26 (`versionCode=46`) instalada in-place com o APK final |

Observação de build: a compilação local inicial gerou APKs unsigned porque a configuração Gradle exige credenciais fora do repositório. Os APKs finais foram zipalinhados e assinados localmente com a chave de release existente fora do repositório; nenhuma senha/chave foi registrada em logs ou no repositório.

## Evidências live no emulador

Ambiente: emulador Android API 30 x86_64, Termux, servidor localhost `127.0.0.1:18765`, token de teste local, Craft x86_64 Android/NDK em `/data/data/com.termux/files/home/craft-anything-cli`.

### Proxy MCP endurecido

Depois do hardening de reinicialização/serialização do proxy:

- servidor atualizado continha `io_lock` e versão `1.1.0`;
- `initialize` retornou `craft-anything`/`0.7.0`;
- `list_toolsets` retornou sucesso sem erro MCP.

### Instalação pinada end-to-end após publicação dos assets

Depois que os assets Craft foram publicados na prerelease alpha26, o binário x86_64 existente foi temporariamente removido do caminho normal no emulador e `Install pinned CLI` foi executado pelo Reverse Engineering Studio no APK release final. Resultado observado na UI:

- `Pinned Craft Anything Android/NDK CLI installed.`;
- `abi: x86_64`;
- `binary: /data/data/com.termux/files/home/craft-anything-cli`;
- `version output: craft-anything-cli 0.7.0`;
- `upstream commit: c4412fce8bdec458df093e0e1fcd2a2090105159`;
- `sha256 verified: 7ab1d05990395abc6fc026e3ab09c1099c14405752950bbfadcf16b7edc6e8d0`.

Verificação independente no Termux confirmou o mesmo SHA-256 e `--version` retornando `craft-anything-cli 0.7.0`.

### Reverse Engineering Studio no APK release final

Fluxo validado no APK lite final assinado, após atualização alpha25→alpha26:

1. token local configurado na interface Termux;
2. bridge HTTP exibiu `CONNECTED`;
3. Reverse Engineering Studio abriu pelo hub;
4. status automático exibiu `Ready · craft-anything-cli 0.7.0` e `/data/data/com.termux/files/home/craft-anything-cli`;
5. target `/data/data/com.termux/files/home/NexusAI-6.0.0-alpha25.apk` foi informado;
6. Deep mode foi ativado;
7. análise APK retornou resultado `OK` com evidência:

`ev_295a43d40116ac8ecba212887ca1b292f929cd4790451dc6d568ea922507db84`

Resumo observado da evidência: `com.nexusai.android` versão `6.0.0-alpha25`, SDK 30–36, 26 permissões, 36 componentes (6 exportados), 1 DEX, código nativo `arm64-v8a`, assinaturas v1/v2/v3 criptograficamente verificadas, confidence `observed`, authority `original-files`, host `android-x86_64`.

### Evidências já obtidas durante a implementação

- UI debug: descoberta MCP retornou 17 toolsets e `visible_tools: 38`.
- UI debug: `android_package_show` via MCP retornou evidência persistida `ev_b848af9314720ccea1882d608abda2c054898d5fd86669512d1c8086b6f712b7`.
- Script terminal anterior validou proxy MCP real com evidência `ev_0700935907cf4d2091529d5c1009f9c250bb682f392f4b45d3e9474fae9f3e08`.
- Comparação alpha24→alpha25 executada diretamente no Termux retornou evidência `ev_e21a762590fa0fa16817bb0e4a4250076cee560c05e5bf47c4c63c8171f63195` com 5 adicionados, 5 removidos, 8 alterados, 0 movidos, 1.368 inalterados, confidence `derived`, exit 0.
- Transferência binária streaming moveu o binário Craft x86_64 de 45.057.616 bytes com SHA-256 idêntico.

## Artefatos finais locais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha26.apk` | 6.862.514 bytes | `b89d23615cd843117086219a3b3a1c71ab8cff0caf8ab92203ae5fd45e217258` |
| `NexusAI-6.0.0-alpha26-full.apk` | 19.313.527 bytes | `fcdf425b6ed7845b6ca5ab22f6874b653c568c9fa4f3169d5026b44fa2ffafd2` |

## Assets Craft pinados publicados

Estes assets foram publicados junto da prerelease e baixados novamente para verificação de checksum:

| Artefato | SHA-256 esperado |
|---|---|
| `craft-anything-cli-0.7.0-c4412fce-android-arm64` | `d162e6ad4c55830942f6c87b10dd8082be672433d61631d957f2f3f8d795a30c` |
| `craft-anything-cli-0.7.0-c4412fce-android-x86_64` | `7ab1d05990395abc6fc026e3ab09c1099c14405752950bbfadcf16b7edc6e8d0` |

## Limitações

- validação live feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- o binário ARM64 foi compilado e seu hash foi preparado, mas ainda não executou em hardware ARM64 físico;
- o seletor Android não mostrou um `.so` arbitrário durante a tentativa de validação; importação pelo picker permanece parcialmente validada;
- nenhuma credencial real de provedor/GitHub foi usada nesta etapa;
- não há ainda validação de um modelo decidindo espontaneamente usar `craft_*` em uma conversa real;
- `craft_setup` foi validado end-to-end no emulador x86_64 após publicação dos assets, mas ainda precisa ser validado no Galaxy A54 ARM64 físico;
- ferramentas JADX/Apktool/Ghidra/Frida/adb/browser avançado continuam não validadas ou bloqueadas;
- cancelamento/progresso MCP e fila durável específica Craft ainda não estão completamente integrados;
- fluxo Study→Build→Check→Refine→Ready, agentes especializados, jogos/web e roteamento remoto dedicado permanecem pendentes;
- esta alpha não deve ser tratada como versão estável/final 6.0.
