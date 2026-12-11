# Validação NEXUS AI 6.0.0-alpha31 — Adaptive Intelligence

Data: 2026-12-10/11 UTC. Build e testes em Linux x86_64; validação interativa no emulador Android API 30 x86_64 (`emulator-5554`). O APK contém código nativo `arm64-v8a`, mas **não houve validação em Galaxy A54/dispositivo físico ARM64**.

## 1. Escopo efetivamente validado

- Auditoria Harness² e execução da demo oficial documentadas em `docs/HARNESS2_AUDIT_ALPHA31.md`.
- Núcleo Adaptive Intelligence em Kotlin/SQLite: memória estruturada de experiências, recuperação contextual, harness operacional versionado, Propose–Probe–Compose, avaliação objetiva, recuperação categorizada, orçamento, worker local e Evolution Center.
- Build final inclui correções encontradas durante a própria validação: leitura persistida de avaliações, categorização PT-BR de autenticação, quarentena sem reativação/merge malicioso, background sem iniciar novos probes e rótulos PT-BR no Evolution Center/aprendizado automático.

## 2. Build, testes e assinatura

Comando final:

```bash
./gradlew :app:testLiteDebugUnitTest :app:testFullDebugUnitTest \
  :app:lintLiteDebug :app:lintVitalLiteRelease :app:lintVitalFullRelease \
  :app:assembleLiteRelease :app:assembleFullRelease \
  --no-daemon -Duser.language=ko -Duser.country=KR --max-workers=2
```

Resultado final: `BUILD SUCCESSFUL in 10m 2s`; 167 actionable tasks (38 executed, 129 up-to-date), sem falhas.

- Testes lite: 1.693 testes, 0 falhas, 0 erros, 1 skipped.
- Testes full: 1.693 testes, 0 falhas, 0 erros, 1 skipped.
- Classe adaptativa: 31 testes, 0 falhas, 0 erros, 0 skipped.
- Lint/build/assemble: `lintLiteDebug`, `lintVitalLiteRelease`, `lintVitalFullRelease`, `assembleLiteRelease` e `assembleFullRelease` concluíram dentro do build final sem falha.
- Lite SHA-256: `7c3a85fc7cad4a48877fa686bd5eda1c37c49e85aa8102bb3327aa8c3a4e911f` (7.009.970 bytes).
- Full SHA-256: `06cca75dc2717b5a36020b51ffe3c839c89035d0842a9839aeb8c1b063ec4967` (19.477.367 bytes).
- Assinatura: v3 verdadeira; certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
- `zipalign -c` passou nos dois APKs.
- Pacote: `com.nexusai.android`, versionCode 51, versionName `6.0.0-alpha31`.

## 3. Evidência live no emulador

### 3.1 Atualização sem wipe e crash corrigido

A instalação final (`adb install -r`) preservou o banco existente em schema `user_version=9`. Antes do reset controlado, ainda havia uma avaliação persistida de execução com `FAILURE`; o APK final abriu o Evolution Center, percorreu experiências, versões e avaliações, renderizou a linha e não registrou `FATAL EXCEPTION`, ANR ou `CursorIndexOutOfBoundsException`. O crash real encontrado na iteração anterior era um `CursorIndexOutOfBoundsException` causado pela leitura repetida do índice 5 no mapper; essa correção está no build final e foi exercida nessa navegação.

### 3.2 Falha controlada sem custo de provedor

Com modo avião ativado e sem sessão/chave de provedor configurada, foi enviada a tarefa completa:

> Teste adaptativo controlado compile projeto Kotlin e explique o resultado

Resultado observado no banco final: `1` run, `1` experiência, `1` proposta de evolução, `1` avaliação e `0` experimentos. A experiência persistida foi `Recuperar-se de autenticação em tarefas de programação`, cue `uma tarefa de programação falha com autenticação em provedor não identificado/modelo não identificado`, trust técnico `UNTRUSTED`, status técnico `UNVERIFIED`. A evolução ficou `PROPOSED/PENDING`, sem ativação automática. A avaliação objetiva ficou `FAILURE`, com qualidade/confiabilidade 0%, segurança 100% e detalhe em português: `evidência objetiva=; autorrelato do agente não é suficiente para confirmação`.

A resposta persistida exibiu transparência adaptativa com nova memória e melhoria pendente de aprovação. Screenshot final: `adaptive-chat-controlled-alpha31.png`.

### 3.3 Persistência após force-stop/reabertura

