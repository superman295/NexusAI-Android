# Changelog — NEXUS AI

## [6.0.0-alpha32] - 2026-12-10

### Adicionado
- O ciclo de evolução operacional agora usa transições reais de avaliação/teste: versões propostas/aprovadas/suspensas podem entrar em avaliação, avançar para teste controlado, ser rejeitadas/suspensas em falha e manter aprovação como decisão separada de segurança.
- Ativação gradual de versões do harness adaptativo: orientação aprovada pode valer inicialmente apenas nos modos Adaptativo/Evolução profunda e depois ser ampliada explicitamente para todos os modos após validação.
- O Evolution Center passa a mostrar histórico persistido de snapshots e comparação honesta por linhas com a versão anterior do harness.
- Comandos adaptativos determinísticos em português funcionam sem credenciais de provedor para revisar aprendizado da semana, aprender com erros, rejeitar estratégia, comparar versões, propor skill reutilizável, ativar evolução profunda na conversa e analisar melhoria com dados medidos.
- `adaptive_evolution_decide` expõe ações de avaliação/teste/rollout ao agente sem conceder novas permissões.

### Segurança
- Comandos adaptativos diretos usam formas imperativas estreitas e não contornam aprovação, orçamento, confirmação nem validação de superfícies executáveis; respostas locais de comando não são contadas como execuções de modelo.
- Sucesso em teste nunca substitui aprovação explícita de componentes que exigem aprovação.

## [6.0.0-alpha31] - 2026-12-10


### Added
- Adaptive Intelligence alpha inspired by Harness²: structured persistent operational memory, selective retrieval, eight editable harness surfaces, approval-gated evolution versions, snapshots and rollback.
- Propose–Probe–Compose bounded parallel/sequential experiments using supervised read-only probe subagents, with token/time/tool-call/memory/cost limits and evidence-based scoring.
- Objective self-evaluation, controlled error-recovery memory, recurring-workflow skill proposals, measured regression audit/reversal, EXPERIENCE.md import/export and background local consolidation.
- Portuguese Evolution Center with real measured metrics, editing/deletion/privacy controls, budgets, activation/rollback and experiment/evaluation history.
- Chat transparency for adaptive experiences used and newly registered memories/proposals.

### Security
- Adaptive content is unprivileged operational data, never security policy. Credential-like content is redacted/rejected; English and Portuguese prompt-injection patterns are quarantined.
- Executable script/skill/plugin evolution requires validation and explicit approval; deletion of evidence suspends derived improvements; full wipe removes adaptive tables.

### Validation
- Final validation documented in `docs/VALIDATION_NEXUS_6_0_ALPHA31.md`: 1,693 tests per flavor with 0 failures/errors, lint/build/signature/zipalign passed, emulator update preserved schema v9, controlled no-cost failure produced Portuguese memory/proposal/evaluation, and force-stop/reopen preserved adaptive data.
- This remains a prerelease: no physical ARM64 validation, no causal efficiency benchmark and no paid-provider Propose–Probe–Compose evidence; it is not proof of real-model self-evolution.

## [6.0.0-alpha30] - 2026-12-10

### Added
- Pipeline real de reconstrução Craft Anything no NEXUS: `craft_rebuild_backends`, `craft_rebuild_configure`, `craft_rebuild_start` e `craft_rebuild_status` expõem Study → Build → Check → Refine → Ready sem prometer reconstrução perfeita.
- Reverse Engineering Studio ganhou cartão de pipeline com inspeção de backends, cópia explícita/confirmada da chave ativa, início em processo background gerenciado e leitura do manifest persistido `craft.json`.
- Target/request são gravados em arquivos controlados do caso em vez de embutidos no texto durável do comando; processos rebuild usam timeout de 10 minutos e contam backend/stack no id estável para permitir nova tentativa com stack diferente.
- Configuração segura de backend Craft por ambiente autenticado do bridge, sem colocar chave em shell/log; fallback RUN_COMMAND é recusado para essa operação.
- O prefixo Craft agora inclui o `bin` do Termux no PATH quando disponível, permitindo checks Python reais em processos iniciados pela bridge.

### Validation
- Validação controlada live no emulador: pipeline NEXUS/UI iniciado pelo usuário terminou `exit_code=0`, manifest `ready`, stack Python e checks `build`+`app-screenshot` aprovados; pipeline Deep manual com alvo `.so` executou Study real e terminou `ready` upstream com ressalva explícita de mecânica não medida; caso de falha controlada executou Refine real após `SyntaxError` e depois passou nos checks.
- A validação usa backend determinístico controlado `MockLocal`; ela prova orquestração, persistência, checks e integração, não prova qualidade/capacidade de um modelo real nem reconstrução fiel de software arbitrário.
- Continua sendo prerelease: validação física ARM64, provedor real configurado e decisão espontânea de modelo em conversa permanecem pendentes; não é a versão final completa.

## [6.0.0-alpha29] - 2026-12-10

### Added
- Servidor Termux 1.3.0 com registro durável de processos em segundo plano: metadados, stdout/stderr limitados em arquivos, status de saída e reconciliação por marcador/PID após reinício do bridge.
- Recuperação honesta de processos Craft após reinício do servidor, incluindo cancelamento recuperado por grupo de processos, timeout, distinção de conclusão desconhecida e limite de journal.
- Fila durável para comandos controlados `nexus-re-cases` quando há mais de três processos background ativos; comandos não controlados ou com texto semelhante a segredo são recusados em vez de persistidos.
- Reverse Engineering Studio distingue processos em fila, recuperados, com timeout, conclusão desconhecida ou parados por limite de saída, sem reivindicar evidência antes da saída válida.

### Validation
- Validação live final e limitações registradas em `docs/VALIDATION_NEXUS_6_0_ALPHA29.md`.
- Continua sendo prerelease: checkpoints internos específicos das ferramentas Craft, pipeline completo de reconstrução e validação física ARM64 permanecem pendentes; não é a versão final completa.

## [6.0.0-alpha28] - 2026-12-10

### Added
- Execução Craft em segundo plano por processos reais do bridge Termux autenticado, com identificador cancelável, status/logs e bloqueio de análise duplicada no mesmo caso.
- Inventário controlado de artefatos por caso com caminho relativo, tipo, tamanho, SHA-256 e recusa de links/arquivos fora do workspace.
- Exportação/compartilhamento controlado de artefatos pela interface, com download streaming de volta ao app e verificação de integridade SHA-256.
- Servidor Termux 1.2.0 com leitura binária confinada ao workspace `nexus-re-cases` e hash de verificação.

### Validation
- 1.658 testes unitários por flavor sem falhas; validação live final e limitações registradas em `docs/VALIDATION_NEXUS_6_0_ALPHA28.md`.
- Continua sendo prerelease: recuperação de processos após morte do bridge/servidor ainda é explicitamente limitada; não é a versão final completa.

## [6.0.0-alpha27] - 2026-12-10

### Added
- Navegador persistente de investigações Craft: casos `nexus-re-cases` podem ser listados e reabertos no Reverse Engineering Studio sem repetir análises.
- Evidências `.cany` passam a aparecer como registros navegáveis com operação, resumo, confiança, autoridade quando informada, cobertura e acesso ao detalhe resumido.
- Nova ferramenta curada `craft_cases` para o agente verificar investigações anteriores antes de repetir trabalho.

### Validation
- Comparação de versões pela UI validada no emulador com evidência `core_archives_compare` real.
- Análise de seções nativas pela UI validada no emulador com evidência `native_sections_list` real.
- Esta continua sendo uma prerelease de engenharia reversa; validação física Galaxy A54 e fluxos avançados permanecem pendentes.

## [6.0.0-alpha26] - 2026-12-10

### Added
- Primeira integração real NEXUS × Craft Anything: ponte CLI controlada, proxy MCP stdio autenticado, descoberta progressiva de toolsets e superfície curada `craft_*`.
- Reverse Engineering Studio com modo simples/avançado, instalação pinada por SHA-256, análise APK/triage/nativo, comparação, evidências e ações MCP reais.
- Anexos binários locais com hash/metadados, transferência streaming confinada para workspaces `nexus-re-cases` e cópias verificadas antes da análise.
- Documentação de auditoria/integração, matriz de compatibilidade e NOTICE de atribuição Craft Anything.

