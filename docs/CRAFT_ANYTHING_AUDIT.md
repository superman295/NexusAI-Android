# Auditoria real — Craft Anything × NEXUS AI

Data da auditoria: 2026-12-10  
Branch de trabalho: `devin/1796892277-craft-reverse-engineering`  
Estado: auditoria e prova de compatibilidade iniciais concluídas; **integração no NEXUS ainda não implementada**.

## 1. Escopo e método

Foram auditados diretamente o código, a documentação técnica, os manifestos Cargo, a CLI, o servidor MCP, o modelo de evidências, o sistema de ferramentas, as integrações externas e a compatibilidade Android dos dois repositórios. Não foi usado apenas README.

Também foram executadas provas reais:

1. compilação e execução da CLI Craft Anything em Linux x86_64;
2. descoberta dinâmica de ferramentas pela CLI e por MCP;
3. análise real do APK `NexusAI-6.0.0-alpha25.apk`;
4. compilação cruzada da CLI para `aarch64-linux-android` com Android NDK;
5. compilação cruzada da CLI para `x86_64-linux-android`;
6. execução real dessa CLI Android no emulador, dentro do usuário do Termux;
7. análise real do APK NEXUS e de uma biblioteca nativa ARM64 no Android/Termux x86_64 do emulador.

Essas provas demonstram compatibilidade técnica importante, mas **ainda não são integração NEXUS** e não substituem teste físico no Galaxy A54 ARM64.

## 2. Versões auditadas

### NEXUS AI

- Repositório: `https://github.com/superman295/NexusAI-Android`
- Commit base: `81a7d5319561429874daed1f1529b3501de25204`
- Versão mais recente publicada antes desta etapa: `6.0.0-alpha25`
- Estado: PR 6.0 ainda aberto; não é versão estável final.

### Craft Anything

- Repositório: `https://github.com/storytold/craft-anything`
- Commit auditado/compilado: `c4412fce8bdec458df093e0e1fcd2a2090105159`
- Tag estável upstream `v0.7.0`: `147ae6fec8af767c5e90dc190794c2610431d52e`
- O commit auditado está 28 commits depois da tag `v0.7.0`; portanto os binários compilados aqui são prova de engenharia, não artefato oficial da release.
- Licença principal: `MIT OR Apache-2.0`.
- `NOTICE`/atribuições precisam ser preservados. O nome/logotipo ArtCraft não é licença de marca.

Recomendação de versionamento: a integração deve fixar um commit ou tag verificado. Não deve acompanhar `main` flutuante. Se os 28 commits posteriores forem necessários, pinar `c4412fce...`; caso contrário, preferir a tag `v0.7.0` e registrar desvios.

## 3. Evidências de compatibilidade obtidas

### 3.1 Release oficial Linux ARM64 não é executável Android/Termux

O artefato oficial `craft-anything-0.7.0-linux-aarch64.tar.gz` foi baixado e teve SHA-256 conferido:

- tar.gz SHA-256: `6578e92a0749ddef28a97eac93f7a52d73e8599932b34c9c0a0b0c91a3d0c6a9`

O CLI extraído é ELF AArch64, mas usa:

- interpretador: `/lib/ld-linux-aarch64.so.1`
- bibliotecas glibc: `libc.so.6`, `libm.so.6`, `ld-linux-aarch64.so.1`

Android usa Bionic e `/system/bin/linker64`. Portanto o binário oficial Linux ARM64 **não deve ser tratado como compatível com Termux/Android**. Isso confirma a exigência de build Android/NDK específico.

### 3.2 Build Android ARM64 com NDK comprovado

Com Android NDK `27.2.12479018`, Rust `1.99.1` e linker correto, `craft-anything-cli` compilou para `aarch64-linux-android`.

Artefato de prova, após strip:

- tamanho: `38.631.048` bytes (~37 MiB)
- SHA-256: `d162e6ad4c55830942f6c87b10dd8082be672433d61631d957f2f3f8d795a30c`
- interpretador ELF: `/system/bin/linker64`
- arquitetura: AArch64
- dependências dinâmicas: `libdl.so`, `libm.so`, `libc.so`

