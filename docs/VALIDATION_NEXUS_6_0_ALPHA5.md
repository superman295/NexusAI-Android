# Validação NEXUS 6.0.0-alpha5

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit validado: `4460a49e73a3fc0ce42054b1a73edc962f661f57`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.540 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.540 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=25`, `versionName=6.0.0-alpha5` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha4 (`versionCode=24`) → 6.0.0-alpha5 (`versionCode=25`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 07:33:02` |
| Interface no emulador | app abriu sem crash fatal; processo ficou ativo e a interface inicial permaneceu em português |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha5.apk` | `77ac5a95c861f0afd5bbe879d25d36ddeee8d5647c3c24a35a13719bb3d4c431` | 6.615.747 bytes |
| `NexusAI-6.0.0-alpha5-full.apk` | `025a1d6968673a8b207323d7634873ddb861889eba8021ce0131ace609d0ffcc` | 19.079.536 bytes |

## Cobertura funcional adicional desta etapa

- `github_actions_run` despacha `workflow_dispatch` com confirmação explícita de consumo de runner, localiza a run mais recente do workflow/branch criada após o dispatch, aguarda conclusão/timeout e retorna status, conclusão, URL, jobs e artifacts.
- `github_actions_wait` acompanha uma run existente por `run_id`; timeout local é reportado como espera interrompida, não como falha remota nem cancelamento implícito.
- Testes MockWebServer cobrem endpoint específico de runs por workflow com encoding de arquivo/branch, parsing de `created_at`, dispatch, run concluída, jobs e artifacts.
- O parser/runtime GitHub Actions cobre `run ... wait=120`, `wait=45` sem ref, JSON com espaços consecutivos e chamada `wait owner/repo run_id timeout`.
- O limite inicial multiagente agora é testado como 3 ativos totais e o paralelismo padrão do `SubagentCenter` é 3.
- Prompts de subagentes incluem instruções efetivas de papel; teste verifica que auditor recebe a instrução de verificação independente.
- `subagent_start`/`subagent_delegate_team` aceitam escopo opcional de escrita apenas para executor/coder/implementer. Testes cobrem rejeição de papel errado, diretório/raiz ampla, caminho fora do escopo e grupo de arquivos desativado.
- Teste de integração do módulo prova que um executor consegue escrever o arquivo exato aprovado enquanto caminho fora do escopo é rejeitado; teste de equipe prova que apenas executor recebe as ferramentas de escrita, enquanto planner/auditor permanecem somente leitura.
- `SubagentWriteExecutor` é testado com backup, conteúdo fora da auditoria, edição única, rejeição de diretório e conflito de lock semântico de outro dono.

## Limitações honestas da faixa de escrita do executor

- O escopo é limitado a arquivos exatos aprovados; não há shell, segredos, mensagens nem controle do dispositivo.
- Múltiplas escritas não formam uma transação única local. Cada arquivo recebe backup próprio; o agente principal deve inspecionar diff/resultado e executar verificação.
- Executor não roda build/test independentemente. Isso permanece supervisionado pelo agente principal para evitar execução de comandos não aprovados.
- Locks semânticos coordenam escritores compatíveis, mas não impedem processos externos ou comandos shell arbitrários de tocar os mesmos arquivos.

## Não validado por limitação de ambiente/credenciais

- Fluxo GitHub ponta a ponta com conta real: selecionar repositório, inspecionar árvore, criar branch, commit multiarquivo, Actions com `workflow_dispatch`, artifact, PR e checks em repositório de produção.
- Simultâneos dispatches manuais do mesmo workflow/branch: a correlação da run criada após dispatch permanece uma heurística documentada porque a API oficial não retorna `run_id` no dispatch.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- Termux real, MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Validação física de escrita de executor em projeto real no Galaxy A54; aqui ela foi validada por testes de unidade/integração JVM e instalação no emulador.

## Interpretação

A alpha5 é instalável e atualiza a alpha4 sem desinstalar no emulador. Ela torna a espera de GitHub Actions operacional e corrige o núcleo multiagente para três papéis reais, incluindo uma faixa de escrita de executor aprovada, confinada, auditada e recuperável. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
