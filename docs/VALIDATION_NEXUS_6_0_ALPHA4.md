# Validação NEXUS 6.0.0-alpha4

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `cd7aad3`; documentação posterior não altera bytecode.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.530 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.530 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=24`, `versionName=6.0.0-alpha4` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha3 (`versionCode=23`) → 6.0.0-alpha4 (`versionCode=24`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 06:28:34` |
| Interface no emulador | app abriu sem crash; tela inicial permaneceu em português, incluindo “O que posso fazer por você?” e sugestões traduzidas |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha4.apk` | `2c5582f60dacc2e0b0160c34025f525f36b3a3a4de86f8d43bc279964a9fa5db` | 6.615.747 bytes |
| `NexusAI-6.0.0-alpha4-full.apk` | `c85344e0a1b7f58421a51bcf935ef0957bdfe72f7e08eef2c50bd32ba1c1c717` | 19.063.152 bytes |

## Cobertura funcional adicional desta etapa

- `github_pr` cobre listagem, visualização, atualização e check-runs por SHA/PR usando endpoints oficiais.
- `github_commit_files` cobre remoções atômicas pela Git Data API; testes verificam `"sha":null`, confirmação DELETE antes de qualquer requisição e listagem completa dos caminhos removidos na confirmação.
- Modos Git explícitos `100644`, `100755` e `120000` foram testados, inclusive executáveis e symlinks.
- Branches GitHub foram testados com criação idempotente no mesmo SHA, bloqueio de divergência, exclusão confirmada e branch padrão real do repositório.
- Referências Git com `#` são percent-encoded por segmento sem destruir a hierarquia `/`; teste cobre `release#1`.
- Nomes de arquivo Git com espaços significativos no início/fim são preservados; teste distingue `/ latest`, `latest` e `doc.txt ` na mesma operação.
- `workflow_dispatch` aceita apenas inputs escalares JSON; testes cobrem inputs enviados no corpo oficial.
- O parser do runtime GitHub Actions preserva espaços consecutivos dentro de valores JSON, aceita JSON delimitado por aspas externas e usa o branch padrão quando inputs são passados sem ref explícita.
- Leituras truncadas de arquivos/PRs carregam marcador explícito de truncamento.

## Não validado por limitação de ambiente/credenciais

- Fluxo GitHub ponta a ponta com conta real: selecionar repositório, inspecionar árvore, criar branch, commit multiarquivo, Actions, PR e checks em um repositório de produção.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- GitHub Actions real com `workflow_dispatch`, artifact e cancelamento em repositório do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- Termux real, MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Conversão arquivo↔symlink em repositório real e validação semântica do destino de symlinks.
- Creative Studio/social/APIs com custo ou cotas reais.

## Interpretação

A alpha4 é instalável e atualiza a alpha3 sem desinstalar no emulador. Ela endurece o fluxo Git/GitHub e a execução de GitHub Actions, mas continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
