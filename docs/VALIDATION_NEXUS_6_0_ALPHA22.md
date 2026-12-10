# Validação — NEXUS 6.0.0-alpha22

Data: 2026-12-10. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit validado antes deste documento de evidência: `8c6f681` (`Preparar release 6.0.0-alpha22`).

## Escopo validado

A alpha22 transforma a aba Projetos em uma superfície operacional real do NEXUS Code, sem depender de uma rodada de modelo apenas para abrir, inspecionar, testar ou compilar um workspace já gerenciado:

- `Analisar agora` executa `nexus_code_open` pelo módulo real NEXUS Code e mostra estrutura, linguagens, comandos inferidos e índice;
- `Status + diff` executa `nexus_code_status` e `nexus_code_diff` reais;
- `Testar` e `Compilar` só executam depois de um diálogo em português mostrar projeto, diretório e comando exato;
- o comando confirmado é revalidado no momento da execução (`expected_command`), evitando executar uma configuração que tenha mudado depois da revisão;
- comandos Git do NEXUS Code passam `safe.directory` somente para a raiz exata do projeto, necessário em workspaces Git no armazenamento compartilhado Android/Termux sem alterar configuração global do usuário;
- os botões do projeto passaram a quebrar linha (`FlowRow`) em vez de esconder `Compilar`/`Remover` em rolagem horizontal;
- lacuna real encontrada na primeira validação live foi corrigida: o modo operacional `AUTO` agora é resolvido antes da política de recursos nas ações diretas.

## Resultados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.629 testes, 0 falhas, 0 erros, 1 skipped** (250 arquivos XML) |
| `testFullDebugUnitTest` | **1.629 testes, 0 falhas, 0 erros, 1 skipped** (250 arquivos XML) |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=42`, `versionName=6.0.0-alpha22` |
| Atualização no emulador API 30 | 6.0.0-alpha21 (`versionCode=41`) → 6.0.0-alpha22 (`versionCode=42`) instalada in-place com o APK final, preservando `firstInstallTime=2026-12-09 23:34:46`; `lastUpdateTime=2026-12-10 04:46:26` |
| Importação live de projeto | projeto Python real `fixturea22` importado de `/storage/emulated/0/NexusAIProjects/nexus-code-fixture` e identificado como `PYTHON` |
| `Analisar agora` live | saída real continha `NEXUS Code workspace`, `type: PYTHON` e `test command: pytest` |
| `Status + diff` live | saída real continha `## git status`, `## combined diff` e a alteração `workspace-change-for-diff`; nenhum `safe.directory` global existia no Termux durante o teste |
| Confirmação de teste | diálogo exibiu comando `pytest` antes da execução |
| Teste live | `pytest` executado pelo Termux no diretório do projeto com `verified exit=0` e `1 passed` |
| Confirmação de compilação | diálogo exibiu comando `python3 -m py_compile ...` antes da execução |
| Compilação live | comando inferido executado pelo Termux com `verified exit=0` |
| Fluxo visual final | botões `Analisar agora`, `Status + diff`, `Testar`, `Compilar` e `Remover` visíveis sem rolagem horizontal na captura final |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache. A validação live usou o APK lite assinado final no emulador x86_64/API 30, Termux oficial `0.118.3`, Python/Git/pytest instalados no ambiente Termux de teste e um projeto Python simples com repositório Git local, arquivo alterado e teste real. O estado anterior do fixture foi limpo antes da execução final para evitar evidência duplicada.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha22.apk` | `95bfa1aa66acf86a067b3544bb754c93311141400c076d84568319bebb23d980` | 6.813.362 bytes |
| `NexusAI-6.0.0-alpha22-full.apk` | `bf7de8a42dc40d879f5b9b8f23ba59e4be2479071352eb822b471bd68bde60a8` | 19.264.375 bytes |

## Limitações honestas restantes

- As ações diretas exercitam o mesmo `NexusCodeModule` e a mesma ponte Termux usados pelo agente, mas não substituem uma validação end-to-end com um provedor de IA real decidindo chamar essas ferramentas durante uma conversa.
- O fixture é um projeto Python pequeno; ele não prova builds Android/Gradle grandes, projetos com submódulos, monorepos ou comandos longos.
- O emulador é x86_64/API 30; a validação física no Galaxy A54 ARM64 continua pendente.
- A proteção `safe.directory` é aplicada somente à raiz exata do projeto gerenciado, mas o usuário ainda precisa tratar projetos importados como potencialmente não confiáveis.
- Saídas de Git, Python, pytest e erros do Termux permanecem em inglês por precisão técnica; os rótulos, botões e diálogos novos da interface estão em português.
- GitHub Device Flow, troca real de modelo entre dois provedores, MCP, GitHub Actions live, Devin Cloud live e validação física no Galaxy A54 continuam dependentes de credenciais/dispositivo reais.
- Esta alpha fecha uma lacuna importante de operação/validação do NEXUS Code, mas **não** é a versão final completa da plataforma 6.0.