Isto prova que o código completo da CLI compila para Android ARM64/Bionic. Ainda não prova execução no Galaxy A54 físico.

Detalhe importante: `cargo check` chegou a passar antes do link, mas `cargo build` falhou usando `/usr/bin/ld` do host até configurar `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER` para o clang do NDK. Ou seja, `cargo check` sozinho não é evidência de binário Android utilizável.

### 3.3 Execução real no Android/Termux do emulador

Como o emulador disponível é x86_64, também foi compilado um binário `x86_64-linux-android`:

- tamanho após strip: `45.057.616` bytes (~43 MiB)
- SHA-256: `7ab1d05990395abc6fc026e3ab09c1099c14405752950bbfadcf16b7edc6e8d0`
- interpretador ELF: `/system/bin/linker64`

Ele foi copiado para o home privado do Termux no emulador e executado como usuário do Termux (`u0_a174`):

```text
craft-anything-cli 0.7.0
exit=0
```

O `doctor` respondeu `healthy=true`. O autoteste interno informou:

```text
MCP server answered (protocol 2025-06-18, 31 tools listed).
```

Os 31 são o conjunto visível em Clean room, não o catálogo completo.

### 3.4 Análise real de APK no Android/Termux do emulador

A CLI Android analisou o APK real `NexusAI-6.0.0-alpha25.apk` dentro do Termux do emulador, em Deep mode, com saída estruturada e evidência persistida em `.cany`.

Evidência:

- `ev_b848af9314720ccea1882d608abda2c054898d5fd86669512d1c8086b6f712b7`
- host reportado: `android-x86_64`
- confiança: `observed`
- autoridade: `original-files`

Resumo observado:

```text
com.nexusai.android (NexusAI-6.0.0-alpha25.apk, version 6.0.0-alpha25, SDK 30–36): 26 permissions, 36 components (6 exported), 1 DEX file(s), native code for arm64-v8a; signed with scheme v1, v2, v3 (cryptographically VERIFIED).
```

Também `android-classes-find` encontrou `MainActivity` com exit 0 no mesmo ambiente.

### 3.5 Análise real de biblioteca nativa ARM64 no Android/Termux do emulador

A biblioteca `lib/arm64-v8a/libdatastore_shared_counter.so`, extraída do próprio APK NEXUS, foi analisada pela CLI Android no emulador:

- `native-sections-list`: exit 0, 27 seções examinadas;
- `native-functions-list --limit 5`: exit 0;
- evidência de funções: `ev_871836300b1d2c6620062f3458cf2158dca90e07c64e3b3684ff52e38bb500f8`;
- resumo: `49 functions (showing 5)`;
- limitações corretamente reportadas: binário stripped, saltos indiretos não resolvidos e análise somente estática.

Isso é evidência forte de que os analisadores internos Rust conseguem inspecionar binários ARM64 mesmo rodando em Android x86_64. A análise é estática, então não depende de executar código ARM64.

### 3.6 MCP e descoberta dinâmica no Linux da VM

A CLI Linux x86_64 compilada localmente também foi testada:

- `commands --json`: 336 comandos no total;
- `capabilities --json`: 336 ferramentas/capacidades agregadas;
- análise real do APK NEXUS com evidência persistida;
- MCP stdio respondeu `initialize` como `craft-anything` versão `0.7.0`;
- lista inicial em Deep mode: 40 ferramentas;
- `list_toolsets` retornou 17 toolsets;
- `enable_toolset android` emitiu `notifications/tools/list_changed` e elevou a lista para 54 ferramentas visíveis;
- `android_package_show` foi executado via MCP contra o APK real e retornou evidência.

A documentação gerada `docs/tools.md` declara 315 ferramentas de engine em 17 toolsets; os 336 da CLI incluem ferramentas adicionais das camadas AI/setup/projetos/rebuild. Não é uma contradição, mas a integração deve distinguir essas camadas.

## 4. Arquitetura real do Craft Anything

### 4.1 Camadas

- L0: `evidence`, `formats`
- L1: `disasm`, `js`
- L2: `analysis`, `platform`
- L3: engines externas
- L4: engine/session/project/tool registry
- L5: AI/MCP/setup
- L6: UI egui desktop

