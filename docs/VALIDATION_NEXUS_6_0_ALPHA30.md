# Validação NEXUS 6.0 alpha30

Data UTC: 2026-12-10T19:00:00Z
Branch: `devin/1796892277-craft-reverse-engineering`

## Escopo validado

A alpha30 implementa a primeira integração funcional do pipeline Craft Anything de reconstrução:

- inspeção de backends upstream por `ai list`/`ai detect` sem exibir chaves;
- configuração de backend com cópia explícita/confirmada da chave ativa do NEXUS, transmitida somente pelo mapa de ambiente da bridge HTTP autenticada;
- recusa do fallback RUN_COMMAND para configuração de chave, porque ele não protegeria o material de ambiente da mesma forma;
- início do workflow upstream Study → Build → Check → Refine → Ready em processo background gerenciado;
- staging de alvo/pedido em arquivos controlados `control/rebuild-target.txt` e `control/rebuild-request.txt` dentro do caso, em vez de embutir esses textos no shell durável;
- timeout de rebuild de 10 minutos;
- leitura honesta de `rebuild/craft.json` persistido, sem inferir `ready` apenas porque o processo terminou;
- inclusão de backend/stack no id estável do caso, necessária porque o upstream não permite trocar `--build-with` em um projeto já criado;
- inclusão do diretório `bin` do Termux no PATH dos comandos Craft quando disponível, permitindo checks Python em processos iniciados pela bridge.

Esta alpha continua sendo prerelease de engenharia reversa, não a versão estável/final 6.0.

## Testes automatizados

| Verificação | Resultado |
|---|---|
| `testLiteDebugUnitTest` | 1.662 testes, 0 falhas, 0 erros, 1 skipped |
| `testFullDebugUnitTest` | 1.658 testes, 0 falhas, 0 erros, 1 skipped |
| `termux-mcp-server/test_server.py` | 9 testes, 0 falhas |
| `lintLiteRelease` | aprovado |
| `lintFullRelease` | aprovado |
| `assembleLiteRelease` | aprovado |
| `assembleFullRelease` | aprovado |
| Assinatura release manual local | certificado SHA-256 esperado `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a` presente nos dois APKs |
| Alinhamento ZIP | `zipalign -c -p 4` aprovado nos dois APKs assinados |
| Versão do APK lite | `applicationId=com.nexusai.android`, `versionCode=50`, `versionName=6.0.0-alpha30` |
| Atualização no emulador API 30 | APK lite final instalado in-place sobre alpha30 anterior da mesma chave |

Observação de build: a compilação Gradle gerou APK unsigned porque credenciais de release ficam fora do repositório. O APK final foi zipalinhado e assinado localmente com a chave existente fora do repositório; nenhuma senha/chave foi registrada em logs ou no repositório.

## Evidências live no emulador

Ambiente: emulador Android API 30 x86_64, Termux, bridge HTTP localhost autenticada, servidor Termux `1.3.0`, Craft x86_64 Android/NDK em `/data/data/com.termux/files/home/craft-anything-cli`.

### Backend de teste controlado

As execuções de reconstrução usaram um backend OpenAI-compatible determinístico chamado `MockLocal`, hospedado somente em localhost no emulador. Ele emite respostas de ferramenta previsíveis para exercitar o workflow upstream. Essa evidência prova orquestração, processos, persistência, parsing e checks; **não** prova capacidade/qualidade de um modelo real nem fidelidade de reconstrução de software arbitrário.

### Pipeline Deep com alvo nativo real

Comando controlado/manual no Termux, caso `rebuildlive6`, alvo autorizado `target.so` já presente no workspace controlado:

1. o upstream executou `[Study] Looking inside it` com `core target triage`;
2. executou Build, escrevendo `app/main.py` e `app/mechanics.json`;
3. executou três checks: `build`, `app-screenshot`, `mechanics`;
4. `python3 -m compileall` passou;
5. o programa iniciou e desenhou 320×180;
6. `app/mechanics.json` foi legível, mas o próprio Craft registrou que comportamento/runtime não foi medido;
7. status final upstream: `ready` com nota `Ready: 2 of 3 checks pass; 1 comparison remains unverified`;
8. processo Termux final: `exit_code=0`.

