# Creative Studio no NEXUS 5.6

Abra **Central NEXUS → Studio**. Crie um projeto, escolha a proporção e importe mídia local pelo seletor do Android. O editor permite ordenar cenas, definir início e duração, aplicar cor e fades, posicionar trilhas de áudio e marcar os tempos de cada legenda. Use **Criar cartão** para gerar uma imagem de título e **Gerar narração** para sintetizar texto em português do Brasil com o mecanismo instalado no Android. O chat e a entrada por voz podem operar no mesmo projeto por meio das ferramentas `studio_*`.

## Preparar o Galaxy A54 e outros Androids

1. Use a instalação de Termux já conectada ao NEXUS. Execute `termux-setup-storage` e conceda a permissão solicitada pelo Android.
2. Instale o FFmpeg pelo Termux com `pkg install ffmpeg`. Confirme que `ffmpeg -version` e `ffprobe -version` funcionam e mantenha o servidor `termux-mcp` autenticado conforme o guia do app.
3. Habilite o Studio e a integração Termux na Central. Habilite o acesso aos arquivos quando o Android solicitar. Somente copie para o projeto itens destinados ao processamento no dispositivo compartilhado.
4. Selecione **Renderizar e revisar MP4**. O Studio mostra cenas concluídas, verifica o vídeo, exibe alertas e oferece pré-visualização e cópia do MP4 no local escolhido.

O JSON editável fica no armazenamento privado do app. As fontes importadas e os renders usados pelo Termux ficam na pasta compartilhada `Download/NEXUS-Studio`, acessível a apps que tenham a permissão de arquivos apropriada no dispositivo. A renderização requer espaço para os originais, as cenas temporárias e o MP4 final. Nenhum arquivo é enviado a um provedor de mídia por esse fluxo. O dispositivo não precisa de root.

Na biblioteca, **Analisar cortes e silêncio** examina até os primeiros 90 segundos de um áudio ou vídeo. Usa sinais do FFmpeg para sugerir posições de corte e marcar pausas. A análise mantém a timeline atual e também pode ser chamada pelo chat.

O render usa H.264/AAC com resolução e FPS configuráveis, áudio de origem opcional e até oito trilhas posicionadas. As legendas são uma trilha selecionável e um arquivo SRT. A verificação inclui contêiner, resolução, taxa de quadros, duração, diferença entre trilhas, erros de decodificação, trechos pretos e indícios de silêncio ou picos. Esses alertas ajudam na revisão. Ortografia, identidade visual e continuidade narrativa ainda exigem revisão própria. Uma tentativa interrompida pode reaproveitar cenas que terminaram e foram verificadas. Os cortes são alinhados à grade de quadros do projeto. A execução local depende da disponibilidade do Termux e das restrições de segundo plano do Android.

## Arquitetura auditada e integração

| Área | Base encontrada na 5.5 | Alteração na 5.6 |
| --- | --- | --- |
| Execução | AgentRunner, ferramentas com permissões, engine persistente, WorkManager, checkpoints e agentes supervisionados | O agente usa as operações do editor e cancela os processos de render do Studio pelo bridge. |
| Skills e MCP | Importador SKILL.md e ZIP, catálogo, OAuth, transportes HTTP e SSE, descoberta de ferramentas | Descoberta paginada de recursos e prompts e leitura via a sessão MCP autenticada. Saídas são conteúdo externo. |
| Vídeo e áudio | Gerador anterior, TTS Android e Termux | Timeline estruturada, mídia local, cartões PNG, narração WAV, mixagem, exportação e verificação de arquivo real. |
| Provedores e memória | Seleção de modelos, provedores remotos e compatíveis, memória de conversas e de objetivos | O Studio reutiliza o chat e a configuração de voz e guarda as revisões do projeto. |
| Redes sociais | Conectores comerciais para pesquisa, leitura e algumas operações de publicação | Os conectores existentes continuam disponíveis. O Studio entrega o arquivo para o fluxo editorial. |
| Navegação | Navegador integrado e controle visual opcional via acessibilidade | O Studio usa o seletor oficial do Android para importar arquivos e salvar a exportação. |

## Estado do fluxo audiovisual

A integração automatizada renderiza 60 segundos de mídia de teste com FFmpeg e verifica o resultado por FFprobe, incluindo proporção vertical, mixagem, legendas e reaproveitamento de cenas entre revisões. Também verifica falha do renderizador, cancelamento e preservação da última exportação válida. Outro teste verifica persistência e rejeição de revisões desatualizadas. O catálogo MCP é exercitado com um servidor HTTP de teste, com sessão, autorização, paginação e conteúdo.

O teste com narração no Galaxy A54, provedores externos de geração e contas reais requer um dispositivo ou serviço configurado. Geração visual por APIs, análise multimodal de estilo, legendas palavra por palavra, animações, calendário com agendamento autorizado, publicação nativa de Reels e aprendizado por métricas por perfil permanecem etapas de desenvolvimento. Use os alertas de vídeo e áudio como apoio à revisão antes de publicar.