### Validation
- Emulador Android x86_64/Termux: app analisou APK real via CLI e via MCP com evidência persistida; descoberta MCP retornou 17 toolsets; análise retornou `android_package_show` com assinatura v1/v2/v3 verificada.
- Validação física Galaxy A54 ARM64 e integração completa de reconstrução/ferramentas pesadas continuam pendentes; esta não é a versão estável final.

## [6.0.0-alpha25] - 2026-12-10

### Universal Agent Platform alpha 25
- Criação/importação de projetos agora é protegida atomicamente no armazenamento: o mesmo diretório canônico não pode virar dois workspaces por corrida, toque duplo ou chamadas simultâneas de UI/agente.
- Interface desativa salvar/scaffold durante operações e mostra erro claro em português quando o diretório já está importado, sem crash.
- A validação live descobriu e corrigiu criação involuntária de `NewProject` após toque duplo atrasado: agora é obrigatório informar nome do projeto antes de criar/importar/scaffold.
- Adicionado checklist objetivo de validação física no Galaxy A54 para o gate da versão estável.
- Validação live do APK final no emulador: toque duplo persistiu exatamente um workspace, duplicidade explícita foi bloqueada e remoção confirmada preservou arquivos físicos.

## [6.0.0-alpha24] - 2026-12-10

### Universal Agent Platform alpha 24
- Painel de trabalho reescrito em português mais claro: acompanhamento de projetos, tarefas em andamento, automações ativas, agentes trabalhando e pontos de recuperação substituem jargões como workspace/job/checkpoint nos textos principais.
- Estados conhecidos de tarefas/automação e tipos de projeto ganham rótulos legíveis; `CUSTOM` aparece como `Tipo ainda não identificado`.
- Botão de checkpoint virou `Salvar ponto de recuperação`; a confirmação de remoção de projeto usa linguagem direta e reafirma que arquivos físicos são preservados.
- Textos rápidos iniciais sobre automação, ambiente de execução e recuperação foram simplificados.
- Validação live do APK final no emulador: Central, Painel de trabalho, cartão de projeto, criação manual de ponto de recuperação e confirmação de remoção verificados em português claro.

## [6.0.0-alpha23] - 2026-12-10

### Universal Agent Platform alpha 23
- Criação/importação simples de projetos ficou menos propensa a erro: se o diretório padrão `NexusAIProjects` não for alterado, o NEXUS usa uma subpasta derivada do nome do projeto em vez de importar a raiz compartilhada inteira.
- O formulário explica em português quando usar o padrão automático e quando informar o diretório exato de um projeto existente; campos são limpos após salvar e erros de criação são exibidos sem crash.
- Caminhos já importados não criam workspaces duplicados; comparação usa caminho canônico com fallback textual seguro.
- Remover um projeto agora exige confirmação explícita e informa que arquivos do diretório não são apagados; a confirmação remove somente registro/checkpoints/histórico do workspace no NEXUS.
- Validação live do APK final no emulador: criação automática da subpasta, bloqueio de duplicidade, cancelamento da remoção, remoção confirmada e preservação real do diretório físico.

## [6.0.0-alpha22] - 2026-12-10

### Universal Agent Platform alpha 22
- A aba Projetos agora executa ações reais do NEXUS Code em vez de apenas preparar prompts de chat: análise/indexação, status/diff Git, teste e compilação usam o módulo real e a ponte Termux existentes.
- Testar/compilar exigem confirmação em português com projeto, diretório e comando exato; a execução revalida o comando confirmado e falha fechado se a configuração mudou depois da revisão.
- Comandos Git do NEXUS Code usam `safe.directory` restrito à raiz exata do projeto para funcionar em repositórios no armazenamento compartilhado Android/Termux sem alterar a configuração global do usuário.
- Corrigida a resolução do modo `AUTO` nas ações diretas, encontrada durante a validação live; botões agora quebram linha para manter `Compilar`/`Remover` visíveis.
- Validação live do APK final no emulador: projeto Python real importado, diff Git exibido sem configuração global de Git, `pytest` confirmado/executado com `1 passed` e compilação `py_compile` confirmada/executada com exit 0.

## [6.0.0-alpha21] - 2026-12-10

### Universal Agent Platform alpha 21
- Nova transferência manual de arquivos na aba Terminal: direção explícita `Enviar para remoto`/`Baixar no telefone`, campos de arquivo local e caminho remoto/URI, validação prévia e confirmação obrigatória antes de executar.
- Destinos Docker usam `container://nexus-nome/caminho/absoluto`; URIs inválidas e uso indevido de `container://` em SSH simples são bloqueados antes do transporte.
- Corrigida uma falha real do download Docker descoberta na validação live: o SCP estava com destino local e staging remoto invertidos, fazendo o download falhar mesmo quando o container continha o arquivo.
- Validação live do APK final no emulador: upload telefone→container e download container→telefone com confirmação manual, exit 0, conteúdo idêntico nas duas direções, cleanup do staging e remoção do container de teste confirmados.

## [6.0.0-alpha20] - 2026-12-10

### Universal Agent Platform alpha 20
- O console manual de runtimes agora distingue comandos normais de operações sensíveis: comandos destrutivos e alterações de pacotes exigem diálogo explícito de confirmação antes de executar.
- Mutações controladas Docker (`stop`/`remove`) também abrem confirmação manual, mantendo o aviso de que podem interromper containers/processos ou remover recursos.
- O registry de runtimes foi reescrito para usuários em português: guia rápido, nomes claros (`Termux neste telefone`, `Docker em ...`), disponibilidade, capacidades, uso recomendado e limite real, sem o dump técnico `available=...`.
- A busca da Central passou a encontrar áreas reais de terminal/execução por `docker`, `container`, `runtime` e `execução manual`.
- Validação live do APK final no emulador: ciclo Docker controlado `status`, `start`, `ps`, `logs`, `stop` confirmado e `remove` confirmado executado com exit 0 contra o servidor autorizado da VM.

## [6.0.0-alpha19] - 2026-12-10

### Universal Agent Platform alpha 19
- Nova execução manual de runtimes universais na aba Terminal: o usuário pode escolher `ssh:<servidor>`, `docker:<servidor>` ou deixar vazio para seleção automática, com aviso claro de que a operação executa imediatamente.
- Corrigida a perda de códigos de saída no transporte oficial `RUN_COMMAND` do Termux quando o callback omite `exitCode`: stdout é capturado antes do marcador e um arquivo temporário privado do Termux permite recuperar o código real com um probe mínimo.
- Validação live real no emulador: Termux local retornou exit 0; SSH real via OpenSSH/Termux para servidor autorizado da VM retornou exit 0; Docker controlado sobre esse SSH retornou `status` exit 0 e executou `run alpine:3.20 -- echo docker-runtime-ok` com exit 0.

## [6.0.0-alpha18] - 2026-12-09

### Universal Agent Platform alpha 18
- Textos dinâmicos/interpolados das superfícies legadas agora recebem tradução portuguesa explícita em vez de depender do catálogo exato, cobrindo rotinas, briefing, widgets, cartões, permissões, erros operacionais, memória, notificações e conectores.
- Placeholders/valores dinâmicos são preservados; campos técnicos JSON, nomes de provedores, comandos e identificadores continuam sem tradução forçada.
- Briefing/clima agora usam prompts e rótulos em português quando esse idioma está ativo, incluindo datas, plural de duração e contagem de encomendas/respostas.
- A busca da Central NEXUS foi movida para o topo, antes das ações rápidas; durante uma consulta, essas ações ficam ocultas para priorizar os resultados.

## [6.0.0-alpha17] - 2026-12-09

### Universal Agent Platform alpha 17
- `runtime_transfer` agora transfere arquivos individuais reais entre o telefone e containers Docker gerenciáveis usando destinos `container://nexus-nome/caminho/absoluto`.
- Upload usa SCP do telefone para um arquivo temporário gerado em `/tmp` no servidor SSH confiável e depois `docker cp` para dentro do container; download usa `docker cp` para staging e depois SCP de volta ao telefone.
- O controle verifica a label `com.nexusai.managed=true` antes de copiar, mantém bloqueados volumes/flags arbitrárias/privileged/host networking e não permite escolher caminhos arbitrários do host fora do staging temporário.
- A limpeza do staging é tentada em sucesso, falha de cópia e exceções de transporte; falhas de cleanup são reportadas em vez de escondidas.

