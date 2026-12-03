# Capacidade agentica universal e proatividade 24/7

## O que foi implementado no NEXUS 5.2.0

### Ciclo Plan → Execute → Review para qualquer modelo

O NEXUS agora mantém um estado cognitivo estruturado e independente de provedor:

- objetivo da tarefa;
- critérios observáveis de sucesso;
- etapas ordenadas;
- status por etapa (`pending`, `in_progress`, `done`, `blocked`, `failed`, `skipped`);
- evidência concreta de cada etapa;
- notas de revisão;
- fase operacional (`planning`, `executing`, `reviewing`, `completed`, `blocked`).

O estado é persistido em `agentic_plan.json` no armazenamento interno do aplicativo e exposto na Central NEXUS em “Plano agentico · executar · revisar”.

Quatro ferramentas internas ficam disponíveis a qualquer modelo conectado:

| Ferramenta | Função |
|---|---|
| `agent_plan` | cria/substitui plano estruturado com objetivo, critérios e etapas |
| `agent_step` | atualiza status e evidência real de uma etapa |
| `agent_review` | compara evidências com critérios e registra lacunas/próxima ação |
| `agent_status` | consulta o estado atual do plano |

Isso não depende de OpenAI, Claude, Gemini, Groq ou outro provedor específico. O provedor só decide ações; o NEXUS guarda o estado e impõe a revisão.

### Revisão obrigatória antes de finalizar

O loop do agente agora conta ações reais executadas. Quando uma tarefa executa pelo menos duas ações e tenta terminar sem uma revisão posterior à última ação, o NEXUS bloqueia deterministicamente o `finish` e devolve ao modelo:

> NOT FINISHED: structured review required.

O modelo precisa chamar `agent_review`, comparar evidências com critérios e continuar/replanejar se houver lacunas. Somente depois disso pode finalizar. Isso implementa localmente o padrão moderno de agentes **planejar → executar → verificar → refletir/revisar → concluir**, sem depender apenas de obediência a prompt.

### Ferramentas nativas de telefone restauradas

O registro do agente voltou a incluir as ferramentas legítimas de dados do telefone:

- calendário (`calendar_list`, `calendar_add`);
- contatos e ligações;
- localização/geocoding;
- alarmes/timers;
- fotos, quando disponíveis;
- lembretes.

Essas ferramentas são diferentes do controle visual por acessibilidade. O controle visual continua opcional e desligado por padrão; as ferramentas de dados usam permissões Android oficiais.

### Proatividade 24/7 e reuniões

O sistema proativo já existente foi ampliado com um monitor de reuniões do calendário:

- o calendário é lido algumas horas no passado e até o horizonte futuro existente;
- quando uma reunião termina, o NEXUS pode perguntar se ela aconteceu;
- a notificação/card oferece ação para resumir decisões, tarefas, responsáveis, prazos e próximos passos;
- cada reunião possui chave de deduplicação para não repetir o aviso;
- horários silenciosos, limite diário e regras de prioridade continuam aplicados;
- reuniões entram no conjunto de horários exatos, junto com briefing e horário de saída.

O monitor não grava chamadas nem deduz que o usuário participou. Ele pergunta/confirma e oferece ação autorizada. Isso evita inferência falsa e protege privacidade.

## Base de design usada

A implementação segue padrões usados por agentes modernos:

- **ReAct/Tool-use:** alternar raciocínio, ação e observação;
- **Plan-Execute:** decompor objetivo em etapas verificáveis;
- **Reflexão/Revisão:** comparar resultados com critérios antes de declarar conclusão;
- **Memória operacional:** registrar evidências e decisões sem treinar pesos do modelo;
- **Agentes proativos:** reagir a eventos reais, com deduplicação, filtros, limites e consentimento;
- **Execução persistente:** objetivos duráveis, filas, checkpoints e retomada, sem polling desnecessário;
- **Supervisão do usuário:** ações sensíveis continuam exigindo confirmação.

## Limitações honestas

- O NEXUS não executa de forma contínua garantida 24/7 porque Android/One UI pode atrasar ou interromper processos e alarmes em segundo plano. WorkManager/alarmes/checkpoints reduzem perdas, mas não eliminam restrições do sistema.
- O monitor de reuniões depende de permissão de leitura do calendário e de eventos presentes no calendário do aparelho.
- Resumos de reunião dependem de dados disponíveis ou da resposta do usuário; o NEXUS não inventa decisões nem presença.
- Ferramentas de calendário/contatos/localização dependem das permissões Android correspondentes.
- A revisão obrigatória melhora honestidade operacional, mas não prova por si só que uma afirmação externa é verdadeira; evidências ainda dependem das ferramentas e fontes usadas.
