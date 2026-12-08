# NEXUS AI 5.8.0 — Intelligence & Automation Evolution

Este documento registra o que foi implementado na evolução integrada do NEXUS e o que continua dependente de credenciais, Android ou provedores externos.

## Princípio arquitetural

Os recursos não foram criados como abas isoladas. O agente principal continua sendo o ponto de decisão e pode combinar:

- ferramentas dinâmicas de plugins/skills/MCP;
- workflows duráveis;
- tarefas em segundo plano com checkpoints;
- workspaces de projetos;
- memória semântica consolidada;
- subagentes supervisionados;
- conectores sociais oficiais;
- Studio/FFmpeg;
- execução local, remota SSH e automação visual quando necessária.

A ferramenta `computer_use_route` orienta essa escolha antes da execução: API/MCP oficial, Termux, worker SSH, navegador isolado, acessibilidade visual, tarefa durável ou workflow. Ela não executa nada sozinha; ela produz a rota e as ferramentas reais continuam responsáveis pela ação.

## Implementado nesta versão

### 1. Workflow Builder e automações avançadas

- Workflows duráveis com persistência atômica em JSON, histórico limitado e evidência por etapa.
- Gatilhos manual, intervalo e evento.
- Intervalos respeitam o mínimo confiável de 15 minutos do Android/WorkManager.
- Eventos são integrados ao motor de objetivos persistentes; uma falha de listener é auditada sem impedir o evento principal.
- Passos implementados:
  - `AGENT_TASK`: enfileira tarefa durável do NEXUS;
  - `TERMUX_COMMAND`: executa shell local com bloqueio de comandos destrutivos e instalação não revisada;
  - `SSH_WORKER_SUBMIT`: envia scripts para workers SSH persistentes;
  - `SOCIAL_YOUTUBE_TRENDS`, `SOCIAL_INSTAGRAM_INSIGHTS`, `SOCIAL_TIKTOK_METRICS`;
  - `STUDIO_RENDER_VIDEO`;
  - `MEMORY_NOTE`;
  - `NOTIFY`.
- Sem sobreposição de execução do mesmo workflow.
- Interface visual em cartões/etapas, reordenação, remoção, exportação/edição JSON e importação validada.
- Templates reais desativados por padrão; nenhum conector externo é fingido como configurado.

### 2. Central universal de extensões

- Inventário real de plugins declarativos e Agent Skills.
- Verificação de colisões de ferramentas dinâmicas e conflitos de namespace.
- Sonda Termux somente leitura para dependências conhecidas (`ffmpeg`, `python`, `node`, `git`, `clang`, etc.).
- Indicação de skills recomendadas para execução remota.
- Importação GitHub/URL/local já existente permanece integrada ao carregamento progressivo.
- A seleção dinâmica de ferramentas continua evitando enviar todas as ferramentas em toda chamada de modelo.

### 3. Workspace persistente integrado

- Nova aba Workspace na Central NEXUS.
- Painel reúne projetos, tarefas abertas, checkpoints, modificações, workflows, jobs em segundo plano e subagentes.
- Ferramenta `workspace_status` dá ao agente uma visão operacional consolidada.
- Ferramenta `workspace_resume_context` monta contexto compacto de retomada por projeto usando checkpoints, tarefas, alterações e memória relevante.
- Botão “Retomar no chat” envia um prompt real que usa essa ferramenta.

### 4. Memória 2.0

- Memória semântica local já existente foi preservada.
- Deduplicação determinística de entradas exatamente repetidas.
- Consolidação de memórias episódicas antigas em memória semântica de longo prazo sem usar modelo externo.
- Novas ferramentas `scoped_memory_import` e `scoped_memory_consolidate`.
- Relatórios finais de subagentes concluídos são persistidos como memória de agente pesquisável.

### 5. Roteamento híbrido e visibilidade

- Fallback entre provedores continua opt-in e só ocorre antes de qualquer saída ser emitida.
- Eventos de fallback agora são registrados sem segredos nem conteúdo do prompt.
- `agent_status` mostra evidência recente de roteamento/fallback.
- O roteamento continua limitado pelas credenciais e consentimento do usuário; não há troca oculta de provedor.