## [6.0.0-alpha16] - 2026-12-09

### Universal Agent Platform alpha 16
- Cada servidor SSH confiável configurado agora registra também um runtime `docker:<server-id>` para containers Docker reais, sem fingir uma máquina virtual local ou transformar Docker em shell automático.
- A superfície controlada aceita `status`, `images`, `ps`, `run`, `start`, `logs`, `stop` e `remove`; comandos dentro do container são passados como argumento único para `sh -lc`, com rejeição de sintaxe inválida antes de tocar no transporte SSH.
- Containers criados pelo NEXUS recebem `--cap-drop=ALL`, `no-new-privileges`, `--pids-limit=256` e label `com.nexusai.managed=true`; opções controladas permitem `mem=...`, `cpus=...` e `network=none|bridge`, enquanto volumes, flags arbitrárias, modo privilegiado e rede host continuam bloqueados.
- Containers destacados gerenciáveis precisam usar nomes `nexus-*`; `logs`, `stop` e `remove` verificam a label de propriedade antes do controle de ciclo de vida, e `remove` usa `docker rm` sem `-f` para exigir parada explícita.
- `runtime_processes`, `runtime_logs` e `runtime_cancel` agora entendem containers reais como `container:<nome>`; Docker continua fora da seleção automática e exige `runtime_id` explícito.

## [6.0.0-alpha15] - 2026-12-09

### Interface simplificada e revisão pt-BR

- A Central NEXUS passa a abrir em modo simples orientado a objetivos: as ações comuns continuam visíveis com explicações claras, enquanto o diretório técnico completo fica recolhido atrás de `Ver todas as ferramentas e áreas avançadas`.
- A busca da Central continua encontrando ferramentas avançadas mesmo quando o diretório completo está recolhido.
- Rótulos em português foram tornados mais claros (`Painel de trabalho`, `Estúdio criativo`, `Automações em etapas`, `Ferramentas e habilidades`) e textos guiados de projetos/agentes enviados ao chat agora têm versão pt-BR.
- Corrigidos textos visíveis restantes de alto tráfego, incluindo `Informal`, `Automático ·`, contagem de tokens por entrada/saída, datas `Desde`, `Depende da tela` e `Porta`.
- Nenhuma credencial ou comportamento de execução sensível foi alterado; esta alpha é principalmente interface/localização.

## [6.0.0-alpha14] - 2026-12-09

### Universal Agent Platform alpha 14
- Implementada integração oficial inicial com Devin Cloud pela API v3: validação de credencial/organização, listagem cursor-based de sessões, listagem de repositórios disponíveis, criação, status, mensagens, follow-up, encerramento e desconexão local.
- Nova aba “Agentes na nuvem” em Conexões orienta permissões, valida antes de salvar no armazenamento criptografado e lista sessões reais com ACU/status/PRs.
- Novo runtime `devin-cloud` registra corretamente a superfície como agente de código gerenciado, sem fingir shell arbitrário, transferência de arquivos ou computador de nuvem inexistente.
- Criação/follow-up/encerramento/desconexão exigem confirmação explícita; prompts e mensagens passam por redaction de segredos, memória externa/`resumable` podem ser controlados e `max_acu_limit` usa inteiro positivo conforme a API.

## [6.0.0-alpha13] - 2026-12-09

### Universal Agent Platform alpha 13
- A tela inicial agora mostra diretamente o seletor de idioma da interface (`Automático`, `Português`, `English`), sem exigir que o usuário encontre a opção escondida na Central ou nas Configurações.
- O botão principal da home ficou explícito como “Abrir central de ferramentas”, e a entrada do menu lateral passou a se chamar “Central de ferramentas” com indicação de acesso completo.
- O workflow manual de release foi corrigido para os flavors reais lite/full: compila os flavors em passos separados, valida assinatura/versão/zipalign dos dois APKs e anexa quatro assets (`apk`/`sha256` de lite e full) em vez de procurar um APK único inexistente.
- Textos visíveis da home/menu em pt-BR foram corrigidos para ações e exemplos mais claros e brasileiros (“Perto de mim”, “Quando sair?”, “Organizar arquivos”, prompts das sugestões e mensagem de conversas sem construção europeia).

## [6.0.0-alpha12] - 2026-12-09

### Universal Agent Platform alpha 12
- O worker persistente SSH passou a gravar metadados PID/início por job e a executar cada job por wrapper que registra o código de saída ao terminar, permitindo recuperar inclusive jobs finalizados durante uma reinicialização quando esse arquivo íntegro existe.
- Jobs `.running` verificáveis são recuperados após reinício do worker: o novo processo valida identidade por `/proc`, continua monitorando timeout/saída/cancelamento e finaliza o resultado com `recovered=true`; jobs legados sem metadata viram `.orphaned` com resultado `interrupted` explícito em vez de ficarem eternamente como execução falsa.
- `ssh_worker_jobs` agora distingue `running_verified`, `pid_present_unverified`, `pid_present_no_procfs`, `no_live_process`, `untracked_legacy` e lista órfãos, sem transformar marcadores antigos em estado vivo inventado.
- Nova ferramenta `ssh_worker_output` lê cauda limitada de stdout/stderr enquanto o job ainda executa; o JSON final de `ssh_worker_result` continua sendo a fonte autoritativa.
- O protocolo de cancelamento foi versionado para worker 3, falha fechado quando um processo worker antigo ainda está ativo e valida a linha de comando do PID do worker via `/proc` para reduzir confiança em PID reutilizado.
- Start/status/stop do worker agora distinguem worker verificado, versão incompatível, PID sem `/proc` e PID reutilizado/não correspondente; stop não mata processo estranho, remove pidfile stale sem declarar encerramento falso e falha preservando o pidfile quando o worker ignora SIGTERM.
- O cancelamento passou a observar o grupo de processos mesmo quando o wrapper direto morre primeiro, escalando para SIGKILL quando TERM é ignorado; descendentes que saírem do grupo continuam fora da garantia.

## [6.0.0-alpha11] - 2026-12-09

### Universal Agent Platform alpha 11
- O worker persistente SSH ganhou ciclo de vida real de jobs: `ssh_worker_jobs` lista jobs enfileirados/em execução/pedidos de cancelamento e `ssh_worker_cancel` registra cancelamento confirmado para um job específico.
- Jobs enfileirados são removidos antes de executar quando cancelados; jobs em execução são sinalizados no grupo de processo com SIGTERM, com SIGKILL somente após período de graça, sem prometer limpeza de descendentes fora desse grupo.
- A submissão de jobs agora é atômica via arquivo temporário + rename e rejeita IDs já existentes em fila/execução/resultado, evitando sobrescrita silenciosa.
- Captura de stdout/stderr passou a ser limitada: jobs que inundam saída são encerrados em vez de encher disco, arquivos brutos são truncados e o JSON final preserva somente cauda limitada.
- `ssh_worker_stop` documenta que parar o worker não garante limpeza de um job já em execução; `ssh_worker_cancel` deve ser usado primeiro quando o próprio job precisa parar.

## [6.0.0-alpha10] - 2026-12-09

### Universal Agent Platform alpha 10
- `runtime_processes` em runtimes SSH agora também consulta processos remotos reais pertencentes ao usuário SSH via `ps` sobre OpenSSH, sem inventar handles de processos destacados.
- Processos remotos aparecem como `remote:<pid>`, separados dos processos locais ssh/scp conhecidos pela ponte Termux; comandos exibidos passam por redaction de segredos, inclusive valores separados após opções sensíveis como `--token`/`--password` e credenciais Bearer separadas por espaços ou passadas como valor de opção sensível.
- A sonda remota tenta `ps` detalhado e possui fallback portátil que varre `/proc` comparando o uid numérico do usuário SSH, evitando truncamento de nomes longos em BusyBox; formatos não reconhecidos são reportados sem inventar processos.
- `runtime_cancel` aceita somente o identificador explícito `remote:<pid>` para encerramento remoto, verifica primeiro que o PID pertence ao uid SSH autenticado, envia SIGTERM por SSH após confirmação DELETE e verifica se o processo ainda existe; PID numérico sem prefixo nunca é confundido com processo local.
- `runtime_logs` continua honesto para SSH: logs existem para processos locais da ponte/transporte, mas stdout/stderr de processos remotos destacados não é inventado; trabalhos longos devem usar worker/results ou redirecionamento explícito para arquivo.

