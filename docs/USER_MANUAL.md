# Guia do NEXUS AI

A tela inicial abre o chat. **Ferramentas e integrações** abre a Central NEXUS e **Voz** abre a conversa por microfone. Na Central, a busca encontra recursos por nome ou pelo que fazem. Experimente buscar por “Jarvis”, “GitHub Actions”, “memoria” ou “comando shell”.

## O que cada área faz

| Recurso na Central | Para que serve | Como começar |
| --- | --- | --- |
| Modelo e diagnóstico | Mostra o modelo configurado, o esforço de raciocínio enviado, os limites e a atividade do agente. | Confira o estado do provedor na página e abra **Configurações** para escolher o provedor e o modelo. |
| Voz | Reconhece fala e responde com JARVIS, NOVA ou ATLAS. | Toque em **Ouvir prévia** e selecione uma voz em português do Brasil. Cada perfil guarda o timbre escolhido. |
| Segurança | Mostra o histórico de ações, bloqueios e permissões. | Abra a trilha de auditoria para identificar o que foi permitido ou bloqueado. |
| Configuração e status | Reúne o estado do provedor de IA, GitHub, Termux, MCP e API local. | Use **Atualizar status** e abra o serviço indicado no cartão correspondente. |
| Google e MCP | Conecta leitura de e-mails, rascunhos, busca no Drive e ferramentas externas no chat. | Use o login do serviço ou informe o servidor MCP e seu token, quando exigido. |
| GitHub | Lista repositórios e dá ao agente acesso a operações do GitHub conforme as permissões do token. | Use **Testar e salvar token**. Para escrever no repositório ou acionar workflows, confira as permissões correspondentes. |
| Plugins | Instala e gerencia extensões que acrescentam ferramentas ao assistente. | Abra a descrição do plugin, verifique o que ele pode acessar e instale os recursos que quer usar. |
| API local | Permite que programas no próprio aparelho consultem e controlem tarefas autorizadas. | Abra a tela **API local** e inicie o serviço quando precisar dele. Use o token no cliente local. |
| Projetos | Cadastro de workspaces, pastas e repositórios. Inclui um gerador de base para add-ons Bedrock. | Cadastre uma pasta e abra o projeto no agente, ou toque em **Criar base Bedrock**. |
| IDE | Abre e edita arquivos do projeto, com validação e backups. | Escolha o projeto e o caminho do arquivo antes de editar. |
| Termux | Executa comandos no Android e mostra a saída e o código de resultado. | Confira a instalação e a permissão. A página informa se a ponte local autenticada está disponível. |
| Servidor SSH | Conecta o Termux a um computador remoto para rodar tarefas e transferir arquivos. | Cadastre o host e o usuário, confira a impressão digital da chave do servidor e teste a conexão. |
| Rotinas agendadas | Define quando repetir ações por horário ou evento e mostra o histórico. | Abra **Rotinas agendadas**, escreva o que deve acontecer e confirme a configuração. |
| Tarefas em segundo plano | Enfileira trabalhos com progresso salvo, pausa, retomada e cancelamento. | Escolha o modo da tarefa. Trabalhos que dependem da interface aguardam o aparelho disponível. |
| Objetivos persistentes | Guarda objetivos de longo prazo e ativa o agente por agendas e eventos configurados. | Cadastre o objetivo e especifique quando reavaliá-lo. |
| Memória | Permite consultar, editar e apagar informações que o assistente registrou por escopo. | Revise por projeto ou outro escopo antes de reutilizar ou exportar os dados. |

## Escolher o comportamento da IA

Em **Modelo e diagnóstico**, o modo de execução orienta o tipo de trabalho. **Automático** escolhe conforme o pedido. **Normal** atende tarefas comuns, **Rápido** prioriza pedidos simples e **Raciocínio avançado** reserva mais espaço para análise conforme o suporte do provedor. **Programador** foca código e testes, **Programador Expert** inclui planejamento e validação mais detalhados, **Pesquisa** prioriza fontes e **Automação** organiza a execução de tarefas autorizadas. **Personalizado** segue os ajustes escolhidos.

O nível de operação define a profundidade do trabalho. **Chat** prioriza a conversa, **Agente** executa tarefas com ferramentas, **Agente Expert** prioriza investigação e verificação e **Persistente** favorece continuidade por objetivos e checkpoints. Os gatilhos e horários são definidos na área de tarefas ou objetivos.

O modo econômico limita o contexto enviado. O limite de ferramentas controla quantas definições seguem numa única requisição. A quantidade exibida na última execução corresponde ao que foi enviado ao modelo.

## Voz em português do Brasil

- **Voz convencional** alterna entre um pedido falado e uma resposta por vez.
- **Voice Live** retoma a escuta quando termina de reproduzir a resposta.
- **Agent Voice** usa as ferramentas do agente e pode falar durante a execução.
- **Assistente pessoal** orienta a conversa para compromissos, memória e acompanhamento.

A escolha automática usa a síntese local do Android. As vozes marcadas como **online** usam o serviço de voz do aparelho. A tela avisa quando falta uma voz compatível. Em caso de ruído ou pronúncia inadequada, use a mesma prévia para comparar timbres e ajustar tonalidade e velocidade.

## Quando uma integração falhar

- **GitHub:** testar o token confirma a listagem de repositórios. Se um repositório aparece, mas uma operação de escrita falha, confira a permissão daquela operação no repositório.
- **MCP:** abra **Gerenciar → Testar conexão**. A quantidade de ferramentas mostra o que o servidor disponibilizou. Se a autenticação falhar, use **Entrar pelo navegador** ou forneça um token conhecido do servidor.
- **Google:** confira a conta exibida na tela de integrações. Se tiver perdido acesso, reconecte a conta pelo navegador.
- **Termux:** verifique instalação, permissão e estado da ponte na página **Termux**. Se a ponte estiver indisponível, o modo automático pode usar a integração de comandos do Android, conforme a configuração do Termux.
