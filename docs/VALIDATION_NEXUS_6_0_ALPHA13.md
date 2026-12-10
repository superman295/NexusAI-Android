# Validação NEXUS 6.0.0-alpha13

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `34c65914fdfe94d120b373da1dcbb2bdd92820cd`.

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.580 testes, 0 falhas, 0 erros, 1 skipped** |
| `testFullDebugUnitTest` | **1.580 testes, 0 falhas, 0 erros, 1 skipped** |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=33`, `versionName=6.0.0-alpha13` |
| Workflow `release.yml` | YAML parseado com sucesso; todos os blocos shell passaram em `bash -n`; bloco real de verificação executado localmente contra os APKs alpha13 e gerou/validou quatro arquivos de asset/hash lite+full |
| Atualização in-place no emulador API 30 | 6.0.0-alpha12 (`versionCode=32`) → 6.0.0-alpha13 (`versionCode=33`), `firstInstallTime` preservado em `2026-12-09 18:06:12` e `lastUpdateTime` atualizado para `2026-12-09 18:06:14` |
| Interface no emulador | app abriu em cold start sem crash fatal; processo `com.nexusai.android` permaneceu ativo após o lançamento |
| Seletor de idioma na home | visível já em inglês no estado `Automatic`; toque em `Português` aplicou pt-BR imediatamente e marcou `Português` como selecionado |
| Textos pt-BR da home | UI tree confirmou `Abrir central de ferramentas`, `Idioma da interface`, `Perto de mim`, `Quando sair?`, `Organizar fotos`, `Organizar arquivos` e `Pergunte qualquer coisa` |
| Sugestão rápida | toque em `Quando sair?` preencheu o composer com `Tenho um compromisso às 19h. Quando devo sair?` |
| Menu lateral | UI tree confirmou `Central de ferramentas`, indicador `tudo` e a mensagem `As conversas aparecem aqui quando você pedir algo.` |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache; os flavors release foram montados sequencialmente, com parada do daemon Gradle entre lite e full, para evitar contenção de memória do R8.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha13.apk` | `7f469de5b6c202c476a9f4ca3a85cae47781bce4167e665964371d528e414b90` | 6.648.515 bytes |
| `NexusAI-6.0.0-alpha13-full.apk` | `b067d4f243bf5567ccc459ce3f7c90259a52f6c9891039d7359e9c8bd6d9eb79` | 19.112.300 bytes |

## Cobertura funcional desta etapa

- A home agora expõe diretamente o idioma da interface (`Automático`, `Português`, `English`), sem exigir descoberta da Central ou das Configurações.
- O botão principal da home passa a dizer explicitamente `Abrir central de ferramentas`; a entrada do menu lateral passa a ser `Central de ferramentas` com o indicador `tudo`.
- Textos visíveis e exemplos das sugestões rápidas foram corrigidos para pt-BR mais claro/brasileiro, sem alterar ações de risco nem prompts internos de ferramentas.
- `release.yml` deixou de procurar `app-release.apk` sem flavor. O workflow agora usa `app-lite-release.apk`/`app-full-release.apk`, valida assinatura/versão/zipalign dos dois flavors e publica quatro assets (`apk`/`sha256` lite e full).
- O workflow manual separa a montagem dos flavors e para o daemon Gradle entre eles para reduzir contenção de memória do R8.

## Limitações honestas

- A tradução pt-BR ainda não recebeu revisão editorial completa em todos os textos legados; esta alpha corrige os textos visíveis da home/menu/sugestões e torna o seletor descobrível, mas não declara todo o catálogo editorialmente revisado.
- O workflow manual de release foi validado por parse YAML, `bash -n` e execução local do bloco de verificação contra APKs reais; ele não foi executado end-to-end no GitHub Actions porque isso exige `workflow_dispatch` com segredos reais e criaria/alteraria uma release.
- Não foi feito teste live novo contra Termux, servidor SSH, GitHub real, MCP ou provedores pagos nesta alpha; as limitações das alphas anteriores permanecem.
- Esta alpha é principalmente de descobribilidade/interface/infraestrutura de release. Ela não completa sozinha os requisitos restantes da plataforma 6.0.

## Não validado por limitação de ambiente/credenciais

- Termux real/ponte localhost autenticada no aparelho físico.
- Servidor SSH real configurado pelo usuário.
- Fluxo GitHub ponta a ponta com conta real: repositório, branch, commit multiarquivo, Actions, artifact, PR e checks.
- Login GitHub real pelo navegador usando OAuth App do usuário.
- Troca live entre dois provedores reais durante uma tarefa no Galaxy A54.
- MCP real e credenciais sociais/provedores no aparelho físico.
- Comportamento Samsung/One UI de bateria em execução longa.
- Devin/cloud agents/containers externos continuam sem integração real porque não há API/credencial configurada no aplicativo.

## Interpretação

A alpha13 é instalável e atualiza a alpha12 sem desinstalar no emulador. Ela melhora a descobribilidade real do idioma e da Central de ferramentas, corrige textos visíveis em pt-BR e repara o workflow manual de release para os flavors lite/full atuais. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
