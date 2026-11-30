
## Atualização 3.1.3 — correção final WorkManager (2026-11-30)

Removida combinação inválida de expedited+battery constraints e adicionado tipo foreground `dataSync` à promoção do worker no Android 10+.

Validação local 3.1.3: 1.676 testes, 0 falhas, 0 erros, 1 skipped; lint e assembleRelease assinado aprovados. SHA-256 do APK: `582345c9d774a211e8dcaa569f58fe6f925a858fa8ea317cb572e4a52d0254ee`.

## Atualização 3.1.2 — robustez final de API/background/CSV (2026-11-30)

Corrigidos os últimos achados da revisão: autenticação da API local antes de ler corpos, recuperação WorkManager sem reenfileirar tarefa ativa e com foreground/retry diante de restrições do Android, além de preservação de números negativos estritamente numéricos no CSV.

Validação local 3.1.2: 1.676 testes, 0 falhas, 0 erros, 1 skipped; lint e assembleRelease assinado aprovados. SHA-256 do APK: `20de68728016ae2f2aa9b42358bc0bef1239f72ffccc215e3bd7398b4120e14b`.

## Atualização 3.1.1 — correções de revisão de segurança/bugs (2026-11-30)

Corrigidos achados reais da revisão antes da entrega final: pinning exato de host key SSH, remoção de chave compatível ao migrar para IA local, pool limitado na API loopback, neutralização de fórmulas CSV, wake temporizado para tarefas autônomas atrasadas/recorrentes, preservação do pedido atual na compactação com imagens e erro imediato para TPM menor/igual à reserva de saída.

Validação local 3.1.1: 1.676 testes, 0 falhas, 0 erros, 1 skipped; lintDebug/lintRelease e assembleRelease assinado aprovados. SHA-256 do APK: `77f9da8129b4b023f2f2bc244cf878ddd31cc6203eeef4cfde5f9b510941774e`.

## Atualização 3.1.0 — interface estilo ChatGPT, economia e segundo plano (2026-11-30)

Implementado sem remover recursos da 3.0.1:

- redesign da home, composer, barra superior, tema claro/escuro e menu lateral inspirado no padrão visual do ChatGPT móvel, sem copiar marca/logotipo/assets proprietários;
- busca real de conversas no menu lateral e cabeçalho "Hoje" exibido apenas quando há conteúdo;
- tipografia do sistema em vez de fontes baixadas em runtime, reduzindo dependência de rede e aproximando a aparência nativa;
- conversas simples passam a limitar histórico e omitir instruções operacionais pesadas; modo econômico reduz imagens/histórico, força `verbosity=low` quando o provedor suporta e orienta respostas compactas;
- notificações do serviço autônomo traduzidas e recuperação de tarefas persistentes após reboot/update agendada pelo receiver de boot existente + WorkManager.

Limitações honestas: a interface é uma aproximação do padrão visual do ChatGPT, não uma cópia pixel-perfect nem uso de recursos protegidos da OpenAI. Trabalho em segundo plano continua sujeito às restrições de bateria/process death do Android; tarefas de interface continuam exigindo tela desbloqueada. Não há teste físico no Galaxy A54 nesta etapa.

## Atualização 3.0.1 — tokens, funções, português e retrato (2026-11-30)

Implementado sobre a 3.0.0 sem remover funcionalidades:

- estimador conservador de tokens e orçamento dinâmico por provedor/modelo;
- limites ITPM/TPM/RPM/RPD configuráveis na aba Status e padrão conservador Groq/qwen de 7.000 ITPM/TPM, 30 RPM e 14.400 RPD;
- fila contábil compartilhada no processo entre agente principal, helper, especialistas e benchmark, com espera pela janela de minuto e erro local quando RPD ou orçamento máximo é insuficiente;
- ajuste pré-envio com adiamento de esquemas para `search_tools`, compactação de saídas antigas, memória, raciocínio, imagens e instruções, preservando turnos completos para não quebrar pares call/output;
- conversas simples com prompt compacto, sem memória/web search e apenas descoberta sob demanda; entradas grandes do usuário/anexos são compactadas preservando início e fim quando necessário;
- modo econômico real, teto de ferramentas reduzido para 64 e fallback configurável preservado;
- aba lateral expansível no chat para ligar/desligar grupos de funções em modo manual, com seleção automática dinâmica preservada no modo automático;
- seletor de idioma e catálogo offline amplo de tradução PT-BR para textos estáticos legados;
- correção de overflow horizontal em retrato nas principais linhas de chips/ações do hub e empilhamento dos campos de limites.

