# NEXUS 6.0 — implementação da etapa Universal Agent Platform

Branch: `devin/1765261000-nexus-60-universal-agent`. Base: `main` 5.8.0 (`73b99d2`). Data: 2026-12-09.

## Escopo desta etapa

Esta etapa implementa a infraestrutura central real da 6.0 sem reiniciar o projeto e sem remover os sistemas validados da 5.8.0. Ela **não** declara a plataforma universal inteira como finalizada: integrações que dependem de credenciais reais, dispositivos externos ou serviços sem API pública permanecem como configuração/limitação explícita.

## Implementado nesta branch

### NEXUS Core e continuidade independente de provedor

- `AgenticCenter` agora possui planejamento hierárquico com `parentId`, dependências entre etapas, controle de tentativas, bloqueio de loops por limite de retry, decisões, artefatos, erros, transições de modelo e revisão estrutural.
- `agent_handoff` produz um snapshot compacto e neutro de provedor com objetivo, fase, critérios, etapas, evidências, arquivos, ferramentas, decisões, erros, transições e próximas etapas.
- `DynamicModelClient` resolve o provedor/modelo configurado a cada turno. Se o usuário trocar de modelo/provedor durante uma tarefa, o próximo turno usa a nova configuração e o snapshot de continuidade é injetado como memória operacional, sem depender do histórico interno do provedor anterior.
- Fallback automático continua registrando transições no estado agentico.

### Model Gateway universal

- `UniversalModelGateway` cataloga OpenAI, Anthropic, Gemini, xAI, OpenRouter, Groq, DeepSeek, Qwen, Mistral, Together, Ollama, LM Studio e endpoints compatíveis.
- Capacidades usam `YES/NO/UNKNOWN`: endpoints desconhecidos não recebem capacidades inventadas.
- OpenRouter usa descoberta real `/models` para contexto, custo e parâmetros suportados quando disponível.
- Ferramentas internas: catálogo, status, validação, configuração guiada por preset e descoberta de modelos.
- Settings mostra orientação, link oficial e validação de chave sem exibir segredos.

### NEXUS Connect / GitHub

- Implementado GitHub Device Authorization Flow oficial em `GitHubDeviceAuth`.
- A Central NEXUS permite guardar o client ID público de um OAuth App do próprio usuário, iniciar login no navegador, receber o token e listar repositórios.
- Limitação real: o GitHub exige um OAuth App com Device Flow habilitado; não é legítimo embutir ou tomar emprestado o client ID de outro aplicativo. PAT manual continua como fallback.
- Nenhum cookie, senha ou client secret é capturado.
- O fluxo de código remoto agora inclui seleção de repositório na Central, `github_list_files` pela Git Tree API, leitura de arquivos, criação de branch idempotente/recuperável, exclusão de branch com confirmação DELETE, `github_commit_files` atômico multiarquivo pela Git Data API com preservação/escolha de modos `100644`/`100755`/`120000`, remoção atômica de arquivos e fallback seguro para árvores grandes, comparação, criação/listagem/visualização/atualização de PR e consulta de check-runs; ações externas continuam atrás do risk gate.
- Ferramentas GitHub que omitem branch/ref consultam o branch padrão real do repositório em vez de presumir `main`; conteúdo truncado de arquivos/PRs é marcado explicitamente para evitar que o agente trate leitura parcial como arquivo completo.

### NEXUS Doctor

- Nova central unificada `NexusDoctor` verifica internet, provedor/modelo, autenticação, GitHub, Termux, MCP, autoconsciência, notificações, acessibilidade, otimização de bateria e armazenamento.
- Deep validation executa verificações reais com limite de tempo e explica 401/rate limit/ausência de permissão em linguagem operacional.
- Nova aba Doctor na Central NEXUS e ferramenta interna `nexus_doctor`.
- Correções guiadas reais expõem IDs no relatório; `nexus_doctor_fix` exige confirmação e a aba Doctor tem botões que abrem telas/páginas oficiais de notificações, acessibilidade, bateria, rede e Termux. Eles não concedem permissões, instalam apps ou alteram segurança silenciosamente.
- Sanitização remove padrões de token/chave de saídas.

### NEXUS Tools e skills

- Novo `UniversalToolCatalog` fornece registro NEXUS-owned de ambiente, risco, permissões, dependências, timeout, política de execução e origem dos metadados.
- Ferramentas desconhecidas recebem inferência conservadora explicitamente marcada; metadados não fingem manifests inexistentes.
- `nexus_tool_catalog` permite auditoria em execução sem ativar ferramentas.
- `ToolExecutor` aplica timeout central por ferramenta e continua usando seleção dinâmica/`search_tools`.
- Skills ganharam `skill_auto`: seleção determinística por tags/nome/dependências/descrição e carregamento sob demanda da skill relevante. Instruções seguem tratadas como não confiáveis.

