# Manual de Utilização — OpenPhoneUse Advanced 3.1

### Limite dinâmico de ferramentas (2.0.1)


Na versão 3.1.0, a tela principal usa uma interface inspirada no ChatGPT móvel: saudação central, composer em cápsula, menu lateral com busca e tema neutro claro/escuro. As funções avançadas continuam no menu lateral em **Central avançada** e no painel **Funções da IA**. Tarefas longas devem ser pedidas explicitamente como tarefa em segundo plano/autônoma; tarefas headless continuam com o app minimizado dentro das restrições do Android, enquanto tarefas de interface exigem tela desbloqueada.

Na aba **Status**, os campos **ITPM/TPM/RPM/RPD** configuram o orçamento local por provedor/modelo. Para endpoints Groq/qwen compatíveis o padrão automático é 7.000 tokens de entrada por minuto, 7.000 tokens totais por minuto, 30 requisições por minuto e 14.400 requisições por dia. O painel abaixo mostra a estimativa da última requisição por componente e o uso compartilhado da janela. O **modo econômico** reduz ferramentas/limites para APIs gratuitas. A contabilidade é local ao processo; se o Android encerrar o app, a janela recomeça.

No chat, abra o menu lateral e expanda **Funções da IA**. Em modo automático a IA escolhe dinamicamente as capacidades relevantes; em modo manual cada grupo pode ser desligado e o bloqueio vale para o agente principal e especialistas. Em **Idioma da interface**, escolha Automático, Português ou English. A tradução portuguesa cobre textos estáticos; alguns valores dinâmicos/técnicos podem continuar em inglês.

Na aba **Status**, o campo **Provider/model cap** configura quantos esquemas de ferramentas podem ser enviados em uma chamada para o provedor/modelo atual. Para provedores compatíveis com OpenAI o aplicativo impõe no máximo 128. Isso não desinstala ferramentas: o registro completo continua disponível e a IA pode chamar `search_tools` durante a execução para descobrir capacidades adicionais, inclusive ferramentas MCP carregadas sob demanda. O painel mostra os contadores de ferramentas registradas, selecionadas e o limite usado.

### Inteligência coletiva e benchmark (3.0)

Para trabalho complexo no chat, o agente pode usar `agent_orchestrate`: ele escolhe especialistas habilitados conforme a complexidade, reutiliza memória coletiva, executa revisão independente e faz no máximo uma rodada de autocorreção. Na aba **Agents**, configure concorrência, modo single-agent, provedor/modelo, ferramentas permitidas, tokens e custo de cada especialista.

Na aba **Status**, escolha o nível de autonomia: **Supervisionado** reduz etapas e interrompe mais cedo um trabalho prolongado; **Equilibrado** é o padrão; **Prolongado** aumenta o orçamento e reforça checkpoints/recuperação. Nenhum nível desativa confirmações, permissões ou proteções de risco.

`agent_team_benchmark` compara um agente individual com a equipe coletiva na mesma tarefa real, mas executa a tarefa duas vezes e pode consumir bastante API; por isso exige confirmação. Informe `required_keywords` que representem evidência correta (por exemplo, `tests passed`, nome de arquivo, valor esperado). O resultado é comparativo, não uma medida universal de inteligência.

## 1. Instalação no Samsung Galaxy A54 (Android 17, ARM64)
1. Baixe `OpenPhoneUse-Advanced-v3.0.0-release.apk` na página de **Releases** do GitHub.
2. Instale o APK no aparelho (habilite *Instalar apps desconhecidos* se solicitado).
   - O identificador é `com.phoneuse.advanced`, portanto ele **coexiste** com o OpenPhoneUse original (`com.phoneuse`) sem sobrescrever seus dados.
3. Abra o app, configure seu provedor de IA (OpenAI, Anthropic, Google Gemini, OpenRouter ou OpenAI-compatible) em **Configurações**.
4. Se desejar automação visual de tela, ative o serviço de acessibilidade **OpenPhoneUse Advanced** em *Configurações do Android -> Acessibilidade*.