Limitações honestas: estimativas não usam o tokenizador nativo da Groq; a contabilidade de minuto/dia é local ao processo e reinicia se o app morrer; a tradução automática offline cobre 921 textos estáticos, mas algumas mensagens dinâmicas/técnicas e valores interpolados ainda podem aparecer em inglês; validação real contra a conta Groq do usuário ainda depende do dispositivo/credencial.

Validação local 3.0.1: 1.674 testes, 0 falhas, 0 erros, 1 skipped; lintDebug/lintRelease e assembleRelease assinado aprovados. SHA-256 do APK: `afbccad7bd9cbec4dbb9f1b3d3c0d0ab92c5fa5b99f8142602304a50a56e0a00`.

## Atualização 3.0.0 — Inteligência coletiva (2026-11-30)

Implementado sobre a correção 2.0.1 sem remover funcionalidades:

- `CollectiveOrchestrator` e ferramenta `agent_orchestrate`: seleção automática de especialistas por complexidade, uso de memória coletiva relevante, execução paralela limitada, revisão independente, autocorreção única e persistência de estratégias/falhas;
- `agent_delegate` passou a aceitar provedor/modelo/complexidade por tarefa; `SpecialistAgentExecutor` ajusta esforço/latência automaticamente conforme complexidade;
- `TeamBenchmarker`/`agent_team_benchmark`: comparação real entre agente individual e equipe na mesma tarefa, com confirmação de custo e métricas determinísticas;
- planos de codificação agora persistem em `coding_sessions.json`, preservando etapas, falhas e verificações após morte do processo;
- níveis de autonomia configuráveis na aba Status alteram orçamento de etapas/instruções sem desativar segurança;
- ferramentas `vision_find`, `vision_verify`, `vision_digest` adicionadas para interpretação/verificação visual econômica;
- prompts operacionais atualizados para preferir orquestração coletiva e verificação visual antes de declarar conclusão.

Decisões técnicas: orquestração limitada a 4 agentes e uma rodada corretiva para evitar ciclos/custos no Galaxy A54. Benchmark mede evidências definidas pelo usuário e não afirma medir inteligência universal. Aprendizado operacional é recuperação persistente de estratégias/falhas, não treinamento de modelo.

## Atualização 2.0.1 — correção de excesso de ferramentas (2026-11-29)

Implementado após erro real `'tools': maximum number of items is 128` no provedor compatível com OpenAI:

- auditoria confirmou que `AgentLoop` enviava estaticamente `executor.specs`, podendo incluir ferramentas nativas, MCP, plugins e módulos avançados simultaneamente;
- `ToolSelection` agora deduplica, pontua por tarefa, preserva ferramentas centrais e seleciona um subconjunto dinâmico sem corte simples nos primeiros 128 registros;
- `search_tools` descobre/ativa capacidades sob demanda; MCP é carregado sob demanda por servidores habilitados, com descoberta posterior integrada ao executor;
- limites são configuráveis por provedor/modelo na aba Status, com teto rígido de 128 para `COMPATIBLE`;
- especialistas multiagentes possuem seleção independente e retry controlado em erro de excesso;
- diagnósticos expõem registradas/selecionadas/limite sem incluir prompts ou segredos;
- testes dedicados usam mais de 128 ferramentas registradas e cobrem conversa simples, visão, programação, MCP, multiagentes, deduplicação e descoberta.

