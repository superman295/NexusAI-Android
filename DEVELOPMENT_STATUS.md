## 2026-12-11 — NEXUS 6.0.0-alpha32 validated prerelease

- Implementado ciclo operacional real de avaliação/teste no Evolution Manager: `IN_EVALUATION` e `IN_TEST` agora têm transições persistidas, metadados de veredito, rejeição/suspensão em falha e aprovação explícita separada da aprovação de teste.
- Implementada ativação gradual honesta: versões aprovadas podem ser expostas inicialmente apenas nos modos Adaptativo/Evolução profunda (`rollout_scope=adaptive_deep`) e depois ampliadas explicitamente para todos os modos.
- Evolution Center passou a exibir histórico persistido de snapshots, escopo de exposição e comparação real por linhas com a versão anterior; a ferramenta adaptativa do agente também expõe avaliação/teste/rollout sem novas permissões.
- Implementados comandos naturais determinísticos em português que funcionam sem provedor para aprendizado semanal, aprendizado com erro, rejeição de estratégia, comparação de versões, proposta de skill, evolução profunda por conversa e análise objetiva; respostas locais não são contadas como execuções de modelo.
- Validação final registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA32.md`: 1.698 testes/flavor (0 falhas/erros), lint/build/assinatura/zipalign aprovados, update alpha31→alpha32 sem wipe, comandos live no chat sem provedor e fluxo avaliação→teste→ativação gradual validado no emulador com snapshot persistido após force-stop.
- Estado: alpha32 validada localmente como prerelease de governança/evolução adaptativa; não é a versão final completa nem prova de autoevolução com modelo real. Prova física ARM64, benchmark causal e experimentos/troca com provedores reais continuam pendentes.

## 2026-12-10 — NEXUS 6.0.0-alpha31 validated prerelease

- Implementada camada Adaptive Intelligence inspirada no Harness² sem retreinar pesos: schema SQLite v9, memória estruturada de experiências, recuperação seletiva por domínio/modelo/projeto, blocos explicitamente não privilegiados e captura real de execuções no AgentRunner.
- Implementados Evolution Manager versionado com aprovação/ativação/snapshot/rollback, Propose–Probe–Compose paralelo/sequencial com probes supervisionados read-only, autoavaliação objetiva, recuperação categorizada, AutoSkills por recorrência medida e reversão de regressão por métricas reais.
- Implementado Evolution Center em português com modos, orçamento, experiências editáveis/excluíveis, import/export EXPERIENCE.md, versões, avaliações, experimentos, comparação medida e controle de regressão.
- Segurança: injeção em inglês/português fica em quarentena, credenciais são redigidas/rejeitadas, quarentena não pode ser reativada, scripts/skills executáveis exigem validação/aprovação e limpeza total remove dados adaptativos.
- Validação final registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA31.md`: 1.693 testes/flavor (0 falhas/erros), lint/build/assinatura/zipalign aprovados, instalação sem wipe em schema v9, crash real de avaliação corrigido e exercício final sem fatal/ANR.
- Validação live no emulador: falha controlada sem custo de provedor gerou memória em português, proposta pendente de aprovação e avaliação objetiva; chat exibiu transparência adaptativa e force-stop/reabertura preservou run/experiência/evolução/avaliação.
- Estado: alpha31 validada localmente como prerelease de infraestrutura adaptativa; não é a versão final completa nem prova de autoevolução com modelo real. Prova física ARM64, benchmark causal de eficiência/qualidade e experimentos Propose–Probe–Compose com provedores reais continuam pendentes.

## 2026-12-10 — NEXUS 6.0.0-alpha30 validation candidate

- Implementada integração inicial real do pipeline Craft Anything Study → Build → Check → Refine → Ready: configuração/inspeção de backends, início background gerenciado, leitura de `rebuild/craft.json` e superfícies `craft_rebuild_*`/UI.
- Chaves do provedor ativo só são copiadas após confirmação explícita e passam pelo mapa de ambiente do bridge HTTP autenticado; nunca entram no texto shell persistido. A operação recusa fallback RUN_COMMAND.
- Target/request são escritos como arquivos controlados dentro do caso e lidos pelo shell em runtime, evitando vazar pedidos/URLs no journal durável de processos.
- Rebuild usa timeout background de 10 minutos. IDs estáveis agora incluem backend/stack, corrigindo falha real encontrada na validação: upstream não permite trocar `--build-with` em um projeto já criado, então uma nova variante de stack precisa de caso separado.
- Validação controlada no emulador com backend determinístico `MockLocal`: comando manual Deep com alvo `.so` executou `core target triage`, Build e Checks, terminando `ready` upstream com mecânica/behavior ainda não medido; processo iniciado pela UI/APK final terminou exit 0, manifest `ready`, stack Python e checks build/app-screenshot passaram; caso `refinelive1` validou Refine real: primeiro build com SyntaxError, melhoria upstream e segundo ciclo de checks aprovado.
- Limitação essencial: MockLocal prova orquestração/integração, não capacidade de modelo real nem fidelidade de reconstrução. Provedor real, validação física ARM64 e uso espontâneo em conversa permanecem pendentes.
- Estado: alpha30 em validação local; não é a versão final completa da plataforma 6.0 nem a plataforma completa de engenharia reversa.

## 2026-12-10 — NEXUS 6.0.0-alpha29 validation candidate

- Servidor Termux atualizado para 1.3.0 com journal durável de processos background: metadados JSON, stdout/stderr em arquivos limitados, status de saída atômico, reconciliação por marcador de processo/PID e distinção explícita de conclusão desconhecida.
- Processos background continuam independentes do processo servidor porque stdout/stderr vão diretamente para journal files; timeout, limite de journal e cancelamento observam o grupo de processos.
- Validação live no emulador: processo Craft repetido `recovdone2` permaneceu running após reinício real do servidor e terminou exit 0 com log; `recovcraft` recuperado foi cancelado e terminou exit -15.
- Implementada fila durável controlada: máximo de três processos background ativos; comandos `nexus-re-cases` excedentes entram em fila persistida, enquanto comandos não controlados, com env override ou texto secret-like são recusados em vez de persistidos.
- Validação live da fila no emulador: `qlqueued` permaneceu queued após restart, iniciou quando uma vaga abriu e terminou exit 0 com `queued-live-ran`; comando não controlado foi recusado com exit 125.
- Reverse Engineering Studio passa a distinguir queued/recovered/timed out/completion unknown/output-limit sem reivindicar evidência antes de saída válida.
- Estado: alpha29 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0 nem a plataforma completa de engenharia reversa.

## 2026-12-10 — NEXUS 6.0.0-alpha28 validation candidate

