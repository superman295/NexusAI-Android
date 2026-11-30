# Relatório de Testes e Limitações Reais — OpenPhoneUse Advanced 3.1

## Validação 3.1.3 — entrega final desta rodada (2026-11-30)

| Verificação | Resultado |
|---|---:|
| `:app:testDebugUnitTest` | **1.676 testes, 0 falhas, 0 erros, 1 skipped** |
| `:app:lintDebug` / `:app:lintRelease` / `:app:assembleRelease` | **Aprovados** |
| SHA-256 do APK final | `582345c9d774a211e8dcaa569f58fe6f925a858fa8ea317cb572e4a52d0254ee` |
| Certificado V2 | `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` preservado |

Inclui correções de interface/economia/background e todos os achados de segurança/robustez da revisão. Limitações: sem validação física no Galaxy A54/provedores reais; WorkManager/segundo plano seguem restrições Android/One UI e não garantem horário exato.

## Validação 3.1.2 — entrega final desta rodada (2026-11-30)

| Verificação | Resultado |
|---|---:|
| `:app:testDebugUnitTest` | **1.676 testes, 0 falhas, 0 erros, 1 skipped** |
| `:app:lintDebug` / `:app:lintRelease` / `:app:assembleRelease` | **Aprovados** |
| SHA-256 do APK final | `20de68728016ae2f2aa9b42358bc0bef1239f72ffccc215e3bd7398b4120e14b` |
| Certificado V2 | `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` preservado |

Inclui as correções 3.1.1 e 3.1.2; as tags anteriores desta rodada são substituídas por esta entrega. Limitações remanescentes: sem validação física no Galaxy A54/provedores reais; WorkManager e segundo plano seguem restrições do Android/One UI e não garantem horário exato.

## Validação 3.1.1 — correções finais de segurança e fila (2026-11-30)

| Verificação | Resultado |
|---|---:|
| `:app:testDebugUnitTest` | **1.676 testes, 0 falhas, 0 erros, 1 skipped** |
| `:app:lintDebug` / `:app:lintRelease` | **Aprovado** |
| `:app:assembleRelease` assinado | **Aprovado** |
| SHA-256 do APK final | `77f9da8129b4b023f2f2bc244cf878ddd31cc6203eeef4cfde5f9b510941774e` |
| Certificado V2 | `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` preservado |

Novas coberturas de regressão: pinning de somente a host key SSH aprovada, neutralização de fórmulas CSV, wake de tarefas atrasadas, preservação do pedido atual ao omitir imagem e erro rápido para TPM impossível. A versão 3.1.1 substitui a 3.1.0 antes da entrega ao usuário.

Limitações remanescentes: sem validação física no Galaxy A54, sem provedor real/Groq nesta etapa; WorkManager não garante horário exato sob políticas de bateria do Android/One UI.

## Validação 3.1.0 — interface estilo ChatGPT, economia e segundo plano (2026-11-30)