Decisão técnica: a IA não recebe todos os esquemas simultaneamente; o registro completo permanece disponível via descoberta dinâmica. Isso preserva funcionalidades sem violar limites de provedores. Limitação real: a seleção lexical depende de palavras-chave/nomes relacionados; `search_tools` é o caminho de recuperação quando a seleção inicial não incluir uma capacidade.

Validação local 2.0.1: 1.656 testes, 0 falhas, 0 erros, 1 skipped; lintDebug e assembleRelease assinado aprovados. SHA-256 do APK: `4475045410532c88a222ef4676db84cb4b44dfde688ecf8ee4707fcb5a34a3d7`.

# DEVELOPMENT_STATUS.md — OpenPhoneUse Advanced 1.0

## Resumo do Projeto
- **Repositório**: `https://github.com/superman295/OpenPhoneUse-Advanced`
- **Base upstream**: `joungminsung/OpenPhoneUse` (`v0.0.8` / commit `54a3ef0`, licença MIT preservada)
- **Identidade**: `applicationId = com.phoneuse.advanced`, `versionName = "1.0.0"`, `versionCode = 100`
- **Status Geral**: **Fases 1 a 9 concluídas** (pronto para instalação e testes em dispositivo físico Galaxy A54 ARM64)

## Progresso por Fase
- [x] **Fase 1** — Auditoria completa do upstream, criação do repositório separado, validação do build base e CI.
- [x] **Fase 2** — Ponte direta Termux (`TermuxCommandBridge`, `TermuxResultReceiver`, `TermuxRiskClassifier`, `TermuxModule`) e sistema avançado de arquivos (`AdvancedFileTools`, `AdvancedFileModule`).
- [x] **Fase 3** — Cliente MCP universal (Streamable HTTP, fallback SSE legado, localhost autenticado, timeout/headers, preset Termux) e servidor MCP Python para Termux (`termux-mcp-server/`).
- [x] **Fase 4** — Ambiente autônomo de programação (`CodingSessionEngine` com loop guard e gate de verificação), workspace de projetos (`ProjectWorkspaceStore`) e suporte a Minecraft Bedrock (`.mcaddon`).
- [x] **Fase 5** — Integração completa GitHub REST API v3 & GitHub Actions (`GitHubClient`, `GitHubModule`).
- [x] **Fase 6** — Execução persistente em segundo plano (`AutonomousTaskService`, `BackgroundTaskWorker`, `BackgroundTaskStore`, `BackgroundTaskModule`) com separação `HEADLESS` vs `UI_DEPENDENT`, checkpoints e recuperação após crash/rede.
- [x] **Fase 7** — Arquitetura multiagente (7 especialistas, modo agente único, concorrência limitada para Galaxy A54, locks por arquivo, mutex visual) e memória por escopo (`ScopedMemoryStore`).
- [x] **Fase 8** — Integração end-to-end em `AppGraph`, `AgentRunner` e `MainActivity`, hub UI em Jetpack Compose (`AdvancedHubScreen` com 7 abas reais), `SecretRedactor`, `PromptInjectionGuard` e `AuditLogStore`.
- [x] **Fase 9** — Suite completa de testes (1.592 testes Kotlin + 3 testes Python, 0 falhas), APK Release assinado (6.2 MB, R8 + `apksigner verify`), documentação técnica, manual, changelog, relatório de testes e Release v1.0.0 no GitHub.

## Próximos Passos no Dispositivo Físico (Galaxy A54 / Android 17)
Consulte `docs/TEST_REPORT.md` e `docs/USER_MANUAL.md` para instalar `OpenPhoneUse-Advanced-v1.0.0-release.apk`, executar `termux-mcp-server/install.sh` no Termux e validar os fluxos que exigem hardware real.


## Continuação 2.0 — auditoria e correção da base 1.0.0 (29 nov 2026)

