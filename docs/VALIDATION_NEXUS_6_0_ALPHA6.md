# Validação NEXUS 6.0.0-alpha6

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código/documentação de release validado: `eb634203a008bb31fb9d317cadd8837bea953b16`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.549 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.549 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=26`, `versionName=6.0.0-alpha6` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha5 (`versionCode=25`) → 6.0.0-alpha6 (`versionCode=26`), `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 08:59:02` |
| Interface no emulador | app abriu sem crash fatal; processo ficou ativo e a tela inicial permaneceu em português |
| Doctor no emulador | Central → verificação abriu NEXUS Doctor em português; botões de correção guiada apareceram para Termux, acessibilidade e bateria |
| Correção guiada real no emulador | o botão **Abrir configurações de acessibilidade** abriu a tela oficial Android Accessibility, contendo “NEXUS AI / Off”; nenhuma permissão foi alterada automaticamente |

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha6.apk` | `62d3a65717972a7adfffa0bc25177eb3f7cc937657331f2b0405db1e240790a0` | 6.632.131 bytes |
| `NexusAI-6.0.0-alpha6-full.apk` | `04b0114f717b84feb65c46130b4dae0ade565401a8f83b8d5fa35816f96b1780` | 19.095.920 bytes |

## Cobertura funcional adicional desta etapa

- `DoctorFixPlannerTest` cobre exposição do ID no relatório, filtragem de correções realmente aplicáveis, rejeição de correção não aplicável e falha honesta sem contexto Android.
- O relatório Doctor agora mostra `Correção guiada: <id>` quando existe uma ação segura disponível.
- `nexus_doctor_fix` exige confirmação antes de abrir a superfície oficial; a implementação não concede permissões, não instala aplicativos e não altera segurança silenciosamente.
- A aba Doctor oferece botões de correção guiada em português e informa explicitamente que o usuário precisa concluir a etapa na tela oficial.
- `RuntimeProcessModuleTest` cobre listagem/logs sem confirmação, cancelamento com categoria DELETE e não execução quando o usuário recusa.
- `runtime_processes`, `runtime_logs` e `runtime_cancel` expõem somente processos reais conhecidos pela ponte localhost autenticada do Termux.
- Processos ssh/scp são filtrados por comandos de transporte iniciados com `ssh`/`scp` e pelo alvo `usuário@host` configurado antes de inspeção/cancelamento; processos remotos destacados não são inventados.
- O painel de recursos agora contém o grupo Colaboração multiagente; teste cobre bloqueio de `subagent_delegate_team` e `subagent_write_file` quando `agents` está desativado.
- Endurecimento pós-revisão validado por testes: escopo de escrita de executor usa gate estrito de aprovação mesmo com confirmações configuráveis desligadas; argumentos obrigatórios omitidos são rejeitados sem alterar arquivos; execuções GitHub Actions são correlacionadas somente por `event=workflow_dispatch`.

## Não validado por limitação de ambiente/credenciais

- Termux real/ponte localhost autenticada: o emulador não tinha Termux instalado, então listagem/logs/cancelamento de processos foram validados por testes unitários e pela implementação contra a ponte existente, não por um processo Termux live.
- Fluxo GitHub ponta a ponta com conta real: repositório, branch, commit multiarquivo, Actions, artifact, PR e checks.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Devin/cloud agents/containers externos continuam sem integração real porque não há API/credencial configurada no aplicativo.

## Interpretação

A alpha6 é instalável e atualiza a alpha5 sem desinstalar no emulador. Ela fecha uma lacuna real do NEXUS Doctor — ações de recuperação antes apenas descritas agora abrem superfícies oficiais com autorização explícita — e amplia o runtime universal com gerenciamento real de processos quando a ponte Termux existe. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