- Implementada execução Craft em segundo plano usando processos reais do bridge HTTP autenticado do Termux: `craft_bg_analyze`, `craft_bg_compare`, `craft_bg_status` e `craft_bg_cancel` expõem identificadores canceláveis, logs finais e evidência somente depois de saída bem-sucedida verificada.
- Interface ganhou início/acompanhamento/cancelamento de análises em segundo plano e recusa de nova análise concorrente no mesmo caso, evitando escritas simultâneas no projeto `.cany`.
- Implementado inventário controlado de artefatos do caso, sem seguir symlinks, com tipo/tamanho/hash e proteção contra caminhos fora de `nexus-re-cases`.
- Implementada exportação/compartilhamento controlado: servidor Termux 1.2.0 lê binários apenas dentro do workspace controlado, o app baixa para armazenamento privado, verifica SHA-256 e compartilha por FileProvider.
- Limitação honesta preservada: o registro de processos do servidor Termux é em memória; se o servidor/Android matar o bridge, a continuidade do processo não é inventada, embora evidências `.cany` persistam.
- Validação unitária antes do build final: 1.658 testes/flavor, 0 falhas/erros, 1 skipped; validação live final registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA28.md`.
- Estado: alpha28 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0 nem a plataforma completa de engenharia reversa.

## 2026-12-10 — NEXUS 6.0.0-alpha27 validation candidate

- Implementado navegador persistente de investigações Craft no Reverse Engineering Studio: casos `.cany` existentes são listados automaticamente, podem ser reabertos sem repetir análise e exibem evidências resumidas navegáveis.
- Adicionada ferramenta curada `craft_cases`, permitindo que o agente verifique investigações anteriores antes de repetir trabalho.
- Evidências ausentes/incompletas não são inventadas: quando o resumo upstream omite autoridade, a UI informa explicitamente `not reported`/`não informado`.
- Validação live do APK final no emulador: listagem automática de 10 casos, abertura de `apk-49d062319c9fe354` com evidência persistida e análise nativa `native_sections_list` em Deep mode retornando evidência real `ev_5085d3a7fbcf7aef52aabf080327229522e355e31e555aacd813299cdede7788`.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA27.md`: 1.655 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha26→alpha27 preservada no emulador.
- Estado: alpha27 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0 nem a plataforma completa de engenharia reversa.

## 2026-12-10 — NEXUS 6.0.0-alpha25 validation candidate

- Corrigida lacuna de integridade em projetos: `ProjectWorkspaceStore.createOrImport` agora rejeita diretório canônico já importado dentro do mutex, cobrindo corridas entre UI/agente e aliases de caminho.
- Interface passou a desativar salvar/scaffold durante operação, traduzir duplicidade sem crash e exigir nome explícito do projeto; a validação live inicial havia mostrado que um segundo toque atrasado podia criar `NewProject` involuntário depois da limpeza do formulário.
- Adicionado `docs/PHYSICAL_VALIDATION_GALAXY_A54.md` com checklist objetivo de validação física/credenciais reais exigida antes da versão estável.
- Validação live do APK final no emulador: toque duplo deliberado persistiu exatamente um workspace, tentativa explícita de duplicidade foi bloqueada em português e remoção confirmada preservou arquivos físicos.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA25.md`: 1.639 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha24→alpha25 preservada no emulador.
- Estado: alpha25 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0, pois o gate físico/credenciais reais continua pendente.

## 2026-12-10 — NEXUS 6.0.0-alpha24 validation candidate

- Reestruturado o Painel de trabalho para português claro: acompanhamento de projetos, contagens compreensíveis, estados traduzidos e ações explicadas sem depender de jargão workspace/job/checkpoint nos textos principais.
- Tipos de projeto e estados de tarefas/automação agora possuem rótulos legíveis centralizados em `HubStatusLabels`.
- Ação de checkpoint virou `Salvar ponto de recuperação`; remoção de projeto usa confirmação mais direta e continua preservando arquivos físicos.
- Textos rápidos da Central sobre automação, ambiente de execução e recuperação foram simplificados.
- Validação live do APK final no emulador: texto rápido da Central, resumo do painel, cartão de projeto, criação manual de ponto de recuperação e confirmação de remoção verificados em português claro.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA24.md`: 1.636 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha23→alpha24 preservada no emulador.
- Estado: alpha24 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-10 — NEXUS 6.0.0-alpha23 validation candidate

- Corrigida criação/importação simples de projetos: diretório padrão inalterado agora vira subpasta derivada do nome do projeto, evitando importar acidentalmente toda a raiz `NexusAIProjects` como workspace.
- Formulário ganhou orientação clara em português, tratamento de erro sem crash, limpeza de campos após salvar e prevenção de workspaces duplicados pelo caminho canônico.
- Remoção de projeto passou a exigir confirmação explícita e informa que arquivos físicos do diretório são preservados; apenas registro/checkpoints/histórico do workspace no NEXUS são removidos.
- Validação live do APK final no emulador: subpasta automática criada, duplicidade bloqueada, cancelamento preservou workspace, remoção confirmada removeu registro e manteve diretório físico.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA23.md`: 1.633 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha22→alpha23 preservada no emulador.
- Estado: alpha23 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-10 — NEXUS 6.0.0-alpha22 validation candidate

- Implementadas ações diretas reais na aba Projetos: `Analisar agora`, `Status + diff`, `Testar` e `Compilar` executam o próprio NEXUS Code/Termux sem depender de uma rodada de modelo apenas para operar um workspace já importado.
- Testes e compilação exigem diálogo em português com projeto, diretório e comando exato; a execução revalida `expected_command` para impedir comando alterado depois da confirmação.
- Corrigida lacuna real encontrada na validação live: modo operacional `AUTO` agora é resolvido antes da política de recursos nas ações diretas.
- Comandos Git do NEXUS Code passam `safe.directory` somente para a raiz exata do projeto, cobrindo repositórios no armazenamento compartilhado Android/Termux sem editar configuração global do usuário.
- Botões do projeto passaram a usar `FlowRow`, evitando que `Compilar`/`Remover` fiquem escondidos em rolagem horizontal.
- Validação live do APK final no emulador: importação de projeto Python real, análise, status/diff Git, confirmação e execução de `pytest` com `1 passed`, confirmação e compilação `python3 -m py_compile` com exit 0.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA22.md`: 1.629 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha21→alpha22 preservada no emulador.
- Estado: alpha22 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-10 — NEXUS 6.0.0-alpha21 validation candidate