- Branch de trabalho: `devin/openphoneuse-advanced-2` a partir de `origin/main`/`v1.0.0`.
- Auditoria confirmou que a 1.0.0 está substancialmente integrada, mas encontrou lacunas reais: GitHub sem confirmações em escritas, Termux MODIFY sem confirmação, `PromptInjectionGuard` declarado na UI sem aplicação central, exceção plaintext MCP para `10.0.2.2`, multiagente ainda sem ferramenta real de delegação e UI avançada sem PT-BR completo.
- Correções aplicadas nesta etapa: confirmações GitHub/Termux, sanitização central de saídas de ferramentas, auditoria de execução de ferramentas, restrição MCP loopback e hardening adicional de arquivos/backups/XML/symlinks.
- `FEATURES_STATUS.md` foi criado como matriz viva e honesta; ele, não este resumo, é a referência de estado por funcionalidade.
- Compilação Kotlin debug e compilação de testes unitários passaram após as alterações.

## Continuação 2.0 — primeiros incrementos funcionais (29 nov 2026)

- Implementada delegação multiagente real via `agent_delegate`: cada tarefa delegada executa um modelo real, com ferramentas filtradas pelo perfil, limite de passos/tokens, concorrência controlada, locks opcionais por arquivo e auditoria.
- Perfis agora podem configurar provedor, modelo, instruções e limite de tokens na aba Agents. Overrides de provedor usam credenciais já configuradas; a tela valida os nomes de provedor suportados.
- Especialistas headless recebem acesso controlado às ferramentas avançadas, Termux, GitHub, background, memória e MCP/conectores. `android_specialist` retorna uma limitação explícita em vez de simular controle visual.
- Infraestrutura de idiomas ganhou português. O hub avançado recebeu tradução PT-BR/EN dos principais controles e uma nova aba Status com diagnóstico operacional real e recomendações acionáveis.
- Especialistas não recebem ferramentas recursivas de background/delegação; dessa forma uma subtarefa não pode criar uma nova cadeia autônoma ilimitada.
- Validação local final destes incrementos: `:app:testDebugUnitTest`, `:app:lintDebug` e `:app:assembleDebug` passaram.
- Limitações documentadas: memória semântica, SSH/workers, plugins, IA offline, custo em dólar, IDE profissional e delegação visual do especialista Android ainda não estão implementados.
- Incremento adicional: agentes ganharam orçamento opcional em dólar com taxas de entrada/saída configuráveis pelo usuário; quando ambas as taxas são configuradas, a execução delegada calcula custo estimado e interrompe ao passar do orçamento. Compile e `SpecialistAgentExecutorTest` passaram.

## Continuação 2.0 — SSH e worker remoto inicial (29 nov 2026)

- Adicionados perfis persistentes de servidores SSH (`RemoteServerStore`) sem armazenar senhas nem chaves privadas. Autenticação: chave OpenSSH já configurada no Termux ou ssh-agent.
- Adicionada aba **Remote SSH** no hub para criar/editar/remover perfis, escanear host key, confiar explicitamente na chave e testar conectividade. A confiança usa `known_hosts` do OpenSSH no Termux.
- Adicionado módulo real `ssh_*` ao agente principal e ao perfil executor: listar/salvar/remover servidores, scan/trust/test, execução remota com stdout/stderr/exit code e confirmação para comandos modificadores/destrutivos/instalação.
- Adicionado worker remoto mínimo persistente: script Python instalado em `~/.opua-worker`, fila por arquivos, `nohup`, submissão de jobs shell e leitura de resultados JSON. O worker não abre socket/rede.
- Testes unitários novos passaram (`RemoteServerStoreTest`, `RemoteSshSupportTest`), cobrindo persistência, ausência de chaves no arquivo, validação de host/usuário, escaping de shell e protocolo do worker.
- Limitações reais: ainda não validado contra servidor SSH físico; a chave só é gravada quando o fingerprint SHA256 informado confere com uma nova varredura atômica; workers ainda não são distribuídos/coordenados; cancelamento individual de job em execução e recuperação avançada não existem.
- Validação local do incremento SSH: `:app:testDebugUnitTest`, `:app:lintDebug` e `:app:assembleDebug` passaram.

## Continuação 2.0 — documentos, diagnóstico Android e plugins iniciais (29 nov 2026)

