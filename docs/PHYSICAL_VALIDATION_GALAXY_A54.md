# Checklist de validação física — Samsung Galaxy A54

Este checklist cobre as validações que não podem ser comprovadas no emulador x86_64 nem sem credenciais reais. Ele existe para reduzir trabalho manual e registrar evidências objetivas antes de declarar a versão estável 6.0.

## Antes de começar

1. Instale a APK lite mais recente como atualização, sem desinstalar a versão anterior.
2. Abra o aplicativo e confirme em **Configurações/Sobre** ou na tela inicial que a versão exibida é a versão testada.
3. Ative português brasileiro se ainda não estiver ativo.
4. Não cole chaves privadas em chats públicos nem em capturas de tela. Se algo falhar, copie somente o erro sanitizado.

## Checklist obrigatório para candidato estável

| Área | Passo | Evidência esperada |
|---|---|---|
| Atualização | Atualizar uma instalação anterior sem apagar dados | projetos/configurações continuam presentes |
| Interface | Abrir Central, Projetos e Painel de trabalho | textos principais compreensíveis em português; sem crash |
| Provedor de IA | Configurar uma chave oficial de pelo menos um provedor | validação informa modelos/capacidades reais ou erro compreensível |
| Chat simples | Pedir uma resposta curta | resposta real do provedor configurado |
| Troca de modelo | Iniciar uma tarefa, trocar de modelo/provedor e continuar | objetivo, plano e contexto relevante não são perdidos |
| NEXUS Doctor | Executar diagnóstico completo | cada item informa funcionando/indisponível/motivo em linguagem clara |
| GitHub | Conectar por fluxo oficial disponível ou token oficial | erro 401/escopo explicado; sucesso lista repositórios autorizados |
| Projeto real | Importar um projeto pequeno próprio | análise identifica tipo/linguagens sem inventar capacidades |
| NEXUS Code | Executar análise, status/diff e teste/compilação de projeto real | comandos mostrados antes quando exigido; saída real com exit code |
| Termux | Conceder permissões necessárias e executar comando simples autorizado | comando real executa e saída é exibida |
| MCP | Configurar um servidor MCP autorizado | ferramentas são descobertas ou a limitação é informada |
| SSH | Conectar a um servidor próprio autorizado | comando simples retorna saída real |
| Docker remoto | Executar ciclo mínimo autorizado (`status` ou `run` de imagem leve) | resultado real ou diagnóstico claro de dependência ausente |
| Persistência | Criar projeto/tarefa, fechar e reabrir o app | estado é recuperado sem duplicar projeto |
| Interrupção | Interromper o app durante tarefa compatível e reabrir | tarefa aparece como recuperável/falha honesta, nunca como sucesso falso |
| Cancelamento | Cancelar uma execução manual longa | processo é interrompido ou a limitação é reportada |
| Desempenho | Usar chat/projetos por alguns minutos | sem aquecimento extremo, travamento ou consumo anormal observável |
| Falhas | Testar chave inválida e endpoint inexistente | mensagens compreensíveis, sem vazar segredo |
| Segurança | Revogar/remover credencial de teste | aplicativo não continua usando a credencial removida |

## Registro de resultado

Para cada item, registrar:

- passou / falhou / não testado;
- versão exata do aplicativo;
- modelo do dispositivo e versão do Android;
- mensagem de erro sanitizada;
- se o problema é bloqueante ou limitação conhecida.

## Critério de versão estável

A versão estável 6.0 não deve ser declarada somente porque o emulador passou. Ela exige no mínimo:

1. atualização física sem perda de dados;
2. um provedor real funcionando;
3. GitHub ou uma integração principal real validada;
4. projeto real analisado/testado;
5. recuperação/persistência observadas;
6. nenhuma regressão crítica conhecida.

Se algum item depender de serviço pago, permissão indisponível ou hardware diferente, isso deve ficar documentado como limitação real, não como recurso concluído.
