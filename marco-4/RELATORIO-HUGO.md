# Relatório da parte do Hugo (atualizado em 29/11/2026)

Escopo: backend Java, aplicativo Android e testes, seguindo o `docs/contract.md` do Kelvin. A configuração remota (backend → ESP32) foi feita em 29/11. Como executar: [README.md](README.md).

## O que está pronto

| Item | Situação | Onde |
|---|---|---|
| Papéis USER e ADMIN, com a regra de acesso de `/api/devices/*/config/admin` | Pronto | `SecurityConfig.java`, `AuthorizationTest.java` |
| **Configuração remota**: o app muda os limiares, o backend publica cifrado (QoS 1, retida), o ESP32 aplica e confirma; estados PENDENTE, APLICADA e REJEITADA; reenvio após 60 s (até 3 vezes) e envio assim que o broker volta | Pronto, no contrato do Kelvin | `config/`, `DeviceConfigController.java`, `db/init/003-configuracao.sql` |
| Previsão de estoque (segundo produtor), por SSE e em `GET /api/forecasts` | Pronto, no contrato do Kelvin | `forecast/` |
| Contexto por localização e lista de compras | Pronto, no contrato do Kelvin | `context/`, `POST /api/context` |
| Tabelas `forecasts` e `context_events` e permissões do usuário `vento_app` | Pronto | `db/init/` |
| Docker com duas contas (`app` e `admin`) | Pronto | `docker/preparar.sh`, `docker-compose.yml` |
| Aplicativo Android (login, estoque, previsão, compras, GPS, notificação, falha e reconexão, **aba Ajustes** para os limiares) | Pronto | `mobile/` |
| Vários mercados (`context.markets[N]`) e frescor do dado pelo horário de chegada, não pelo relógio do ESP32 | Pronto | `ContextProperties.java`, `WeightSample.java` |
| Testes | 98 no backend (8 de integração da API) e 22 no app | `src/test`, `mobile/app/src/test` |

## Verificado nesta rodada

Pilha do Kelvin no Docker (banco, broker com a ACL nova e meu backend) + simulador do ESP32 + emulador Android:

- `docker compose up --build -d` sobe tudo; a preparação gera os certificados e os dois hashes; o backend conecta ao broker e assina a telemetria.
- Previsão: taxas de 100, 60 e 40 g/dia, dias restantes 4,0, 2,0 e 0,8; prioridades `NORMAL`, `ALTA`, `ALTA`; `validUntil` 1 hora depois de `generatedAt`.
- Contexto: em casa, `atMarket: false` e lista vazia; no mercado, `atMarket: true` com os itens `CRITICO` e `ATENCAO`.
- Autorização: sem sessão 401; conta do app em `/api/admin/...` e em `/config/admin`, 403; conta admin, 200.
- App no emulador (API 36): login com a conta `app`, previsão na aba Estoque, "No mercado" com a lista na aba Compras (capturas em `docs/evidencias/app_backend`).

## Verificado na configuração remota (29/11)

Fluxo completo com o firmware do Kelvin no Wokwi, o backend no Docker e o app no emulador:

- No app, aba **Ajustes**, mudei o limite de atenção para 230 g e toquei em "Enviar ao dispositivo": a tela mostra "Versão 5 enviada. Aguardando o dispositivo confirmar…" e, em poucos segundos, "Versão 5 aplicada pelo dispositivo" (capturas `app-ajustes-pendente.png` e `app-ajustes-aplicada.png`). Quem confirmou foi o firmware real: o simulador estava parado.
- Papéis: o app (USER) em `/config/admin` recebe 403; o admin muda `windowMs` e recebe 202; valor fora da faixa recebe 400; sem login 401, sem token CSRF 403.
- Falha e recuperação: com o broker parado, o pedido é aceito (202) e fica PENDENTE; ao religar o broker, o backend envia a versão sozinho. Um ESP32 que conecta depois recebe a configuração retida e confirma (testado com `tools/Sim.java ... device`).
- O banco guarda cada mudança de estado como linha nova (o usuário `vento_app` não faz UPDATE): `select * from device_config order by id`.

## Mudanças em relação à versão anterior do meu trabalho

- Previsão: `priority` agora é `ALTA` (3 dias ou menos) ou `NORMAL`, e nula sem consumo; `predictedEndDate`; validade de 1 hora.
- Contexto: pedido com `accuracy` e `timestamp`; resposta com `atMarket` e `shoppingList` como lista. A lista só sai no mercado e só traz itens em `ATENCAO` ou `CRITICO`.
- O app compila contra `marco-4/certs/ca.crt` (antes `marco-3`).
- O backend do Kelvin (`Config.java`, compose e Dockerfile) foi mantido.

## Pendências

1. **Banco já criado**: o script `003-configuracao.sql` só roda na criação do banco. Em um banco existente: `docker exec vento-postgres psql -U vento -d vento -f /docker-entrypoint-initdb.d/003-configuracao.sql`.
2. Se o banco for apagado, a versão da configuração volta a 1 e o ESP32 com versão maior salva a recusa (`VERSAO_ANTIGA`): apague também a NVS do ESP32 (limitação já descrita no contrato).
3. O app só altera os dois limiares; `windowMs` e o reset são do ADMIN, fora do app, por decisão de projeto.
4. **APK**: o app confia só na CA do `certs/` da máquina que o compilou. Para a demonstração, gerar o APK depois dos certificados finais.
5. Sessões e bloqueio de login ficam em memória: reiniciar o backend desloga o app.
6. Uma localização enviada em menos de 20 s do envio anterior é descartada: a mudança de contexto pode levar até cerca de 30 s.
7. Testado só em emulador (não em celular físico).
8. Falta, para os dois: artigo, vídeo, registro do feedback do Marco 3, contribuições individuais e declaração de uso de IA. O stash antigo (`git stash list`) pode ser descartado: tudo dele está na árvore.