### Runtime universal real

- Nova abstração `UniversalRuntime` com capacidades reais: Android sandbox, Termux local, servidores SSH configurados e superfícies Docker controladas nesses servidores.
- Android não é fingido como shell; ele reporta `canShell=false`.
- Termux executa via ponte real. SSH executa via OpenSSH no Termux e SCP para transferência. Docker não é simulado como computador local: cada servidor SSH configurado ganha um runtime `docker:<server-id>` com operações controladas reais `status/images/ps/run/start/logs/stop/remove`.
- Seleção automática: trabalho normal prefere Termux; trabalho pesado/longo ou `preferRemote` prefere SSH configurado. GitHub Actions agora também aparece como runtime oficial para listar workflows/runs, disparar workflow_dispatch com inputs JSON validados e branch padrão real, correlacionar somente execuções `workflow_dispatch` criadas após o dispatch, aguardar conclusão/timeout, consultar jobs/logs/artifacts e solicitar cancelamento de run; ele não é tratado como shell arbitrário nem escolhido automaticamente para comandos genéricos.
- Ferramentas `runtime_list`, `runtime_exec` e `runtime_transfer` exigem confirmação para execução/transferência; comandos destrutivos usam categoria DELETE sempre confirmada e runtimes GitHub/Termux/SSH/Docker respeitam os grupos de recursos desativados no painel do chat.
- `runtime_processes`, `runtime_logs` e `runtime_cancel` expõem processos reais da ponte localhost autenticada do Termux e, em runtimes SSH, também consultam uma amostra limitada de processos remotos pertencentes ao usuário SSH por `ps` sobre OpenSSH. Processos remotos recebem identificadores explícitos `remote:<pid>`; cancelamento remoto exige confirmação DELETE e envia SIGTERM com verificação posterior. Processos ssh/scp são filtrados pelo alvo e pela porta configurados antes de inspeção/cancelamento usando parsing de argumentos do comando. Logs de processos remotos destacados não são inventados: stdout/stderr só existe quando o trabalho usa worker/results ou redirecionamento explícito para arquivo.
- O worker persistente SSH agora possui ciclo de vida de jobs: submissão atômica por temporário+rename sem sobrescrever ID existente, `ssh_worker_jobs` para listar fila/execução/órfãos/pedidos de cancelamento com estado de PID, `ssh_worker_output` para cauda limitada ao vivo, `ssh_worker_result` para resultados e `ssh_worker_cancel` para cancelamento confirmado. Jobs enfileirados são removidos antes de executar; jobs em execução recebem SIGTERM no grupo de processo, com observação do grupo mesmo se o wrapper direto morrer primeiro e SIGKILL somente após graça; descendentes fora do grupo continuam sem garantia. Captura de saída é limitada e jobs que inundam stdout/stderr são encerrados/truncados em vez de encher disco. O worker grava PID/início e usa wrapper que registra código de saída; após reinício ele recupera jobs `.running` cuja identidade seja verificável por `/proc`, continua timeout/cancelamento/limite e finaliza com `recovered=true`, inclusive lendo código de saída de job finalizado durante a reinicialização quando o arquivo íntegro existe. Jobs legados sem metadata viram `.orphaned` com resultado `interrupted` explícito. O cancelamento também compara versão/PID e cmdline do worker via `/proc` para reduzir confiança em PID reutilizado. Start/status/stop distinguem worker verificado, versão antiga, PID não verificável e PID reutilizado; stop falha fechado ou remove pidfile stale sem matar processo estranho e não declara encerramento quando o worker ignora SIGTERM. Parar o worker não promete matar um job já em execução.
- A aba Termux mostra capacidades/limitações dos runtimes reais em linguagem simplificada/localizada. Docker nunca é escolhido automaticamente como shell genérico; o uso exige `runtime_id` explícito e a disponibilidade real do daemon é sondada por `status`.
- A aba Terminal da Central também possui transferência manual de arquivos com direção explícita, validação local de campos/URI e confirmação obrigatória. Para Docker, `container://nexus-nome/caminho/absoluto` usa staging temporário no servidor SSH confiável e `docker cp` verificado por label; alpha21 corrigiu a ordem real dos argumentos SCP no download container→telefone e validou upload/download live end-to-end no emulador com conteúdo idêntico e cleanup confirmado.

### Multiagentes supervisionados

