# Subagentes supervisionados headless

## Arquitetura implementada no NEXUS 5.3.0

O NEXUS agora suporta subagentes operacionais limitados sem substituir o agente principal:

1. **Agente principal continua responsável** por planejar, decidir, falar com o usuário, usar ferramentas sensíveis e finalizar tarefas.
2. **Até 2 subagentes executam em paralelo**; fila adicional limitada evita consumo descontrolado.
3. **Reutilizam automaticamente a conexão atual**: API key, endpoint compatível ou conta ChatGPT conectada no app. Não exigem nova configuração nem expõem tokens.
4. **São headless e supervisionados**: servem para pesquisa, análise, comparação, revisão, planejamento e geração de relatórios, com ferramentas somente leitura limitadas.
5. **Não controlam a tela nem executam efeitos externos**; relatórios são evidências que o agente principal precisa verificar e reconciliar.
6. **Compartilham a mesma cota** e passam pelo mesmo cliente/orçamento de taxa da execução atual.
7. **São visíveis e canceláveis** na Central NEXUS, com status, papel, tokens e erro.

Ferramentas internas:

| Ferramenta | Função |
|---|---|
| `subagent_start` | inicia subagente headless com papel e tarefa autocontida |
| `subagent_list` | lista status, tokens e erros |
| `subagent_result` | lê relatório/status de um subagente |
| `subagent_cancel` | cancela subagente em fila ou execução |

## Segurança e limites

- O início de um subagente passa pela confirmação de consumo de tokens/cota conforme a política de confirmação do usuário.
- Subagentes não controlam o aparelho e não acessam segredos. Eles podem usar somente um conjunto limitado de ferramentas headless de leitura/diagnóstico: arquivos, memória técnica, self-awareness e índice de código.
- Eles podem usar apenas capacidades hospedadas já presentes no cliente/modelo (por exemplo pesquisa web hospedada quando a conexão atual a oferece).
- O agente principal não deve tratar relatório como verdade final: precisa comparar com critérios, fontes e revisão.
- O uso simultâneo consome a mesma cota e pode chegar mais rápido ao limite do provedor; por isso o paralelismo é limitado a 2.

## ChatGPT por assinatura

A conexão ChatGPT existente usa o fluxo oficial de login e a Responses API no plano da conta. Como os subagentes recebem o mesmo `ModelClient` autenticado da execução principal, eles podem usar essa conexão sem login adicional. Isso não contorna limites: erros de elegibilidade, capacidade ou cota da OpenAI continuam aplicáveis e a cota é compartilhada.

## Limitações honestas

- Subagentes são trabalhadores de análise/relatório com ferramentas somente leitura; não são agentes livres com ferramentas de escrita, shell ou sistema.
- Eles não executam em paralelo controle visual da mesma tela; isso evita conflitos de toque/estado.
- Se o processo do app for encerrado, registros em execução não são retomados automaticamente nesta versão.
- A validação com conta ChatGPT real depende do Galaxy A54 e da conta/workspace do usuário.