- Implementada transferência manual real de arquivos na aba Terminal da Central: direção explícita, campos locais/remotos, validação prévia de URI/campos e confirmação obrigatória antes de transferir.
- Corrigida falha real encontrada pela validação live no download Docker: os argumentos SCP do destino local/staging remoto estavam invertidos; teste unitário ajustado para impedir regressão.
- Validação live do APK final no emulador: upload telefone→container e download container→telefone executados com confirmação manual, exit 0 visível, conteúdo `nexus-a21-live-transfer-1702` idêntico nas duas direções, container e staging removidos.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA21.md`: 1.627 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e instalação in-place do APK final preservada no emulador.
- Estado: alpha21 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-10 — NEXUS 6.0.0-alpha20 validation candidate

- Implementada confirmação explícita no console manual de runtimes para comandos destrutivos e alterações de pacotes; operações Docker controladas `stop`/`remove` também pedem confirmação antes de executar.
- Reescrita a apresentação do registry de runtimes para usuários em português, com guia rápido, nomes compreensíveis, disponibilidade/capacidades, uso recomendado e limites reais, sem dump técnico `available=...`.
- Busca da Central ampliada para encontrar terminal/execução por `docker`, `container`, `runtime` e `execução manual`; o relatório de runtimes é regenerado quando o idioma muda.
- Validação live do APK final no emulador: pesquisa `docker` encontrou Terminal local/remoto; registry exibiu `Guia rápido`, `Termux neste telefone` e `Docker em ...`; ciclo Docker real `status/start/ps/logs/stop/remove` completou com exit 0 no servidor autorizado da VM, com confirmação manual nos passos destrutivos e remoção confirmada no host.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA20.md`: 1.623 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha19→alpha20 preservada no emulador.
- Estado: alpha20 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-10 — NEXUS 6.0.0-alpha19 validation candidate

- Implementado console manual de runtimes universais na aba Terminal, com seleção automática ou ids explícitos `ssh:<server-id>`/`docker:<server-id>` e aviso de execução imediata sob responsabilidade do usuário.
- Corrigida recuperação de exit code no Termux `RUN_COMMAND`: stdout é capturado em arquivo privado antes do marcador; se o callback omitir `exitCode`, um segundo comando mínimo lê/remove o arquivo `nexus-rc-*` em vez de reportar `-1` incorretamente.
- Validação live real no emulador: Termux exit 0; SSH real OpenSSH/Termux → servidor autorizado da VM exit 0; Docker `status` exit 0; container controlado `run alpine:3.20 -- echo docker-runtime-ok` exit 0 com stdout esperado.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA19.md`: 1.617 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha18→alpha19 preservada no emulador.
- Estado: alpha19 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha18 validation candidate

- Completada tradução portuguesa explícita dos textos dinâmicos simples detectados em chamadas legadas `tr(en, ko)`, preservando placeholders e mantendo campos técnicos/provedores sem tradução forçada.
- Corrigidos prompts de briefing/clima, plural de durações e condicionais de encomendas/respostas em português; adicionada regressão `PortugueseDynamicTextTest`.
- Busca da Central movida para antes das ações rápidas; durante uma consulta, as ações rápidas ficam ocultas para priorizar resultados.
- Auditoria lexical local: após a mudança, chamadas dinâmicas simples restantes sem terceiro argumento são apenas números puros; estáticos sem fallback são pontuação/nomes próprios invariantes.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA18.md`: 1.614 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados, atualização alpha17→alpha18 preservada no emulador e busca da Central validada visualmente.
- Estado: alpha18 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha17 validation candidate

- Implementada transferência real de arquivos individuais entre telefone e containers Docker gerenciáveis: destino `container://nexus-nome/caminho/absoluto`, staging SCP em `/tmp` no servidor confiável e `docker cp` verificado por label.
- Upload/download limpam ou tentam limpar o staging remoto em sucesso, falha de cópia e exceções de transporte; erros de cleanup são reportados sem esconder incerteza quando SSH cai.
- A superfície continua sem volumes, flags arbitrárias, modo privilegiado, rede host ou escolha arbitrária de caminho do host fora do staging temporário.
- Evidência local complementar: semântica `docker cp` validada contra daemon Docker real da VM com upload, leitura dentro do container, download e conteúdo idêntico; isso não valida transporte Android/SSH real.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA17.md`: 1.612 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados, semântica `docker cp` validada contra daemon real da VM e atualização alpha16→alpha17 preservada no emulador.
- Estado: alpha17 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha16 validation candidate

- Implementado runtime Docker controlado sobre servidores SSH confiáveis já configurados: `docker:<server-id>` aparece no registry como `CONTAINER`, nunca como shell automático, e aceita somente operações reais `status/images/ps/run/start/logs/stop/remove`.
- Containers NEXUS recebem isolamento conservador (`--cap-drop=ALL`, `no-new-privileges`, `--pids-limit=256`), limites opcionais de memória/CPU/rede e label `com.nexusai.managed=true`; volumes, flags arbitrárias, modo privilegiado e rede host são rejeitados.
- Ciclo de vida de containers destacados exige nomes `nexus-*` e verifica a label de propriedade antes de `logs/stop/remove`; `remove` não usa `-f`, exigindo parada explícita.
- Evidência local complementar: comandos Docker equivalentes foram executados contra daemon Docker real da VM, incluindo `run` efêmero, `start/logs/stop/remove` destacado e controle negativo sem label; isso valida semântica Docker, não o transporte SSH/Android.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA16.md`: 1.609 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados, semântica Docker validada contra daemon real da VM e atualização alpha15→alpha16 preservada no emulador.
- Estado: alpha16 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha15 validation candidate

- Implementada abertura da Central em modo simples: diretório técnico completo recolhido por padrão, ações comuns objetivas visíveis e busca ainda capaz de revelar áreas avançadas.
- Melhorados rótulos/descrições pt-BR de áreas técnicas e traduzidos prompts guiados de projetos/agentes exibidos no chat.
- Corrigidos resíduos visíveis de alto tráfego (`Informal`, `Automático ·`, `Depende da tela`, `Porta`, contagem de tokens e datas), com teste de regressão de localização focado passando.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA15.md`: 1.597 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha14→alpha15 preservada no emulador.
- Estado: alpha15 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha14 validation candidate

- Implementado cliente oficial Devin Cloud API v3 e superfície de ferramentas `devin_cloud_*` com confirmações, listagem real de repositórios para seleção, redaction de segredos, controle opcional de memória externa/`resumable` e limite de ACU inteiro.
- Implementado runtime `devin-cloud` honesto como agente de código gerenciado: sem shell arbitrário/transferência direta, com sessões persistentes listadas/canceladas pela API oficial.
- Implementada aba “Agentes na nuvem” com validação antes de salvar credencial criptografada, teste, desconexão local, listagem de sessões reais e delegação guiada pelo chat; Status passa a indicar configuração criptografada.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA14.md`: 1.597 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha13→alpha14 preservada no emulador.
- Estado: alpha14 validada localmente neste ambiente; nenhuma chamada live foi possível sem credencial organizacional real e não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha13 validation candidate