- Subagentes agora podem usar um modo de provedor configurado diferente do modelo supervisor (`model_mode`), sem copiar credenciais.
- `SubagentOrchestrator` cria papéis distintos planner/executor/auditor com escopo não sobreposto, agora com limite real de até 3 subagentes ativos/paralelos e instruções de papel injetadas no prompt.
- Por padrão `subagent_delegate_team` executa pipeline estruturado planner→executor→auditor: registros carregam `teamId`/`dependsOn`, dependentes aguardam relatórios terminados e recebem esses relatórios como dados/evidência explicitamente não instrutivos. Dependência ausente/cancelada/falha interrompe o dependente sem consumir tokens; `pipeline=false` preserva modo paralelo independente quando solicitado.
- `subagent_team_result` consolida relatórios da equipe por `team_id` com espera limitada, agregando status/tokens/ações/dependências/resultados/erros por papel como evidência estruturada; não finge consenso automático, e relatórios persistidos na memória recebem `teamId` como tag.
- `team_token_budget` opcional (omitir desativa; zero explícito é rejeitado) limita tokens combinados de entrada+saída reportados pelos provedores para a equipe; uso é atualizado por turno em ledger independente do histórico limitado, novos turnos param ao atingir o limite e membros restantes são cancelados. Respostas pagas são preservadas como evidência, ferramentas sem turno de verificação não executam, chamadas já em andamento podem consumir antes do cancelamento e provedores que omitem uso não podem ser limitados com precisão.
- Tarefas ativas duplicadas são rejeitadas.
- Ferramenta `subagent_delegate_team` cria equipe supervisionada com confirmação de custo.
- Executor/coder pode receber `write_paths`/`executor_write_paths` com no máximo 8 arquivos exatos aprovados pelo usuário; esse escopo usa sempre o gate estrito de aprovação, mesmo quando confirmações configuráveis estão desligadas. Planner/auditor continuam somente leitura. As escritas do executor são exclusivamente de arquivos, limitadas a 12 operações, confinadas às raízes autorizadas, com backup, locks semânticos e auditoria; `subagent_multi_edit` aplica múltiplas substituições exatas transacionalmente com rollback e locks multiarquivo, rejeitando expansão excessiva antes da alocação e UTF-8 inválido antes da reescrita mutável, sem bloquear inspeção somente leitura; argumentos obrigatórios omitidos são rejeitados sem alterar o arquivo; shell, segredos, mensagens e controle do dispositivo continuam indisponíveis; desativar Arquivos avançados no painel de recursos também bloqueia esse escopo.
- Limite honesto: o executor não executa shell/builds nem recebe escopo amplo de diretórios; o agente principal continua responsável por verificação, comandos e efeitos externos mais sensíveis.
- O painel de recursos do chat possui o grupo Colaboração multiagente, que desativa centralmente ferramentas `subagent_*` quando o usuário não quer delegação.

### Devin Cloud / agente externo oficial

- Novo `DevinCloudClient` usa exclusivamente a API pública Devin v3 com Bearer token: `/v3/self`, criação, listagem cursor-based de sessões, listagem de repositórios disponíveis, status, mensagens, follow-up, archive/delete de sessões. A serialização usa os campos oficiais `first`/`after`; não há scraping, cookies, shell arbitrário ou computador de nuvem inventado.
- Ferramentas `devin_cloud_*` expõem status, teste, listagem de sessões/repositórios, criação, consulta, mensagens, follow-up, encerramento e desconexão local. Criação/follow-up/encerramento/desconexão passam por confirmação explícita; prompts são truncados/redigidos contra padrões de segredos, memória externa e `resumable` podem ser controlados explicitamente, e custo máximo usa `max_acu_limit` inteiro positivo quando informado.
- `DevinCloudRuntime` registra a superfície como `CLOUD_AGENT` real: pode persistir após o telefone dormir e ser cancelada, mas declara `canShell=false`, `canTransferFiles=false` e ausência de VM arbitrária. `runtime_exec` bloqueia uso indevido como shell e `runtime_processes`/`runtime_cancel` operam sessões reais listadas pela API.
- A aba “Agentes na nuvem” orienta permissões, valida credencial antes de salvar no Keystore/DataStore criptografado, permite testar/desconectar localmente, lista sessões reais e delega pelo chat com instruções que exigem evidência via status/mensagens.

### Preparação multiplataforma

- `DeviceBridgeProtocol` implementa envelope/hello autenticado por HMAC-SHA256 com timestamp, nonce e capacidades para um futuro computador real.
- É apenas protocolo: nenhum desktop fictício ou serviço inexistente foi exposto na interface.


### NEXUS Code integrado