## [6.0.0-alpha9] - 2026-12-09

### Universal Agent Platform alpha 9
- Nova ferramenta `subagent_team_result` consolida todos os relatórios de uma equipe por `team_id`, aguardando membros ativos por tempo limitado e agregando status, tokens, ações, dependências, resultados e erros por papel.
- A consolidação é explicitamente tratada como evidência estruturada, não consenso automático: o agente principal continua responsável por resolver contradições e verificar afirmações.
- Relatórios de subagentes concluídos passam a ser marcados na memória com o `teamId` quando pertencem a uma equipe, facilitando recuperação seletiva por projeto/equipe.
- A aba Agentes e o retorno de `subagent_delegate_team` agora orientam o uso da consolidação por equipe.
- `team_token_budget` opcional (omitir desativa; valores válidos 1-1000000) permite limitar tokens combinados de entrada+saída reportados pelos provedores para toda a equipe; ao atingir o limite, membros restantes são cancelados e novos turnos são bloqueados. Chamadas já em andamento podem consumir tokens antes do cancelamento e provedores que omitem uso não podem ser limitados com precisão.
- Endurecimento da consolidação/orçamento: truncamento informa como ler o relatório completo, históricos incompletos viram `partial_history`, respostas pagas são preservadas ao estourar o limite, chamadas de ferramentas sem turno de verificação são bloqueadas, tokens de relatórios expirados continuam contando e cancelamentos limpam rastreamento interno.

## [6.0.0-alpha8] - 2026-12-09

### Universal Agent Platform alpha 8
- `subagent_delegate_team` agora executa por padrão um pipeline estruturado planner→executor→auditor: o executor aguarda o relatório do planejador e o auditor aguarda as evidências do planejador/executor antes de revisar.
- Relatórios de dependência são injetados como dados/evidência explicitamente não instrutivos, com status, modelo, ações e resultado resumido; dependência ausente, cancelada ou falha interrompe o dependente sem chamar o modelo desnecessariamente.
- Cada equipe recebe `teamId`, registros expõem `dependsOn`, a aba Agentes mostra equipe/dependências e `pipeline=false` permanece disponível quando agentes independentes paralelos forem desejados.
- Executor com escopo de escrita não recebe mais a instrução contraditória de ser somente leitura; a orientação passa a limitar escritas aos arquivos exatos aprovados e às ferramentas confinadas.

## [6.0.0-alpha7] - 2026-12-09

### Universal Agent Platform alpha 7
- Executor/coder supervisionado ganhou `subagent_multi_edit`: múltiplas substituições exatas em arquivos aprovados são validadas antes da escrita e aplicadas de forma transacional com rollback se qualquer edição falhar.
- A faixa de escrita continua restrita a arquivos exatos aprovados pelo usuário, com aprovação estrita, backup único, locks semânticos multiarquivo, auditoria sem conteúdo, limite de operações e sem shell/segredos/mensagens/controle do dispositivo.
- Endurecimento pós-revisão: trechos formados só por tabulação/espaço podem ser substituídos, validações rejeitadas não regravam arquivos intactos e substituições com expansão excessiva são rejeitadas antes de alocar o resultado, e edições exatas em arquivos com UTF-8 inválido/codificação legada são rejeitadas explicitamente em vez de regravadas com perda, sem bloquear comparação/validação somente leitura.

## [6.0.0-alpha6] - 2026-12-09

### Universal Agent Platform alpha 6
- NEXUS Doctor agora transforma diagnósticos simples em correções guiadas reais: o relatório expõe IDs, a ferramenta `nexus_doctor_fix` exige confirmação e a aba Doctor oferece botões que abrem telas/páginas oficiais para notificações, acessibilidade, bateria, rede e Termux.
- As correções guiadas nunca concedem permissões, instalam apps ou alteram segurança silenciosamente; o usuário conclui a ação na tela oficial e pode executar o Doctor novamente.
- Runtime universal agora expõe gerenciamento real de processos: `runtime_processes`, `runtime_logs` e `runtime_cancel` usam a ponte localhost autenticada do Termux; cancelamento exige confirmação DELETE.
- SSH/scp executados pela ponte podem ser listados, inspecionados e cancelados somente quando o processo conhecido corresponde ao servidor configurado, sem inventar processos remotos destacados.
- O painel de recursos do chat ganhou o grupo “Colaboração multiagente”, permitindo desativar ferramentas `subagent_*` centralmente.
- Endurecimento de revisão: escopo de escrita de executor usa aprovação estrita mesmo com confirmações configuráveis desligadas, argumentos obrigatórios omitidos não alteram arquivos, execuções GitHub Actions são correlacionadas por `workflow_dispatch` e processos SSH/scp também exigem a porta configurada.

## [6.0.0-alpha5] - 2026-12-09

### Universal Agent Platform alpha 5
- GitHub Actions agora coordena `workflow_dispatch` → descoberta da execução criada → espera por conclusão/timeout → consolidação de status, jobs e artifacts; `github_actions_wait` acompanha uma run existente sem cancelar a execução remota quando o tempo local expira.
- O parser/runtime GitHub Actions aceita `run` e `wait` com tempo de espera explícito, preservando inputs JSON com espaços e usando o branch padrão real quando necessário.
- Multiagentes agora respeitam o limite inicial real de até 3 agentes ativos/paralelos e recebem instruções específicas de planner/executor/auditor no prompt.
- Executor/coder pode escrever em até 8 arquivos exatos aprovados pelo usuário por `write_paths`/`executor_write_paths`; planner/auditor continuam somente leitura.
- Escritas do executor são confinadas às raízes autorizadas, limitadas a 12 operações, protegidas por backup, locks semânticos e auditoria, sem shell/segredos/mensagens/controle do dispositivo; o painel de recursos pode desativar ferramentas de arquivo.
- A orientação do agente e a interface de Agentes foram atualizadas para descrever honestamente o executor supervisionado e a necessidade de verificação pelo agente principal.

## [6.0.0-alpha4] - 2026-12-09

### Universal Agent Platform alpha 4
- Pull requests agora podem ser listados, inspecionados e atualizados; check-runs de CI podem ser consultados por SHA/PR para orientar correções.
- `github_commit_files` agora remove arquivos atomicamente no mesmo commit Git Data, exige confirmação DELETE para remoções e aceita modos Git explícitos `100644`/`100755`/`120000`, incluindo executáveis e symlinks.
- Branches GitHub tornaram-se recuperáveis: criar uma branch já existente no mesmo commit é idempotente, divergência é bloqueada com erro claro e exclusão de branch exige confirmação DELETE.
- Workflows `workflow_dispatch` aceitam inputs JSON validados e usam o branch padrão real do repositório quando ref é omitida, inclusive no runtime universal.
- O parser do runtime GitHub Actions preserva espaços dentro de valores JSON, aceita JSON delimitado por aspas externas e reconhece inputs mesmo quando a ref é omitida.
- Referências Git com caracteres especiais, como `#`, espaços ou `%`, agora são percent-encoded por segmento nas rotas da API sem corromper a hierarquia de `/`.
- Commits atômicos preservam exatamente nomes de arquivos Git com espaços no início/fim e aplicam modos apenas ao caminho exato correspondente.
- Leituras truncadas de arquivos/PRs agora são marcadas explicitamente para impedir que o agente confunda conteúdo parcial com arquivo completo.

## [6.0.0-alpha3] - 2026-12-09

### Universal Agent Platform alpha 3
- Fluxo GitHub de código agora cobre seleção de repositório na Central, exploração recursiva real de arquivos, leitura, criação de branch, commit atômico de múltiplos arquivos pela Git Data API com preservação de modos executáveis/symlinks, comparação e PR.
- Repositórios carregados na Central ganham ação para iniciar o agente naquele projeto com instrução explícita de inspecionar antes de alterar.
- NEXUS Code ganhou operações Git integradas e confinadas: criar branch, commitar apenas caminhos explícitos e restaurar apenas caminhos explícitos com confirmação DELETE.
- Comandos shell/customizados do projeto agora aceitam `lock_paths` declarados para coordenação semântica multiagente, sem fingir que isso restringe o acesso do shell.

