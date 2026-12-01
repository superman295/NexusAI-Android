# NEXUS AI 4.1.0 — validação de autenticação e integrações

## Implementação entregue

Compatibilidade com o OpenPhoneUse original: os arquivos de autenticação atuais foram comparados com o upstream mais recente disponível (`joungminsung/OpenPhoneUse`, commit `54a3ef0`). Não há divergência simples de implementação que explique o erro; a correção foi feita no ciclo de vida/rede da troca de token, mantendo PKCE/state/loopback compatíveis.

1. Correção do login por conta ChatGPT:
   - o callback loopback continua validando path, `state`, PKCE e nonce;
   - a troca authorization-code → token agora aguarda o retorno do app ao primeiro plano;
   - falhas passam a informar etapa, tipo de exceção, host, status HTTP e código do provedor quando disponíveis;
   - tokens, códigos e verificadores são redigidos/sanitizados e nunca incluídos nas mensagens.
2. Diagnóstico de conexão ChatGPT:
   - probe real sem credenciais do discovery OpenID;
   - probe real sem credenciais da API OpenAI, aceitando 401/403 como evidência de alcançabilidade;
   - classificação DNS, timeout, TLS, conexão, rota, socket e I/O.
3. Integrações ampliadas:
   - catálogo operacional de Codex CLI, Claude Code e Gemini CLI oficiais;
   - execução somente após confirmação, via Termux/jobs/worker autorizado;
   - Vertex AI com endpoint oficial OpenAI-compatible, service-account JSON criptografado, JWT bearer RS256, cache criptografado e renovação OAuth;
   - presets existentes Groq/OpenRouter/Ollama/LM Studio/endpoints personalizados preservados.
4. Documentação de matriz de capacidades e cobrança em `docs/PROVIDER_INTEGRATIONS.md`.

## Evidência automatizada

A validação final desta árvore está registrada na saída de build/teste do release:

- testes unitários: **1374 testes, 0 falhas, 0 erros, 1 skipped**;
- `compileDebugKotlin` e `compileDebugUnitTestKotlin`: aprovados durante o desenvolvimento;
- o teste `tokenExchangeWaitsForForegroundAfterLoopbackCallback` comprova que nenhuma requisição de token é feita antes da liberação simulada do primeiro plano;
- os testes de loopback cobrem timeout, porta ocupada, erro OAuth sanitizado e callback;
- os testes de diagnóstico cobrem DNS, timeout, handshake TLS, probes HTTP/JSON e redaction de bearer/token/code;
- os testes Vertex cobrem endpoint regional, parsing da conta de serviço, erro de JSON inválido e cache que não imprime token;
- os testes do módulo CLI cobrem catálogo, binários e necessidade de confirmação.

## Validação real possível sem credenciais externas

- Discovery/auth/API da OpenAI pode ser verificado sem login pelo botão de diagnóstico.
- Vertex “Testar token” só funciona com uma conta de serviço real criada pelo usuário.
- Não foram usadas credenciais artificiais ou contornos.

## Limitações honestas restantes

- Não havia API keys/contas de OpenAI, Anthropic, Google, Groq, OpenRouter ou Vertex no ambiente de desenvolvimento; chamadas autenticadas reais e streaming desses provedores ainda precisam ser validados no Galaxy A54/Termux com credenciais do usuário.
- Codex/Claude Code/Gemini CLI exigem instalação e login interativo oficial no Termux/worker. O aplicativo não usa cookies nem copia sessões privadas desses CLIs.
- O problema observado no aparelho é tratado por uma correção estrutural de ciclo de vida/rede, mas a confirmação end-to-end exige teste físico com a conta ChatGPT do usuário.
- Vertex AI usa cobrança Google Cloud separada; a criação de projeto, cobrança, IAM e ativação da API são responsabilidade do usuário.