| Verificação | Resultado | Evidência |
|---|---:|---|
| `:app:testDebugUnitTest` | **1.674 testes, 0 falhas, 0 erros, 1 skipped** | `app/build/test-results/testDebugUnitTest` |
| `:app:lintDebug` | **Aprovado** | `app/build/reports/lint-results-debug.html` |
| `:app:lintRelease` | **Aprovado** | `app/build/reports/lint-results-release.html` |
| `:app:assembleRelease` assinado | **Aprovado** | `dist/OpenPhoneUse-Advanced-v3.1.0-release.apk` |
| SHA-256 do APK final | `ade2951dd22439211d2780fd09bf0dfc1aba50c679ed2026fefde50c0a777b74` | `dist/OpenPhoneUse.apk.sha256` |
| Assinatura V2 | Certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` preservado | `apksigner verify --print-certs` |
| Interface redesenhada | **Compilada e verificada visualmente em emulador Android durante desenvolvimento** | screenshots locais `/tmp/opua-home.png`, `/tmp/opua-drawer.png`, `/tmp/opua-dark.png` (revisão visual pré-entrega) |

Cobertura funcional relevante: conversas simples compactam histórico/instruções/verbosidade; modo econômico reduz orçamento de histórico/imagens; boot receiver reagenda recuperação WorkManager da fila autônoma; notificações de segundo plano traduzidas; busca de conversas e novo menu lateral compilados.

Limitações: screenshots de pré-entrega foram capturados antes da microcorreção que oculta o título “Hoje” vazio; não houve validação física no Galaxy A54, nem teste com API real/conta Groq nesta etapa; recuperação pós-boot depende do Android permitir receivers/WorkManager no aparelho e da política de bateria do fabricante.


## 1. Testes Automatizados Executados (Ambiente CI / VM Linux)

| Categoria | Comando / Suite | Resultado | Observações |
| --- | --- | --- | --- |
| Testes unitários Kotlin (upstream + novas fases) | `./gradlew testDebugUnitTest --console=plain` | **1.647 executados, 0 falhas, 0 erros, 1 skipped** na validação final 2.0.0 | Inclui `TermuxBridgeTest`, `AdvancedFileToolsTest`, `McpLegacySseTest`, `ConnectorsTest`, `ProjectWorkspaceTest`, `GitHubClientTest`, `BackgroundTaskStoreTest`, `MultiAgentAndMemoryTest`, `SecurityTest` e todos os testes originais (incluindo `ToolSpecsPinTest`). |
| Servidor MCP Termux (Python 3) | `python3 -m unittest discover -s termux-mcp-server -v` | **3 executados, 0 falhas** | Valida recusa de bind não-loopback (`0.0.0.0`), auth Bearer 401/200, `/health`, `/exec`, MCP Streamable HTTP (`initialize`, `tools/list`, `tools/call`). |
| Compilação Debug APK | `./gradlew assembleDebug` | **PASSOU** (`app-debug.apk`, 34 MB) | Compilação limpa com `compileSdk=37`, `targetSdk=36`, `minSdk=30`. |
| Compilação Release APK (R8 + ProGuard + Lint Vital + Assinatura) | `./gradlew assembleRelease` + `apksigner verify` | **PASSOU** (`app-release.apk`, 6.2 MB) | Assinado com certificado RSA 2048-bit fora do repositório; verificado com `apksigner verify`. |

## 2. Testes que Exigem Emulador ou Dispositivo Físico (Samsung Galaxy A54 ARM64 / Android 17)
Os itens abaixo **não podem ser executados em VM headless sem dispositivo Android físico** e devem ser validados diretamente no Galaxy A54:
1. Instalação real do APK (`com.phoneuse.advanced`) coexistindo ao lado do `com.phoneuse` v0.0.8.
2. Concessão de `AccessibilityService` e execução visual na tela do Android 17.
3. Execução do `termux-mcp-server/install.sh` e `termux-mcp` dentro do app Termux real + permissão `com.termux.permission.RUN_COMMAND`.
4. Comportamento de `AutonomousTaskService` (Foreground Service `dataSync`) sob Doze Mode / otimização de bateria da One UI Samsung com a tela desligada.
5. Autenticação real com provedores de IA (OpenAI / Anthropic / Gemini / OpenRouter) e PAT real do GitHub no aparelho.

## 3. Lista Honesta de Limitações Reais
- **Controle visual com tela bloqueada**: o Android não permite interação confiável via `AccessibilityService` com o aparelho bloqueado. Tarefas `UI_DEPENDENT` pausam automaticamente para `WAITING_SCREEN_UNLOCK`; apenas tarefas `HEADLESS` (Termux, MCP, GitHub, arquivos, código) continuam com a tela desligada.
- **MCP STDIO direto entre apps**: devido ao isolamento SELinux do Android, um app não pode iniciar binários arbitrários dentro do sandbox do Termux via STDIO puro. A solução funcional implementada é o `termux-mcp-server` autenticado em `127.0.0.1` via Streamable HTTP / SSE legado.
- **Storage Access Framework (SAF)**: o app utiliza `MANAGE_EXTERNAL_STORAGE` (já declarado no upstream) e diretórios autorizados em `AdvancedFileTools`; fluxos gráficos adicionais de picker SAF por pasta específica podem ser expandidos em versões futuras.
- **Chave de assinatura Release**: a chave usada para gerar o APK da release v1.0.0 foi mantida fora do repositório por segurança. Para atualizações futuras com a mesma assinatura via GitHub Actions, configure os secrets `RELEASE_STORE_B64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` e `RELEASE_KEY_PASSWORD` no repositório.

## 4. Validação adicional da versão 2.0
Foram adicionados e executados testes unitários para automação avançada, webhooks persistentes, agentes dinâmicos, fallback/benchmark de modelos, navegador JavaScript, índice de código, scanner de segurança, OCR, plugins, documentos, SSH e Minecraft Native. Resultado final: `testDebugUnitTest` aprovado (1.647 testes), `lintDebug` aprovado e `assembleRelease` assinado aprovado. SHA-256 do APK final: `b7a166fafc9059771368fb46d4b74dfdb510667985597474c6112a25b69b2b38`.


## 5. Validação da correção 2.0.1

Resultado local final: **1.656 testes executados, 0 falhas, 0 erros, 1 skipped**; `lintDebug` aprovado e `assembleRelease` assinado aprovado. Foram adicionados testes de seleção dinâmica com mais de 128 ferramentas registradas, cobrindo conversa simples, visão, programação, MCP, multiagentes, deduplicação, descoberta dinâmica e redução controlada do limite. Também foi adicionado teste de carregamento MCP sob demanda: um "Olá" não consulta nem expõe ferramentas MCP; `discover` carrega o servidor habilitado posteriormente.

APK release 2.0.1 ARM64: `OpenPhoneUse-Advanced-v2.0.1-release.apk`; SHA-256 `4475045410532c88a222ef4676db84cb4b44dfde688ecf8ee4707fcb5a34a3d7`; certificado V2 SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`, o mesmo da versão 2.0.0, preservando compatibilidade de atualização.