## 2. Configurando a Ponte Direta e o Servidor MCP no Termux (Sem Root)
No Termux, execute:
```bash
pkg update && pkg install -y git python
git clone https://github.com/superman295/OpenPhoneUse-Advanced.git
cd OpenPhoneUse-Advanced/termux-mcp-server
bash install.sh
```
O instalador habilita `allow-external-apps = true` no `~/.termux/termux.properties`, gera um token seguro em `~/.openphoneuse-mcp/token` (`chmod 600`) e instala o comando `termux-mcp`.

Para iniciar o servidor local (escuta apenas em `127.0.0.1:18765`):
```bash
termux-mcp
```
No app **OpenPhoneUse Advanced**:
1. Abra o menu lateral -> **Advanced Hub** -> aba **Termux**.
2. Cole o Bearer Token exibido pelo instalador e toque em **Save & Test**.
3. Opcionalmente, adicione `http://127.0.0.1:18765/mcp` em **Configurações -> Conectores (MCP)** com o mesmo token.

## 3. Usando as Abas do Advanced Hub
- **Status/Setup**: veja diagnósticos reais, modo operacional, consumo de API e execute o assistente de configuração.
- **Projects**: crie/importe projetos locais ou gere a estrutura inicial de um add-on de **Minecraft Bedrock** (`behavior_pack` + `resource_pack` + Script API) e empacote em `.mcaddon`.
- **IDE**: edite arquivos autorizados com backups, validação, busca, destaque leve e multi-abas básicas; use o agente para índice semântico offline e auditoria estática.
- **Remote SSH**: cadastre servidores com chave/fingerprint e execute comandos, monitoramento, SCP e workers persistentes.
- **Plugins/API**: instale extensões do catálogo confiável e configure API local/webhooks/painel.
- **Termux**: verifique permissões/conexão e execute comandos diretamente sem tocar na interface visual.
- **Background**: enfileire tarefas autônomas `HEADLESS` (funcionam com a tela desligada) ou `UI_DEPENDENT` (aguardam tela desbloqueada), com pausa, retomada, cancelamento e recuperação automática via WorkManager.
- **Agents**: alterne entre modo **Multiagente** (7 agentes especialistas com limite de concorrência ajustado para o Galaxy A54) ou **Single-Agent Mode** para economizar tokens/custos.
- **GitHub**: salve seu Personal Access Token (armazenado no Android Keystore), liste repositórios e deixe o agente disparar compilações na nuvem via GitHub Actions, ler logs e baixar artefatos.
- **Memory**: gerencie memórias por escopo (`GLOBAL`, `PROJECT`, `DECISION`, `SOLVED_ISSUE`, `EPISODIC`, `PROCEDURAL`) com recuperação seletiva e embeddings hashing locais offline.
- **Security**: acompanhe a trilha de auditoria com redação automática de segredos e proteção contra prompt injection.

## 4. Recursos avançados do agente 2.0
Pelo chat/agente principal, além das abas, estão disponíveis ferramentas reais de: OCR offline (`ocr_image`), automação isolada de navegador (`browser_*`), índice offline de código (`code_index_*`), auditoria estática (`security_scan`), benchmark explícito de modelos (`model_benchmark`), criação dinâmica confirmada de agentes (`agent_create`) e geração de documentos (`document_generate`).

Essas ferramentas respeitam confirmações, diretórios autorizados e limitações documentadas. Nenhuma credencial deve ser colada em comandos, arquivos ou prompts; use os campos seguros do app.

## 5. Arquitetura suportada do APK 3.0.0
O APK release 3.0.0 é otimizado para dispositivos **ARM64**, incluindo o Galaxy A54. Bibliotecas x86/armeabi do OCR offline não são embutidas para evitar dezenas de megabytes inutilizáveis. Para outros ABIs, será necessária uma variante de build separada.
