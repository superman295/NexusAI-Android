# Validação — NEXUS 6.0 alpha32

Data da validação: 2026-12-11 UTC  
Commit/fonte local validada: working tree alpha32 sobre `59bc287` (alpha31)  
Escopo: governança/evolução adaptativa, ativação gradual, comparação/histórico e comandos naturais determinísticos. **Não é validação física ARM64 nem prova com provedor pago real.**

## 1. Build, testes e lint

Comando final:

```bash
./gradlew :app:testLiteDebugUnitTest :app:testFullDebugUnitTest \
  :app:lintLiteDebug :app:lintVitalLiteRelease :app:lintVitalFullRelease \
  :app:assembleLiteRelease :app:assembleFullRelease \
  --no-daemon -Duser.language=ko -Duser.country=KR --max-workers=2
```

Resultado: `BUILD SUCCESSFUL in 6m 24s`; 167 tasks, 41 executadas, 126 up-to-date.

| Verificação | Resultado |
|---|---:|
| `testLiteDebugUnitTest` | 1.698 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.698 testes, 0 falhas, 0 erros, 1 skipped |
| `AdaptiveIntelligenceEngineTest` | 36 testes, 0 falhas, 0 erros, 0 skipped |
| `lintLiteDebug` | passou |
| `lintVitalLiteRelease` | passou |
| `lintVitalFullRelease` | passou |
| `assembleLiteRelease` | passou |
| `assembleFullRelease` | passou |

O primeiro lint encontrou uso de locale não observável no snapshot visual; foi corrigido para locale explícito `pt-BR` e o lint final passou.

## 2. APKs e assinatura

Assinatura V3 confirmada nos dois APKs. Certificado SHA-256:

`a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`

