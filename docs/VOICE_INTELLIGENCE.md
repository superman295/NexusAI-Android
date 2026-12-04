# NEXUS Voice Intelligence — implementação real

## O que está implementado nesta versão

- Console cinematográfico funcional em **Central NEXUS → Voz**.
- Reconhecimento por **Android SpeechRecognizer**, com escolha Automático/No aparelho/Serviço instalado; a opção No aparelho prioriza privacidade/offline quando suportada.
- Resposta falada por **Android TextToSpeech**, sem exigir nova API paga.
- JARVIS, NOVA e ATLAS usam português do Brasil no reconhecimento e nas respostas do console. Cada perfil pode guardar seu próprio timbre do Android, além dos ajustes de velocidade, tonalidade e personalidade.
- Prévia audível de cada perfil.
- Quatro modos expostos: voz convencional, Voice Live contínuo, Agent Voice e Personal Assistant.
- Conversação contínua por reinício automático da escuta após a resposta falada.
- Interrupção manual imediata de escuta, fala e execução pelo botão **Parar**.
- Comandos de voz entram no mesmo `AgentRunner` do chat: o mesmo provedor/modelo/raciocínio, memória, Termux, GitHub, MCP, plugins e ferramentas permanecem disponíveis.
- Voz não troca o modelo nem reduz esforço de raciocínio.
- Alertas proativos falados opcionais integrados aos nudges existentes.
- Palavra de ativação opcional por serviço de primeiro plano usando o reconhecedor Android instalado/on-device.
- Nenhuma gravação permanente é criada pelo NEXUS nesta implementação.

## Limitações reais

- Voice Live nesta versão é conversação contínua de baixa fricção usando reconhecimento/síntese Android; não é ainda um transporte WebRTC/WebSocket da OpenAI Realtime API ou Gemini Live. A interrupção de resposta é manual (botão Parar) nesta versão; não há barge-in automático confiável durante a síntese porque ouvir o microfone ao mesmo tempo cria eco/feedback.
- Whisper.cpp e Piper podem ser usados pelo agente no Termux quando o usuário os instala, mas ainda não são o pipeline automático padrão de voz do app.
- ElevenLabs e outras vozes externas não são chamados automaticamente nem contratados. Android não permite que um app instale/importe diretamente uma nova voz TTS de sistema; perfis personalizados usam vozes já instaladas.
- No seletor de voz, o modo automático prefere vozes locais em português do Brasil. As opções online são identificadas no menu e usam o serviço do motor TTS do Android. Ouça a prévia para escolher o timbre que combina com cada perfil. O timbre disponível varia conforme o aparelho e o motor configurado.
- A palavra de ativação depende do reconhecedor de fala instalado e de iniciar um serviço visível de primeiro plano. Android/One UI pode restringir microfone, bateria e início em segundo plano; não é prometido reconhecimento contínuo garantido com tela desligada.
- A personalidade orienta estilo, mas não substitui instruções de segurança nem reduz raciocínio.

- Processamento completamente offline depende do conjunto: reconhecimento on-device disponível + modelo local configurado + TTS local instalado. O NEXUS detecta e expõe a capacidade, mas não instala nem finge esses componentes.

## Privacidade

- O microfone fica ativo apenas durante escuta manual ou enquanto o serviço opcional de ativação estiver visível.
- O serviço de ativação usa o reconhecedor instalado/on-device quando disponível; o áudio não é enviado pelo NEXUS a outro servidor além do provedor de reconhecimento escolhido pelo sistema.
- Respostas de voz passam pelo mesmo modelo de IA configurado no app; portanto o conteúdo falado segue a mesma privacidade do chat.