Essa é evidência de Study/Build/Check/Ready reais do upstream. Não é evidência de reconstrução perfeita nem de verificação comportamental completa.

### Pipeline iniciado pela UI do APK final alpha30

No APK lite final alpha30, no Reverse Engineering Studio:

1. alvo `-` foi informado para construção sem target;
2. pedido: `make tiny python report app`;
3. stack override: `Python`;
4. backend padrão: `MockLocal` previamente configurado no ambiente controlado;
5. `Start reconstruction` iniciou o processo gerenciado `7b9efc77-5654-484b-a6dc-10e9ea2c1865` / pid 15002;
6. o comando persistido usou `control/rebuild-target.txt` e `control/rebuild-request.txt` em vez de conter o pedido em plaintext;
7. o processo terminou `exit_code=0`;
8. o log upstream registrou Build, `build` e `app-screenshot` passando, depois `[Ready] Ready: all 2 checks pass`;
9. `rebuild/craft.json` persistiu `status=ready`, `stack=Python`, `note=Ready: all 2 checks pass`;
10. a UI leu o manifest e exibiu `status: ready`, checks e a frase de que Ready vem do manifest persistido, nunca inferido pelo NEXUS.

Caso UI: `rebuild-8c782189b73e407d`. Captura local auxiliar: `/home/ubuntu/releases/alpha30/rebuild-status-ui-alpha30.png` na máquina de validação.


### Refine real após falha controlada

Caso `refinelive1`, processo `31ab9974`, usando o mesmo backend determinístico controlado em modo de falha proposital:

1. o primeiro Build escreveu um `main.py` deliberadamente inválido;
2. o check `python3 -m compileall` falhou com `SyntaxError: invalid syntax`;
3. o upstream entrou em `[Build] Improving the build`;
4. a segunda resposta reescreveu `main.py` corrigido;
5. o segundo ciclo de checks passou `build` e `app-screenshot`;
6. status final: `[Ready] Ready: all 2 checks pass`, `exit_code=0`.

Isso valida o ciclo Refine real do upstream em condição controlada. Não é evidência de modelo real nem de correção semântica arbitrária.

### Falha real encontrada e corrigida durante validação

A primeira tentativa pela UI sem `build_with` escolheu automaticamente `Rust + egui (eframe)` e falhou honestamente porque `cargo` não está instalado no Termux do emulador. Ao tentar repetir o mesmo caso com `--build-with Python`, o upstream recusou corretamente: `--build-with is for new projects; a project keeps the stack it was built with`. A integração foi corrigida para incluir backend/stack no id estável do caso, permitindo nova variante sem reutilizar incorretamente o projeto anterior.

## Artefatos finais locais

| Artefato | Tamanho | SHA-256 |
|---|---:|---|
| `NexusAI-6.0.0-alpha30.apk` | 6.895.282 bytes | `99d8d706054a37c4715153897c37375d06600b49edc2e4cd6c6a419538608371` |
| `NexusAI-6.0.0-alpha30-full.apk` | 19.362.679 bytes | `925e02d6fccf98ca06d604ed688467e14059a02dfca9c52ec6bda874441d4a38` |

## Limitações

- validação live feita em emulador x86_64, não no Galaxy A54 ARM64 físico;
- o binário ARM64 Craft continua compilado/pinado, mas ainda não executou em hardware ARM64 físico;
- o backend usado foi determinístico/controlado; falta validação com provedor de IA real, custo/tempo/qualidade e chave copiada pela UI;
- o pipeline target-free validado pela UI prova Build/Check/Ready, mas não Study de um alvo; Study foi validado separadamente no caso Deep manual com `.so`;
- a mecânica/comportamento do caso Deep permaneceu explicitamente não medida pelo upstream;
- target local em pasta ainda não é copiado recursivamente pelo staging binário atual; arquivos binários individuais são o caminho validado;
- o servidor Termux precisa estar atualizado e a bridge HTTP autenticada disponível; fallback RUN_COMMAND não suporta processos canceláveis nem configuração segura de chave;
- não há ainda validação de um modelo decidindo espontaneamente usar `craft_rebuild_*` em conversa real;
- Ghidra/JADX/Apktool/Frida/adb/browser avançado, jogos/web, roteamento remoto dedicado e validação física permanecem pendentes;
- esta alpha não deve ser tratada como versão estável/final 6.0.
