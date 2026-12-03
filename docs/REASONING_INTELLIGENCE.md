# NEXUS AI — Gerenciamento real de raciocínio e inteligência operacional

Este documento registra a auditoria e o comportamento implementado na versão 5.1.0.

## Princípio central

`Adaptativo` é uma decisão local do NEXUS, não um parâmetro inventado de provedor. Quando o usuário escolhe `Adaptativo`, o app calcula localmente uma meta a partir do modo de inteligência, nível operacional e complexidade textual da tarefa, sem chamada extra ao modelo e sem custo de tokens. A meta é então convertida em um nível concreto suportado pelo modelo antes da requisição.

Níveis universais internos: `none`, `minimal`, `low`, `medium`, `high`, `xhigh`, `max` e `adaptive`. Somente os seis primeiros podem ser enviados a provedores; `adaptive` nunca é serializado como esforço.

## Auditoria das conexões e parâmetros reais

| Conexão NEXUS | Transporte implementado | Comportamento quando não suportado |
|---|---|---|
| OpenAI API / conta ChatGPT | `reasoning.effort` na Responses API | o campo é omitido para modelos não configuráveis; valores rejeitados são reduzidos para um nível real inferior e a sessão aprende a rejeição |
| Claude API / conta Claude | `output_config.effort` com `thinking` adaptativo quando aceito | esforço ou thinking rejeitado é removido e aprendido para a sessão |
| Gemini API | `reasoning_effort` no endpoint OpenAI-compatible | campo omitido quando o modelo é desconhecido/não configurável; rejeição de valor reduz o nível |
| Google Cloud / Vertex AI | `reasoning_effort` no endpoint regional OpenAI-compatible | igual ao Gemini; o endpoint/modelo decide a validade final |
| xAI Grok | `reasoning_effort` em Chat Completions | valores inválidos reduzem; modelo sem suporte conhecido não mostra opções |
| Groq | endpoint `AuthMode.COMPATIBLE` detectado por `api.groq.com`, com `reasoning_effort` | perfil conservador por família de modelo; rejeição 400 real é aprendida |
| OpenRouter | endpoint `AuthMode.COMPATIBLE` detectado por `openrouter.ai`, com `reasoning_effort` | perfil conservador; OpenRouter/upstream pode rejeitar e o cliente reduz/omite conforme o erro |
| Endpoint personalizado/local | `reasoning_effort` somente para modelos explicitamente reconhecidos como reasoning/thinking | modelos desconhecidos são tratados como não configuráveis, sem fingir suporte |

## Catálogo por provedor/modelo

O catálogo `ReasoningIntelligence` é conservador e modelo-dependente. Exemplos:

- OpenAI frontier (`gpt-6.1-terra`, `gpt-6.2-*`): `low`, `medium`, `high`, `xhigh`, `max`.
- OpenAI modelos reasoning mais antigos/desconhecidos: `low`, `medium`, `high`.
- Claude 5/Fable/Mythos: `low`, `medium`, `high`, `xhigh`, `max`.
- Grok 4.6/4.7: `low`, `medium`, `high`, `xhigh`; sem `max` e sem `none`.
- Grok 4.3: `none`, `low`, `medium`, `high`.
- Gemini 4 Neon/Hydrogen: `low`, `medium`, `high`, `xhigh`.
- Gemini 3/2.5 conforme família: perfis reduzidos; Gemini 3/4 não finge desativar thinking quando a documentação não permite.
- Groq `gpt-oss`: `low`, `medium`, `high`; Qwen 3.8: `none`, `low`, `medium`, `high`.
- OpenRouter: níveis conservadores conforme o upstream reconhecido.
- Local/compatível desconhecido: nenhum nível configurável.

Como provedores podem alterar suporte sem aviso, o catálogo não é tratado como verdade absoluta: erros 400 reais que mencionam o valor de esforço são aprendidos durante a sessão. O cliente tenta um nível inferior real em vez de apenas trocar o texto do prompt.

## Integração com modos e operação persistente

