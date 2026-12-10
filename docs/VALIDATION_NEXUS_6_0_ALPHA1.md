# Validação NEXUS 6.0.0-alpha1

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.498 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.498 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintVitalFullRelease` | aprovado durante `assembleFullRelease` |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` |
| Atualização in-place no emulador API 30 | 5.8.0 (`versionCode=20`) → 6.0.0-alpha1 (`versionCode=21`) → build final revisada da alpha1, `firstInstallTime` preservado em `2026-12-03 01:46:26` e `lastUpdateTime` atualizado em `2026-12-09 03:55:24` |

## APKs gerados

| Arquivo | SHA-256 | Tamanho aproximado |
|---|---|---:|
| `NexusAI-6.0.0-alpha1.apk` | `b20d30181857f61afc6e32bd68e3d70f5cd9218a65f3dd815d4f49b5793f5f2e` | 6,3 MB |
| `NexusAI-6.0.0-alpha1-full.apk` | `6d3c6d84a6a19547eaaf02855ee1202df749b56afc2d540d705e0785613ae41d` | 19 MB |

## Cobertura funcional desta validação

- Continuidade/hierarquia/dependências/retry/handoff do NEXUS Core por testes unitários.
- Gateway universal/capacidades e descoberta OpenRouter por MockWebServer.
- GitHub Device Flow por MockWebServer; não houve conta GitHub real nesta validação.
- Doctor/renderização/severidade por testes unitários.
- Registro universal de ferramentas, timeout central seletivo e skill auto-select por testes unitários/integração de compilação.
- Runtime universal por testes de seleção; cancelamento da ponte HTTP Termux validado por MockWebServer; comandos reais dependem de Termux/SSH no dispositivo.
- Troca dinâmica de provedor por teste unitário; validação live depende de múltiplos provedores configurados.
- Bridge desktop somente protocolo HMAC testado; não existe desktop fictício.

## Não validado por limitação de ambiente/credenciais

- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre duas contas/provedores reais durante uma tarefa no Galaxy A54.
- Termux real, MCP real, SSH real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Creative Studio/social/APIs com custo ou cotas reais.

## Interpretação

A alpha é instalável e atualiza a 5.8.0 sem desinstalar no emulador. Ela valida a infraestrutura implementada, mas **não** é a certificação final da plataforma universal inteira: os cenários que exigem contas, provedores, Termux/SSH reais ou o Galaxy A54 físico continuam pendentes de validação do usuário.