O `ToolSpec` é o contrato central usado por UI, CLI, MCP e agente. Isso é muito compatível conceitualmente com o `ToolSpec`/catálogo universal do NEXUS.

### 4.2 MCP

O MCP upstream usa JSON-RPC 2.0 em linhas por stdio, não HTTP. Recursos importantes:

- toolsets progressivos com `list_toolsets`/`enable_toolset`;
- notificação `notifications/tools/list_changed`;
- `structuredContent` além do texto;
- resources `evidence://<id>` e `investigation://...`;
- progresso quando `_meta.progressToken` existe;
- cancelamento por `notifications/cancelled`;
- respostas grandes viram erro `over_limit` apontando para evidência persistida;
- ferramentas que executam código/alteram dispositivo retornam `consent_required` sem `--allow-run`;
- modo `--restricted` oculta ferramentas que agem na máquina e controla web/capture, mas não é confinamento completo de filesystem.

### 4.3 Evidências e projetos `.cany`

O modelo de evidências é forte e adequado ao objetivo NEXUS:

- id `ev_` derivado de SHA-256 de JSON canônico;
- `subject`, `operation`, `params`, `result`, `summary`;
- confiança `Observed/Derived/Inferred`;
- autoridade `OriginalFiles/OurRun/EarlierRecord/OutsideService/Reasoning`;
- ambiente, limitações, cobertura, locais e links;
- persistência content-addressed em `.cany/evidence/ab/<id>.json`;
- journal e unknowns separados;
- escrita atômica e verificação de hash.

Esse modelo deve ser autoridade técnica da investigação. A memória NEXUS deve guardar apenas referências/resumos compactos, não duplicar evidências grandes.

### 4.4 Clean room × Deep mode

Clean room realmente bloqueia ferramentas que leem dentro do alvo. A primeira tentativa de analisar APK sem `--deep` foi recusada com `feature_missing`/`clean_room`; a mesma análise funcionou com `--deep`.

Isso deve ser preservado no NEXUS:

- Clean room padrão;
- Deep somente para arquivos próprios/autorizados e com escolha explícita;
- nenhum modo deve ser apresentado como sandbox real.

### 4.5 Processos externos

O runner Rust de processos é bem desenhado:

- stdin fechado por padrão;
- timeout wall-clock e idle;
- stdout/stderr drenados e limitados;
- kill de process group/job object em timeout/cancel/drop;
- efeitos declarados por bitflags.

Isso é superior a simplesmente executar comandos shell sem controle. Porém, ferramentas externas continuam dependendo de binários compatíveis com o host.

## 5. Estado real das ferramentas upstream

A própria matriz upstream `docs/tool-status.md` informa:

- Native: 43 verificadas, 3 parciais, 2 corrigidas;
- Android estático: 9 verificadas, 4 não verificadas;
- adb: 2 verificadas, 23 não verificadas;
- Runtime: 5 não verificadas;
- Frida: 9 não verificadas e partes de sessão são simuladas no código;
- JADX/Apktool/JEB não verificados;
- pseudocódigo nativo ainda tem limitações de argumentos/imports.

Conclusão: o núcleo estático é real e forte, mas o NEXUS não pode anunciar Frida/runtime/adb/JADX como completos só porque existem no catálogo.

## 6. Dependências externas e Android

### 6.1 Ferramentas Java

JADX, Apktool e Vineflower são Java/JAR. O campo `installable_here` em `capabilities` pode ser verdadeiro porque existe download pinado, mas isso não significa execução Android garantida:

- o download pode ser apenas um JAR descompactável;
- Java não estava instalado no Termux do emulador;
- Ghidra exige JDK moderno e componentes nativos específicos de plataforma;
- os pins de JDK são Linux/macOS/Windows convencionais, não Android/Bionic.

Portanto, análise profunda com JADX/Apktool/Ghidra deve iniciar como remota/desktop. Em Termux, só deve ser oferecida depois de prova real com Java/Termux no aparelho.

### 6.2 adb/platform-tools

O pin Linux do Google platform-tools é para Linux convencional e não é compatível automaticamente com Android ARM64/Bionic. Em Termux, o caminho realista seria pacote `android-tools` do Termux ou adb remoto/wireless devidamente autorizado. Não foi validado nesta auditoria.

