# Validação NEXUS 6.0 alpha25

Data UTC: 2026-12-10T07:09:10Z
Commit de validação: `1692fe52ff7996f6803a6b73497187190cde0c51` antes deste documento

## Escopo validado

A alpha25 fecha uma lacuna de integridade na criação/importação de projetos:

- `ProjectWorkspaceStore.createOrImport` agora rejeita um segundo workspace para o mesmo diretório canônico dentro do próprio mutex do armazenamento, antes de criar diretório/registro; a proteção não depende mais apenas da prevenção visual da interface;
- corridas entre UI/agente e aliases de caminho resolvidos por canonicalização são cobertos por testes unitários;
- a interface desativa os botões de salvar/scaffold durante a operação e traduz `ProjectAlreadyExistsException` sem crash;
- a validação live inicial encontrou um comportamento real de toque duplo: depois da limpeza do formulário, um segundo toque atrasado podia criar um projeto involuntário `NewProject`. Isso foi corrigido exigindo nome explícito do projeto antes de criar/importar/scaffold; toque duplo não pode mais criar um projeto sem nome;
- foi adicionado `docs/PHYSICAL_VALIDATION_GALAXY_A54.md`, checklist objetivo das validações que dependem do aparelho físico/credenciais reais antes da versão estável.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.639 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.639 testes, 0 falhas, 0 erros, 1 skipped |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=45`, `versionName=6.0.0-alpha25` |
| Atualização no emulador API 30 | 6.0.0-alpha24 (`versionCode=44`) → 6.0.0-alpha25 (`versionCode=45`) instalada in-place com o APK final, preservando `firstInstallTime=2026-12-09 23:34:46`; `lastUpdateTime=2026-12-10 07:06:54` |

## Validação live no emulador

Ambiente: emulador Android API 30 x86_64, APK lite final assinado, registro de projetos do emulador controlado/esvaziado apenas para o teste.

Fluxo executado com automação adb/uiautomator no APK final:

1. abertura da Central e da aba Projetos;
2. preenchimento do nome `alpha25simple` mantendo o diretório padrão;
3. toque duplo deliberado em `Criar / Importar`;
4. verificação externa de `projects.json`: exatamente um registro persistido e nenhum `NewProject` involuntário;
5. segunda tentativa deliberada de importar o mesmo projeto: mensagem `Este diretório já está importado como 'alpha25simple'` exibida e nenhum segundo registro persistido;
6. confirmação de remoção exibida com `Remover projeto do NEXUS?` e aviso de que arquivos físicos não são apagados;
7. remoção confirmada removeu o registro do NEXUS e preservou `/storage/emulated/0/NexusAIProjects/alpha25simple` no armazenamento.

Marcador final observado: `PROJECT_ATOMIC_ALPHA25_VALIDATION_PASS`.

Captura de tela final: `/tmp/nexus-a25-project-atomic.png`, SHA-256 `8f76affe7e94263538c07fb0828bec64ab30a3d3033c5ad31eef1339b0ef8f47`.

## Artefatos finais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha25.apk` | 6.813.362 bytes | `955e8914b6abb87580404b9de25667e3faea214927d0f1b05ea17e0de91ed219` |
| `NexusAI-6.0.0-alpha25-full.apk` | 19.280.759 bytes | `859df48ba984f4c26c04eea67c6b1390da9ffc8e53b904ac33612115e23619c5` |

## Limitações

- a validação live foi feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- a proteção de duplicidade usa canonicalização de caminho; sistemas de arquivos com semântica especial de case/overlay fora do ambiente testado ainda dependem de validação física;
- esta alpha corrige integridade de projetos; não validou novamente provedores de IA, GitHub, MCP, Termux, SSH, Docker ou NEXUS Code além da suíte automatizada existente;
- validações com credenciais reais de provedores/GitHub e dispositivo físico continuam pendentes e agora estão objetivadas em `docs/PHYSICAL_VALIDATION_GALAXY_A54.md`.