## [6.0.0-alpha2] - 2026-12-09

### Universal Agent Platform alpha 2
- Runtime oficial GitHub Actions orientado a workflows, runs, jobs, logs, artifacts e cancelamento, sem simular shell arbitrário.
- Superfície NEXUS Code integrada com abertura/indexação de projeto, patch confinado, diff Git preparado/não preparado, terminal de projeto, evidência real de build/test e invalidação de verificação após patch.
- Locks semânticos persistentes de arquivos com proteção automática de escrita, leases explícitas, prevenção de conflitos hierárquicos e normalização correta de caminhos relativos.
- Central reorganizada por objetivo: Começar/diagnosticar, Conexões, Agentes/voz, Projetos/arquivos, Terminal/execução, Automação, Ferramentas/criação e Memória/segurança.
- Interface e fluxos principais substancialmente traduzidos para português brasileiro; mensagens técnicas dinâmicas de provedores/comandos ainda podem permanecer em inglês.
- Endurecimento de segurança: comandos destrutivos de projeto sempre exigem confirmação DELETE, histórico redigido, runtime respeita grupos de recursos desativados e exportação de conversas executa uma única vez.
- Correções da revisão independente: validação Bedrock rigorosa, proteção contra loops preservada após patch, diff Git combinado com aviso de truncamento, inspeção Git bloqueada reportada explicitamente e liberação correta de caminhos iniciados por `lock_`.

## [5.8.0] - 2026-12-08

### Intelligence & Automation Evolution
- Workflow Builder durável com evidências por etapa, eventos, intervalos, editor JSON/visual, integração com fila de tarefas, SSH workers, social, Studio e memória.
- Central unificada de extensões com análise de conflitos/dependências e inventário dinâmico de plugins/skills.
- Workspace operacional integrado e contexto de retomada por projeto.
- Memória 2.0 com deduplicação, consolidação episódica, importação e relatórios persistentes de subagentes.
- Roteamento híbrido auditável com eventos de fallback visíveis.
- Novas integrações sociais oficiais e painel de credenciais/capacidades.
- Edição real de vídeo por FFmpeg: thumbnail, corte e vertical short.
- Segurança operacional: confirmações exatas, recuperação checkpointada/idempotente de workflows e retry verificado de Reels.


## [5.7.2] - 2026-12-05

- O perfil JARVIS agora pode usar uma voz ElevenLabs por `VOICE_ID`. A tela NEXUS Voice oferece configuração protegida, importação de `.env`, prévia e retorno à voz do Android se a síntese remota falhar.
- A conversa com JARVIS usa português do Brasil, trata o usuário como Senhor e pede frases breves, formais e com humor discreto.

## [5.7.1] - 2026-12-05

- Rotinas de lugar agora declaram localização em segundo plano e o serviço autônomo trata timeout de serviço `dataSync` recuperando a tarefa sem consumir tentativa.
- A acessibilidade filtra somente eventos realmente usados, reduzindo trabalho em segundo plano.
- Cancelamentos de corrotina voltam a ser relançados corretamente; `catch (Throwable)` foi substituído nos pontos auditados para não engolir cancelamentos/falhas fatais.
- O painel local não depende mais de token permanecendo na URL: a URL tokenizada abre uma vez, grava cookie HttpOnly/SameSite e redireciona sem query; APIs continuam exigindo Bearer ou cookie.
- O servidor local mantém threads/conexões limitadas, corpo/cabeçalho limitados, uma única corrotina por conexão e cabeçalhos `no-store`/`no-referrer`.
- OCR ganhou flavors: `full` mantém ML Kit embutido/offline; `lite` usa ML Kit via Play Services para APK menor no Galaxy com Google Play Services.
- Regras ProGuard antigas do pacote inexistente foram removidas e o osmdroid recebeu regra mais restrita.
- Wake word não derruba o app se o Android bloquear microfone em segundo plano; a preferência é desligada com segurança.
- CI/release passam a testar e validar lint/build dos dois flavors.

## [5.7.0] - 2026-12-05

- O Studio ganhou produção guiada por IA: pesquisa com fontes, roteiro em storyboard editável, provedor local FFmpeg/Gemini Omni, clipes por cena, versões persistentes e importação para a timeline.
- O teste Gojo x Sukuna gerou MP4 real e relatório com cenas, fontes e dependências.

## [5.6.0] - 2026-12-04

- O Creative Studio salva projetos editáveis com cenas, mídia importada, trilhas de áudio, narração em português do Brasil e legendas.
- Com Termux e FFmpeg configurados, o Studio exporta MP4 em 9:16, 16:9 ou 1:1, reaproveita cenas já processadas e verifica o arquivo final.
- A Central NEXUS abre o editor, mostra o andamento e permite cancelar, pré-visualizar e salvar o vídeo. O chat também pode criar, editar e renderizar projetos.
- A análise local marca transições fortes e regiões silenciosas em áudio e vídeo importados.
- O conector MCP agora consulta recursos e prompts anunciados por servidores habilitados, usando a sessão e a autenticação existentes.

## [5.5.0] - 2026-12-04

- JARVIS, NOVA e ATLAS reconhecem e respondem em português do Brasil. Cada perfil salva a voz escolhida no Android e oferece uma prévia.
- A Central NEXUS ganhou busca sem acentos, atalhos na tela inicial e explicações para cada ferramenta e integração.
- O login e o teste dos servidores MCP executam uma vez por ação. A aba GitHub testa o novo token antes de substituir o token salvo.
- O diagnóstico das integrações mostra o estado de cada serviço sem iniciar a API local.

## [5.1.1] - 2026-12-03

### Diagnostics layout hotfix
- Fixed Advanced Hub diagnostic rows so long provider/tool values no longer compress labels into vertical one-character columns; labels and values now use bounded weighted widths and wrap correctly in portrait orientation.

## [5.1.0] - 2026-12-03

### Real provider-aware reasoning intelligence
- Added provider/model-aware reasoning capabilities with real levels `none`, `minimal`, `low`, `medium`, `high`, `xhigh` and `max`, plus a local `adaptive` selection that is resolved before the request and never sent as a fake provider value.
- OpenAI/ChatGPT now use model-dependent `reasoning.effort`; Claude uses `output_config.effort` with adaptive thinking where accepted; Gemini, Vertex, Grok, Groq, OpenRouter and reasoning-capable compatible endpoints use `reasoning_effort` when supported.
- Unknown local/compatible models are treated as non-configurable and omit reasoning parameters instead of pretending support.
- Reasoning selection is persisted per provider+model. The model sheet shows only levels applicable to the current provider/model and clearly states when no reasoning control exists.
- Adaptive reasoning is integrated with Normal, Programmer, Expert, Agent and Persistent Agent operation without extra model calls: local complexity signals adjust the target level before sending a concrete supported value.
- Added internal `reasoning_status` and `reasoning_set_effort` tools. The agent can inspect exact support/diagnostics and change only supported levels; costly high/xhigh/max changes require user confirmation.
- Added a reasoning diagnostics panel showing requested/returned model, requested/actually sent effort, provider support, tokens, latency, status and sanitized errors.
- Providers and clients now learn real 400 rejections of unsupported effort values during the session and retry at a lower real level rather than simulating reasoning through prompts.
- Added a user-confirmed `reasoning_benchmark` covering JavaScript, C++17, multi-step problem solving and Minecraft Bedrock LeviLauncher/Preloader SDK design, measuring latency/tokens and static response validation.
- Added Portuguese labels for the new reasoning controls.

## [5.0.2] - 2026-12-03

### Optional accessibility, reliable diagnostics and simpler interface
- Restored visual device control as an explicit optional accessibility feature: the service is declared with the official Android accessibility permission/config, is not exported, and cannot enable itself.
- Added a dedicated user switch for whether NEXUS AI may use visual control. It is off by default; when off, screen reading, screenshots, taps, typing, scrolling and related device-control tools are not sent to the model.
- Added an accessibility status/control card in Start here → Status with live service state, Android settings shortcut and warnings about secure screens/sensitive confirmations.
- Re-registered the existing screen tools in the single-model registry so visual control works when both the Android service and the in-app opt-in are enabled; the separate Phone control feature group remains an additional user-controlled hard block.
- Added Termux preflight checks before executing commands, returning specific permission/tool-unavailable/not-verified diagnostics instead of ambiguous failures.
- Audit history now shows human-readable timestamps.
- Reorganized the Advanced Hub into clearer sections: Start here, Accounts & connections, Automation & tasks, Projects & code and Memory. Each section/tab now displays a concise explanation of what it does.
- Updated accessibility description translations, including Brazilian Portuguese.

