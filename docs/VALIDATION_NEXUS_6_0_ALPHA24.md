# Validação NEXUS 6.0 alpha24

Data UTC: 2026-12-10T06:18:01Z
Commit de validação: `d1c10103fb773ede749470ea302093682262bbe4` antes deste documento

## Escopo validado

A alpha24 simplifica a interface de acompanhamento para português claro, continuando a reestruturação orientada a usuário iniciante:

- a aba Painel de trabalho passa a explicar que serve para acompanhar projetos, continuar no chat e salvar pontos de recuperação;
- contagens técnicas `projects`, `activeJobs`, `workflows` e `subagents` viraram rótulos compreensíveis: projetos, tarefas em andamento, automações ativas e agentes trabalhando;
- estados conhecidos de tarefas/automação recebem tradução (`em execução`, `aguardando internet`, `aguardando desbloqueio`, `concluída`, `falhou`, `cancelada`);
- `workspace`, `checkpoint`, `job` e `workflow` foram substituídos nos textos principais por projeto/acompanhamento, ponto de recuperação, tarefa e automação;
- o tipo `CUSTOM` de projeto aparece como `Tipo ainda não identificado` em vez de enum técnico;
- o botão de checkpoint virou `Salvar ponto de recuperação`;
- a confirmação de remoção de projeto usa linguagem mais direta e mantém o aviso de que arquivos físicos não são apagados;
- ações rápidas iniciais passaram a evitar jargão em automação, ambiente de execução e recuperação.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.636 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.636 testes, 0 falhas, 0 erros, 1 skipped |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=44`, `versionName=6.0.0-alpha24` |
| Atualização no emulador API 30 | 6.0.0-alpha23 (`versionCode=43`) → 6.0.0-alpha24 (`versionCode=44`) instalada in-place com o APK final, preservando `firstInstallTime=2026-12-09 23:34:46`; `lastUpdateTime=2026-12-10 06:16:50` |

## Validação live no emulador

Ambiente: emulador Android API 30 x86_64, APK lite final assinado, registro de projetos do emulador controlado/esvaziado apenas para o teste.

Fluxo executado com automação adb/uiautomator no APK final:

1. abertura da Central e verificação do texto simples `Crie automações em etapas com horários, eventos e pontos de recuperação.`;
2. criação do projeto controlado `alpha24simple`;
3. abertura do Painel de trabalho;
4. verificação do resumo em português claro: `Acompanhamento dos projetos`, `tarefas em andamento`, `automações ativas`, `agentes trabalhando`;
5. verificação do cartão do projeto com `Tipo ainda não identificado`, `Tarefas abertas`, `pontos de recuperação`, `alterações`, `Retomar no chat` e `Salvar ponto de recuperação`;
6. toque em `Salvar ponto de recuperação` e verificação de `Ponto de recuperação mais recente`/`Revisão manual do projeto`;
7. abertura da confirmação de remoção e verificação de `Remover projeto do NEXUS?`, `pontos de recuperação e histórico mantidos pelo NEXUS` e `Os arquivos do diretório não são apagados`;
8. cancelamento da remoção sem excluir o workspace de teste.

Marcador final observado: `WORKSPACE_SIMPLE_ALPHA24_VALIDATION_PASS`.

Captura de tela final: `/tmp/nexus-a24-workspace-simple.png`, SHA-256 `1a580870f979f31affc905fe82765addd7efb5e78fce37875898c97d47808db6`.

## Artefatos finais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha24.apk` | 6.813.362 bytes | `6969e52626f438a4dc2700dacf03bf14e34bdcd14f60ed6ddbae4e72dbf78425` |
| `NexusAI-6.0.0-alpha24-full.apk` | 19.280.759 bytes | `a35aaf62f13ffa5b543229a0ad4e508107e12f5eb1d9ed23ec4c01304327607d` |

## Limitações

- a validação live foi feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- esta alpha é principalmente de interface/localização; não alterou provedores, execução Termux/SSH/Docker nem NEXUS Code;
- nem todas as telas avançadas/legadas foram reescritas editorialmente; termos técnicos permanecem onde identificam ferramentas, comandos, APIs ou estados desconhecidos;
- saídas de provedores, comandos e erros externos continuam podendo aparecer em inglês;
- validações com credenciais reais de provedores/GitHub e dispositivo físico continuam pendentes.
