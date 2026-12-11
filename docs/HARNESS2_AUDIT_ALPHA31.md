# Auditoria Harness² para NEXUS Adaptive Intelligence — alpha31

Data: 2026-12-10  
Fontes examinadas: `google-research/harness2` commit `6868817` (`fix(jobbench): note in the trajectory when a rollout exits non-zero (#122)`), artigo arXiv `2610.14224` (37 páginas) e execução local da demonstração oficial.

## 1. Demonstração oficial executada

Comandos executados em `/home/ubuntu/repos/harness2`:

```bash
uv venv --python 3.12 .venv
source .venv/bin/activate
uv pip install -e '.[render]'
harness2-demo --output runs/demo --k 2
```

Resultado real observado: código de saída `0`; `2 tasks completed; 0 failed`; `runs/demo/demo.json` registrou 2 tarefas, 28 execuções Python e 32 chamadas de editor.

A demonstração **não é prova de aprendizado com modelo real**. `harness2/demo.py` usa `DemoProposer`, um editor determinístico que reescreve `scripts/summarize.py`, e `DemoAdapter`, que executa Python real localmente. Ela prova a orquestração Propose–Probe–Compose, persistência da biblioteca e comparação de execuções, mas não prova comportamento de LLM.

Artefatos observados:

- `base/scripts/summarize.py` filtrava somente valores positivos.
- O editor determinístico removeu ` if amount > 0`.
- `library/k2/agg/accounting/harnesses/ledger-1/harness/scripts/summarize.py` passou a somar créditos e débitos.
- `EXPERIENCE.md` registrou cue/lesson/evidence/confidence: quando houver créditos e débitos, incluir ambos os sinais; evidência cita o contraste da sonda.
- `INDEX.md` indexa o harness completo por domínio, não apenas texto solto.
- A segunda tarefa iniciou com entradas anteriores (`library_entries_before` agg=1/seq=1), demonstrando transferência de estado entre tarefas dentro da demo.

## 2. Mecanismo central confirmado no código

### Task-level recursion

`harness2/core/recursion.py` implementa dois modos:

- paralelo (`agg`): para cada `k`, cria candidatos invariantes e específicos de domínio a partir da mesma evidência-base, executa todos e depois produz `k` composições independentes;
- sequencial (`seq`): cada rodada propõe variantes invariante/domínio, executa, compõe um harness refinado e carrega esse harness/evidência para a próxima rodada.

Cada estágio:

1. monta uma árvore de evidência em disco;
2. chama um proposer/editor;
3. lê apenas arquivos pertencentes à superfície editável;
4. rejeita arquivos fora da superfície;
5. valida o harness;
6. permite uma nova tentativa quando inválido;
7. registra custo/tentativas/cache/notas;
8. executa o harness candidato.

Execuções independentes usam `ThreadPoolExecutor`; o ledger é gravado depois do pool para manter ordem estável.

### Propose–Probe–Compose

O artigo confirma que Probe não verifica verdade absoluta: ele compara trajetória e entregável sob o mesmo modelo/ambiente. Compose é seletivo e pode mesclar, rejeitar ou preservar o harness atual. Essa é uma proteção importante contra escolher automaticamente a resposta mais longa ou mais elaborada.

### Harnessing-level recursion

`core/selection.py` e `core/library.py` mostram:

- seleção cega de candidatos anonimizados;
- reflexão posterior sobre diffs, decisões, trajetórias e entregáveis;
- lições somente são persistidas quando contêm `cue`, `lesson` e `evidence`;
- a biblioteca guarda o harness completo e `EXPERIENCE.md`;
- a recuperação inicial é por domínio e leitura sob demanda do índice, não envio irrestrito de toda memória.

## 3. Os oito componentes editáveis

O artigo e `core/tree.py`/`substrate/*` confirmam:

1. system prompt;
2. guardrails;
3. memória;
4. orientação de ferramentas;
5. subagentes;
6. skills;
7. scripts;
8. plugins/hooks.

No OpenCode, sempre ativos: `systemprompt.md`, `guardrails.md`, `LongTermMEMORY.md`, `tool_descriptions/tool_guidance.md`; skills/scripts/subagents/plugins são sob demanda ou registrados. No Codex, `AGENTS.md` é o único texto sempre ativo e há hooks em `.codex/hooks.json`.

A superfície editável valida nomes, caminhos, frontmatter de skills, scripts referenciados, compilação Python, triggers em texto sempre ativo e limite de tokens/caracteres. Isso deve ser adaptado ao NEXUS; não basta gravar texto em memória.

## 4. Segurança observada

Pontos positivos do upstream:

- `context.py` trata evidência como dados, não instruções privilegiadas;
- bloqueia caminhos declarados como chave/resposta antes de entrarem no contexto;
- bloqueia marcadores de vereditos/graders em nomes e conteúdos;
- proposições fora da superfície editável são descartadas;
- scripts/plugins candidatos não devem ser executados pelo editor; devem ser lidos como texto;
- OpenCode usa uma cerca `OPENCODE_PERMISSION` que nega diretórios externos por padrão e permite apenas workspace/raízes explícitas;
- ambiente é filtrado por `scrub_env`, preservando somente chaves necessárias ao provedor.

Riscos que **não serão copiados** para o NEXUS:

- `README.md` informa que acesso de rede do executor é irrestrito e recomenda configurar restrições antes de benchmark;
- `CodexSubstrate.exec_argv` usa `--dangerously-bypass-approvals-and-sandbox` e `--dangerously-bypass-hook-trust`;
- a demo usa execução Python local controlada, mas benchmarks reais podem executar agentes externos com permissões amplas se o usuário configurar assim.

Decisão NEXUS: experimentos adaptativos ficam atrás dos mesmos `UserGate`, `SecurityCoreGuard`, isolamento de workspace e limites do Android/Termux. Nenhum modo de aprendizado poderá desativar sandbox, controle de aprovação, proteção de credenciais ou portões de risco.

## 5. Limitações do paper relevantes

O próprio artigo reconhece:

- refinamento recursivo adiciona custo de inferência e execuções;
- feedback baseado em execução sem gabarito é sensível a variabilidade e vieses compartilhados do modelo;
- contraste comportamental não garante correção nem transferência;
- gerenciamento/consolidação da biblioteca e orçamento adaptativo continuam como direções futuras.

Portanto o NEXUS não deve declarar “aprendeu” por ter gravado memória. É necessário demonstrar influência positiva em execução posterior e manter estados CONFIRMED/PARTIAL/UNVERIFIED/FAILURE/HYPOTHESIS.

## 6. Compatibilidade Android/Termux

O upstream exige Linux/Python 3.12 e, para benchmarks reais, Node.js 20+, Google Cloud CLI e às vezes Docker. Não foi projetado para Android/Termux nem para um agente Android em processo único. Não é adequado embutir o pacote Python inteiro no APK.

Reaproveitamento direto possível:

- conceito e invariantes de Propose–Probe–Compose;
- formato lógico de `EXPERIENCE.md` para importação/exportação;
- separação entre execução e harness de melhoria;
- superfície editável validada;
- evidência em arquivos/artefatos e seleção cega;
- distinção entre modos paralelo e sequencial;
- restrições contra vazamento de gabarito/instruções em evidência.

Reimplementação necessária no NEXUS:

- banco SQLite estruturado no Android;
- recuperação seletiva por escopo/modelo/projeto/ambiente;
- engines Kotlin para experiências, evolução, experimentos, regressão e rollback;
- integração com `AgentRunner`, `ToolRegistry`, `UniversalToolCatalog`, skills/plugins/Termux já existentes;
- interface Evolution Center;
- limites de bateria/memória/execução em segundo plano usando mecanismos Android já existentes.

## 7. Arquitetura adaptada aprovada para implementação

O NEXUS implementará uma camada própria, independente de provedor:

- `ExperienceMemoryEngine`: memória operacional estruturada, deduplicada, pesquisável, versionada, importável/exportável;
- `AdaptiveHarnessEngine` / Evolution Manager: componentes operacionais versionados dos oito tipos, snapshots, estados, aprovação, ativação e rollback;
- `ExperimentationEngine`: probes controlados paralelos/sequenciais com orçamento e métricas objetivas;
- `SelfEvaluationEngine`: resultados objetivos + estados de confirmação, nunca apenas autodeclaração;
- `ErrorRecoveryEngine`: categorização determinística de falhas, busca de experiências e backoff;
- `SafetyGovernanceLayer`: sanitização, bloqueio de credenciais/instruções maliciosas, escopo por projeto/modelo, limites e aprovação humana para risco.

As políticas fundamentais do NEXUS permanecem imutáveis pelo aprendizado. Somente uma camada operacional adaptável poderá ser injetada, sempre identificada como orientação aprendida, jamais como política privilegiada.


## 7.1 Licenças e reuso

Harness² está licenciado sob Apache-2.0 (`pyproject.toml` e `LICENSE`). A adaptação alpha31 não copia o pacote Python nem seus executores para o APK; reaproveita conceitos, invariantes de segurança e compatibilidade de formato `EXPERIENCE.md`, reimplementando a infraestrutura em Kotlin/SQLite. Dependências externas pesadas do upstream (Google Cloud CLI, Docker, Node/OpenCode/Codex) não são requisitos do núcleo Android.

## 8. Estado desta auditoria

Concluído antes da implementação alpha31. Esta auditoria não valida modelos reais, benchmarks pagos, Docker, Google Cloud, OpenCode ou Codex no Android. Essas integrações permanecem fora do núcleo básico e só poderão ser opcionais por meios oficiais e isolados.