## 6. Validação da versão 3.0.0 — inteligência coletiva

Resultado local final: **1.664 testes executados, 0 falhas, 0 erros, 1 skipped**; `lintDebug` e `lintRelease` aprovados; `assembleRelease` assinado aprovado. Cobertura adicional integrada:

- orquestração coletiva com seleção por complexidade, recuperação de memória, revisão independente, autocorreção limitada, verificação e persistência de estratégia/falha;
- benchmark operacional individual versus equipe em tarefa real simulada por clientes controlados, com métricas de qualidade/latência/tokens;
- visão inteligente com busca de elementos, verificação PASS/FAIL e digest conciso de tela;
- persistência de planos de codificação após recriação do motor, simulando morte/reinício do processo;
- integração das ferramentas de visão ao especialista Android, incluindo migração de perfis persistidos;
- governança dinâmica de ferramentas preservada com mais de 128 ferramentas registradas.

Validação de segurança/performance: não foram encontrados segredos no repositório/APK por inspeção de fluxo; assinatura permanece fora do Git; redação de segredos, confirmações de risco, confinamento de arquivos e tool calling dinâmico seguem cobertos por testes. O desempenho móvel foi controlado limitando orquestração a até 4 especialistas e uma rodada corretiva; ainda não há benchmark físico de bateria/térmico no Galaxy A54.

SHA-256 do APK 3.0.0: `2ae0a7ec3f3697c9b04c2e8b0ba4101bb8129206542f500258759f3bfc622a15`.
## 7. Validação da correção 3.0.1 — tokens, idioma e retrato

Resultado local final: **1.674 testes executados, 0 falhas, 0 erros, 1 skipped**; `lintDebug`, `lintRelease` e `assembleRelease` assinado aprovados. Cobertura adicional integrada:

- estimativa/compactação pré-envio para caber no orçamento Groq de 7.000 ITPM/TPM (teto de entrada derivado de 6.488 tokens após reserva de saída), com adiamento de esquemas e preservação/compactação controlada do turno atual;
- rate limiting compartilhado entre cinco chamadas simultâneas simulando múltiplos agentes no mesmo provedor/modelo;
- conversa simples em português com prompt compacto e ferramenta mínima de recuperação;
- seleção/descoberta dinâmica preservada com mais de 128 ferramentas registradas;
- grupos de funções do painel lateral e bloqueio manual;
- catálogo offline de português e precedência de traduções explícitas.

Não foi possível chamar a API Groq real nesta VM sem credencial do usuário; o teste de 7.000 ITPM é local/determinístico com cliente simulado e inclui verificação de que uma requisição artificialmente grande é ajustada antes do envio. A validação física de retrato no Galaxy A54 ainda é recomendada, embora as linhas críticas tenham sido corrigidas para rolagem horizontal/empilhamento.

SHA-256 do APK 3.0.1: `afbccad7bd9cbec4dbb9f1b3d3c0d0ab92c5fa5b99f8142602304a50a56e0a00`; certificado V2 SHA-256 preservado: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