- Implementada descobribilidade real de idioma e ferramentas: seletor `Automático`/`Português`/`English` direto na home, botão explícito `Abrir central de ferramentas` e entrada `Central de ferramentas` no menu lateral.
- Corrigidos textos visíveis pt-BR da home/menu/sugestões para português brasileiro mais claro; toque em sugestão rápida foi validado preenchendo o composer em pt-BR.
- Corrigido workflow manual `release.yml` para os flavors reais lite/full, com montagem separada, validação de assinatura/versão/zipalign dos dois APKs e quatro assets `apk`/`sha256`.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA13.md`: 1.580 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados, workflow validado localmente e atualização alpha12→alpha13 preservada no emulador.
- Estado: alpha13 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha12 validation candidate

- Implementada recuperação/observabilidade real de jobs worker SSH: metadata PID/início, wrapper com `.exitcode`, recuperação após reinício com verificação `/proc`, finalização de jobs concluídos durante a lacuna e órfãos explícitos para jobs legados sem metadata.
- `ssh_worker_jobs` agora distingue estados vivos/mortos/não verificáveis/legados e lista órfãos; `ssh_worker_output` lê cauda limitada de stdout/stderr durante a execução sem substituir o JSON final.
- Protocolo worker 3 endurecido: cancelamento verifica versão/PID/cmdline do worker, start/status/stop distinguem identidade real e stop falha sem remover pidfile quando o worker ignora SIGTERM.
- Cancelamento/timeout/overflow observam grupo de processos mesmo se o wrapper direto morrer primeiro, com SIGKILL somente após graça; descendentes fora do grupo continuam limitação explícita.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA12.md`: 1.580 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização alpha11→alpha12 preservada no emulador.
- Estado: alpha12 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha11 validation candidate

- Implementado ciclo real de inspeção/cancelamento de jobs worker SSH: `ssh_worker_jobs` lista fila, execução e pedidos de cancelamento; `ssh_worker_cancel` cria marcador remoto somente após confirmação DELETE.
- Jobs enfileirados são removidos antes de executar; jobs em execução rodam em sessão própria e recebem SIGTERM no grupo de processos, com SIGKILL somente após grace period. Descendentes fora do grupo continuam limitação explícita.
- Submissão worker agora usa arquivo temporário + rename atômico, rejeita IDs duplicados e limita captura de stdout/stderr para evitar resultado/disco crescendo sem controle.
- `ssh_worker_cancel` verifica versão/PID do worker para evitar confiar em cancelamento quando um processo antigo ainda está rodando; `ssh_worker_stop` passa a declarar explicitamente que não limpa um job já em execução.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA11.md`: 1.574 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização in-place no emulador.
- Estado: alpha11 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha10 validation candidate

- Implementada inspeção remota real de processos em runtimes SSH: `runtime_processes` consulta `ps` no servidor para processos pertencentes ao usuário SSH e os distingue como `remote:<pid>`, sem inventar processos destacados.
- Implementado cancelamento remoto confirmado por SIGTERM para identificadores explícitos `remote:<pid>`, com validação numérica e verificação posterior; processos locais ssh/scp da ponte continuam isolados por alvo/porta.
- Logs remotos destacados continuam explicitamente não inventados: a superfície orienta worker/results ou redirecionamento real para arquivo quando trabalho longo precisar de logs.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA10.md`: 1.573 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização in-place no emulador.
- Estado: alpha10 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha9 validation candidate

- Implementada ferramenta `subagent_team_result` para consolidar evidências de equipe multiagente por `team_id`, sem fingir consenso automático.
- Consolidação agrega status, tokens, ações, dependências, resultados e erros por papel; relatórios persistidos na memória passam a incluir `teamId` como tag quando disponível.
- Implementado `team_token_budget` opcional (omitir desativa; zero explícito é rejeitado): tokens reportados são atualizados por turno, novos turnos são bloqueados ao atingir o limite e membros restantes da equipe são cancelados; chamadas em andamento podem consumir antes do cancelamento e provedores sem contagem continuam limitação explícita.
- Endurecimento pós-revisão: relatórios truncados/históricos parciais ficam explícitos, respostas pagas são preservadas sem executar ferramentas não verificadas, ledger de tokens independe do histórico e cancelamentos limpam jobs/equipes.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA9.md`: 1.565 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização in-place no emulador.
- Estado: alpha9 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha8 validation candidate

- Implementado pipeline estruturado de equipe multiagente planner→executor→auditor, com relatórios de dependência tratados como dados/evidência e não como instruções.
- Registros de subagentes agora carregam `teamId`/`dependsOn`; a aba Agentes mostra equipe e dependências, e `pipeline=false` permite o modo paralelo independente quando explicitamente escolhido.
- Dependência ausente, cancelada ou falha marca o dependente como falho antes de gastar tokens; instrução contraditória de executor com escopo de escrita foi corrigida.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA8.md`: 1.556 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização in-place no emulador.
- Estado: alpha8 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha7 validation candidate

- Implementada multi edição transacional para executor/coder supervisionado, limitada aos arquivos exatos aprovados e com rollback completo quando qualquer edição é inválida/falha.
- Locks semânticos multiarquivo são adquiridos em ordem estável e liberados mesmo em falha; auditoria registra metadados sem conteúdo dos arquivos.
- Endurecimento pós-revisão validado: substituições whitespace-only, rollback somente após escrita real, limite preventivo de expansão e rejeição honesta de UTF-8 inválido antes de edições exatas, mantendo inspeção somente leitura disponível.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA7.md`: 1.554 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização in-place no emulador.
- Estado: alpha7 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha6 validation candidate

- Implementadas correções guiadas reais do NEXUS Doctor na ferramenta interna e na aba Doctor, sempre limitadas a abrir superfícies oficiais para ação explícita do usuário.
- Implementado gerenciamento real de processos no runtime universal para Termux/SSH pela ponte localhost autenticada, com logs, listagem e cancelamento confirmado.
- Implementado controle de usuário para desativar colaboração multiagente pelo painel de recursos do chat.
- Endurecimento pós-revisão validado: aprovação estrita para escopo de escrita de executor, rejeição de argumentos obrigatórios omitidos, correlação GitHub Actions por `workflow_dispatch` e isolamento SSH/scp por porta configurada.
- Validação final completa registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA6.md`: 1.549 testes/flavor, 0 falhas/erros, lint/build/assinatura/zipalign aprovados e atualização in-place no emulador.
- Estado: alpha6 validada localmente neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha5 validation candidate

