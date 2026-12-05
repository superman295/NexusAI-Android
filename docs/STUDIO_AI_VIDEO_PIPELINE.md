# Studio — fluxo de produção pesquisa → storyboard → clipe → timeline

## Implementado

- Pesquisa de referências web com título, URL e trecho, usando Bing RSS com fallback DuckDuckGo/Wikipedia; fontes ficam salvas por projeto.
- Conversão de roteiro em storyboard editável, idealmente uma cena por linha.
- Cada cena guarda roteiro, prompt visual, duração, referências textuais e até 6 referências visuais importadas do projeto.
- Geração isolada de clipes por cena com versões persistentes; refazer uma cena cria nova versão sem apagar as anteriores.
- Provedor real **Gemini Omni Flash** usando a Interactions API (`gemini-omni-1.2-flash`), com suporte a imagens de referência e extração de frame para consistência.
- Provedor **LOCAL_FFMPEG**, sempre disponível quando FFmpeg existe: gera um animatic MP4 real, com visual procedural/texto. Ele valida todo o pipeline, mas **não é vídeo de IA nem animação cinematográfica dos personagens**.
- Importação de cada versão para a timeline existente; uma nova versão substitui somente o clipe daquela posição de cena.
- Painel “Produção guiada por IA” no Studio e ferramentas `studio_research_references`, `studio_reference_add`, `studio_storyboard_from_script`, `studio_storyboard_update_scene`, `studio_scene_generate_clip`, `studio_scene_import_clip`, `studio_production_get` e `studio_production_summary` para o agente.

## Consistência de personagens

A implementação salva frames de referência extraídos dos clipes gerados e os envia como referência visual nas cenas seguintes quando o provedor é Gemini Omni. Também permite escolher manualmente imagens do projeto como referências de cada cena. Isso melhora consistência, mas não garante fidelidade absoluta; a qualidade final depende do modelo/provedor.

## Dependências e limites honestos

- Gemini Omni exige a chave Gemini já configurada, rede e cota. Nenhum custo é feito sem ação/confirmação.
- O pipeline local e a renderização final exigem FFmpeg/ffprobe pelo Termux e acesso à pasta compartilhada `Downloads/NEXUS-Studio`.
- O teste Gojo x Sukuna usa LOCAL_FFMPEG e produz um animatic textual/procedural real, não uma reprodução visual fiel dos personagens.
- Fontes web são dados de terceiros e são marcadas como não confiáveis para o agente; trechos servem como contexto, não como verdade absoluta.
- A geração Gemini foi validada contra o formato documentado da Interactions API com MockWebServer; sem uma chave real neste ambiente, a resposta do serviço de produção ainda precisa ser validada no aparelho/conta do usuário.

## Teste Gojo x Sukuna

O teste integrado gera cinco cenas de 2 s, importa todas para a timeline, renderiza um MP4 real de 10 s e grava:

- `app/build/outputs/studio-test/gojo-sukuna-final-alternativo.mp4`
- `app/build/outputs/studio-test/gojo-sukuna-relatorio.md`

Fontes usadas no teste: páginas Wikipedia de Satoru Gojo, Ryomen Sukuna e Jujutsu Kaisen.