### 6.3 Chromium/browser

Não há Chromium desktop nativo compatível garantido no Android/Termux. O NEXUS já possui WebView isolado para DOM/leitura web simples. Captura visual avançada/comparação do Craft deve começar remota.

### 6.4 Frida/runtime

Frida/runtime em Android sem root são altamente dependentes de app debuggable, arquitetura, SELinux e permissões. Upstream mesmo marca como não verificado. Não deve entrar no núcleo inicial.

## 7. Arquitetura NEXUS auditada e pontos de integração

### 7.1 Recursos NEXUS já fortes e reutilizáveis

- `ToolSelection`/`search_tools`: seleção dinâmica por tarefa e carregamento sob demanda;
- `UniversalToolCatalog`: metadados de ambiente, risco, permissões, dependências e política;
- `RuntimeModule`: Android honesto como não-shell, Termux, SSH, Docker controlado, GitHub Actions;
- `RemoteSshModule`: confiança de host, execução, SCP, batch e worker persistente;
- `BackgroundTaskStore`/`BackgroundTaskModule`: fila durável, checkpoints, prioridades, dependências, recuperação;
- `WorkflowExecutor`: execução determinística, checkpoints por assinatura e recuperação sem repetir efeitos;
- `PersistentAgentEngine`: ativação orientada a eventos sem polling de modelo ocioso;
- `ScopedMemoryStore`: memória seletiva e compactada por escopo;
- `SubagentCenter`/`SubagentOrchestrator`: até 3 subagentes supervisionados, planner/executor/auditor, orçamento de tokens por equipe;
- `ProjectWorkspaceStore`/`AdvancedFileTools`: projetos, backups, análise, edição transacional e proteção zip-slip;
- `BrowserAutomation`: WebView isolado sem cookies do Chrome;
- `PromptInjectionGuard`/`SecretRedactor`/`AuditLogStore`: sanitização, redação e auditoria;
- `SmartEnvironmentSetup`: padrão correto de probe/install/fallback remoto honesto.

### 7.2 Lacunas NEXUS específicas para engenharia reversa

1. Não existe ainda um `ReverseEngineeringCaseStore` ou projeto de investigação separado.
2. Anexos de chat aceitam texto, PDF e imagens; **APK/binário/executável/jogo não pode ser anexado como arquivo binário** hoje.
3. NEXUS possui análise ELF simples via `dev_native_so_info`/readelf, mas não análise profunda de funções/xrefs/pseudocódigo nem parser DEX/APK completo.
4. `SmartEnvironmentSetup` ainda não conhece Craft/Rust/NDX nem a distribuição de um CLI Android.
5. Não há Reverse Engineering Studio.
6. Não há fluxo Study → Build → Check → Refine → Ready integrado ao NEXUS Code.
7. A memória NEXUS é genérica; ainda não mapeia `confidence/authority/limitations` do Craft.

## 8. Incompatibilidades críticas de MCP

Esta é a maior lacuna arquitetural encontrada.

### 8.1 Transporte

- Craft MCP: stdio newline-delimited JSON-RPC.
- NEXUS MCP: Streamable HTTP ou legacy SSE somente.
- Termux bridge NEXUS: executa comandos e gerencia processos, mas não mantém stdin/stdout interativo persistente.

Logo, não existe plug direto hoje.

### 8.2 Toolsets progressivos × cache/cap NEXUS

- Craft inicia em Deep mode com 40 ferramentas visíveis.
- Após `enable_toolset android`, sobem para 54.
- NEXUS limita `MAX_TOOLS_PER_SERVER = 40`.
- NEXUS cacheia `tools/list` por até 10 minutos.
- NEXUS não processa `notifications/tools/list_changed` como invalidação de cache.
- Mesmo que o transporte fosse resolvido, ferramentas Android poderiam ficar fora do corte inicial ou stale.

Portanto o MCP genérico atual do NEXUS não é suficiente para o modelo progressivo do Craft.

### 8.3 Cancelamento/progresso

