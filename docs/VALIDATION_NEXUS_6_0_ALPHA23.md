# Validação NEXUS 6.0 alpha23

Data UTC: 2026-12-10T05:25:43Z
Commit de validação: `06ae1b0e42136e7181aa5d4a431987c96c46dd2d` antes deste documento

## Escopo validado

A alpha23 corrige a criação/importação simples de projetos e adiciona confirmação segura de remoção:

- quando o campo de diretório permanece como a raiz padrão `/storage/emulated/0/NexusAIProjects`, o NEXUS cria/importa uma subpasta derivada do nome do projeto;
- quando o usuário altera o campo, o caminho continua sendo tratado como o diretório exato do workspace;
- o formulário explica esse comportamento em português;
- falhas de criação/importação são exibidas sem derrubar o aplicativo;
- um caminho já importado não gera workspace duplicado;
- remover um projeto agora exige confirmação e informa que arquivos do diretório não são apagados;
- a remoção confirmada limpa registro, checkpoints e saída visível do workspace no NEXUS.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.633 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.633 testes, 0 falhas, 0 erros, 1 skipped |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão dos APKs | `applicationId=com.nexusai.android`, `versionCode=43`, `versionName=6.0.0-alpha23` |
| Atualização no emulador API 30 | 6.0.0-alpha22 (`versionCode=42`) → 6.0.0-alpha23 (`versionCode=43`) instalada in-place com o APK final, preservando `firstInstallTime=2026-12-09 23:34:46`; `lastUpdateTime=2026-12-10 05:23:43` |

## Validação live no emulador

Ambiente: emulador Android API 30 x86_64, APK lite final assinado, registro de projetos do emulador controlado/esvaziado apenas para o teste.

Fluxo executado com automação adb/uiautomator no APK final:

1. abertura da aba Projetos;
2. preenchimento apenas do nome `alpha23simple`, mantendo o diretório padrão;
3. criação/importação confirmada na interface;
4. verificação externa de que `/storage/emulated/0/NexusAIProjects/alpha23simple` foi criado;
5. nova tentativa com o mesmo nome/diretório padrão;
6. verificação da mensagem de duplicidade `Este diretório já está importado como 'alpha23simple'`;
7. toque em Remover;
8. verificação do diálogo de confirmação em português e da promessa de preservar arquivos;
9. cancelamento da remoção e verificação de que o workspace permaneceu;
10. nova remoção com confirmação;
11. verificação da mensagem `Workspace do projeto removido; os arquivos foram mantidos`;
12. verificação externa de que o diretório físico continuou existindo.

Marcador final observado: `PROJECT_IMPORT_ALPHA23_VALIDATION_PASS`.

Captura de tela final: `/tmp/nexus-a23-project-import.png`, SHA-256 `1fd0a63297d68d950c8ba3c6e3c38a84ad03f725b37466510178c0e2ed3227df`.

## Artefatos finais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha23.apk` | 6.813.362 bytes | `faa5de0f29143a5112b2da00b70f0a7c474c8cc2202f72ca53e742180eea0291` |
| `NexusAI-6.0.0-alpha23-full.apk` | 19.280.759 bytes | `8dca097161bcad1708405e0c22a1d7977d88c652c1c417305bcc12a13d6f7f0b` |

## Limitações

- a validação live foi feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- o fluxo validou criação/importação simples, duplicidade e remoção; não revalidou analyze/diff/test/build da alpha22;
- o formulário não executa validação de permissões Android antes da gravação além do erro real retornado pelo armazenamento;
- projetos vazios criados pela forma simples permanecem com tipo inicial `CUSTOM` até uma análise posterior;
- a interface ainda possui outras telas legadas que precisam de revisão editorial/visual mais ampla;
- validações com credenciais reais de provedores/GitHub e dispositivo físico continuam pendentes.
