# Validação NEXUS 6.0.0-alpha7

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código/documentação de release validado: `33458f5e863b58e263cba28f83bac33cdbc3f9f4`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.554 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.554 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=27`, `versionName=6.0.0-alpha7` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha6 (`versionCode=26`) → 6.0.0-alpha7 (`versionCode=27`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 11:30:13` |
| Interface no emulador | app abriu sem crash fatal; processo ficou ativo e a tela inicial permaneceu em português |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha7.apk` | `2db72f500111bb61e022a181059d10de1b72c92b6596004e46327a8093d3d3e2` | 6.648.515 bytes |
| `NexusAI-6.0.0-alpha7-full.apk` | `70030d708980ecaf3e5165f98472c764b56d4cf13f23b3e0d7917547c566d2cf` | 19.095.916 bytes |

## Cobertura funcional adicional desta etapa

- `subagent_multi_edit` aplica múltiplas substituições exatas em arquivos exatos aprovados pelo usuário usando `AdvancedFileTools.multiEdit`: todas as edições são validadas antes da escrita e snapshots anteriores são restaurados se qualquer edição falhar.
- `SubagentWriteExecutorTest` cobre rollback transacional entre dois arquivos, sucesso posterior e liberação dos locks semânticos.
- `SubagentModuleWriteTest` cobre exposição da ferramenta ao executor, rejeição de arquivo fora do escopo aprovado sem alterar arquivos válidos e aplicação bem-sucedida dentro do escopo.
- Locks semânticos são adquiridos em ordem estável para todos os arquivos da transação e liberados em ordem reversa mesmo em erro.
- A auditoria registra proprietário, quantidade de arquivos/operações e resultado truncado, sem incluir conteúdo antigo/novo dos arquivos.
- Executor/coder continua sem shell, segredos, rede direta, mensagens ou controle do dispositivo; escritas continuam limitadas a 12 operações e exigem aprovação estrita do escopo exato.
- Endurecimento pós-revisão validado por testes: trechos whitespace-only podem ser substituídos; falha de validação não regrava arquivos antes de qualquer escrita; expansão excessiva é rejeitada antes de alocar o texto final; `oldText` vazio não trava a contagem de ocorrências; arquivos com UTF-8 inválido são rejeitados sem reescrita lossy em mutações, enquanto comparação/validação somente leitura continuam retornando resultado.

## Não validado por limitação de ambiente/credenciais

- Termux real/ponte localhost autenticada no aparelho físico.
- Fluxo GitHub ponta a ponta com conta real: repositório, branch, commit multiarquivo, Actions, artifact, PR e checks.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Devin/cloud agents/containers externos continuam sem integração real porque não há API/credencial configurada no aplicativo.

## Interpretação

A alpha7 é instalável e atualiza a alpha6 sem desinstalar no emulador. Ela reduz uma limitação real da colaboração multiagente: alterações dependentes em múltiplos arquivos agora podem ser feitas pelo executor em uma transação com backup único e rollback, sem ampliar seu perímetro de permissões. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