- Craft espera `notifications/cancelled` para cancelamento MCP explícito.
- NEXUS cancela a chamada HTTP localmente, mas não envia notificação MCP de cancelamento.
- Abortar HTTP não garante matar processos de análise no servidor.
- Progresso MCP do Craft não é incorporado à UI/fila NEXUS.

### 8.4 Orçamento de resposta

- Craft usa orçamento padrão de até 8 MiB por resposta.
- NEXUS lê no máximo 2 MiB por resposta MCP e expõe no máximo ~20 mil caracteres ao modelo.
- Craft pode reduzir resposta para clientes pequenos, mas `NexusAI` não é reconhecido como cliente com orçamento especial.
- A integração precisa configurar orçamento pequeno e usar evidências/paginação desde o início.

### 8.5 Consentimento/risco

O modelo `Effects`/`consent_required` do Craft não é automaticamente o `RiskCategory` do NEXUS. A bridge deve mapear:

- execução de código estrangeiro/dispositivo → confirmação NEXUS sempre;
- escrita filesystem/projeto → confirmação conforme escopo;
- análise estática read-only → normalmente sem confirmação depois que o arquivo/modo Deep foi autorizado;
- transferência para servidor remoto → confirmação explícita de privacidade.

### 8.6 Confinamento de filesystem

O Craft MCP atual aceita caminhos absolutos e não implementa os flags `--automation-read-root`/`--automation-write-root` mencionados no AGENTS upstream como requisito. O modo `--restricted` reduz ações na máquina/web, mas não é confinamento de leitura de arquivos.

Consequência: o NEXUS não deve repassar caminhos arbitrários ao Craft. A bridge deve copiar o alvo para uma pasta controlada de caso e passar somente caminhos dentro dela. Saída/evidências também devem ficar nessa pasta.

## 9. Matriz inicial de compatibilidade

| Capacidade | Nativo embutido no Android | Termux local | Computador/servidor remoto | Estado real |
|---|---|---|---|---|
| CLI Craft completa | Não implementado no APK; possível via JNI/Rust futuro | **Provado em Android x86_64 emulator; ARM64 compilado mas físico pendente** | **Provado em Linux x86_64** | Integração NEXUS ainda ausente |
| Análise estática de APK/manifest/assinatura/componentes | Viável tecnicamente por crates Rust, não implementado | **Provado no emulador** | **Provado na VM** | Melhor candidato ao núcleo inicial |
| DEX/classes/métodos básicos | Viável, não implementado | **Provado parcialmente com `android-classes-find`** | Provável/verificado upstream | JADX completo depende de Java |
| Bibliotecas `.so` ARM64 ELF/funções/strings | Viável, não implementado | **Provado no emulador analisando ARM64** | Provável/verificado upstream | Núcleo inicial forte |
| Comparação de arquivos/versões | Viável, não implementado | Provável, ainda não testado | Provável | Precisa teste dedicado |
| JADX/Apktool/Vineflower | Não embutir Java completo inicialmente | Incerto; Java/Termux e compatibilidade não provados | **Recomendado** | Não declarar funcional antes de teste |
| Ghidra | Não recomendado | Não recomendado/não presumir | **Recomendado** | Ferramenta pesada/desktop |
| adb/dispositivo | Não aplicável dentro do APK inicialmente | Parcial/incerto; precisa `android-tools` Termux e autorização | Recomendado para server/desktop | 23/24 ferramentas upstream ainda não verificadas |
| Web DOM simples | **NEXUS WebView isolado já existe** | Não precisa Craft | Craft Chromium remoto para casos avançados | Evitar duplicação |
| Captura visual/comparação web Craft | Não implementado | Sem Chromium confiável inicialmente | Recomendado | Integração posterior |
| Unity/Unreal/Godot archives/assets | Possível em parsers Rust, não implementado | Provável para estático leve; precisa prova | Recomendado para extração pesada | Não prometer reconstrução profunda de lógica |
| Runtime/Frida/instrumentação | Não inicial | Alto risco/incerto | Parcial/upstream não verificado | Fora do núcleo inicial |
| MCP progressivo completo | Não existe | Requer bridge/adapter | Requer adapter/túnel | Maior lacuna arquitetural |
| Evidências `.cany` | Possível via CLI/JNI | **Provado no emulador** | Provado na VM | Deve virar autoridade técnica |
| Jobs longos/cancelamento/checkpoint | NEXUS forte, mas ainda não ligado ao Craft | CLI one-shot curto inicialmente; MCP precisa adapter | SSH worker forte | Integração necessária |
| Agentes externos Claude/Codex/Gemini/etc. | Não embutir | Não priorizar | Opcional quando já autenticado | Não substituir agente NEXUS |
| Rebuild completo Study→Build→Check→Refine | Não implementado | Limitado/pesado | Viável com agente externo/NEXUS Code | Fase posterior |