- `Adaptativo` usa o esforço recomendado pelos modos Normal/Programador/Expert/Pesquisa/Automação como base.
- `Agente Expert` eleva a meta localmente para tarefas complexas; `Agente Persistente` mantém pelo menos uma base operacional adequada.
- Textos com sinais de depuração, arquitetura, ARM64, NDK, CMake, Minecraft Bedrock, LeviLauncher/Preloader ou integração complexa aumentam um degrau.
- Perguntas conversacionais curtas em modo Chat podem reduzir um degrau.
- Escolha explícita do usuário permanece por provedor+modelo e não é substituída silenciosamente pelo modo.

## Interface

O seletor de modelo mostra apenas as opções aplicáveis ao provedor/modelo atual. Exemplos:

- ChatGPT/OpenAI frontier: Adaptativo + Low/Medium/High/Extra high/Max.
- Grok 4.7: Adaptativo + Low/Medium/High/Extra high.
- modelo local desconhecido: nenhuma opção; a interface informa claramente que o provedor não expõe controle e que nenhum parâmetro será enviado.

A escolha é persistida por provedor+modelo, não como valor global único que contaminaria outros modelos.

## Ferramentas internas do agente

O agente único recebe ferramentas reais:

- `reasoning_status`: provedor, modelo, níveis suportados, seleção atual, parâmetro usado e diagnóstico da última requisição.
- `reasoning_set_effort`: altera somente `adaptive` ou nível explicitamente suportado. `high`, `xhigh` e `max` exigem confirmação do usuário por potencial custo/latência.

O prompt operacional informa ao próprio modelo qual nível foi selecionado, qual valor real foi enviado e quais níveis são suportados, além de proibir declarar um nível que não foi enviado.

## Painel de diagnóstico

A Central NEXUS → Comece aqui → Status mostra:

- modelo solicitado;
- modelo retornado pelo provedor quando informado;
- esforço solicitado;
- esforço realmente presente na requisição bem-sucedida;
- suporte/níveis do provedor;
- tokens de entrada/saída/cache;
- latência acumulada;
- estado final e erro sanitizado.

Se o cliente precisar reduzir um valor rejeitado, o painel usa o valor real da requisição bem-sucedida, não apenas a escolha inicial.

## Otimização de tokens e prevenção de rate limit

O `TokenBudgetManager` continua centralizando limites ITPM/TPM/RPM/RPD, compactação de contexto, descarte de raciocínio antigo e controle da janela de contexto. Na 5.1.0 a reserva local de saída passou a depender do esforço realmente preparado para a requisição: níveis altos reservam mais espaço para tokens de raciocínio/saída, reduzindo ultrapassagem de TPM e erros 429. Fallback entre provedores agora resolve o esforço separadamente para o modelo de fallback em vez de reutilizar cegamente o valor do provedor principal.

## Benchmark de raciocínio

`reasoning_benchmark` executa comparação real mediante confirmação explícita, porque pode consumir tokens pagos. Tarefas incluídas:

1. programação JavaScript;
2. programação C++17;
3. resolução de problema multi-etapa;
4. projeto de mod Minecraft Bedrock com LeviLauncher/Preloader SDK Android ARM64.

O benchmark mede latência, tokens e validação estática da resposta. Ele não afirma compilar/executar o código gerado. Para validação completa de compilação ARM64/LeviLauncher, o resultado deve ser usado junto das ferramentas reais de Termux/NDK e do dispositivo físico.

## Limitações honestas

- Esta implementação foi validada em mocks de protocolo e testes unitários; o ambiente de desenvolvimento não possui chaves OpenAI/Claude/Gemini/Groq/OpenRouter/Vertex nem uma conta ChatGPT autenticada.
- Sem credenciais reais, não é possível medir aqui latência/qualidade reais de provedores externos. O benchmark real está implementado no app e exige confirmação porque consome cota/custo.
- Groq/OpenRouter são usados pela conexão de endpoint personalizado; a detecção depende da URL configurada.
- Provedores podem alterar capacidades. Quando isso acontece, a rejeição real do provedor prevalece sobre o catálogo interno.
- `adaptive` nunca é enviado literalmente; ele sempre vira um nível concreto suportado antes da chamada.