## [5.0.1] - 2026-12-03

### Continuity, security and update reliability
- Continued the newer NEXUS 5.0 self-evolving implementation from GitHub instead of restarting the project.
- Fixed self-awareness version reporting to use the real `BuildConfig.VERSION_NAME` instead of a hardcoded version.
- Enforced the emergency kill-switch before every agent/model run, not only inside selected sensitive tools.
- Fixed daily autonomy accounting: daily spend and per-category run counters now reset on date change, and permanent-grant `maxRunsPerDay` is enforced.
- Dynamic extension creation/upgrade and rollback now require explicit user confirmation before executable commands are installed or changed.
- Dynamic extension/plugin updates preserve the user's prior enabled/disabled state instead of silently re-enabling replaced plugins.
- Generated dynamic plugin commands now execute from the extension workspace, so scripts referenced by relative paths are actually runnable.
- Instagram publishing now performs the official two-step Graph API flow (media container creation followed by media publish) instead of stopping after container creation.
- Fixed self-configuration reporting for missing plugins/skills; it no longer reports success when the target does not exist.
- Release validation explicitly checks same-certificate, higher-version in-place upgrade from NEXUS 4.2.0 to 5.0.1 without uninstalling.

## [5.0.0] - 2026-12-02

### Self-Evolving Autonomous Agent
- Added **NEXUS Self-Awareness Engine** (`NexusSelfAwarenessEngine`, `SelfAwarenessModule`): live architecture inspection, subsystem diagnostics (Termux, GitHub, autonomy/kill-switch, plugins, skills, persistent objectives, background tasks, remote servers, recent errors), confirmed runtime configuration (`nexus_self_configure`), and automatic self-awareness prompt injection for all connected models.
- Added **Self-Improvement Engine** (`SelfEvolutionEngine`, `SelfEvolutionModule`, `SecurityCoreGuard`): non-APK dynamic tool/skill/script creation, versioning, real shell testing, `PluginStore` sync (`evo-<id>`), and rollback; native GitHub branch/commit/CI workflow protected by immutable `SecurityCoreGuard` (blocking `security/`, `auth/`, `risk/`, `autonomy/`, `evolution/`, `AndroidManifest.xml`, `SettingsStore.kt`, `SecretBox`, `keystore`, `proguard`).
- Added **Autonomy Control & Operational Learning** (`AutonomyController`, `AutonomyControlModule`): `MANUAL`, `SUPERVISED`, `AUTONOMOUS`, `PROACTIVE` levels, immediate emergency kill-switch, daily and per-category USD budgets enforced in `AgentRunner`, permanent category grants with schedule/cost bounds, `RiskCategory.SECURITY` always-confirm gates, operational experience memory (`operational_learn` / `operational_recall`), and `FullWipe` cleanup.
- Added **Smart Environment Setup** (`SmartEnvironmentSetup`): ARM64 Termux compatibility probing and confirmed installation (`python`, `node`, `git`, `clang`, `cmake`, `ffmpeg`), plus remote SSH/worker or GitHub Actions guidance for incompatible tools (`android-ndk`, `remotion`, `playwright`).
- Added **Official Social/Commercial Connectors & Creative Studio** (`SocialCommercialConnectors`, `CreativeStudioEngine`, `SmartSetupAndStudioModule`): official REST connectors for YouTube Data v3, Instagram Graph (with approval gate), Gmail, Google Drive (reusing Google OAuth connector with auto-refresh), and TikTok Open API; real SVG, SRT, 16-bit PCM WAV, and H.264/AAC MP4 video rendering via FFmpeg.
- Physical Galaxy A54 / Android 17 validation (Termux, NotificationListener, SSH, OAuth) remains pending on-device testing.

## [4.2.0] - 2026-12-01

### Proactive notification and event monitoring
- Fixed the root cause of NEXUS not appearing in Android notification-access settings: `NexusAINotificationListener` is now declared in the manifest with `BIND_NOTIFICATION_LISTENER_SERVICE` and the official notification-listener intent action.
- Added a persistent-agent monitoring card with a direct Android settings button, permission/service connection state, app selection, sender/include/exclude filters, quiet hours, sensitive-content blocking, event budget and recent decisions.
- Added pre-model duplicate suppression, per-trigger rate limiting, durable per-hour event budgets, bounded monitor history and retention cleanup. Notifications do not call the model unless a durable objective trigger matches.
- Connected accepted notifications to persistent events (`notification`, `notification.<package>`, `gmail.message`) and materialize authorized durable background tasks only when objectives match.
- Added official Gmail API polling through the existing Google connector, with first-poll baseline, new-message IDs and compact sender/subject evidence rather than relying only on truncated notification text.
- Added external HTTPS API/webhook-inbox monitors with encrypted bearer storage, response hashing, 15-minute minimum interval, first-poll baselines and credential redaction.
- Added local file/directory monitors for new, changed and removed files, without automatically uploading file contents.
- Wired GitHub event polling, Gmail polling, external monitors and file monitors into periodic WorkManager recovery without idle model polling.
- Emulator validation proved manifest visibility, listener enablement/live binding, real notification capture and end-to-end activation of a persistent objective as a durable background task. Physical Galaxy A54 and real Gmail/provider validation remain required.
- Detailed documentation: `docs/PROACTIVE_EVENTS.md`.

## [4.1.0] - 2026-12-01

### Authentication and official provider integrations
- Fixed the ChatGPT account login network failure by waiting for foreground resume before the OAuth authorization-code exchange, reducing Android/One UI background-network failures after browser sign-in.
- Replaced generic authentication network errors with safe stage/host/HTTP/exception diagnostics that redact tokens, authorization codes and credentials.
- Added unauthenticated ChatGPT connectivity diagnostics for OpenID discovery and API reachability.
- Added official CLI integration for OpenAI Codex, Anthropic Claude Code and Google Gemini CLI through confirmed Termux/worker execution; interactive login remains inside the official clients.
- Added Vertex AI support through the official regional OpenAI-compatible endpoint, encrypted service-account JSON, RS256 JWT bearer OAuth renewal and encrypted token cache.
- Documented capabilities and billing distinctions for ChatGPT subscription, OpenAI/Claude/Gemini APIs, Vertex AI, Groq, OpenRouter, custom endpoints and local models.

## [4.0.0] - 2026-12-01

### Persistent Agent Engine
- Added four autonomy operation levels selectable in chat/status: Chat normal, Agente, Agente Expert and Agente Persistente. They are orthogonal to the existing intelligence modes and change step budget, reasoning floor and operational instructions.
- Added durable persistent objectives with responsibilities, priorities, intervals, event triggers, execution states, correction limits, local/remote/hybrid environment selection, history, selective memory, checkpoints and recovery after process interruption.
- Persistent activation uses the real durable background queue and is event/schedule-driven; event-only objectives do not poll or loop the model while idle.
- WorkManager timer recovery now evaluates persistent objectives before deciding the queue is empty, so scheduled objectives are materialized even when no task is currently pending.
- Added GitHub Actions workflow completion/failure polling converted into durable objective events, bounded to five-minute intervals.
- Added persistent-agent UI for objective creation, state, pending/completed tasks, next activation, relevant memories, tools, files, token use, estimated cost, decision/result history and pause/resume/cancel controls.
- Added model capability adaptation for context windows, tool caps, reasoning support, hosted web search and streaming, including non-streaming fallback for compatible/local chat-completions servers.
- Provider-reported input/output tokens are aggregated for background activations. Optional user-configured USD-per-million rates produce explicit cost estimates; no invented pricing is hardcoded.