## 10. Sobreposições e o que não duplicar

- NEXUS `dev_native_so_info` é útil como fallback simples, mas não deve competir com análise Craft. Quando Craft estiver disponível, ele deve ser a fonte principal para ELF/funções/xrefs.
- NEXUS WebView deve continuar sendo a rota local para DOM/leitura simples. Craft/Chromium remoto só quando houver necessidade visual/comparativa avançada.
- NEXUS já tem provedores/modelos e memória. Não usar o keychain fallback do Craft nem duplicar gerenciamento de chaves.
- NEXUS Code deve continuar sendo o executor de modificação de projetos. O `rebuild` Craft pode ser referência/arquitetura ou backend remoto opcional, não substituição imediata.
- Não copiar o repositório Craft inteiro para dentro do NEXUS. Reusar por dependência pinned, artefato versionado ou bridge.

## 11. Arquitetura recomendada

Criar um subsistema próprio do NEXUS, sem duplicar módulos existentes:

```text
ReverseEngineeringModule / CraftBridge
├── ReverseEngineeringCaseStore
│   └── casos, alvos, modo Clean/Deep, caminho .cany, evidências resumidas
├── CraftSurfaceSelector
│   ├── native_embedded (futuro JNI/WASM subset)
│   ├── termux_local
│   └── remote_ssh/worker
├── CraftBinaryManager
│   ├── probe, instalação assistida, hash, versão, rollback
├── CraftCliRunner
│   └── comandos one-shot curtos e parse JSON
├── CraftMcpAdapter (fase posterior)
│   ├── stdio interativo ou proxy loopback autenticado
│   ├── toolsets progressivos, cancelamento, progresso
├── CraftToolRouter
│   ├── whitelist inicial, toolsets por tipo de alvo, orçamento de tokens
├── CraftEvidenceMapper
│   ├── evidence id, confidence, authority, limitations -> memória/UI
└── ReverseEngineeringSecurityPolicy
    ├── workspace confinado, validação de paths, consentimento Deep/remoto
```

A primeira integração não deve expor 336 ferramentas ao modelo. Deve expor poucas ferramentas NEXUS de alto nível, por exemplo:

- `re_status`;
- `re_setup_check`;
- `re_case_open`;
- `re_analyze_target`;
- `re_tool_call` restrito por allowlist/toolset;
- `re_evidence_show`;
- `re_compare_targets`;
- `re_cancel`;
- `re_export_report`.

A seleção semântica do NEXUS deve ativar essas ferramentas apenas quando a tarefa mencionar APK, binário, engenharia reversa, jogo, DEX, `.so`, comparação etc.

## 12. Estratégia de implementação sustentável

### Fase imediata recomendada: bridge CLI controlada

1. Gerar binário Android `aarch64-linux-android` em CI a partir de commit/tag pinado.
2. Publicar artefato versionado com SHA-256 e metadados, separado do APK principal.
3. Setup NEXUS baixa/copia o binário para área controlada acessível ao Termux ou instrui instalação manual assistida.
4. Copiar alvo para `files/re_cases/<case-id>/input/`.
5. Criar projeto `.cany` em `files/re_cases/<case-id>/craft.cany` ou equivalente acessível.
6. Rodar inicialmente apenas comandos read-only curtos:
   - `capabilities`;
   - `doctor`;
   - `core-target-triage`;
   - `android-package-show`;
   - `android-components-list`;
   - `android-classes-find`;
   - `native-sections-list`;
   - `native-functions-list`;
   - `native-strings-find`;
   - `core-archives-compare`;
   - `core-evidence-export`.
