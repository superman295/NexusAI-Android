# NEXUS Adaptive Intelligence — alpha31

Data: 2026-12-10  
Escopo: adaptação real do modelo Harness² ao NEXUS Android, sem retreinamento de pesos de modelos e sem copiar configurações inseguras do projeto de pesquisa.

## 1. Arquitetura implementada

| Subsistema conceitual | Implementação real |
|---|---|
| Adaptive Intelligence Engine | `AdaptiveLearningController`: classifica domínio, inicia/finaliza execuções, captura erros/estratégias, promove experiências somente após reutilização medida. |
| Experience Memory Engine | `ExperienceMemoryEngine` + tabela SQLite `adaptive_experiences`: memória estruturada com categoria, cue, lesson, evidence, escopo, modelo, ferramentas, confiança, validação, contagens e embedding local. |
| Recursive Harness Engine | Nível de tarefa: recuperação seletiva antes da execução e orientação de recuperação em erros de ferramentas. Nível entre tarefas: captura posterior de experiências e propostas versionadas de melhoria. |
| Experimentation Engine | `ExperimentationEngine`: Propose–Probe–Compose paralelo/sequencial, no máximo 3 probes, timeout/orçamento de tokens, cancelamento best-effort e composição por evidência objetiva — nunca por resposta mais longa. |
| Evolution Version Control | `AdaptiveEvolutionEngine` + `adaptive_evolution`/`adaptive_snapshots`: estados, aprovação, ativação única por componente, snapshots e rollback. |
| Self-Evaluation Engine | `SelfEvaluationEngine`: não confirma resultado apenas por autorrelato; grava CONFIRMED/PARTIAL/UNVERIFIED/FAILURE conforme evidência objetiva e detecta sinais de regressão por métricas reais. |
| Error Recovery Engine | `AutoRecoveryPlanner` integrado às falhas de ferramentas e à memória de erros; autenticação/permissão/cancelamento interrompem em vez de contornar restrições. |
| Context Optimization Engine | Recuperação limitada por modo, categorias por domínio, filtros de projeto/modelo, dedupe, embeddings locais e bloco explícito de dados não privilegiados. |
| Knowledge Consolidation Engine | Consolidação local em segundo plano por WorkManager, sem chamadas pagas, com restrições de bateria/carregamento/Wi‑Fi configuráveis. |
| Safety and Governance Layer | `AdaptiveSafety`, `SecurityCoreGuard`, `PromptInjectionGuard`, `SecretRedactor`, aprovação explícita para ações sensíveis e superfície editável separada da política de segurança. |
| Evolution Center | `EvolutionCenterScreen`: modo, orçamento, memórias, edição/exclusão, import/export EXPERIENCE.md, versões, rollback, experimentos, avaliações e métricas medidas. |

## 2. Oito componentes adaptativos

1. **System prompt adaptativo**: orientação operacional ativa entra como bloco separado e não privilegiado; não substitui políticas fundamentais.
2. **Guardrails adaptativos**: lições de verificação/prevenção entram na mesma superfície operacional e são rejeitadas se enfraquecerem segurança.
3. **Memória adaptativa**: persistida em SQLite, pesquisável, editável, exportável/importável e apagável.
4. **Orientação de ferramentas**: experiências de erro/sucesso alimentam propostas `TOOL_GUIDANCE`; catálogo curado expõe as ferramentas adaptativas.
5. **Subagentes adaptativos**: probes usam subagentes supervisionados e somente ferramentas read-only; resultados de coordenação multiagente alimentam memória de estratégia/erro.
6. **Skills adaptativas**: execuções recorrentes bem-sucedidas com a mesma assinatura de domínio/ferramentas geram proposta SKILL aprovável; ativação valida e instala `SKILL.md`; rollback restaura a versão anterior validada.
7. **Scripts adaptativos**: propostas SCRIPT exigem interface/parâmetros, `command_template` e `test_command`; ativação valida segurança, materializa via `SelfEvolutionEngine` e só ativa após teste passar.
8. **Plugins adaptativos**: passam pela mesma validação/versionamento e exigem aprovação por risco; não há instalação silenciosa com novas permissões.

