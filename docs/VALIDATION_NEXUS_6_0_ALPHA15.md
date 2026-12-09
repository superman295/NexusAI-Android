# Validação NEXUS 6.0.0-alpha15

Data: 2026-12-09. Branch: `devin/1765261000-nexus-60-universal-agent`. Commit de código validado: `97faad1` (os APKs foram gerados exatamente da árvore desse commit, antes deste documento).

## Validação executada neste ambiente

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | **1.597 testes, 0 falhas, 0 erros, 1 skipped** |
| `testFullDebugUnitTest` | **1.597 testes, 0 falhas, 0 erros, 1 skipped** |
| Teste focado de localização | `PtTranslationsTest` aprovado, incluindo regressões `Informal` e `Automático ·` |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=35`, `versionName=6.0.0-alpha15` |
| Atualização in-place no emulador API 30 | 6.0.0-alpha14 (`versionCode=34`) → 6.0.0-alpha15 (`versionCode=35`), `firstInstallTime` preservado em `2026-12-09 18:06:12` e `lastUpdateTime` atualizado para `2026-12-09 20:36:13` |
| Interface no emulador | app abriu em cold start sem crash fatal; processo `com.nexusai.android` permaneceu ativo após navegação |
| Modo simples da Central | UI tree confirmou ações objetivas em pt-BR e ausência inicial de áreas técnicas como `Terminal remoto`/`Agentes na nuvem` |
| Diretório avançado | UI tree confirmou `Ver todas as ferramentas e áreas avançadas`, abertura das seções e botão `Ocultar áreas avançadas` |
| Busca avançada sem abrir diretório | busca por `nuvem` revelou `Conexões` → `Agentes na nuvem` e a descrição honesta da integração |

Observação de reprodução: testes foram executados com `--rerun-tasks` para não depender de cache; os flavors release foram montados sequencialmente, com parada do daemon Gradle entre lite e full, para evitar contenção de memória do R8.

## APKs gerados

| Arquivo | SHA-256 | Tamanho |
|---|---|---:|
| `NexusAI-6.0.0-alpha15.apk` | `9f9f73c88e3166a50092bfa213c199970f55777b419a96e8e35a8b93a8b9b4bb` | 6.681.283 bytes |
| `NexusAI-6.0.0-alpha15-full.apk` | `c2e6841a005ef69fb649b4f69096b02a0c9c7cdf424abe04b63df3497b1d4a7f` | 19.145.068 bytes |

## Cobertura funcional desta etapa

- A Central NEXUS agora abre em modo simples orientado a objetivos, com ações comuns explicadas em português claro.
- O diretório técnico completo fica recolhido por padrão atrás de `Ver todas as ferramentas e áreas avançadas`; é possível ocultá-lo novamente.
- A busca continua avaliando todas as áreas/integrações e revela resultados avançados mesmo quando o diretório está recolhido.
- Rótulos visíveis foram revistos para português mais claro: `Painel de trabalho`, `Estúdio criativo`, `Automações em etapas`, `Ferramentas e habilidades`, `Depende da tela` e `Porta`.
- Prompts guiados de projetos/agentes enviados ao chat agora têm versão pt-BR, preservando nomes exatos de ferramentas.
- Corrigidos resíduos de alto tráfego: `Informal`, `Automático ·`, datas `Desde` e contagem de tokens por entrada/saída.
- Nenhuma credencial, política de risco, integração externa ou comportamento sensível foi alterado nesta alpha.

## Limitações honestas

- Esta alpha é principalmente interface/localização; não valida novamente integrações live nem completa a plataforma 6.0.
- Mensagens técnicas dinâmicas, valores de provedores, nomes próprios e identificadores de ferramentas podem permanecer em inglês quando são dados operacionais ou partes ainda não catalogadas.
- Não houve nova validação live contra Devin Cloud, GitHub, provedores pagos, MCP, Termux físico ou servidor SSH real.
- A interface ficou mais simples, mas ainda não representa uma reestruturação visual completa de todas as telas legadas.
- Validação física no Galaxy A54/One UI continua pendente e depende do aparelho do usuário.

## Interpretação

A alpha15 é instalável e atualiza a alpha14 sem desinstalar no emulador. Ela reduz a complexidade inicial da Central, mantém acesso completo às ferramentas avançadas e melhora textos pt-BR visíveis sem alterar superfícies sensíveis. Continua sendo uma etapa alpha da plataforma 6.0, não a versão final completa.