- `document_generate` integrado ao agente principal e especialistas: gera arquivos reais Markdown, HTML, DOCX mínimo e PDF textual dentro das raízes autorizadas, com confirmação antes de sobrescrever e auditoria.
- `android_diagnostics`, `adb_exec`, `adb_logcat` e `shizuku_status` integrados: coleta diagnóstico real de Android/Termux, permite comandos ADB autorizados com confirmação por risco e informa explicitamente que IPC direto de Shizuku ainda não existe.
- Sistema inicial de plugins implementado: manifestos JSON validados, instalação/ativação/exclusão, ferramentas dinâmicas `plugin_*` executadas via Termux, escaping de `{{input}}`, confirmação para comandos de risco e auditoria. Aba Plugins adicionada ao hub.
- Testes novos aprovados: `DocumentGeneratorTest`, `AdvancedAndroidSupportTest`, `PluginStoreTest`.
- Limitações reais: plugins não são assinados nem executados em sandbox forte; DOCX/PDF são simples; OCR e IPC Shizuku não implementados; ADB exige android-tools no Termux e autorização/depuração sem fio configurada pelo usuário.

## Continuação 2.0 — memória semântica offline leve (29 nov 2026)

- `ScopedMemoryStore` agora combina recuperação por palavras-chave com vetores hashing locais de 256 dimensões e similaridade de cosseno, preservando orçamento de caracteres e reduzindo contexto irrelevante.
- Implementação real e offline, mas honestamente limitada: são embeddings determinísticos baseados em hashing/n-grams, não embeddings neurais de transformer; não substituem modelos de embeddings de provedores.
- Teste novo aprovado: `LocalSemanticEmbedderTest`.

## Continuação 2.0 — API local, webhooks e painel web inicial (29 nov 2026)

- API HTTP própria implementada em Kotlin com servidor HTTP dependency-free sobre sockets (porque Android não inclui `com.sun.net.httpserver`), restrita a `127.0.0.1`, bearer token aleatório salvo no armazenamento criptografado e nunca exposto ao modelo.
- Painel web local inicial mostra status e tarefas; `/openapi.json` descreve os endpoints.
- Webhook autenticado `POST /api/webhooks/agent` aceita `title`, `prompt` e `max_duration_minutes`, enfileira uma tarefa HEADLESS real e inicia o serviço autônomo existente.
- Aba API adicionada ao hub para iniciar/parar o servidor, visualizar URL/token e rotacionar o token; ferramentas do agente `api_status`, `api_start` e `api_stop` exigem confirmação.
- Limitações reais: não há TLS nem exposição remota embutida (qualquer túnel/proxy é responsabilidade explícita do usuário), webhooks de saída não implementados, painel é simples e o servidor morre se o processo Android for encerrado.
- Teste novo aprovado: `LocalApiServerTest`.

## Continuação 2.0 — assistente de configuração inicial

- Nova aba Configuração executa verificações reais de IA, Termux/RUN_COMMAND, acessibilidade, GitHub, MCP e API local.
- Correção automática segura implementada para iniciar a API loopback; permissões Android/Termux continuam honestamente como ações manuais com botões para as telas corretas.
- Teste novo aprovado: `SetupAssistantTest`.

## Continuação 2.0 — IA local/offline inicial

- Ferramentas `local_ai_*` implementadas para detectar Ollama/llama.cpp, iniciar servidores loopback, baixar modelos Ollama com confirmação, testar endpoint `/models` e configurar o provedor COMPATIBLE.
- Nenhum modelo ou resposta é simulado; ausência de runtime/modelo gera erro explícito. Download inicial exige internet, mas inferência posterior é local.
- Teste novo aprovado: `LocalAiSupportTest`.

## Continuação 2.0 — memória persistente ampliada

- Entradas de memória agora persistem embeddings hashing locais e suportam escopos `EPISODIC` e `PROCEDURAL` no agente e na interface.
- Entradas antigas sem embedding continuam compatíveis e recebem cálculo sob demanda durante a busca.
- Teste novo aprovado: `ScopedMemoryEmbeddingTest`.

