# Validação NEXUS 6.0.0-alpha3

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `59f8efd`; documentação posterior não altera bytecode.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.522 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.522 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintVitalFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Atualização in-place no emulador API 30 | 6.0.0-alpha2 (`versionCode=22`) → 6.0.0-alpha3 (`versionCode=23`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 05:46:30` |
| Interface no emulador | app abriu sem crash; tela inicial permaneceu em português no idioma já selecionado |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha3.apk` | `b5b8618d018eed570f9c0f8a2ece4feabd019657b9761eb00127e80068125d58` | 6.715.058 bytes |
| `NexusAI-6.0.0-alpha3-full.apk` | `5b6e61e25b5bd3ef0d0220b80fdd0883fb76d1490cb913d0978b0927f667f537` | 19.166.071 bytes |

## Cobertura funcional adicional desta etapa

- `github_list_files` usa a Git Tree API oficial e cobre resolução de branch com `/` e filtragem por `path_prefix` antes do limite de saída.
- `github_commit_files` cria um único commit atômico pela Git Data API; testes cobrem ordem blob→tree→commit→ref, modo executável `100755`, symlink `120000` e fallback por árvores de diretório quando a árvore recursiva é truncada.
- A Central GitHub expõe ação real para iniciar o agente em um repositório selecionado; a instrução exige inspeção/plano antes de branch, commit ou PR.
- `nexus_code_git` foi testado em repositório Git real: criação de branch, commit apenas de `a.txt,b.txt`, working tree limpo, restore destrutivo confirmado e rejeição de wildcard.
- `lock_paths` de shell foi testado com conflito de outro owner e preservação de lock explícita do mesmo owner.

## Não validado por limitação de ambiente/credenciais

- Fluxo GitHub ponta a ponta com conta real: selecionar repositório, inspecionar árvore, criar branch, commit multiarquivo, Actions e PR.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- GitHub Actions real com `workflow_dispatch`, artifact e cancelamento em repositório do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- Termux real, MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Creative Studio/social/APIs com custo ou cotas reais.

## Interpretação

A alpha3 é instalável e atualiza a alpha2 sem desinstalar no emulador. Ela fecha lacunas importantes do fluxo Git/GitHub e da coordenação multiagente, mas continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
