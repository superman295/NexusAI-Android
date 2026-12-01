# NEXUS AI — Integrações oficiais de provedores

Esta camada diferencia assinatura, cota gratuita e cobrança por API. Nenhuma conexão extrai cookies, reutiliza credenciais indevidamente ou contorna restrições dos provedores.

## Matriz de conexões

| Conexão | Método implementado | Escopo de uso | Ferramentas | Automação/programação | Persistente | Cobrança |
|---|---|---|---|---|---|---|
| ChatGPT conta | OAuth oficial SIWC/OpenAI, PKCE + loopback + refresh token | modelo principal e modos Chat/Programador/Expert/Agente/Persistente quando `chatgpt.tokens.use.direct` estiver concedido | sim, via Responses quando suportado | sim | sim | consome a assinatura/cota do ChatGPT, não créditos de API |
| OpenAI API | API key | todos os modos suportados pelo modelo | sim | sim | sim | cobrança de API separada da assinatura ChatGPT |
| OpenAI Codex CLI | cliente oficial `codex` executado no Termux/worker, com login interativo oficial do usuário | ferramentas/rotinas CLI, inspeção e execução autorizada | indireta, via CLI | sim | sim quando executado como job autorizado | conforme a conta/plano usado no login oficial do Codex |
| Claude API | API key Anthropic | todos os modos suportados pelo modelo | sim | sim | sim | cobrança de API Anthropic |
| Claude Code | cliente oficial `claude` no Termux/worker, login interativo oficial Anthropic | ferramentas/rotinas CLI | indireta, via CLI | sim | sim quando autorizado | conforme conta/plano Anthropic do login oficial |
| Gemini API | endpoint OpenAI-compatible do Google AI Studio com API key | todos os modos suportados pelo modelo/endpoint | sim quando o endpoint aceitar | sim | sim | API/cota do Google AI Studio, separada de assinatura de app |
| Gemini CLI | cliente oficial `gemini` no Termux/worker, login interativo oficial Google | ferramentas/rotinas CLI | indireta, via CLI | sim | sim quando autorizado | conforme cota/plano oficialmente associado ao login |
| Vertex AI | endpoint oficial OpenAI-compatible do Vertex AI + conta de serviço JSON, JWT bearer RS256 e renovação OAuth | todos os modos suportados pelo modelo/endpoint | sim quando aceito pelo endpoint | sim | sim | cobrança Google Cloud/API, separada da assinatura Gemini |
| Groq | preset OpenAI-compatible `https://api.groq.com/openai/v1/` | todos os modos suportados pelo modelo | depende do modelo/endpoint | sim | sim | API/cota Groq; limites padrão conservadores são aplicados |
| OpenRouter | preset OpenAI-compatible `https://openrouter.ai/api/v1/` | todos os modos suportados pelo modelo | depende do modelo/endpoint | sim | sim | cobrança/cota do provedor escolhido no OpenRouter |
| Endpoints personalizados | OpenAI-compatible HTTPS ou localhost HTTP | todos os modos conforme capacidades do servidor | depende do servidor | sim | sim | conforme servidor; nunca assumido como gratuito |
| Modelos locais | Ollama/LM Studio/compatíveis locais | todos os modos conforme capacidades reais do modelo local | depende do servidor/modelo | sim | sim | sem cobrança remota, mas consome recursos do aparelho |

## Login ChatGPT corrigido

O fluxo continua usando o mecanismo autorizado de Sign in with ChatGPT: PKCE S256, `state`, nonce, redirect loopback IPv4 `127.0.0.1`, troca de código no endpoint OAuth da OpenAI, validação de ID token/JWKS e refresh tokens com rotação protegida por mutex.

Correção principal: depois que o callback loopback já foi recebido, a troca do código pelo token agora espera o aplicativo voltar ao primeiro plano. Isso evita que restrições de rede em segundo plano do Android/One UI transformem uma operação de rede válida em um falso “Erro de rede” genérico. O código de autorização não é salvo nem reutilizado; se a espera expirar, o login falha de forma explícita e deve ser reiniciado.

### Diagnóstico sem segredos

As falhas agora identificam etapa e causa técnica sem exibir tokens, códigos de autorização ou credenciais:

- etapa: loopback bind/espera/callback, retorno ao primeiro plano, token request/refresh, JWKS/discovery ou API;
- tipo: DNS, timeout, TLS handshake, TLS, conexão, rota, socket ou I/O;
- HTTP: status e código de erro do provedor quando presente;
- endpoint: somente host, nunca parâmetros ou tokens.

A tela de conexão ChatGPT também inclui **Diagnosticar conexão ChatGPT**, que testa discovery de autenticação e alcançabilidade da API sem autenticação. HTTP 401/403 na API é considerado evidência de alcance de rede, porque o endpoint respondeu.

## CLI oficial em Termux/worker

O módulo `official_cli_*` implementa catálogo, guia, verificação de binário/versão e execução confirmada pelo usuário para:

- `codex` (`@openai/codex`);
- `claude` (`@anthropic-ai/claude-code`);
- `gemini` (`@google/gemini-cli`).

A instalação exige aprovação explícita. O login é sempre interativo no cliente oficial; o NEXUS não lê cookies nem copia credenciais. Ferramentas de CLI são indiretas: o agente pode instalar, verificar, executar comandos autorizados e acompanhar logs pelo Termux/jobs ou workers, mas a API de chat principal não usa a sessão privada do CLI.

## Vertex AI

Configuração:

1. Crie ou escolha um projeto Google Cloud.
2. Ative a Vertex AI API e configure cobrança conscientemente.
3. Crie uma conta de serviço com apenas as permissões necessárias.
4. Baixe o JSON e cole em **Conexões → Vertex AI**.
5. Informe projeto e região, por exemplo `us-central1`.
6. Use **Testar token** para validar a troca JWT bearer/OAuth.

O endpoint usado é o formato oficial OpenAI-compatible regional:

`https://LOCATION-aiplatform.googleapis.com/v1beta1/projects/PROJECT/locations/LOCATION/endpoints/openapi/`

O JSON da conta de serviço é armazenado criptografado. O access token é curto, cacheado criptografado e renovado por JWT bearer; ele nunca é exibido. O botão de teste valida somente autenticação/renovação. Uma chamada real de modelo ainda depende de modelo habilitado, região, permissões e cotas do projeto.

## Compatibilidade nos modos

A camada `ModelCapabilityAdapter` aplica perfis conservadores de ferramentas, streaming, raciocínio, contexto e web search. Normal, Programador, Programador Expert, Pesquisa, Automação, Agente e Persistente usam a mesma conexão configurada, mas cada provedor pode restringir ferramentas ou capacidades. O aplicativo não troca automaticamente para um serviço pago: fallback entre provedores é opt-in.

## Validação realizada neste ambiente

- Testes unitários reais do loopback, callback, sanitização de erro, classificação DNS/timeout/TLS, connectivity probe com HTTP real local e espera de foreground antes da troca do código.
- Testes unitários da construção do endpoint Vertex AI, validação de conta de serviço e cache redigido de token.
- Testes unitários do catálogo/execução segura de Codex, Claude Code e Gemini CLI.
- Compilação Kotlin principal e de testes.

## Validação que depende do aparelho/credenciais do usuário

Não havia credenciais de OpenAI, Anthropic, Google, Groq, OpenRouter ou Vertex neste ambiente. Portanto chamadas autenticadas reais, streaming real, renovação real com servidores externos e CLIs logados precisam ser validados no Galaxy A54/Termux com as contas do usuário. O APK não deve declarar essas chamadas como já verificadas end-to-end.