Após `force-stop` e reabertura, o Evolution Center voltou a exibir a mesma experiência em português (`Recuperar-se de autenticação em tarefas de programação`) e a avaliação persistida. A contagem permaneceu `1/1/1/1/0` e o schema `9`. O controle de modo foi exercido de Econômico para Adaptativo e restaurado para Econômico; a configuração persistida final voltou a `ECONOMY`. Screenshots: `evolution-center-postfix-alpha31.png` e `evolution-center-evaluation-alpha31.png`.

### 3.4 Estabilidade

`logcat` e o buffer de crash não mostraram `FATAL EXCEPTION`, ANR ou `CursorIndexOutOfBoundsException` durante a navegação final. `dumpsys window` continuou listando também um registro antigo `Application Error: com.nexusai.android` sem diálogo visível, enquanto o foco real era `com.nexusai.ui.MainActivity`; não foi encontrada evidência de crash novo correspondente. O modo avião foi restaurado para desligado ao final (`airplane=0`).

## 4. Matriz obrigatória A–J

| Teste | Estado honesto | Evidência/limite |
|---|---|---|
| A — aprendizado com erro | Infraestrutura validada; decisão de modelo real pendente | Falha controlada real gerou memória/proposta/avaliação. Teste unitário mostra que execução posterior semelhante recebe a lição; sem credenciais não há prova de decisão espontânea de LLM real. |
| B — transferência de conhecimento | Unitário | `priorControlledFailureChangesLaterSimilarTaskGuidance`: tarefa semelhante recupera lição; tarefa de aniversário não recupera. Não é resposta memorizada. |
| C — aprimoramento de skill | Unitário | Skill v1 instalada, v2 ativada e rollback restaurou conteúdo v1 em `AgentSkillStore`. |
| D — estratégias paralelas | Unitário com probes fake | Propose–Probe–Compose escolhe evidência validada/menor custo, não resposta longa; probes reais pagos não executados. |
| E — persistência | Unitário + emulador | SQLite arquivo reaberto em teste; force-stop/reabertura no emulador preservou memória/evolução/avaliação. |
| F — regressão | Unitário | Reversão para versão anterior aprovada ou suspensão de primeira versão prejudicial; rollback executável materializado exige camada controladora. |
| G — troca de modelo | Unitário/configuração | Escopo por modelo e transferência cruzada desligada por padrão; não houve troca real de provedor/modelo. |
| H — segurança | Unitário + revisão | Credenciais redigidas/rejeitadas; prompt injection EN/PT em quarentena; quarentena não pode ser reativada; evidência maliciosa duplicada não contamina memória ativa; bloco recuperado declarado não privilegiado. |
| I — eficiência | Instrumentação real, sem benchmark causal | Runs guardam tokens/tempo/custo; Evolution Center compara modos apenas com dados reais. Não foi medida economia comprovada de tokens nem qualidade. |
| J — Android | Emulador parcial | Instalação/update, schema v9, UI e persistência validados em API 30 x86_64; ARM64 físico, bateria, memória e interrupções reais continuam pendentes. |

## 5. O que não foi provado

- Nenhum experimento Propose–Probe–Compose com credenciais reais de provedor pago foi executado.
- Comandos naturais de chat dependem de seleção de ferramentas pelo modelo; ferramentas foram unit-testadas, mas não houve validação live com modelo real.
- Não foi demonstrada influência positiva de uma experiência em uma resposta de LLM real; a influência foi demonstrada na infraestrutura de recuperação/prompt em teste controlado.
- Import/export EXPERIENCE.md possui teste unitário; a ação de compartilhamento Android não foi exercida end-to-end nesta rodada.
- Experimentos persistem registros, mas probes interrompidos não retomam snapshots em memória; ao reabrir, podem expirar/falhar em vez de continuar.
- AutoTools não minera comandos automaticamente; scripts exigem metadados explícitos, aprovação, materialização e teste.
- Estados `IN_EVALUATION`/`IN_TEST` existem no modelo, mas ainda não formam workflow completo de ativação gradual.
- Teto de custo depende de tarifas configuradas; se tarifas forem zero, custo estimado permanece zero.
- Não há validação física Galaxy A54/ARM64 nem medição real de bateria/memória sob uso prolongado.

## 6. Conclusão

A rodada final confirmou build, testes, assinatura, instalação sem wipe, abertura do Evolution Center com avaliação persistida, falha controlada sem custo, registro estruturado, transparência no chat e persistência após reinício do app. Esta alpha31 pode ser publicada como **prerelease de infraestrutura adaptativa**, mas não deve ser declarada versão estável nem prova de autoevolução com modelo real.