- Nova superfície `nexus_code_*` consolida abertura/análise de projeto, indexação seletiva, status, diff Git real, patches com backup, terminal do projeto, verificação build/test e gate de conclusão.
- A superfície orquestra os sistemas reais existentes (`ProjectWorkspaceStore`, `AdvancedFileTools`, `CodeIndexStore`, Termux e `CodingSessionEngine`) em vez de simular uma IDE separada.
- `nexus_code_git` cobre mutações explícitas de branch/commit/restore; commit/restore exigem caminhos relativos nomeados, rejeitam globbing/pathspec amplo e restore usa confirmação DELETE com locks semânticos.
- `nexus_code_shell`/comandos customizados aceitam `lock_paths` declarados para coordenação multiagente; a UI de confirmação deixa claro que esses caminhos coordenam agentes, mas não restringem o shell.
- `nexus_code_verify` registra exit code/saída no loop guard; `nexus_code_finish` falha quando etapas ou evidências de verificação ainda não existem. Um patch posterior invalida evidências antigas sem apagar contadores de falhas repetidas, exigindo nova verificação sem reiniciar artificialmente a proteção contra loops.
- Comandos são executados com `cd` explícito validado para a raiz do projeto, evitando evidência produzida no diretório errado; diffs combinam HEAD→índice/worktree em um único resultado dentro do limite solicitado, com fallback para staged antes do primeiro commit e aviso explícito quando o diff é truncado.
- Se a inspeção Git for bloqueada pelo painel de recursos ou falhar, `nexus_code_finish` declara que a árvore não foi inspecionada em vez de afirmar falsamente que não há mudanças.
- Patches ficam confinados ao projeto gerenciado, exigem confirmação, respeitam locks semânticos e são registrados no histórico de modificações com redaction de segredos.
- A aba Projetos também executa ações diretas determinísticas do próprio NEXUS Code (`Analisar agora`, `Status + diff`, `Testar`, `Compilar`) sem depender de uma rodada de modelo para operar um workspace já importado; saídas técnicas são mostradas no cartão do projeto e auditadas.
- Teste/compilação direta abre confirmação em português com projeto, diretório e comando exato. O argumento interno `expected_command` faz `nexus_code_verify` falhar fechado se a configuração mudou depois da revisão, evitando executar um comando diferente do confirmado.
- A criação/importação simples da aba Projetos usa `ProjectImportPlanner`: quando o diretório padrão `NexusAIProjects` permanece inalterado, o workspace vai para uma subpasta derivada do nome do projeto; quando o usuário edita o campo, o caminho é tratado como diretório exato. O formulário orienta esse comportamento em português, evita duplicatas por caminho canônico e exibe falhas reais sem crash.
- Remover workspace na aba Projetos exige confirmação explícita informando que arquivos do diretório não são apagados; a ação remove somente registro/checkpoints/histórico mantidos pelo NEXUS.
- Comandos Git do NEXUS Code passam `safe.directory` somente para a raiz canônica exata do projeto, necessário em repositórios no armazenamento compartilhado Android/Termux; isso não altera `.gitconfig` global nem concede confiança ampla fora do workspace gerenciado.
- Os botões de ação do projeto usam `FlowRow` para permanecer visíveis em telas estreitas em vez de esconder compilação/remoção em rolagem horizontal.


### Locks semânticos multiagente

- Novo `SemanticFileLockStore` persistente mantém concessões com expiração por dono (`conversation:<id>`), impedindo que execuções concorrentes editem arquivos/diretórios sobrepostos.
- O executor central cria automaticamente travas curtas ao redor de ferramentas reais de escrita (`write_file`, `edit_file`, `multi_edit`, `apply_patch`, arquivamento, extração, movimentação e exclusão), liberando-as mesmo em falha/cancelamento.
- Ferramentas explícitas `file_lock_list/check/acquire/release` permitem coordenação mais longa entre agentes; liberação forçada de trava de outro dono exige confirmação de segurança. IDs gerados são distinguidos por formato para que caminhos relativos começando com `lock_` continuam a ser tratados como arquivos.
- Conflitos são avaliados por caminho exato e hierarquia de diretório; caminhos relativos usam a mesma base de armazenamento compartilhado das ferramentas de escrita. Uma trava explícita de longa duração do mesmo dono não é encerrada pela proteção automática curta. Comandos shell arbitrários continuam fora dessa garantia porque seus alvos não são estruturalmente conhecidos.


### Interface 6.0 reorganizada e pt-BR ampliado