### 6. NEXUS Social

Implementado somente com APIs oficiais:

- YouTube Data API trends/leitura.
- Upload resumível oficial de vídeo do YouTube com OAuth e escopo `youtube.upload`.
- Instagram Graph insights, publicação de imagem e Reels por contêiner de mídia.
- Facebook Pages post via Graph API.
- Telegram Bot API `sendMessage`.
- WhatsApp Cloud API texto.
- Gmail/Drive já existentes preservados.
- TikTok Open API métricas.
- Matriz honesta de capacidades via `social_capability_matrix`.
- Nova aba APIs sociais para salvar credenciais criptografadas, ver estado e testar leitura do YouTube.

Publicações e mensagens exigem confirmação interativa ou concessão permanente de autonomia. Tokens não são exibidos depois de salvos.

### 7. Creative Studio

- Extração real de thumbnail JPEG com FFmpeg.
- Corte real de clipes com reencodificação para precisão de início.
- Conversão real de segmento horizontal para vertical 9:16 com crop/scale.
- Pipeline de produção por cenas, referências, versões e timeline da 5.7.x preservado.

### 8. Execução distribuída

- Workers SSH existentes foram integrados ao Workflow Builder por `SSH_WORKER_SUBMIT`.
- Comandos remotos destrutivos são bloqueados em execução autônoma.
- Comandos de escrita/build exigem `allow_write=true` em workflow revisado pelo usuário.
- Nenhuma senha SSH é armazenada; continua autenticação por chave/OpenSSH do Termux.

## Segurança operacional das automações

- Criar/editar, ativar, executar manualmente ou disparar eventos de workflows exige cartão de confirmação visível; a preferência geral de envio não contorna essa proteção.
- A confirmação mostra os tipos e parâmetros exatos das etapas. Se a revisão exata não couber no cartão, o workflow é rejeitado em vez de ocultar etapas.
- Depois de aprovada, a automação pode executar no gatilho sem nova interação; comandos destrutivos continuam bloqueados e escrita SSH exige `allow_write=true`.
- Workflows gravam checkpoints por etapa e retomam sem repetir etapas concluídas; tarefas de agente usam chave de idempotência estável durante recuperação.
- Importação substituindo memória e consolidação de memória exigem confirmação `DELETE`.
- Publicação/upload/mensagem social exige cartão imediato ou concessão permanente explícita de autonomia.
- O bloqueio de emergência impede novos workflows e novas etapas.
- O upload do YouTube exige reconexão Google para conceder `youtube.upload` em contas ligadas antes desta versão.
- Se um Reel ficar processando, o erro informa `creation_id` e a nova tentativa reutiliza esse contêiner somente no mesmo processo e com os mesmos parâmetros exatos, evitando tanto duplicatas quanto contêineres não verificados.

## Limitações honestas

- Kwai permanece não suportado para publicação autônoma porque não há API pública geral adequada para esse uso.
- TikTok upload não foi habilitado porque depende de aprovação/escopo específico do aplicativo no TikTok.
- WhatsApp fora da janela de 24 horas pode exigir templates aprovados pelo provedor.
- Instagram exige conta Business/Creator e configuração correta da Graph API.
- YouTube upload exige token OAuth com escopo correto; uma API key simples não é suficiente.
- Workflows de intervalo podem ser adiados por Doze/OEM/One UI; 15 minutos é o mínimo confiável, não garantia de precisão.
- Automação visual continua dependente de acessibilidade, tela desbloqueada e confirmações sensíveis.
- Não foram incorporados remotion/blender/comfyui como runtimes automáticos nesta versão; skills/SSH/Termux continuam sendo o caminho quando as dependências estão instaladas.
- Sem credenciais reais neste ambiente, conectores externos foram validados por protocolo com MockWebServer e não contra contas reais.

## Testes focados adicionados

- `WorkflowStoreTest` e `WorkflowExecutorTest`.
- `ExtensionHealthTest`.
- `ScopedMemoryConsolidationTest`.
- `SocialCommercialConnectorsTest`.
- `CreativeStudioEditTest`.
- `ExecutionSurfacePlannerTest`.