## Continuação 2.0 — webhooks de saída

- Assinaturas HTTPS/loopback implementadas com segredo HMAC-SHA256, ferramentas `webhook_list/add/delete`, eventos `task.enqueued`, `task.completed` e `task.failed`.
- Entrega é real, assinada e com três tentativas em memória; não é durável se Android encerrar o processo, limitação documentada.
- Teste novo aprovado: `OutboundWebhooksTest`.

## Continuação 2.0 — IDE integrado inicial

- Nova aba IDE com navegador de arquivos autorizados, editor de código, salvamento com backup, recarregamento e validação JSON/XML real.
- Builds/terminal continuam nas ferramentas Termux/projetos já existentes; não há ainda LSP/autocomplete/depurador.

## Continuação 2.0 — Minecraft Native Mod Builder inicial

- Ferramentas `minecraft_native_scaffold`, `minecraft_native_build_command`, `minecraft_native_package` e `levilauncher_detect` implementadas.
- Scaffold gera C++/CMake real, build exige CMake/Ninja no Termux e empacotamento exige `.so` compilado em `native/arm64-v8a`.
- LeviLauncher é apenas detectado via package manager; nenhuma ABI/injeção não documentada é simulada ou prometida.
- Teste novo aprovado: `NativeModScaffoldTest`.

## Continuação 2.0 — delegação visual Android e limite configurável

- `android_specialist` agora executa ferramentas visuais reais (`get_screen`, `tap`, `type_text`, `batch`, `screenshot`, navegação etc.) quando delegado.
- A delegação visual usa o mesmo executor/estado de tela e as mesmas confirmações/risco do assistente principal, além do mutex visual exclusivo já existente.
- Perfis antigos são migrados para incluir nomes reais das ferramentas visuais.
- Limite de tool calls por turno agora é configurável por agente na aba Agents (1–12), substituindo o valor fixo de 4.
- Ainda exige teste físico no Galaxy A54 porque emulator/ambiente atual não reproduz fielmente permissões de acessibilidade, tela segura e bloqueio do Android.

## Continuação 2.0 — painel API e reorganização de menus

- API local ganhou endpoints autenticados `/api/agents` e `/api/security`, com agentes, estados, limites e eventos auditados redigidos.
- Painel HTML local agora exibe status, tarefas, agentes e auditoria sem expor token fora da URL/token já possuído pelo operador.
- Hub avançado reorganizado em seções reais: Visão geral, Criar, Automatizar, Expandir e Sistema; as abas antigas foram agrupadas em sub-abas sem remover funcionalidades.
- `:app:compileDebugKotlin` e `LocalApiServerTest` passaram após as alterações.

## Continuação 2.0 — modos operacionais, extensões, SSH, OCR, documentos e memória

- Sete modos operacionais selecionáveis na aba Status agora alteram comportamento real: esforço, web search, velocidade, limite de etapas e instruções de verificação/delegação/autonomia.
- Catálogo Advanced Extensions com 10 extensões iniciais confiáveis instaláveis sem recompilar o APK.
- SSH ganhou monitoramento remoto de recursos e transferência SCP upload/download confirmada.
- OCR offline real implementado com ML Kit para imagens autorizadas (`ocr_image`).
- Documentos ganharam CSV, XLSX e PPTX OOXML mínimos reais, além de Markdown/HTML/DOCX/PDF anteriores.
- Memória ganhou pesquisa, edição com recomputação de embedding e exclusão no painel.
- API local ganhou pausa/cancelamento autenticado de tarefas.
- Testes novos/ampliados passaram para catálogo, OCR, SSH, documentos, memória e API; `:app:compileDebugKotlin` passou.

## Continuação 2.0 — automação avançada, consumo e agentes dinâmicos