- A Central NEXUS agora abre com ações guiadas (“comece por aqui”) que explicam o resultado de cada área: diagnóstico, conexões, projeto de código, equipe de agentes e automação.
- A seleção de idioma ficou visível na tela inicial do chat e na página inicial da Central, além das Configurações, e aplica Português imediatamente.
- As seções foram reorganizadas para áreas compreensíveis: começar/diagnosticar, conexões, agentes/voz, projetos/arquivos, terminal/execução, tarefas/automação, ferramentas/criação e memória/segurança. A home/menu lateral usam o nome explícito “Central de ferramentas” para tornar o destino descobrível.
- Nova área “Agentes” mostra status real dos subagentes, tokens, erros, cancelamento, equipe/dependências do pipeline e delegação planner/executor/auditor com escopo explícito de escrita quando aprovado.
- O catálogo offline pt-BR foi ampliado e dezenas de textos dinâmicos legados receberam tradução explícita no chat, cartões, memória, rotinas, conectores, configurações, permissões e fluxos de confirmação. Nomes próprios, IDs de modelos, endereços, comandos e mensagens técnicas retornadas por provedores permanecem no formato original por segurança/precisão.
- A alpha13 corrigiu textos visíveis da home/menu para pt-BR mais claro e brasileiro (“Perto de mim”, “Quando sair?”, “Organizar arquivos”, prompts das sugestões e mensagem inicial de conversas).
- A alpha14 adicionou a aba “Agentes na nuvem” dentro de Conexões e diagnóstico de configuração criptografada na aba Status.
- A alpha18 completou a passagem explícita dos textos dinâmicos simples detectados em chamadas legadas `tr(en, ko)` para português, preservando placeholders; a varredura restante encontra apenas números puros, pontuação e nomes próprios como `KakaoMap`/`Google Maps`. A busca da Central foi movida para o topo, antes das ações rápidas; durante uma consulta, essas ações são ocultadas para deixar os resultados no primeiro plano.

### Infraestrutura de release

- O workflow manual `release.yml` agora usa os caminhos reais `app-lite-release.apk`/`app-full-release.apk`, compila os flavors em passos separados para reduzir contenção de memória do R8, valida assinatura/versão/zipalign dos dois flavors e cria draft com quatro assets (`apk`/`sha256` lite e full), eliminando a referência obsoleta a um APK único sem flavor.

## Testes adicionados/alterados nesta etapa

- `AgenticCenterContinuityTest`
- `FallbackModelClientTest`
- `UniversalModelGatewayTest`
- `GitHubDeviceAuthTest`
- `NexusDoctorReportTest`
- `UniversalToolCatalogTest`
- `AgentSkillMatcherTest`
- `UniversalRuntimeCenterTest` ampliado para parsing procps/fallback `/proc`, integração de sonda/cancelamento via transporte SSH simulado, redaction de argumentos sensíveis/Bearer e validação/geração segura de `remote:<pid>`
- `RemoteSshSupportTest` ampliado para protocolo de instalação/submissão/listagem/cancelamento/output ao vivo de worker e execução real local do script Python embutido cobrindo cancelamento antes do início, cancelamento em execução por grupo de processo incluindo escalada a SIGKILL quando TERM é ignorado, validação positiva/negativa da identidade do PID do worker, start/status/stop reais do worker, proteção contra matar PID não correspondente e falha sem remover pidfile quando um worker ignorar SIGTERM, truncamento/encerramento por excesso de saída, recuperação após reinício com `recovered=true`, recuperação de job finalizado durante a reinicialização via exit code, cancelamento de job recuperado e órfão legado sem metadata
- `SecurityTest` ampliado para redaction de valores sensíveis passados como argumentos separados em linhas de comando, inclusive Bearer como valor de opção sensível
- `DynamicModelClientTest`
- `SubagentOrchestratorTest`
- `SubagentCenterTest`
- `SubagentWriteExecutorTest`
- `SubagentModuleWriteTest`
- `DeviceBridgeProtocolTest`
- `NexusCodeModuleTest`
- `SemanticFileLockStoreTest`
- `SemanticFileLockExecutorTest`
- `RuntimeModuleFeatureGateTest`
- `RuntimeProcessModuleTest`
- `DoctorFixPlannerTest`
- `SubagentWriteExecutorTest` ampliado para multi edição transacional/rollback/locks e substituição whitespace-only
- `AdvancedFileToolsTest` ampliado para não reescrita indevida em validação rejeitada, limite preventivo de expansão e rejeição de UTF-8 inválido sem corrupção
- `SubagentModuleWriteTest` ampliado para escopo exato e uso de `subagent_multi_edit`
- `GitHubClientTest` ampliado para commits atômicos com remoção, modos explícitos, branches idempotentes/exclusão, PRs e check-runs
- `GitHubModuleTest` para branch padrão real do repositório e confirmações DELETE/SEND antes de remoções/atualizações de PR
- `UniversalRuntimeCenterTest` ampliado para inputs `workflow_dispatch` com espaços internos, JSON citado e resolução do branch padrão quando a ref é omitida
- `PtTranslationsTest` ampliado para cobrir fallback pt-BR de rótulos centrais
- `DevinCloudClientTest`
- `DevinCloudModuleTest`
- `DevinCloudRuntimeTest`
- `PortugueseDynamicTextTest` para plural/datas/prompts de briefing em português
- `DockerRuntimeTest` para comandos controlados Docker, isolamento/limites, rejeição de entradas perigosas, parsing de containers, transferência SCP/docker cp com staging/cleanup e logs/stop somente `nexus-*`; `UniversalRuntimeCenterTest`/`RuntimeModuleFeatureGateTest` ampliados para seleção explícita e bloqueio por grupo de recursos
- `RuntimeManualSafetyTest` para confirmação de comandos destrutivos/pacotes e mutações Docker controladas no console manual
- `RuntimeUserPresentationTest` para apresentação simplificada/localizada do registry sem dump técnico

