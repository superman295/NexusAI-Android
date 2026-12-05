# Voz do JARVIS no NEXUS

Em **NEXUS Voice → Voz e personalidade → JARVIS**, informe **VOICE_ID** e **Chave ElevenLabs** ou importe um arquivo .env. Salve, ative **Voz ElevenLabs do JARVIS** e toque em **Ouvir prévia**.

Use o ID de uma voz disponível na sua conta e autorizada para síntese. Para usar um timbre clonado, crie ou obtenha a voz autorizada na ElevenLabs e copie o ID atribuído. O app usa esse ID para sintetizar respostas novas. A amostra de referência fica fora do aplicativo e do repositório. Use uma chave com acesso a Text to Speech.

## Configuração por arquivo

Na raiz do checkout, copie o modelo:

```bash
cp .env.example .env
```

Preencha `VOICE_ID` e `ELEVENLABS_API_KEY` no arquivo e importe-o na tela do JARVIS. Se o seletor do Android ocultar arquivos começados por ponto, use o nome `jarvis.env`. Os dois nomes estão ignorados pelo Git. O app salva as credenciais no armazenamento criptografado com Android Keystore. O arquivo importado é independente dessa cópia criptografada. A opção **Remover** apaga as credenciais salvas pelo NEXUS e desativa a voz remota.

## Dependências e build

O app já inclui OkHttp e o reprodutor é o MediaPlayer do Android. No ambiente de desenvolvimento Android configurado, o Gradle baixa as dependências necessárias ao executar:

```bash
./gradlew :app:testFullDebugUnitTest :app:assembleFullDebug
```

O APK de teste é gerado em `app/build/outputs/apk/full/debug/app-full-debug.apk`.

## Comportamento

- Quando ativado, o JARVIS envia o texto preparado para leitura à ElevenLabs e reproduz o MP3 recebido. O recurso requer conexão e pode consumir créditos. **Silenciar** cancela a requisição em andamento ou interrompe a reprodução.
- A fala usa o modelo `eleven_flash_v2_5` com português (`pt`), velocidade ajustável e o timbre do ID escolhido. O prompt pede português do Brasil, tratamento Senhor, formalidade, humor britânico discreto e texto adequado à leitura.
- Em caso de falha antes da reprodução, a voz de reserva do Android assume e o console mostra a causa. NOVA, ATLAS, a leitura comum de mensagens e o renderizador do Studio usam os fluxos de voz existentes.
- Os testes de transporte usam um servidor HTTP local para conferir o pedido e a resposta. A avaliação da semelhança com uma referência depende da voz configurada e de uma prévia real com a conta e o aparelho.

[API de síntese ElevenLabs](https://elevenlabs.io/docs/pt/api-reference/text-to-speech/convert) · [Criação de voz autorizada](https://elevenlabs.io/docs/eleven-creative/voices/voice-cloning/instant-voice-cloning)