7. Persistir somente resumo, IDs, limitações e caminho da evidência no NEXUS; manter `.cany` como fonte completa.

Isso evita resolver MCP interativo antes de entregar valor real.

### Fase seguinte: distribuição e setup simples

- Assistente detecta arquitetura, Termux, espaço, arquivos, rede e servidor remoto.
- Mostra claramente quando o binário oficial Linux não serve.
- Verifica hash antes de executar.
- Nunca instala nem executa sem confirmação.
- Mantém rollback da versão anterior.

### Fase MCP completa

Duas alternativas técnicas:

1. **Preferida:** estender o bridge Termux com sessões interativas autenticadas de stdin/stdout e implementar transporte stdio MCP no NEXUS.
2. **Alternativa:** proxy loopback stdio↔HTTP em Termux/remoto, com token aleatório, bind loopback, workspace restrito, sem `--allow-run` por padrão.

Em ambas, o cliente NEXUS precisa:

- invalidar cache em `notifications/tools/list_changed`;
- entender toolsets progressivos;
- enviar `notifications/cancelled`;
- consumir progresso;
- configurar orçamento de resposta pequeno;
- usar resources/evidence refs;
- mapear consent/risco.

### Fase nativa embutida

Depois da bridge estável, avaliar embutir somente crates leves L0–L2 (`formats`, `disasm`, `analysis`) por JNI/Rust, não a CLI inteira. Isso pode reduzir dependência de Termux para análise estática básica, mas aumenta complexidade de build/APK e não deve atrasar o núcleo.

### Fase remota

Usar o sistema SSH/worker já validado do NEXUS para:

- Ghidra;
- JADX/Apktool completos;
- Chromium visual;
- comparações pesadas;
- reconstrução com agentes externos;
- jobs que precisam continuar com telefone desligado.

Transferência de arquivo sensível para remoto deve ter confirmação explícita de privacidade.

## 13. Segurança e licenças

- Craft é MIT/Apache-2.0; manter `NOTICE`, `ATTRIBUTION.md` e bundle de terceiros quando redistribuir binário/código.
- Política upstream evita copyleft linkado; programas externos apenas executados podem ter licenças próprias.
- Não ler/copiar código GPL/LGPL/AGPL para dentro do NEXUS.
- Não armazenar chaves de IA no fallback do Craft; Android não tem keychain upstream, então cairia em arquivo 0600. O NEXUS Keystore continua sendo a autoridade.
- Todo output de análise é não confiável e deve continuar passando por `PromptInjectionGuard`/`SecretRedactor`.
- Deep mode exige consentimento informado e registro de auditoria.
- Clean room e Deep não são sandbox real.
- Arquivos compactados devem respeitar limites de tamanho e proteção contra zip-slip/path traversal. Craft e NEXUS têm controles parciais; a bridge deve impor workspace e limites antes de extrair.

## 14. Limitações desta auditoria

Não foi validado ainda:

- execução do binário ARM64 em Galaxy A54 físico;
- instalação/execução de Java/JADX/Apktool/Ghidra no Termux;
- ferramentas adb no Android/Termux;
- Frida/runtime/instrumentação;
- comparação de duas versões end-to-end;
- MCP interativo completo no Android além do autoteste upstream;
- desempenho/memória em APK grande ou binário grande;
- integração real com chat/provedores NEXUS;
- reconstrução Study→Build→Check→Refine;
- interface Reverse Engineering Studio;
- empacotamento/release do binário Craft Android de forma reproduzível.

## 15. Decisão técnica recomendada

A integração é viável e vale implementar, mas **não deve começar por JNI nem por MCP genérico**. A rota mais curta e honesta é:

1. bridge CLI controlada pelo NEXUS;
2. binário Android/NDK pinado, assinado/hash verificado;
3. análise estática inicial de APK/ELF/arquivos em Termux;
4. remoto para ferramentas pesadas;
5. depois MCP progressivo completo e, só se ainda fizer sentido, subset nativo JNI.

Essa ordem entrega capacidade real cedo, preserva segurança, evita simular MCP e não exige servidor para recursos que já foram provados localmente.