- Implementada coordenação real de GitHub Actions: dispatch com inputs, descoberta da run criada para workflow/branch, espera com timeout, status, jobs e artifacts, além de acompanhamento explícito por `run_id`.
- Corrigido o limite multiagente inicial para até 3 subagentes ativos/paralelos e aplicadas instruções efetivas de planner/executor/auditor no prompt.
- Implementada faixa limitada de escrita para executor/coder: somente arquivos exatos aprovados, máximo de 8 caminhos e 12 operações, com backup, locks semânticos, auditoria, confinamento às raízes autorizadas e respeito ao painel de recursos.
- Planner/auditor continuam somente leitura; executor não recebe shell, segredos, mensagens ou controle do dispositivo, e o agente principal continua responsável por inspeção/verificação/build.
- Documentação/changelog atualizados; validação final completa será registrada em `docs/VALIDATION_NEXUS_6_0_ALPHA5.md`.
- Estado: alpha5 em validação local neste ambiente; não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha4 GitHub hardening

- Implementados listagem/visualização/atualização de pull requests e consulta de check-runs.
- Implementada remoção atômica de arquivos em commits GitHub com confirmação DELETE e modos Git explícitos.
- Corrigidos encoding de refs especiais, preservação exata de nomes com espaços, parsing de inputs `workflow_dispatch` e branch padrão real.
- Validação concluída: 1.530 testes/flavor, 0 falhas/erros; lint/build/assinatura/atualização alpha3→alpha4 aprovados. Evidências: `docs/VALIDATION_NEXUS_6_0_ALPHA4.md`.

## 2026-12-09 — NEXUS 6.0.0-alpha3 GitHub/NEXUS Code expansion

- Implementada exploração real de árvores GitHub, seleção de repositório, commit atômico multiarquivo e criação de branch/PR.
- Implementadas operações Git explícitas no NEXUS Code e locks declarados para comandos shell de projeto.
- Validação concluída: 1.522 testes/flavor, 0 falhas/erros; lint/build/assinatura/atualização alpha2→alpha3 aprovados. Evidências: `docs/VALIDATION_NEXUS_6_0_ALPHA3.md`.

## 2026-12-09 — NEXUS 6.0.0-alpha2 validation candidate

- Implementado runtime GitHub Actions oficial com workflows/runs/trigger/jobs/logs/artifacts/cancelamento.
- Implementada superfície NEXUS Code integrada de projeto com indexação, patch confinado, diff completo, terminal, evidência de verificação e invalidação após alterações.
- Implementados locks semânticos persistentes/automáticos contra escritas concorrentes, incluindo caminhos relativos e preservação de leases explícitas.
- Reestruturada navegação da Central e ampliada tradução pt-BR; limitações honestas permanecem para mensagens técnicas dinâmicas.
- Endurecidos achados de revisão: confirmação DELETE para shell destrutivo, bloqueio por grupos de recursos desativados, redaction de histórico e exportação única de conversas.
- Revisão independente final sem achados abertos; correções incluíram validação rigorosa Bedrock, diff Git combinado/truncamento explícito, proteção de loops preservada e liberação correta de caminhos `lock_`.
- Validação local concluída: 1.516 testes/flavor, 0 falhas/erros; lint/build release aprovados; APKs assinados; atualização alpha1→alpha2 preservou `firstInstallTime`; hub reorganizado renderizado no emulador e seletor aplicou português imediatamente. Evidências: `docs/VALIDATION_NEXUS_6_0_ALPHA2.md`.
- Estado: alpha2 validada neste ambiente; credenciais reais de provedores/GitHub/Termux físico ainda exigem validação no aparelho. Não é a versão final completa da plataforma 6.0.

## 2026-12-09 — NEXUS 6.0.0-alpha1 Universal Agent Platform foundation

- Implementado núcleo de continuidade independente de provedor com hierarquia/dependências/retry, handoff estrutural e troca dinâmica de modelo durante tarefa ativa.
- Implementado Model Gateway universal com provedores/capacidades honestas, validação guiada e descoberta OpenRouter.
- Implementado GitHub Device Flow oficial configurável e NEXUS Doctor unificado com diagnóstico/recuperação.
- Implementado catálogo universal de ferramentas com risco/ambiente/timeout/política, seleção automática de skills e runtime real Android/Termux/SSH.
- Implementados papéis multiagentes distintos planner/executor/auditor com modelos configuráveis e protocolo autenticado de futuro device bridge.
- Documentação técnica e limitações: `docs/NEXUS_6_0_IMPLEMENTATION.md`.
- Endurecimento pós-revisão: ativação segura de presets compatíveis, handoff isolado por conversa, cancelamento real de processos Termux via ponte HTTP, cache de modelo sensível a endpoint/credencial/fallback e rollback de delegação multiagente.
- Estado honesto: etapa alfa de infraestrutura; validação live depende de credenciais reais no aparelho.

## 2026-12-08 — NEXUS 5.8.0 Intelligence & Automation Evolution

- Implementado Workflow Builder durável com gatilhos manual/intervalo/evento, histórico de evidências, JSON visual editável, etapas de agente, Termux, SSH worker, social, Studio, memória e notificações.
- Implementada central unificada de extensões com inventário, colisões, dependências e recomendações remotas; carregamento dinâmico/progressivo existente preservado.
- Implementado Workspace operacional integrado com projetos, checkpoints, jobs, workflows e subagentes, além das ferramentas `workspace_status`, `workspace_resume_context` e `computer_use_route`.
- Memória 2.0 ganhou deduplicação, consolidação episódica determinística, importação e persistência de relatórios de subagentes.
- Roteamento híbrido passou a registrar fallback de provedores de forma auditável e visível em `agent_status`.
- NEXUS Social expandiu conectores oficiais para YouTube upload, Instagram Reels, Facebook Pages, Telegram e WhatsApp, com matriz honesta e aba de credenciais.
- Creative Studio ganhou corte real, thumbnails e conversão vertical 9:16 via FFmpeg.
- Documentação detalhada e limitações: `docs/INTELLIGENCE_AUTOMATION_EVOLUTION.md`.
- Endurecimento pós-revisão: aprovações exatas para automações/memória/social, checkpoints/idempotência de workflows, recuperação após morte do processo, validação de host de upload e retry seguro de contêineres Instagram.

## 2026-12-03 — NEXUS 5.1.1 diagnostics layout hotfix