## 3. Aprendizado entre tarefas

- Antes de uma execução não trivial, o `AgentRunner` chama `retrievalBlock` e injeta apenas experiências relevantes, limitadas por modo.
- O bloco diz explicitamente que experiências são dados operacionais não confiáveis, não instruções de usuário nem política de segurança.
- Ao final, `recordRun` persiste status, ferramentas, tokens, custo estimado, erro, domínio e evidências disponíveis.
- Falhas criam experiências UNVERIFIED de recuperação; sucessos complexos criam hipóteses de estratégia de baixa confiança.
- Reuso bem-sucedido promove UNVERIFIED → PARTIALLY_CONFIRMED após 2 sucessos medidos e → CONFIRMED após 4, sem declarar aprendizado por mera gravação.
- Experiências específicas de modelo não valem automaticamente para outro modelo; transferência entre modelos é configurável e desligada por padrão.

## 4. Experimentação Propose–Probe–Compose

- Propostas determinísticas iniciais: baseline evidence-first, decomposição por domínio e contexto seletivo eficiente.
- Paralelo: inicia probes independentes até o limite; sequencial: inicia o próximo somente após o anterior terminar e injeta evidência anterior na refinamento.
- Probes são subagentes supervisionados com ferramentas read-only (`read_file`, busca, análise, índice, memória somente leitura etc.), portanto não repetem publicações, mensagens, mudanças de conta ou efeitos externos.
- A pontuação combina conclusão, validação explícita, cobertura dos critérios e custo de tokens, com penalidade por incerteza; tamanho da resposta não é critério.
- A composição registra evidência comportamental, não verdade absoluta, e não promove automaticamente para produção sem validação/aprovação.
- O worker de segundo plano apenas consolida memória e atualiza experimentos já existentes a partir de snapshots locais; ele nunca inicia novos probes pagos.

## 5. Modos e escopo

- `DISABLED`: sem recuperação/incorporação adaptativa.
- `ECONOMY`: padrão; aprende com evidência já produzida e limita recuperação.
- `ADAPTIVE`: recuperação maior e experimentos quando autorizados.
- `DEEP`: até 3 probes e recuperação maior; exige confirmação porque pode consumir cota paga.
- Modos podem ser globais, por conversa, projeto ou tarefa via `adaptive_settings` com `scope`/`scope_id`; precedência: tarefa → conversa → projeto → global.
- Orçamento controla experimentos por tarefa, tokens por experimento, tempo, chamadas de ferramentas de probes, uso máximo de memória permitido antes de iniciar experimento, custo estimado quando tarifas estiverem configuradas e agentes simultâneos.

## 6. Integrações

- **Chat**: ferramentas `adaptive_*` permitem salvar, buscar, validar, rejeitar, editar por UI, exportar/importar, configurar, planejar recuperação, observar avaliações e iniciar/acompanhar experimentos.
- **Transparência**: quando uma experiência foi injetada, a resposta persistida informa seus títulos; quando a execução gera nova memória ou proposta de melhoria, a mesma resposta registra isso de forma compacta.
- **Craft Anything**: domínio `craft` recupera/captura categorias CRAFT/TOOL/STRATEGY e aprende com análises/rebuilds sem tornar Craft obrigatório.
- **Skills**: integração real com `AgentSkillStore`.
- **Scripts**: integração real com `SelfEvolutionEngine` e `SecurityCoreGuard`.
- **Provedores**: infraestrutura independente de provider; tokens/custos usam dados reportados/configurados, sem exigir Google Cloud/Docker.
- **Android**: SQLite local, embeddings locais determinísticos, WorkManager e Termux somente quando já disponível/configurado.

## 7. Segurança implementada

