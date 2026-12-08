# Validação da NEXUS AI 5.8.0

## Compilação e testes

- `:app:testFullDebugUnitTest`: **1.468 testes, 0 falhas, 0 erros, 1 ignorado**.
- `:app:testLiteDebugUnitTest`: **1.468 testes, 0 falhas, 0 erros, 1 ignorado**.
- `:app:lintFullRelease`: concluído com sucesso.
- `:app:lintLiteRelease`: concluído com sucesso.
- `:app:assembleLiteRelease` e `:app:assembleFullRelease`: concluídos com sucesso.

Os testes cobrem validação/persistência/reagendamento de workflows, execução com evidências, bloqueio de comandos destrutivos, recuperação de execuções interrompidas com checkpoints/idempotência, bloqueio de emergência, limite explícito de automações, saúde de extensões, memória 2.0 sem deduplicação/truncamento destrutivo, operações de Studio, roteamento Computer Use e protocolos de conectores sociais oficiais.

Endurecimento adicional após revisão automatizada:

- Substituição completa ou consolidação de memória exige confirmação `DELETE` em cartão.
- Criação, ativação, execução manual e eventos de workflows exigem confirmação sempre visível, independentemente da preferência de confirmação de envio.
- A confirmação de criação/execução mostra os tipos e parâmetros exatos das etapas.
- Publicações/mensagens sociais exigem cartão antes de `userApproved=true`.
- O bloqueio de emergência impede novos workflows e novas etapas.
- Upload resumível do YouTube valida o host HTTPS confiável antes de enviar vídeo/token.
- Instagram Reels aguarda o contêiner ficar `FINISHED` antes de publicar e reutiliza `creation_id` somente quando ele foi criado no mesmo processo para os mesmos parâmetros exatos, evitando duplicatas e contêineres não verificados.
- Workflows retomam checkpoints somente quando a ação externa é inalterada; prompts com `{{workflow}}` são assinados após interpolação e tarefas usam idempotência estável sem duplicar efeitos.
- Diagnóstico de fallback redigido remove URLs, e-mails, chaves/tokens e identificadores longos.

## Assinatura e versão

Certificado de assinatura confirmado nos dois APKs:

`a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`

- `NexusAI-5.8.0.apk` (lite): `versionCode=20`, `versionName=5.8.0`
  - SHA-256: `eb80515154c0a1f62bec67eeeba6b5a68188037847a8f8fcded4ff66e3dd9d5e`
- `NexusAI-5.8.0-full.apk` (full/offline OCR): `versionCode=20`, `versionName=5.8.0`
  - SHA-256: `4666b0a0fc1c1fd0e06c51907acd1367b67119a9e39c45dab17c2bee59404c9d`

## Atualização sem desinstalar

Validação feita no emulador `emulator-5554`:

1. Estado anterior: `versionCode=19`, `versionName=5.7.2`.
2. Comando: `adb install -r dist/nexus-5.8.0/NexusAI-5.8.0.apk` após reinstalar a 5.7.2 no mesmo pacote.
3. Resultado: `Success`.
4. Estado final: `versionCode=20`, `versionName=5.8.0`.
5. `firstInstallTime=2026-12-03 01:46:26` foi preservado.
6. O launcher foi invocado com `monkey` sem exceção fatal registrada no logcat imediato.

## Validação funcional automatizada

- Workflows rejeitam intervalo abaixo de 15 minutos, evento inválido, etapas vazias e JSON sem campos obrigatórios.
- Workflows de intervalo recalculam o próximo agendamento após edição.
- Execução simultânea do mesmo workflow é impedida pelo marcador `RUNNING`.
- `AGENT_TASK` cria tarefa durável na fila; `MEMORY_NOTE` grava memória sem depender de rede; falha de notificação é registrada honestamente.
- Comandos Termux destrutivos são bloqueados em workflows autônomos.
- Workflows SSH exigem `allow_write=true` para operações de escrita/build em workers remotos.
- Telegram/WhatsApp usam endpoints e payloads oficiais validados com MockWebServer.
- Kwai permanece explicitamente fora da automação por ausência de API pública oficial adequada.
- Dedup/consolidação de memória, corte/thumbnail/vertical short do Studio e roteamento Computer Use possuem testes diretos.

## Limitações não validadas neste ambiente

- APIs sociais reais exigem credenciais OAuth/tokens/contas Business configuradas pelo usuário. Os protocolos foram validados em testes; a disponibilidade final depende de permissões, revisão de app, escopos e cota de cada provedor.
- O upload do YouTube usa o escopo `youtube.upload`. Contas Google conectadas antes da 5.8.0 precisam reconectar para conceder esse escopo.
- Upload de TikTok não está habilitado porque exige aprovação/escopo específico do provedor.
- WhatsApp pode exigir janela de 24 horas ou templates aprovados.
- Workflows agendados em segundo plano usam WorkManager; o Android pode atrasar execuções por Doze, OEM ou economia de bateria.
- Computer Use continua dependente de acessibilidade/notificações/tela desbloqueada e não deve prometer operação quando a tela está bloqueada.
- Remotion, Blender e ComfyUI não são runtimes embutidos automáticos nesta versão; o caminho suportado é Termux/skill/SSH worker quando configurado.