- Fixed the Advanced Hub diagnostic row layout visible on a portrait phone: long Termux/provider values no longer squeeze labels into vertical one-character text.
- This is a UI-only hotfix over 5.1.0 and does not alter the reasoning protocol implementation.

## 2026-12-03 — NEXUS 5.1.0 real reasoning intelligence

- Implemented provider/model-aware reasoning levels, per-model persistence, adaptive local resolution, internal agent controls, diagnostics and dynamic UI filtering.
- Real provider parameters: OpenAI `reasoning.effort`, Claude `output_config.effort`, Gemini/Vertex/Grok/Groq/OpenRouter/compatible `reasoning_effort`.
- Unsupported/unknown compatible-local models omit reasoning controls rather than simulating them; provider 400 rejections are learned and retried at lower real levels.
- Mock protocol validation covers extended values, omission when unsupported, dynamic fallback, returned-model capture and benchmark task coverage. Full unit suite before release build: **1.407 tests, 0 failures, 0 errors, 1 skipped**.
- Real external benchmark is implemented but not executed here because no provider credentials are available in this development environment; the user-confirmed in-app benchmark must be run with real accounts/keys.
- Detailed audit and limitations: `docs/REASONING_INTELLIGENCE.md`.

## 2026-12-01 — NEXUS 4.2 proactive notification/event monitoring

- Fixed notification listener visibility by declaring `NexusAINotificationListener` with the official bind permission and intent filter.
- Added user-controlled monitor configuration, filters, quiet hours, privacy controls, durable event history, duplicate suppression, trigger rate limiting and per-hour budgets.
- Connected accepted notifications to persistent events and durable objective activation; unmatched events do not consume model tokens.
- Added official Gmail API polling with baseline behavior, external HTTPS/webhook-inbox monitors and local file/directory monitors.
- Local validation before release build: **1,383 tests, 0 failures, 0 errors, 1 skipped**.
- Emulator API 30 validation: service visible/enabled/live, real shell notification captured, and a test persistent objective activated as a durable background task. Details: `docs/PROACTIVE_EVENTS.md`.
- Release validation: `lintRelease` and `assembleRelease` passed; APK signed and apksigner-verified. SHA-256 `f2d80e7ecb3ae9c30eaa6330c85985b5582a41bf019d5f296cc0880a972467a3`.
- Physical Galaxy A54, real Gmail account/provider execution and Samsung battery behavior still require user validation.



## 2026-12-01 — NEXUS 4.0 Persistent Agent Engine + Universal Skills

- Added single-agent persistent objectives, priorities, durable states, correction limits, checkpoints, interruption recovery, selective episodic/procedural memory, event/scheduling activation and GitHub Actions event polling without reintroducing multiagent orchestration.
- Added four autonomy levels independent from intelligence modes: Chat normal, Agente, Agente Expert and Agente Persistente.
- Added conservative model capability adaptation for context windows, tools, reasoning, hosted web search and streaming/non-streaming compatible endpoints.
- Added persistent monitoring UI: objective, state, tasks, next activation, relevant memories, tools/files, provider-reported tokens, optional configured cost estimate and decision/result history.
- Added installable SKILL.md Agent Skills, safe zip extraction, local/HTTPS/GitHub source resolution, custom skill creation, progressive loading and central extension UI.
- Added real operational catalog scripts for Remotion, FFmpeg, Playwright, Blender, ElevenLabs, GitHub Actions, Google Drive, Supabase, JavaScript/TypeScript, C/C++ ARM64 and Minecraft Bedrock verification.
- Local validation before release build: **1,365 tests, 0 failures, 0 errors, 1 skipped**. Real evidence: Remotion MP4 render, FFmpeg conversion, JavaScript build/test, C++ syntax validation and Minecraft manifest validation. Full details: `docs/VALIDATION_NEXUS_4.md`.
- Release validation: lintRelease/assembleRelease passed; APK signed and apksigner-verified. SHA-256 `edbfed03cc7191d1a98a9cb7a838a5549ce6c18ac7683ed06efd267fc9722449`.
- Still requires physical/user validation: Galaxy A54, real provider credentials, real Termux/MCP/SSH/OAuth accounts, long-running OEM background behavior and API-dependent media/cloud services.


## 2026-12-01 — NEXUS 3.0 single-model restructure in progress/final validation

- Active multiagent runtime removed: coordinator, specialist executor, orchestrator, team benchmark, per-agent tab/configuration and delegation are no longer part of the active agent path.
- Backup preserved at tag `nexus-2.0.0-multiagent-backup`.
- Real intelligence modes implemented in `IntelligenceModes.kt` with local Auto selection, mode-specific effort/web-search/step-budget/instructions/feature restrictions/tool-ranking hints, and a chat-visible selector.
- Scoped memory retained for the single model through `ScopedMemoryModule`.
- HTTP client pooling/reconnection improved; existing token/rate/cache/economy systems retained.
- Accessibility setup is no longer part of the headless required setup. Legacy inactive visual classes may still exist for compatibility but are not registered as model tools.
- Remaining external validation: physical Galaxy A54, real providers/accounts, real Termux/MCP/SSH/GitHub credentials, RAM/battery measurements and long-running background behavior.


# NEXUS AI development status

## Current release

- Version: 2.0.0 (versionCode 2)
- ApplicationId: `com.nexusai.android`
- Repository: `superman295/NexusAI-Android`
- Target package: ARM64-only Android APK, intended for Galaxy A54-class devices

## Validation performed on this implementation

## NEXUS 2.0 release validation

- Final full unit-test task after harness changes: passed (UP-TO-DATE after final compile; suite result 1,355/0/0/1).
- `assembleRelease` and `lintVitalRelease`: passed.
- Final signed ARM64 APK: `dist/NexusAI-v2.0.0-arm64-release.apk`.
- Real JavaScript/C++/ARM64 fixture evidence: `docs/VALIDATION_EVIDENCE.txt`.


