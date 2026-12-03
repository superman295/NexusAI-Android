# Validação NEXUS AI 5.2.0

## Escopo validado

- ciclo agentico universal com plano estruturado, critérios, etapas, evidências e revisão;
- bloqueio determinístico de finalização sem revisão após múltiplas ações;
- restauração das ferramentas nativas de dados do telefone;
- monitor proativo de reuniões encerradas no calendário;
- painel da Central NEXUS exibindo fase, progresso, critérios, etapas, evidências e revisão.

## Testes automatizados

Execução local final registrada até agora:

- `compileDebugKotlin` e `compileReleaseKotlin`: aprovados.
- `testDebugUnitTest`: 1.411 testes, 0 falhas, 0 erros, 1 skipped.
- `assembleRelease`: aprovado; APK ARM64 gerado e assinado manualmente com o mesmo certificado público das releases anteriores.
- SHA-256 do APK: `3afae9ce0d849cd5a398ed61669da7e45881912c497670e58395bac6f697400a`.
- Certificado SHA-256: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
- Atualização sem desinstalar validada no emulador: `adb install -r` retornou Success; `firstInstallTime=2026-12-03 01:46:26` foi preservado; `versionCode=12`, `versionName=5.2.0`, `lastUpdateTime=2026-12-03 16:09:42`.
- `lintRelease`: aprovado.

## Limitações de validação

- Não há credenciais reais de provedores neste ambiente; o comportamento de modelos externos em produção deve ser observado no Galaxy A54 do usuário.
- O calendário real do Galaxy A54 e permissões específicas da One UI precisam ser confirmados no aparelho físico.