- Fila persistente ganhou prioridade, dependências entre tarefas, atraso inicial e recorrência com nova cópia agendada após conclusão.
- Agente principal (`bg_enqueue`), interface Background e webhook da API expõem esses campos reais.
- Webhooks de saída ganharam fila persistente pequena reprocessada na inicialização durante a janela de retry.
- Status passou a exibir consumo de APIs dos últimos 7 dias e o hub ganhou pesquisa global de funcionalidades.
- `agent_create`/`agent_delete` permitem agentes especializados persistentes customizados com confirmação, validação e allowlist explícita; integrados ao tool calling principal.
- Testes novos passaram para automação avançada, webhooks persistentes e agentes dinâmicos; `:app:compileDebugKotlin` passou.

## Continuação 2.0 — navegador, índice de código, IDE e fallback de modelos

- WebView isolada off-screen implementa automação real de navegador: abrir URL http(s), extrair texto/HTML/links, clicar e preencher CSS selectors com confirmação e auditoria. Não compartilha sessões do Chrome.
- Índice persistente offline de código implementado com chunks e embeddings hashing locais (`code_index_build/search/stats/clear`), para recuperação seletiva e economia de tokens.
- IDE ganhou destaque leve de sintaxe, busca no arquivo e correção do reload para não misturar cabeçalhos ao conteúdo editado.
- Fallback opt-in entre provedores configurados implementado; só troca quando a falha ocorre antes de qualquer saída visível.
- SSH ganhou `ssh_batch_exec` para executar o mesmo comando em 2-4 servidores configurados, em paralelo ou sequencialmente.
- Testes novos passaram para scripts do navegador, índice de código e fallback; compilação Kotlin passou.

## Continuação 2.0 — auditoria estática de segurança

- Nova ferramenta `security_scan` executa varredura determinística em projetos autorizados e reporta evidências com arquivo/linha para credenciais hardcoded, execução dinâmica, hashes fracos, HTTP claro, componentes Android exportados e permissões inseguras.
- Integrada ao agente principal e especialistas com acesso a ferramentas avançadas; limitações de falsos positivos documentadas.
- Teste unitário específico passou.

## Continuação 2.0 — evidência LeviLauncher e lint

- `levilauncher_detect` agora também inspeciona entradas nativas `.so` visíveis no APK instalado quando acessível, mantendo explicitamente que presença de bibliotecas não prova compatibilidade ABI.
- Erros reais de lint dos previews de widgets foram corrigidos (`app:tint`); `lintDebug` passou.

## Continuação 2.0 — IDE multi-abas e benchmark de modelos

- IDE ganhou multi-abas básicas reais com conteúdo independente, troca/fechamento e persistência em memória de edição na sessão.
- `model_benchmark` implementado: após confirmação explícita, envia um único prompt pequeno para até 4 provedores configurados e reporta conectividade, latência e tokens; documentado que não mede inteligência nem altera modelo automaticamente.
- `ModelBenchmarkerTest` passou e compilação Kotlin passou.

## Validação final da versão estável 2.0.0

- Versão final definida: `versionCode=105`, `versionName=2.0.0`, `applicationId=com.phoneuse.advanced`.
- `:app:testDebugUnitTest`: **1.647 testes executados, 0 falhas, 0 erros, 1 skipped** em 204 suítes.
- `:app:lintDebug`: aprovado após correção real dos previews de widgets.
- `:app:assembleRelease`: aprovado com R8/ProGuard e assinatura release local fora do repositório.
- APK final ARM64: `dist/OpenPhoneUse-Advanced-v2.0.0-release.apk`, tamanho 18.5 MiB (19434329 bytes).
- SHA-256 do APK final: `b7a166fafc9059771368fb46d4b74dfdb510667985597474c6112a25b69b2b38`.
- Assinatura verificada com `apksigner verify --print-certs`; certificado `CN=OpenPhoneUse Advanced` e digest SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
- O APK é ARM64-only intencionalmente para o Galaxy A54 e para não embutir dezenas de MB de OCR x86/armeabi inutilizáveis; variantes para outros ABIs exigem build separado.
- Não validado em hardware físico: Galaxy A54, Termux real, SSH/ADB/Shizuku/LeviLauncher/provedores. Essas validações exigem o dispositivo e credenciais do usuário, conforme escopo.