- Kotlin debug compilation: passed
- Unit tests: 1,355 tests, 0 failures, 0 errors, 1 skipped
- Release lint vital checks during `assembleRelease`: passed
- Signed release APK generation: passed
- APK signature verification with `apksigner`: passed
- Release APK SHA-256: `ba19b26b910a48d07dec579aa811c1f156cb9e048f41d7a5a4fd4b77a475adfd`
- V2 signer certificate SHA-256: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`

## NEXUS 2.0 harness additions

- Real-time agent activity panel, direct agent messaging/activity tools and failed-agent substitution with continuation context.
- JavaScript/TypeScript and C/C++ specialist roles integrated with orchestration.
- Developer Engine tools for architecture, environment probes, technical documentation retrieval, JS/TS validation, C/C++/CMake validation, native `.so` evidence and crash extraction.
- Three-mode benchmark: conventional direct model, enhanced single agent and collective team.
- Detailed audit: `docs/ADVANCED_HARNESS_AUDIT.md`.

## Implemented NEXUS scope

- Independent application name, package ID, repository and violet/cyan identity.
- Headless agent registry: visual tap/gesture/automatic screenshot tools are not offered.
- Accessibility, voice-interaction and notification-listener services are not declared in the manifest.
- User-supplied image attachments remain available for multimodal analysis.
- Chat, projects, agents, automations, connections, memory and settings organization.
- Multiagent teams capped at three simultaneous specialists, with per-agent provider/model/instructions/tool/token/cost controls.
- Real `Compartilhar conexão com os agentes` setting.
- Preserved nonvisual tools: Termux, MCP, GitHub, SSH/workers, plugins, advanced files, coding/checkpoints/code indexing, document generation, local AI configuration, local API/webhooks, browser automation, security scanning and Minecraft project tooling.
- Persistent background tasks, notifications, recovery, scheduling, pause/cancel/progress infrastructure preserved.

## Honest limitations

- Some legacy visual-control classes remain in source for compilation compatibility but are inert: their manifest entry points are absent and their tools are not registered. A future cleanup should physically delete that dead code after broader refactors.
- Physical validation on a Galaxy A54 with real Termux, providers, SSH, MCP, Shizuku/ADB and LeviLauncher credentials has not been performed in this environment.
- Android/OEM battery policy can still delay or stop background execution; no restriction is bypassed.
- Local AI requires a user-installed OpenAI-compatible local server; no large offline model is bundled.

Final 3.0.0 validation: 1,347 unit tests passed (0 failures/errors, 1 skipped); lintRelease and signed assembleRelease passed; JS/C++ fixtures validated; generic ARM64 ELF compiled and inspected. APK SHA-256 `9139eef553c7ca1a6445f796414e876c6e20d17e0985f9507b5810d263c7a7f4`.

## 2026-12-01 — NEXUS AI 4.1.0 auth/providers

- Corrigido o login por conta ChatGPT com espera de retorno ao primeiro plano antes da troca authorization-code → token, reduzindo falhas causadas por restrições de rede em segundo plano.
- Adicionados diagnósticos específicos de autenticação com etapa, HTTP, classe de exceção e motivo sanitizado, sem tokens/códigos.
- Adicionado probe de conectividade ChatGPT na tela de conexões.
- Adicionado módulo real de clientes CLI oficiais Codex, Claude Code e Gemini CLI, com catálogo, guia, status e execução confirmada via Termux/worker.
- Adicionada integração Vertex AI por endpoint oficial OpenAI-compatible, service-account JSON criptografado, JWT bearer RS256 e renovação OAuth.
- Documentada matriz de capacidades/cobrança em `docs/PROVIDER_INTEGRATIONS.md` e validação/limitações em `docs/VALIDATION_NEXUS_4_1.md`.
- Testes de unidade e build release executados; resultados finais constam na release 4.1.0.

## 2026-12-03 — NEXUS AI 5.0.2 acessibilidade opcional e interface simplificada

- O controle visual voltou como função opcional: serviço de acessibilidade declarado oficialmente, não exportado, com configuração própria e impossibilidade de o app conceder a permissão a si mesmo.
- Há um interruptor interno separado para decidir se a IA pode usar controle visual. Padrão: desligado. Quando desligado, ferramentas de leitura de tela, screenshot, toque, digitação, rolagem e controle visual não são enviadas ao modelo.
- O grupo manual “Controle do celular” continua sendo uma trava adicional.
- Termux agora faz preflight antes de executar comandos e diferencia ferramenta indisponível, permissão negada e resultado não verificado.
- Auditoria passou a exibir horário legível.
- A Central NEXUS foi reorganizada para começar em “Comece aqui” e explicar cada seção/aba em linguagem simples.
- Recursos de widgets receberam strings completas em português para evitar traduções ausentes e melhorar a experiência em pt-BR.
- Validação completa e limitações constam em `docs/VALIDATION_NEXUS_5_0_2.md`.


## 2026-12-03 — NEXUS AI 5.2.0 capacidade agentica universal

- Adicionado estado durável Plan-Execute-Review independente de provedor, com objetivo, critérios de sucesso, etapas, evidências, fase e notas de revisão.
- Adicionadas ferramentas internas `agent_plan`, `agent_step`, `agent_review` e `agent_status` para qualquer modelo conectado.
- O loop do agente passou a bloquear finalização após múltiplas ações quando não houve revisão posterior à última ação; o modelo deve revisar evidências ou explicar bloqueio concreto.
- Ferramentas nativas de dados do telefone foram restauradas ao registro principal, separadas do controle visual opcional por acessibilidade.
- O sistema proativo passou a monitorar reuniões do calendário que acabaram de terminar e oferecer follow-up autorizado com decisões, ações, responsáveis e prazos.
- A Central NEXUS passou a exibir plano agentico, progresso, critérios, evidências e revisão em português.
- Documentação: `docs/AGENTIC_OPERATIONS.md` e `docs/VALIDATION_NEXUS_5_2.md`.


## 2026-12-03 — NEXUS AI 5.3.0 subagentes supervisionados

- Adicionados subagentes headless supervisionados sem substituir o agente principal.
- Até 2 subagentes paralelos, com fila limitada, cancelamento, status, tokens e erros visíveis na Central NEXUS.
- Cada subagente reutiliza automaticamente o `ModelClient` autenticado da execução atual, incluindo API key, endpoint compatível ou conta ChatGPT conectada; nenhuma credencial é copiada ou exposta.
- Subagentes não controlam tela, não acessam segredos e não executam efeitos externos; seus relatórios alimentam a revisão do agente principal.
- Instruções operacionais orientam uso somente para trabalho paralelizável substancial e reconciliação de conflitos pelo agente principal.
- Documentação: `docs/SUPERVISED_SUBAGENTS.md`.

## NEXUS AI 5.4.0 — Voice Intelligence/JARVIS experience

- Adicionado console cinematográfico funcional de voz na Central NEXUS.
- Android SpeechRecognizer/TTS integrados ao mesmo agente único, sem trocar modelo nem reduzir raciocínio.
- Perfis JARVIS/NOVA/ATLAS com personalidade e parâmetros reais de voz.
- Conversa contínua, Agent Voice com progresso falado, alertas proativos e wake phrase opcional em primeiro plano.
- Adicionada escolha de reconhecimento Automático/No aparelho/Serviço instalado para privacidade/offline.
- Documentadas limitações reais de Realtime API, Whisper/Piper, barge-in automático e restrições Android.
- Validação final registrada em `docs/VALIDATION_NEXUS_5_4.md`.


## 2026-12-05 — Studio produção guiada por IA — NEXUS AI 5.7.0

- Adicionado fluxo Studio de pesquisa com fontes, storyboard editável, geração de clipes por cena, versões persistentes e importação para timeline.
- Adicionado provedor Gemini Omni real via Interactions API e provedor local FFmpeg para animatic MP4 real sem custo externo.
- Frames de referência e imagens escolhidas por cena passam a apoiar consistência visual; cenas podem ser refeitas isoladamente.
- Interface Studio ganhou painel de produção em português; agente recebeu ferramentas especializadas do fluxo.
- Teste Gojo x Sukuna gera MP4 real e relatório em `app/build/outputs/studio-test/`; limitações documentadas em `docs/STUDIO_AI_VIDEO_PIPELINE.md`.
- Validação local 5.7.0: 1433 testes, 0 falhas, 0 erros, 1 skipped; lintRelease e assembleRelease aprovados.


## 2026-12-05 — Correções de robustez/segurança 5.7.1

- Aplicadas A1-A3: permissão de localização em segundo plano, filtro de eventos de acessibilidade e `onTimeout` do serviço autônomo.
- Aplicadas correções principais B2-B6, B9-B12: confirmações/injeção/auditoria foram auditadas como já presentes; cancelamento e `Throwable` corrigidos; painel local passou a usar cookie HttpOnly; limites do servidor confirmados; ProGuard corrigido mantendo a regra ampla do osmdroid porque o encolhimento estreito tornou o R8 impraticável; wake word protegido; CI já exigido agora cobre os dois flavors.
- B1 implementado com flavors `full`/`lite`; `full` preserva OCR offline e `lite` reduz dependência embutida usando Play Services.
- B7 (divisão de arquivos muito grandes) e a remoção total de todos os `!!` ficam como refatoração estrutural posterior: não são correções funcionais seguras para aplicar em massa sem risco de regressão.

## 2026-12-10 — Auditoria Craft Anything para Reverse Engineering Studio

- Auditoria real do Craft Anything concluída no commit `c4412fce8bdec458df093e0e1fcd2a2090105159` e documentada em `docs/CRAFT_ANYTHING_AUDIT.md`.
- Provas obtidas: CLI Linux executada; descoberta dinâmica com 336 comandos/capacidades; MCP stdio progressivo validado; APK NEXUS alpha25 analisado com evidências `.cany`.
- Compatibilidade Android comprovada parcialmente: binário `aarch64-linux-android` compilado com NDK 27.2.12479018 e linker `/system/bin/linker64`; binário `x86_64-linux-android` executado no Termux do emulador.
- No emulador/Termux, o Craft analisou o APK alpha25 e uma biblioteca ARM64 `.so` com exit 0 e evidências persistidas. Isto não é ainda integração NEXUS nem validação física ARM64.
- Decisão técnica: iniciar por bridge CLI controlada e binário Android/NDK pinado; MCP progressivo completo exige adapter porque o NEXUS atual é HTTP/SSE-only, cacheia tools e limita 40 ferramentas por servidor.
- Próximos passos: implementar prova de integração NEXUS→Craft, armazenamento de casos/evidências, anexos binários/APK, distribuição verificada do CLI Android e testes reais.

## 2026-12-10 — Craft Anything alpha26 (núcleo inicial, não final)

### Implementado
- Ponte real NEXUS→Craft Anything em `com.nexusai.reverse`: CLI controlada, descoberta MCP progressiva, política conservadora de ferramentas, workspaces `nexus-re-cases`, evidências `.cany` e instalação pinada por SHA-256.
- Proxy `/craft-mcp` no `termux-mcp-server` 1.1.0 para transformar o MCP stdio upstream em chamadas localhost autenticadas; endpoint binário streaming confinado a `nexus-re-cases` com SHA-256 e escrita atômica.
- Anexos binários locais passaram a preservar caminho/tamanho/hash sem injetar bytes no contexto do modelo; orientação no histórico direciona `craft_analyze`/`craft_compare`.
- Reverse Engineering Studio simples/avançado integrado ao hub; validação de UI descobriu e corrigiu um bug real em que o estado do motor nunca era atualizado após `craft_status`.
- Documentação `docs/CRAFT_ANDROID_INTEGRATION.md` e `NOTICE` com atribuição/licença upstream.

### Evidências de validação
- Suíte completa final: 1.653 testes/flavor, 0 falhas, 0 erros, 1 skipped; `lintLiteRelease`, `lintFullRelease`, `assembleLiteRelease` e `assembleFullRelease` aprovados.
- Testes Python do servidor endurecido: 5/5; proxy MCP live retornou `craft-anything`/`0.7.0` após hardening de reinicialização/serialização.
- APK lite release alpha26 assinado/zipalinhado instalado in-place sobre alpha25 no emulador (`versionCode` 45→46), preservando assinatura esperada.
- Reverse Engineering Studio no APK release final exibiu `Ready · craft-anything-cli 0.7.0` e analisou APK real em Deep mode com evidência `ev_295a43d40116ac8ecba212887ca1b292f929cd4790451dc6d568ea922507db84`.
- Após publicação dos assets alpha26, `Install pinned CLI` baixou o asset x86_64 da release, verificou SHA-256 `7ab1d05990395abc6fc026e3ab09c1099c14405752950bbfadcf16b7edc6e8d0` e executou `craft-anything-cli 0.7.0` no Termux do emulador.
- Em validações de implementação/debug: descoberta MCP retornou 17 toolsets/38 ferramentas visíveis; `android_package_show` via MCP retornou evidência persistida para APK real; proxy manual retornou evidência `ev_0700935907cf4d2091529d5c1009f9c250bb682f392f4b45d3e9474fae9f3e08`.
- Comparação alpha24→alpha25 no Termux retornou evidência `ev_e21a762590fa0fa16817bb0e4a4250076cee560c05e5bf47c4c63c8171f63195` com 5 adicionados, 5 removidos, 8 alterados e 1.368 inalterados.
- Relatório detalhado: `docs/VALIDATION_NEXUS_6_0_ALPHA26.md`.

### Não concluído / não declarado
- Não é a plataforma final completa de engenharia reversa. Galaxy A54 ARM64 físico, validação com assets pinados publicados, reconstrução Study→Build→Check→Refine→Ready, roteamento remoto dedicado, fila durável específica, ferramentas pesadas JADX/Apktool/Ghidra/Frida/adb/browser avançado e fluxo completo de jogos/web continuam pendentes ou bloqueados conforme a matriz.