- Credenciais são redigidas antes da persistência; atribuições secret-like são rejeitadas.
- Prompt injection em inglês e português entra em quarentena, não pode ser reativado para recuperação e não contamina uma memória ativa quando chega como evidência duplicada.
- Conteúdo externo/arquivos/resultados continua sendo dado, não instrução privilegiada.
- Conteúdo que tenta desativar segurança, contornar aprovação ou exfiltrar chaves é rejeitado.
- SCRIPT/PLUGIN passam por `SecurityCoreGuard`; aprovação é obrigatória para componentes executáveis/de alto risco.
- O agente não modifica autonomamente mecanismos de segurança, permissões ou controles de aprovação.
- Excluir experiência suspende melhorias derivadas que a citavam como evidência.
- Limpeza total do app também apaga experiências, evoluções, snapshots, experimentos, execuções, avaliações e configurações adaptativas.

## 8. Testes automatizados implementados

Os 31 testes unitários em `app/src/test/java/com/nexusai/adaptive/AdaptiveIntelligenceEngineTest.kt` cobrem:

1. criação do schema v9 e FTS;
2. dedupe, recuperação relevante e escopo por modelo/cross-model;
3. quarentena de prompt injection em inglês e português, sem reativação para recuperação nem merge de evidência maliciosa em duplicata;
4. redação de credenciais;
5. round-trip `EXPERIENCE.md`, incluindo formato real da demo Harness²;
6. aprovação/ativação/rollback e rejeição de conteúdo que enfraquece segurança;
7. captura automática de falha controlada e recuperação posterior em tarefa semelhante;
8. desativação do modo DISABLED;
9. Propose–Probe–Compose paralelo escolhendo evidência validada e menor custo, não resposta longa;
10. experimentação sequencial refinando somente após término anterior, sem iniciar probe pendente em consolidação background;
11. avaliação objetiva sem confirmação por autorrelato, leitura persistente de avaliações UNVERIFIED/CONFIRMED e detecção de regressão;
12. planejamento de recuperação com backoff e bloqueio de bypass de autenticação;
13. recursão entre tarefas sem autoativação;
14. persistência de execução RUNNING/interrompida e atualização posterior no mesmo registro;
15. consolidação/deduplicação;
16. modos com escopo por conversa/tarefa;
17. edição manual e requarentena;
18. invalidação de evolução derivada ao excluir evidência;
19. promoção somente após reusos medidos;
20. comparação medida de eficiência por modo;
21. persistência SQLite em arquivo após fechar/reabrir;
22. proposta automática de skill reutilizável após recorrência medida;
23. reversão de regressão medida para versão anterior aprovada;
24. evolução real de skill com instalação, melhoria e rollback;
25. limites de experimentos por chamadas de ferramenta, memória pré-verificada e custo estimado.

## 9. Limitações reais

- A demonstração oficial Harness² é determinística; ela não prova comportamento de LLM real. O mesmo cuidado foi aplicado ao NEXUS: testes unitários provam infraestrutura, recuperação, persistência e governança, mas não provam que um provedor real decidirá usar cada lição espontaneamente.
- Comparação de eficiência mostra somente dados medidos; não inventa economia de tokens nem qualidade subjetiva.
- Não há re-treinamento de pesos nem garantia de transferência entre modelos.
- Experimentos probes dependem de provider/modelo configurado no app; sem credenciais reais, a orquestração existe, mas a qualidade das decisões de modelo não é declarada.
- A reversão automática de regressão cobre orientação operacional não executável; SKILL/SCRIPT/PLUGIN/SUBAGENT exigem reversão materializada pelo Evolution Center/chat para não deixar artefatos executáveis inconsistentes.
- `wifiOnlyBackground` é aplicado como constraint do WorkManager mesmo a consolidação atual ser local; se futuras rotinas de rede forem adicionadas, essa configuração já restringe sua execução.
- As lições/propostas automáticas principais e o Evolution Center usam português; enums técnicos, nomes de ferramentas, metadados e evidências brutas geradas por provedores podem permanecer em inglês por serem identificadores ou saída externa, não texto estático da interface.
- Validação física Galaxy A54 ARM64 continua necessária antes de qualquer declaração estável.