## Cenários de aceitação: estado honesto

| Cenário | Estado |
|---|---|
| Conectar GitHub por fluxo oficial simplificado | Implementado Device Flow, mas depende de OAuth App do usuário e validação real no aparelho/navegador. |
| Selecionar repositório e alterar código | Infraestrutura GitHub/projetos existente preservada; validação live depende de token/credenciais. |
| Analisar/planejar/modificar/testar | Ferramentas e gates existentes preservados; runtime universal adicionado. |
| Trocar de modelo durante tarefa | Implementado com `DynamicModelClient` + handoff; depende de dois provedores realmente configurados para validação live. |
| Interromper/recuperar tarefa | Checkpoints/plano/background existentes preservados; não houve teste físico novo no A54. |
| MCP/Termux | Integrações existentes preservadas; Doctor/runtime reportam estado real. |
| Diagnosticar conexão inválida | Doctor implementado; a aba Cloud Agents também valida credencial/organização antes de salvar. Testes unitários cobrem renderização/severidade e erros HTTP; live exige credenciais inválidas/reais controladas. |
| Segurança de credenciais | Keystore existente preservado; nenhuma credencial nova em código/logs intencionalmente. |
| Segundo plano Android | Infraestrutura existente preservada; limitações Doze/OEM continuam. |
| Não regressão | Suite unitária completa executada nesta branch; resultado final documentado na release/validação. |

## Interface simplificada alpha15

A Central NEXUS abre primeiro em modo simples orientado a objetivos. As ações comuns — diagnosticar, conectar contas, escolher idioma, trabalhar em código, coordenar agentes, abrir configurações e criar automação — continuam visíveis com descrição do resultado. O diretório técnico completo fica recolhido atrás de `Ver todas as ferramentas e áreas avançadas` para reduzir ruído; a busca continua avaliando todas as áreas e revela resultados avançados mesmo sem abrir o diretório manualmente.

Rótulos visíveis em português foram revistos nas áreas principais, e os prompts guiados de projetos/agentes enviados ao chat agora possuem versão pt-BR. Mensagens técnicas dinâmicas, valores de provedores e identificadores de ferramentas permanecem inalterados quando são dados operacionais, não literais fixos de interface.



## Tradução dinâmica e descobribilidade alpha18

A alpha18 fecha uma lacuna de localização que o catálogo offline exato não conseguia resolver: textos interpolados eram avaliados antes de chegar a `tr`, portanto nunca correspondiam a uma chave estática. As chamadas dinâmicas simples restantes receberam terceiro argumento português explícito, com placeholders preservados e sem traduzir identificadores técnicos, campos JSON, nomes de provedores ou valores operacionais. Também foram corrigidos prompts de briefing/clima que ainda podiam sair em coreano/inglês em português, plural de durações e textos condicionais de encomendas/respostas.

A busca da Central agora aparece antes das ações rápidas, coerente com a orientação exibida no topo; quando há texto na consulta, as ações rápidas ficam ocultas para priorizar os resultados. Auditoria lexical local após a mudança: nas chamadas simples auditáveis restantes, os únicos textos dinâmicos sem terceiro argumento são números puros; os únicos estáticos sem tradução exata são pontuação/nomes próprios/intencionalmente invariantes (`OK`, `.`, `, `, `KakaoMap`, `Google Maps`). Isso não promete tradução de erros retornados por provedores, comandos técnicos ou strings legadas fora do padrão auditado.

## Execução Docker controlada alpha16

A plataforma passa a tratar containers como um ambiente real, mas delimitado, em vez de fingir uma máquina virtual inexistente. Para cada servidor SSH confiável configurado, o registry cria `docker:<server-id>` como runtime `CONTAINER` independente de shell automático.

A superfície aceita apenas operações controladas:

- `status`, `images` e `ps` sondam o daemon Docker remoto real.
- `run <image> [mem=...] [cpus=...] [network=none|bridge] -- <comando>` executa um container efêmero com `sh -lc`, `--cap-drop=ALL`, `no-new-privileges` e `--pids-limit=256`.
- `start <nexus-nome> <image> ... -- <comando>` cria container destacado gerenciável com label `com.nexusai.managed=true`; `logs`, `stop` e `remove` só aceitam nomes `nexus-*` validados e verificam a label antes do controle de ciclo de vida. `remove` usa `docker rm` sem `-f`, exigindo parada explícita antes da remoção.
- `runtime_processes` lista containers reais como `container:<nome>`, marcando containers sem label/gerenciamento NEXUS como não gerenciáveis; `runtime_logs` usa `docker logs`; `runtime_cancel` usa `docker stop` somente após confirmação DELETE.
- `runtime_transfer` agora transfere arquivos individuais entre o telefone e `container://nexus-nome/caminho/absoluto` usando SCP para um arquivo temporário gerado em `/tmp` no servidor confiável e `docker cp` somente após verificação da label; a limpeza do temporário é tentada em sucesso, falha de cópia e exceções de transporte. O arquivo temporário fica no `/tmp` do servidor confiável apenas durante a transferência; se SSH cair no meio, a limpeza pode ser impossível e o erro informa essa incerteza.

Volumes, flags arbitrárias, modo privilegiado e rede `host` são intencionalmente rejeitados. Transferência de arquivos usa exclusivamente staging SCP gerado pelo NEXUS mais `docker cp` verificado; não há montagem de diretórios do host, escolha arbitrária de caminho host fora do staging temporário ou promessa de transferência recursiva de diretórios nesta superfície inicial. A alpha19 validou live no emulador o transporte Android/Termux/OpenSSH contra um servidor SSH autorizado da VM com daemon Docker: `status` retornou client/server reais e `run alpine:3.20 -- echo docker-runtime-ok` executou container efêmero com exit 0. Isso não substitui validação no Galaxy A54 nem no servidor de produção do usuário.

## Execução manual, segurança e clareza alpha20

O console manual da aba Terminal agora executa comandos normais imediatamente, mas classifica comandos destrutivos/alterações de pacotes antes de chamar o runtime. Quando o risco exige revisão, um diálogo em português mostra o comando e o runtime alvo; `Cancelar` impede qualquer execução e `Executar mesmo assim` é a única via de continuar. Além de padrões shell perigosos como `rm`, `dd`, `kill`, `shutdown` e instalação/remoção de pacotes, as mutações controladas Docker `stop`/`remove` também passam por essa confirmação manual. Isso reduz toque acidental, mas não finge tornar comandos arbitrários seguros: efeitos fora do classificador continuam responsabilidade explícita do usuário.

O registry de runtimes deixou de exibir o dump técnico `available=...` na superfície principal. `RuntimeUserPresentation` renderiza guia rápido, rótulos claros (`Termux neste telefone`, `Servidor SSH ...`, `Docker em ...`), disponibilidade/verificação, capacidades shell/arquivos/cancelamento, uso recomendado e limitação real; limitações conhecidas são traduzidas quando há texto controlado pelo NEXUS e preservadas sem invenção quando são dados técnicos/customizados. A busca da Central passou a associar `docker`, `container`, `runtime` e `execução manual` às áreas reais de terminal/remoto, e o relatório é regenerado ao trocar idioma. A validação alpha20 no emulador executou o ciclo Docker real `status`, `start`, `ps`, `logs`, `stop` confirmado e `remove` confirmado contra o servidor autorizado da VM, tudo com exit 0.

## Interface simplificada alpha24

O Painel de trabalho agora usa linguagem orientada ao resultado em português: `Acompanhamento dos projetos`, contagens de projetos/tarefas/automações/agentes, pontos de recuperação e ações compreensíveis (`Retomar no chat`, `Salvar ponto de recuperação`). `HubStatusLabels` centraliza rótulos legíveis para estados conhecidos de tarefas/automação e tipos de projeto, preservando valores desconhecidos sem inventar significado. A confirmação de remoção de projeto ficou mais direta e continua deixando explícito que arquivos físicos não são apagados. Isso melhora a superfície principal sem alterar o comportamento de execução ou as proteções já validadas.

## Integridade atômica de projetos alpha25

