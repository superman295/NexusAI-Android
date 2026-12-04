# Validação NEXUS AI 5.3.0

## Escopo validado

- subagentes headless supervisionados sem substituir o agente principal;
- reutilização automática do mesmo `ModelClient` autenticado da execução atual;
- limite de paralelismo, fila, cancelamento, status, ações, tokens, resultados e erros;
- ferramentas somente leitura para arquivos, memória técnica, self-awareness e índice de código;
- instruções para uso apenas em trabalho paralelizável substancial e reconciliação pelo agente principal;
- cartão de visibilidade/cancelamento na Central NEXUS.

## Testes automatizados

`testDebugUnitTest`: **1.414 testes, 0 falhas, 0 erros, 1 skipped**.

`lintRelease` e `assembleRelease`: aprovados.

Atualização sem desinstalar validada no emulador: 5.2.0 → 5.3.0 com `adb install -r`, retorno Success; `firstInstallTime=2026-12-03 01:46:26` preservado, `versionCode=13`, `versionName=5.3.0`. O app também abriu após a instalação (`pidof` retornou processo ativo).

SHA-256 do APK assinado: `a2fc2ac3d70dfa697b1ff3bd60f9f547c3ecde922bff14a4e13c4374bb36f73f`.

## Limitações de validação

- Não há credenciais reais de provedores neste ambiente; reutilização da conexão foi validada estruturalmente e por clientes falsos nos testes, não por chamadas externas reais.
- A validação final com conta ChatGPT/API real, cota compartilhada e limites do provedor deve ocorrer no Galaxy A54 do usuário.