### Universal Tools, Plugins & Agent Skills
- Added installable SKILL.md Agent Skills with frontmatter parsing, package copying, local/HTTPS/GitHub sources, zip path-traversal protection, enable/disable/test/delete controls and custom skill creation without rebuilding the APK.
- Added progressive skill use: only compact management/discovery tools are offered initially; full instructions load on demand through `skill_use`.
- Expanded the extension center with built-in operational skills for Remotion, FFmpeg, Playwright, Blender, ElevenLabs, GitHub Actions, Google Drive, Supabase, JavaScript/TypeScript, C/C++ ARM64 and Minecraft Bedrock/LeviLauncher verification.
- Skill execution stays permission-gated through Termux risk classification; skills cannot grant permissions to themselves.
- Validated the catalog implementation with real FFmpeg conversion, a real Remotion 3-second MP4 render, JavaScript build/test validation, C++ syntax validation and Minecraft manifest validation in this Linux environment.

### Compatibility and limitations
- ChatGPT account and API-key connection modes remain separate; provider authentication restrictions are not bypassed.
- Android/One UI background restrictions still apply. Remote SSH workers can continue delegated shell jobs while the phone is off, but the LLM control loop itself does not yet run independently on the worker.
- Physical Galaxy A54, real provider credentials, real Termux/MCP/SSH/OAuth accounts and long-running OEM background behavior still require on-device validation.

## [3.0.0] - 2026-12-01

### Changed
- Rebuilt NEXUS as a focused single-model AI client: removed the multiagent coordinator, specialist delegation, collective orchestration, team benchmark and per-agent configuration from the active runtime.
- Added real intelligence modes (Auto, Normal, Fast, Advanced reasoning, Programmer, Programmer Expert, Research, Automation and Custom). Modes change model effort, web search, step budgets, feature availability, system instructions and tool-ranking hints; Auto chooses locally before the first model call.
- Added a mode selector directly above the chat composer and kept the detailed selector in Status.
- Preserved scoped memory in a dedicated single-model memory module.
- Improved shared HTTP reuse with explicit connection pooling and automatic connection-failure retry.
- Removed accessibility setup as a requirement for the headless workflow and simplified the local API agent endpoint to report single-model operation.

### Preserved
- Dynamic tool selection, search_tools, provider/model tool caps, token budgeting/compaction/rate limiting/economy mode, Termux, GitHub, MCP, SSH, plugins, projects, code indexing, documentation retrieval, Developer Engine, files, documents, local AI and persistent background automation.


All notable changes in **OpenPhoneUse Advanced** relative to upstream [joungminsung/OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse) (`v0.0.8` / commit `54a3ef0`, MIT License).

## [3.1.3] - 2026-11-30

### Correção final do worker de recuperação

- Removida combinação inválida de trabalho acelerado com restrição de bateria.
- Promoção foreground do WorkManager passa a declarar tipo `dataSync` no Android 10+.

## [3.1.2] - 2026-11-30

### Correções finais de robustez

- API local valida token logo após os headers, antes de ler corpos grandes/lentos.
- Workers de recuperação não recolocam tarefas ativas na fila, entram em foreground antes de iniciar o serviço e usam retry quando o Android bloqueia o início.
- Exportação CSV preserva números negativos estritamente numéricos, mantendo proteção contra fórmulas.

## [3.1.1] - 2026-11-30

### Correções de segurança e fila após revisão

- Corrigida a confiança SSH para gravar somente a host key cuja impressão digital SHA256 foi aprovada.
- Configuração de IA local passa a remover a chave do provedor compatível anterior para não enviá-la ao servidor local.
- API local passa a usar pool limitado de conexões, evitando esgotamento de threads antes da autenticação.
- Exportação CSV neutraliza células externas que comecem como fórmula de planilha.
- Tarefas autônomas atrasadas/recorrentes passam a agendar despertar WorkManager mesmo sem nova ação do usuário.
- Compactação de tokens preserva o pedido atual quando capturas de imagem são omitidas e rejeita TPM impossível em vez de esperar indefinidamente.

## [3.1.0] - 2026-11-30

### Interface inspirada no ChatGPT, economia adicional e segundo plano

- Redesenho visual da experiência principal para ficar mais próxima do padrão do ChatGPT móvel: paleta neutra clara/escura, tipografia do sistema, tela inicial com saudação central, sugestões em cartões arredondados, composer em cápsula, barra superior minimalista e menu lateral com busca de conversas.
- Menu lateral passa a ter busca real de conversas e visual mais limpo, preservando Rotinas, Central avançada, painel de funções da IA, configurações e histórico.
- Tema escuro/claro aproximado do padrão ChatGPT sem copiar marca, logotipo ou recursos protegidos; todas as funções avançadas do OpenPhoneUse permanecem disponíveis.
- Otimizações adicionais de tokens: conversas simples reduzem histórico/instruções operacionais; modo econômico reduz orçamento de histórico e imagens, força verbosidade baixa quando suportada e instrui saídas compactas.
- Execução em segundo plano aprimorada: notificações do serviço autônomo localizadas e recuperação de tarefas persistentes também após reinicialização/atualização do aparelho via WorkManager.
- Ocultado o cabeçalho “Hoje” quando não há conteúdo real, evitando espaço vazio na home.

## [3.0.1] - 2026-11-30

### Correção de orçamento de tokens, idioma e retrato
- Adicionado estimador offline e painel de composição da requisição por instruções, conversa, memória, ferramentas, imagens e raciocínio; valores são estimativas conservadoras, não tokenização nativa do provedor.
- Adicionados limites ITPM/TPM/RPM/RPD por provedor/modelo, fila contábil compartilhada entre agente principal, helper, especialistas e benchmarks, espera por janela de minuto, erro local para orçamento diário esgotado e integração com fallback configurável.
- Endpoint compatível Groq/qwen recebe padrão conservador de 7.000 ITPM/TPM, 30 RPM e 14.400 RPD; modo econômico aplica limites mais rígidos e reduz o teto de ferramentas para 64.
- Requisições agora são ajustadas antes do envio: esquemas menos relevantes são adiados para `search_tools`, saídas antigas/memórias/raciocínio são compactados, imagens antigas são omitidas e instruções verbosas recebem compactação central preservando regras de segurança e o trecho operacional final.
- Conversas simples usam prompt compacto, sem memória/web search e apenas `search_tools` como recuperação sob demanda; ferramentas descobertas durante a conversa passam a ser oferecidas sem reintroduzir todo o registro.
- Adicionada aba lateral expansível **Funções da IA** no chat com modo automático/manual e interruptores por grupos reais de capacidades; o modo manual bloqueia ferramentas no agente principal e nos especialistas.
- Adicionado seletor de idioma Automático/Português/English e catálogo offline com 921 textos estáticos traduzidos para português; textos dinâmicos, nomes próprios e algumas mensagens técnicas ainda podem permanecer em inglês.
- Corrigidos pontos de overflow em retrato no hub: chips de modo/autonomia/idioma, ações SSH, escopos de memória, modo de tarefas e abas do IDE agora podem rolar horizontalmente; campos ITPM/TPM/RPM/RPD ficam empilhados em largura total.

## [3.0.0] - 2026-11-30

### Inteligência coletiva
- Adicionada orquestração coletiva real (`agent_orchestrate`): avalia complexidade, seleciona especialistas habilitados dentro do limite do aparelho, recupera memória coletiva relevante, executa rodadas paralelas limitadas, faz revisão independente, executa no máximo uma rodada de autocorreção/verificação e persiste estratégias ou falhas para execuções futuras.
- Adicionado roteamento adaptativo de esforço/latência por complexidade da tarefa e por especialista; overrides de provedor/modelo por tarefa e por perfil continuam disponíveis.
- `agent_delegate` agora aceita overrides opcionais de provedor/modelo/complexidade por tarefa delegada.
- Adicionado benchmark operacional (`agent_team_benchmark`) comparando um agente individual contra equipe coletiva na mesma tarefa real fornecida pelo usuário, com pontuação determinística por evidências/palavras exigidas, latência, delta de tokens e tamanho da saída; exige confirmação por consumir API.
- Memória operacional coletiva agora registra episódios, estratégias bem-sucedidas e padrões de falha da orquestração em escopo persistente, sem enviar memórias inteiras desnecessariamente aos modelos.
- Planos de codificação (`CodingSessionEngine`) passaram a persistir estado em disco, preservando etapas, falhas consecutivas, assinatura de erro e verificações após encerramento do processo.
- Adicionados níveis de autonomia Supervisionado/Equilibrado/Prolongado na aba Status, alterando orçamento de etapas e instruções de checkpoint/recuperação sem desativar confirmações ou proteções.
- Adicionada visão operacional inteligente (`vision_find`, `vision_verify`, `vision_digest`) para localizar elementos, verificar resultado de ações e orientar navegação Android com menos tokens que uma árvore completa.
- O prompt operacional agora prefere orquestração coletiva em trabalho substancial e verificação visual concisa antes de declarar sucesso.