A criação/importação de projetos agora é protegida no armazenamento, não apenas na interface. `ProjectWorkspaceStore.createOrImport` canonicaliza o diretório dentro do mutex e rejeita `ProjectAlreadyExistsException` antes de criar diretório/registro quando o workspace já existe. Testes unitários cobrem rejeição direta, corrida concorrente e alias por symlink. A interface desativa salvar/scaffold durante operações e traduz a duplicidade sem crash. A validação live também encontrou um caso real de UX: após o formulário ser limpo, um segundo toque atrasado podia criar `NewProject`; agora nome explícito é obrigatório antes de criar/importar/scaffold. O checklist físico `docs/PHYSICAL_VALIDATION_GALAXY_A54.md` passa a registrar o gate objetivo exigido antes da versão estável.

## Limitações conhecidas

- OAuth simplificado de OpenAI/Anthropic/Gemini nem sempre existe para API; chaves continuam necessárias quando o provedor exige.
- O Device Flow do GitHub não pode ser zero-config sem um OAuth App controlado pelo projeto/usuário.
- GitHub Actions não virou runtime shell arbitrário: ele executa operações de workflows/runs/artifacts por API oficial, não comandos genéricos sem workflow configurado.
- `github_commit_files` valida modos Git explícitos (`100644`, `100755`, `120000`), mas não executa validação semântica do alvo de symlinks nem das consequências de converter arquivo↔symlink; a operação permanece atrás de confirmação explícita.
- A validação Bedrock padrão agora exige UUIDs válidos, versões de três inteiros e campos de módulo, mas ainda não substitui testes dentro do Minecraft/LeviLauncher.
- Devin Cloud agora tem integração oficial real, mas nenhuma chamada live foi validada neste ambiente por ausência de credencial organizacional; anexos/upload/download, playbooks, structured output, knowledge, secret ids e políticas avançadas da API ainda não são expostos. Docker externo agora possui integração controlada sobre SSH confiável, sem volumes, flags arbitrárias, modo privilegiado ou rede host; alpha19 validou `status`/`run` e alpha20 validou o ciclo controlado `status/start/ps/logs/stop/remove` live no emulador contra daemon da VM autorizada, mas Galaxy A54/servidor real do usuário e transferência live end-to-end continuam pendentes. Transferência é para arquivos individuais e depende de staging temporário/SCP; diretórios não são prometidos.
- O cancelamento remoto SSH usa SIGTERM e depende do sistema operacional/permissões reais; um processo pode ignorar o sinal ou permanecer como zumbi até reaping, e stdout/stderr de processos destacados não pode ser recuperado retroativamente sem redirecionamento/worker.
- A recuperação de worker SSH e a validação de identidade do worker para cancelamento dependem de `/proc` e de metadata PID gravada após o spawn; uma falha numa janela mínima antes da gravação, PID reutilizado com linha de comando indistinguível ou sistemas sem `/proc` falham fechado/viram órfãos em vez de inventar controle. Jobs legados sem metadata podem continuar executando fora do controle do worker e exigem inspeção manual.
- Desktop/Windows/Linux não existe ainda; só há protocolo e separação inicial.
- Subagentes não executam shell/comandos independentes e não recebem escopo amplo de diretório; escritas de executor são limitadas a arquivos exatos aprovados e a verificação/build continua supervisionada pelo agente principal. Escritas individuais separadas continuam não sendo transacionais entre si; o executor deve usar `subagent_multi_edit` para substituições exatas dependentes, que recebe backup único e rollback. O supervisor deve inspecionar/verificar o resultado.
- A tradução pt-BR da navegação principal foi preservada/ampliada, mas mensagens dinâmicas/técnicas de provedores ainda podem aparecer em inglês.
- Creative Studio, integrações sociais e escritório virtual não foram expandidos nesta etapa; o núcleo teve prioridade conforme o roadmap.

## Próximas etapas recomendadas

1. Validar no Galaxy A54 com credenciais reais: GitHub Device Flow, dois provedores para troca de modelo, Termux, MCP e SSH.
2. Validar no Galaxy A54 físico a superfície integrada NEXUS Code com um projeto real, diff Git e comandos de teste no Termux; alpha22 já validou esse fluxo no emulador com projeto Python real.
3. Validar GitHub Actions com um repositório real contendo `workflow_dispatch`, artifact e cancelamento de run.
4. Validar no Galaxy A54/servidor real do usuário o ciclo Docker controlado completo e a transferência telefone↔container; alpha19 já validou `status`/`run` e alpha20 validou `status/start/ps/logs/stop/remove` reais no emulador contra a VM autorizada.
5. Validar Devin Cloud com credencial organizacional real e depois avaliar anexos/artifact flows quando necessários.
6. Continuar revisão editorial pt-BR dos textos técnicos restantes e dividir arquivos Compose grandes somente com testes de regressão de UI.
7. Validar o fluxo GitHub ponta a ponta com conta real: selecionar repositório, inspecionar árvore, criar branch, commit multiarquivo atômico, Actions e PR.
