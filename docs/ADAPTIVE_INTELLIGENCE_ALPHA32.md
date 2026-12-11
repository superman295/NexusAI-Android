# NEXUS Adaptive Intelligence — alpha32

Data: 2026-12-10/11 UTC  
Escopo: fechamento de lacunas locais da alpha31 sem depender de credenciais pagas, provedor real ou dispositivo físico ARM64.

## 1. Delta implementado sobre a alpha31

### Ciclo real de avaliação e teste

`AdaptiveEvolutionEngine` agora usa operacionalmente os estados `IN_EVALUATION` e `IN_TEST`:

- `startEvaluation`: move proposta/aprovada/suspensa não ativa para avaliação sem ativá-la.
- `completeEvaluation`: avaliação aprovada avança para teste controlado; avaliação reprovada rejeita a melhoria.
- `startTest`: move melhoria não ativa para teste controlado.
- `completeTest`: registra veredito objetivo/manual em metadados; teste reprovado suspende. Teste aprovado **não substitui aprovação explícita** quando `requiresApproval=true`.
- O Evolution Center e a ferramenta `adaptive_evolution_decide` expõem ações de avaliar/testar/registrar resultado sem conceder permissões novas.

### Ativação gradual real por modo de aprendizado

Uma versão pode ser ativada com `rollout_scope=adaptive_deep`:

- ela entra no harness somente quando a tarefa/conversa está em modo `ADAPTIVE` ou `DEEP`;
- modo `ECONOMY` não recebe essa orientação;
- `promoteGradualRollout` amplia explicitamente para `global` depois de validação/aceite;
- ativação normal continua disponível para casos aprovados sem estágio gradual.

Isso é uma exposição gradual local e mensurável, não uma simulação de percentual fictício de usuários.

### Histórico e comparação de versões

- Snapshots persistidos passam a aparecer no Evolution Center.
- `diffWithParent` compara a versão atual com a versão anterior real por linhas adicionadas/removidas/comuns e mostra amostras limitadas.
- O diff não infere melhoria semântica nem declara superioridade sem evidência medida.

### Comandos naturais determinísticos no chat

`AdaptiveCommandInterpreter` intercepta comandos de gerenciamento adaptativo antes de exigir provedor. Isso permite controlar a memória/evolução mesmo sem credenciais configuradas:

- `Mostre o que você aprendeu esta semana.`
- `Aprenda com os erros dessa tarefa.`
- `Não utilize novamente essa estratégia.`
- `Compare sua estratégia atual com as anteriores.`
- `Crie uma skill para repetir esse procedimento.`
- `Execute essa tarefa no modo evolução profunda.`
- `Analise como você poderia realizar isso melhor.`

Comandos que alteram memória/estado exigem formas imperativas estreitas para reduzir ativação acidental. Essas respostas locais não são contabilizadas como execuções adaptativas de modelo nem consomem provedor.

## 2. Integração e segurança preservadas

- O aprendizado adaptativo continua não privilegiado e não altera política de segurança, permissões nem controles de aprovação.
- Ativação executável continua passando por `EvolutionActivationController`, validação/materialização e aprovação.
- Evolução profunda ativada por comando é uma decisão explícita do usuário; probes pagos ainda dependem de confirmação e orçamento.
- O modo econômico continua padrão.
- Nenhum provedor externo é chamado pelos comandos determinísticos.

## 3. Cobertura automatizada adicionada

Os testes adaptativos passaram de 31 para 36 casos, cobrindo também:

1. transição persistida proposta → avaliação → teste → aprovação separada;
2. reprovação/suspensão no ciclo de avaliação/teste;
3. ativação gradual invisível no modo econômico e visível em adaptativo/profundo;
4. promoção explícita de rollout gradual para todos os modos;
5. diff real de versão por linhas;
6. comandos PT-BR sem provedor para aprender com erro, mostrar aprendizado, rejeitar estratégia e ativar evolução profunda por conversa;
7. proposta manual de skill a partir de execução medida e comparação de estratégia por comando.

## 4. Limitações que continuam reais

- Comandos determinísticos cobrem gerenciamento adaptativo; eles não substituem compreensão livre de linguagem natural por um modelo real.
- Propose–Probe–Compose com custo real, troca de provedor/modelo e influência positiva espontânea em respostas de LLM continuam sem prova sem credenciais.
- Ativação gradual é por modos locais de aprendizado, não rollout percentual multiusuário.
- Testes controlados registrados manualmente no Evolution Center são evidência de governança, não prova automática de qualidade semântica.
- Validação física Galaxy A54/ARM64, bateria, memória e uso prolongado continuam pendentes.
