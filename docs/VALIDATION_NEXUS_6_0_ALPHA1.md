# Validação NEXUS 6.0.0-alpha1

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testFullDebugUnitTest` | **1.494 testes, 0 falhas, 0 erros, 1 skipped** |
| `testLiteDebugUnitTest` | **1.494 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintVitalFullRelease` | aprovado durante `assembleFullRelease` |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` |
| Atualização in-place no emulador API 30 | 5.8.0 (`versionCode=20`) → 6.0.0-alpha1 (`versionCode=21`), `firstInstallTime` preservado em `2026-12-03 01:46:26` |

## APKs gerados

| Arquivo | SHA-256 | Tamanho aproximado |
|---|---|---:|
| `NexusAI-6.0.0-alpha1.apk` | `27cd1565eeb8a098ca4e3fcec32b31593cd3b47fef5b54b22aad123c6b4515b9` | 6,3 MB |
| `NexusAI-6.0.0-alpha1-full.apk` | `895e8cdcadaba21092c40a9c716a7d4c23cf584e2cd8fecf133f5cfb1126d854` | 19 MB |

## Cobertura funcional desta validação

- Continuidade/hierarquia/dependências/retry/handoff do NEXUS Core por testes unitários.
- Gateway universal/capacidades e descoberta OpenRouter por MockWebServer.
- GitHub Device Flow por MockWebServer; não houve conta GitHub real nesta validação.
- Doctor/renderização/severidade por testes unitários.
- Registro universal de ferramentas, timeout central e skill auto-select por testes unitários/integração de compilação.
- Runtime universal por testes de seleção; comandos reais dependem de Termux/SSH no dispositivo.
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