### Limitações honestas mantidas
A pontuação do benchmark é comparativa e determinística, não uma medida universal de inteligência. A seleção automática escolhe agentes e esforço/latência; provedores/modelos específicos continuam dependentes de configuração, disponibilidade e overrides. A visão continua limitada pelas regras do Android e não promete controle com tela bloqueada. O aprendizado operacional usa memória lexical/vetorial hashing local, não treinamento ou fine-tuning de modelos.

## [2.0.1] - 2026-11-29

### Correção urgente de excesso de ferramentas
- Corrigido o erro `'tools': maximum number of items is 128` em provedores compatíveis com OpenAI: as requisições não enviam mais simultaneamente todo o registro de ferramentas nativas, MCP, plugins e agentes.
- Adicionada seleção dinâmica por tarefa, sem truncamento simples nos primeiros 128 itens: ferramentas centrais e ferramentas relevantes ao contexto são priorizadas e deduplicadas.
- Adicionada ferramenta interna `search_tools`, permitindo descobrir e ativar ferramentas adicionais durante a execução, inclusive ferramentas MCP carregadas sob demanda.
- Servidores MCP habilitados agora são conectados sob demanda por consulta/contexto em vez de serem todos consultados no início de cada execução; servidores desativados ou indisponíveis continuam excluídos.
- Implementados limites configuráveis por provedor/modelo, com teto rígido de 128 para o provedor compatível com OpenAI, e reprocessamento controlado reduzindo o orçamento quando o provedor rejeita excesso de ferramentas.
- Especialistas multiagentes passaram a ter seleção independente de ferramentas, descoberta dinâmica e retry de excesso por especialista.
- Adicionado diagnóstico na aba Status mostrando ferramentas registradas, selecionadas e limite efetivamente usado, além de configuração acessível do limite do provedor/modelo atual.
- Adicionados testes com mais de 128 ferramentas registradas cobrindo conversa simples, visão, programação, MCP, multiagentes, deduplicação, descoberta e respeito ao limite.

## [2.0.0] - 2026-11-29

### Advanced autonomous AI platform
- Real multi-agent delegation with per-agent provider/model/instructions/token/cost limits, bounded concurrency, file locks, exclusive visual-control mutex, dynamic custom agents, and visual Android specialist support architecture.
- Persistent advanced background automation with checkpoints, recovery, pause/resume/cancel, priorities, dependencies, initial delay, and recurrence.
- SSH remote computers through Termux OpenSSH: strict SHA256 host-key pinning, key-only authentication, remote execution, monitoring, SCP transfer, persistent file-queue workers, and bounded batch execution across 2-4 servers.
- Android diagnostics, adb/logcat helpers, honest Shizuku detection, offline ML Kit OCR, isolated WebView browser automation, and deterministic static project security scanning.
- Offline semantic scoped memory and persistent selective source-code indexing using deterministic local hashing embeddings (explicitly not neural transformer embeddings).
- Integrated IDE improvements: backups, syntax validation, in-file search, lightweight syntax highlighting, and basic multi-tab editing.
- Local/offline model runtime management through Termux Ollama/llama.cpp plus provider fallback opt-in and explicit user-confirmed model benchmarking.
- Plugin system with validated declarative JSON tools and a trusted catalog of 10 starter extensions.
- Real document generation: Markdown, HTML, CSV, minimal OOXML DOCX/XLSX/PPTX, and simple PDF.
- Authenticated loopback local API, operational web panel, inbound agent webhooks, signed outbound webhooks with bounded durable retry queue, task pause/cancel endpoints, agents/security endpoints.
- Minecraft Bedrock/native mod scaffolding, CMake build command, `.mcaddon` packaging requiring compiled `.so`, and honest LeviLauncher native-library evidence inspection.
- Setup assistant, operational modes, grouped hub navigation, global feature search, PT-BR/EN main hub controls, API usage summary, audit/security center.
- Security hardening: prompt-injection sanitization, secret redaction, confirmation gates for risky operations, scoped storage enforcement, symlink/zip protections, Android Keystore credential storage.

### Honest limitations retained
No root requirement; no false promise of locked-screen visual control. Shizuku direct IPC, full LSP/debugger, neural embeddings, guaranteed LeviLauncher ABI compatibility, distributed consensus workers, wake-word/continuous voice, and complete PT-BR coverage remain documented limitations or future enhancements. Physical Galaxy A54/Termux validation is still required for device-specific behavior.

## [1.0.0] - 2026-11-29

### Identity & Coexistence
- Separate `applicationId` (`com.phoneuse.advanced`), `versionCode = 100`, `versionName = "1.0.0"`, allowing installation side-by-side with the original `com.phoneuse` v0.0.8 app.
- Preserved original MIT license, credits, UI, AccessibilityService, providers, routines, widgets, and 1,500+ upstream unit tests.

### Direct Termux Integration (No Root)
- Added `TermuxCommandBridge` (`http://127.0.0.1:18765` authenticated loopback bridge + `com.termux.RUN_COMMAND` fallback via `TermuxResultReceiver`).
- Added `TermuxRiskClassifier` with confirmation gating for destructive commands and package installs, plus `TermuxModule` (`termux_exec`, `termux_processes`, `termux_process_logs`, `termux_cancel`, `termux_status`).

### Universal MCP Client & Termux MCP Server
- Upgraded `McpClient`, `McpServer`, and `Connectors` with legacy SSE fallback, authenticated `http://localhost` / `http://127.0.0.1` support, per-server timeouts, custom headers, and built-in `TERMUX` MCP preset.
- Built zero-dependency Python 3 `termux-mcp-server/` (`server.py`, `install.sh`, `test_server.py`, `README.md`) exposing 12 tools (shell, files, search, git, tests) strictly bound to `127.0.0.1` with Bearer token auth.

### Advanced File System & Autonomous Coding Environment
- Added `AdvancedFileTools` & `AdvancedFileModule` (15 tools: multi-file read, line-ranged read, edit, multi-edit, regex grep, symbol search, diff, unified patch, zip/unzip with Zip-Slip protection, project analysis, backups/restore, syntax validation).
- Added `ProjectWorkspaceStore`, `CodingSessionEngine`, and `CodingModule` (plan tracking, infinite-loop guard, build/test completion gate, Minecraft Bedrock add-on scaffolding & `.mcaddon` packaging).

### Full GitHub Integration & Cloud Compilation
- Added `GitHubClient` (official REST API v3) and `GitHubModule` (12 tools: repos, branches, file read/commit, compare, PRs, issues, GitHub Actions runs/trigger/job logs/artifact download).
- Updated `.github/workflows/ci.yml` to upload `OpenPhoneUse-Advanced-debug-apk`.

### Persistent Background Execution
- Added `AutonomousTaskService` (`foregroundServiceType="dataSync"`), `BackgroundTaskWorker` (WorkManager recovery), `BackgroundTaskStore`, and `BackgroundTaskModule`.
- Explicitly separates `HEADLESS` (runs with screen off) from `UI_DEPENDENT` (pauses safely to `WAITING_SCREEN_UNLOCK`), with battery guard (<10%), network recovery, checkpoints, and crash recovery.

### Multi-Agent Architecture & Scoped Memory
- Added `MultiAgentCoordinator` with 7 specialist agents (Supervisor, Programador, Pesquisador, Revisor, Testador, Executor, Especialista Android), Single-Agent cost-saving mode, concurrency limit tuned for Galaxy A54 ARM64, per-file edit locks, and exclusive AccessibilityService visual mutex.
- Added `ScopedMemoryStore` (Global, Project, Agent, Decisions, Solved Issues) with selective keyword retrieval and JSON export/import.

### UI Hub & Security
- Added `AdvancedHubScreen` (7 live Compose tabs accessible from the navigation drawer: Projects, Termux, Background, Agents, GitHub, Memory, Security).
- Added `SecretRedactor`, `PromptInjectionGuard`, and `AuditLogStore` with Android Keystore (`SecretBox`) secret storage.