`zipalign -c -v 4` passou nos dois APKs.

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha32.apk` | 7.026.354 bytes | `4be6fd06eba6b195f6e1d8119fa701256d8532c24375208f66d18aaf4cb6234e` |
| `NexusAI-6.0.0-alpha32-full.apk` | 19.477.367 bytes | `6ad69ea1058d92b408d46b164f8b3c5efdbb64c70bd4ad5ffbe350b946983e80` |

Os checksums locais foram verificados com `sha256sum --check --strict` antes da publicação.

## 3. Validação live no emulador

Ambiente: emulator-5554, x86_64, Android 11/API 30. O APK alpha32 lite foi instalado por atualização sobre alpha31 sem wipe:

```text
versionCode=52
versionName=6.0.0-alpha32
```

O banco preservado continuou em `PRAGMA user_version=9`.

### 3.1 Comando natural de leitura sem provedor

Foi digitado no chat, em ASCII por limitação do `adb input text` com alguns caracteres acentuados:

`Mostre o que voce aprendeu esta semana.`

Resposta real observada:

> Aprendizado adaptativo desta semana: 1 execução(ões), 1 experiência(s) e 1 melhoria(s) de harness registradas. Experiências recentes: Recuperar-se de autenticação em tarefas de programação. Melhorias recentes: Aprendizado operacional: Recuperar-se de autenticação em tarefas de programação (proposta). Nenhum indicador adicional foi inferido sem evidência medida.

Evidência visual: `adaptive-command-weekly-alpha32.png` no diretório local de release.

### 3.2 Comando natural de comparação sem provedor

Entrada:

`Compare sua estrategia atual com as anteriores.`

Resposta real observada:

> Comparação real das estratégias/harness registrados: Aprendizado operacional: Recuperar-se de autenticação em tarefas de programação v1: proposta, ativa=não; somente uma versão registrada.

Havia só uma versão orgânica no banco; a comparação v1→v2 com amostras de linhas foi validada em teste unitário.

### 3.3 Comando natural que altera memória sem provedor

Entrada:

`Aprenda com os erros dessa tarefa.`

Resposta real observada:

> Aprendizado registrado/atuado a partir da falha run_69b10d87-1b8: Recuperar-se de autenticação em tarefas de programação. Ela permanece não verificada até ser reutilizada com sucesso em execuções posteriores.

O banco mostrou deduplicação real: `duplicate_count=1`, sem criar uma segunda experiência duplicada. O contador de `adaptive_runs` permaneceu `1`, confirmando que comandos locais determinísticos não são contabilizados como execuções de modelo.

### 3.4 Evolution Center e ciclo avaliação/teste/ativação gradual

O Evolution Center abriu sem crash e exibiu controles novos em português:

- `Avaliar` / `Testar`;
- `Registrar avaliação aprovada/reprovada`;
- `Registrar teste aprovado/reprovado`;
- `Ativação gradual`;
- `Ampliar exposição`;
- `Histórico de snapshots`.

Fluxo live executado sobre a melhoria orgânica herdada da alpha31:

1. `Avaliar` mudou para controles de avaliação.
2. `Registrar avaliação aprovada` mudou para controles de teste.
3. `Registrar teste aprovado` voltou a permitir ativação porque a aprovação explícita ainda era exigida.
4. `Ativação gradual` aprovou/ativou a versão com escopo gradual.

Estado persistido observado no SQLite:

```text
TOOL_GUIDANCE | auto-eb4f982323 | v1 | ACTIVE | APPROVED | active=1
metadata: evaluation_started_at, evaluation_passed=true, test_passed=true,
rollout_scope=adaptive_deep, activation_started_at
snapshot: antes de ativar TOOL_GUIDANCE/auto-eb4f982323 v1
```

Evidências visuais: `evolution-center-alpha32.png`, `evolution-lifecycle-alpha32.png`, `evolution-gradual-alpha32.png`.

### 3.5 Persistência e estabilidade

Após `am force-stop` e reabertura:

- `MainActivity` abriu novamente;
- `active=1`, `status=ACTIVE`, `approval=APPROVED`, `rollout_scope=adaptive_deep` permaneceram no SQLite;
- `adaptive_snapshots` permaneceu com 1 snapshot;
- buffer de crash estava vazio no trecho inspecionado.

## 4. Cobertura dos testes exigidos A–J nesta alpha

| Teste | Estado honesto na alpha32 |
|---|---|
| A — aprendizado com erro | Parcial/forte em infraestrutura: falha controlada herdada da alpha31 foi reutilizada pelo comando natural; dedupe e não verificação foram observados. Não é prova de decisão espontânea de LLM. |
| B — transferência | Unitário/parcial: recuperação seletiva semelhante testada; não validada com provedor real. |
| C — aprimoramento de skill | Unitário: comando propõe skill pendente; ciclo de versões SKILL já validado na alpha31. |
| D — estratégias paralelas | Não avançou: continua sem probe pago real. |
| E — persistência | Confirmada no emulador por update sem wipe + force-stop/reabertura. |
| F — regressão | Cobertura unitária anterior mantida; nenhuma regressão nova orgânica introduzida nesta validação. |
| G — troca de modelo | Não validada sem credenciais/modelos reais. |
| H — segurança | Testes de injeção/credenciais da alpha31 mantidos; comandos diretos locais não injetam conteúdo em prompt nem contam como execução. |
| I — eficiência | Métricas brutas continuam disponíveis; não há benchmark causal com/sem aprendizado. |
| J — Android | Parcial: emulator x86_64 API 30 validado; Galaxy A54/ARM64 físico continua pendente. |

## 5. Limitações reais restantes

1. Não há validação física no Samsung Galaxy A54/ARM64.
2. Não há experimento Propose–Probe–Compose com provedor real pago nem troca real de modelo.
3. Comandos naturais determinísticos cobrem frases específicas de gerenciamento; não são compreensão arbitrária de linguagem natural.
4. A comparação visual de múltiplas versões no Evolution Center depende de existir v2 orgânica; a lógica v1→v2 foi validada por teste unitário, mas não houve segunda versão orgânica no emulador.
5. `Registrar avaliação/teste aprovado` é um registro manual de veredito; não substitui teste objetivo automatizado quando houver superfície executável.
6. Normal retrieval/injeção em conversas comuns ainda depende de backend/provedor configurado.
