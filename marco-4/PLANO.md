---
title: "Plano do Marco 4: divisão Hugo × Kelvin"
---

Projeto Vento (Software para Sistemas Ubíquos, UFG). Entrega do Marco 4: **sexta, 27/11/2026**.

## Situação em relação ao PDF do Marco 4

| Item obrigatório | Situação |
|---|---|
| APK integrado | Pronto: código em `marco-4/mobile` |
| Persistência | Pronta: PostgreSQL; a parte temporal (TimescaleDB) era opcional e não foi implementada |
| Testes automatizados | Prontos: unitários e de integração da API (`ApiIntegrationTest`, com PostgreSQL real), mais os do app |
| Documentação de implantação | Pronta: `docs/implantacao.md` |
| Dois produtores, decisão e resposta, mudança de contexto | Prontos: ESP32 e previsão do backend; contexto por localização; configuração de volta ao ESP32 |
| Artigo de 10 a 15 páginas | Feito |
| Vídeo de até 15 min, com todos participando | Feito |

## Decisões de design

1. **Produtor 1: ESP32.** Telemetria que já existe.
2. **Produtor 2: backend Java.** Calcula a previsão de término (dias restantes, data prevista, prioridade) a partir de `ConsumptionCalculator`. Publica o evento `previsao.estoque` para o app por SSE e grava no banco.
3. **Sensor do celular: localização (GPS)** com geofence "em casa" ou "no mercado".
    - O app envia `POST /api/context`.
    - A **mudança de contexto** é o usuário entrar no mercado. Se houver item em ATENCAO/CRITICO e a localização tiver menos de 5 min (validade), o backend gera a lista de compras prioritária e o app notifica.
    - O emulador permite simular a localização.
    - Localização é dado pessoal e deve constar na declaração.
4. **Resposta ao ESP32 (fecha o Marco 3).**
    - O backend publica em `despensa/<deviceId>/config` com QoS 1 e retained, cifrado com AES-GCM como a telemetria.
    - Conteúdo: `configVersion` crescente e parâmetros `thresholdWarning`, `thresholdCritical`, `windowMs`.
    - O ESP32 valida a faixa, rejeita versão antiga (anti-replay), aplica, salva na NVS e responde em `.../config/ack`.
    - O backend marca a config como PENDENTE e depois APLICADA, e o app mostra o estado.
5. **Autorização com dois papéis.**
    - `USER` (app): lê dados, envia contexto e muda só os limiares.
    - `ADMIN` (fora do app): muda `windowMs` e faz reset.
    - O teste de 403 é o USER tentando uma ação de ADMIN.
    - O `SecurityConfig` só aceita GET, HEAD e POST, então os endpoints novos usam POST.

## Contratos para fechar juntos na quarta (cerca de 1 h)

- Config: tópico `despensa/<deviceId>/config`, ack em `.../config/ack`, campos e faixas.
- Previsão: `previsao.estoque`, com `eventId`, `generatedAt` e `validUntil`.
- Contexto: `POST /api/context` com `{lat, lon, accuracy, timestamp}`.
- ACL nova:

```
user esp32-kelvin-01
topic write despensa/+/telemetria
topic write despensa/+/config/ack
topic read  despensa/+/config

user despensa-consumer-java
topic read  despensa/+/telemetria
topic read  despensa/+/config/ack
topic write despensa/+/config
```

## Tarefas do Hugo (backend Java e mobile)

| # | Tarefa | Prazo |
|---|---|---|
| H1 | Subir o app mobile para `marco-4/mobile` (com exemplo de configuração sem segredos) | qua |
| H2 | Dois usuários (USER e ADMIN) com autorização por papel | qua |
| H3 | `ForecastService` + tabela `forecasts` + evento SSE `forecast` | qua/qui |
| H4 | `POST /api/context`, tabela `context_events`, validade de 5 min e `ContextRule` (item crítico + no mercado → lista de compras) | qui |
| H5 | `ConfigPublisher`: `MqttIngest` passa a publicar e assina o `/ack`; tabela `device_config` (PENDENTE → APLICADA, timeout/reenvio); endpoint `POST /api/devices/{id}/config` | qui |
| H6 | Acesso do app ao backend (hoje só `127.0.0.1` e Host `localhost`): `adb reverse tcp:8080 tcp:8080` ou ajustar host permitido; confiar na nossa CA via `network_security_config` | qua |
| H7 | App: login, estoque ao vivo, previsão, lista de compras e envio de configuração; tratar carregamento, falha e resultado | qua–qui |
| H8 | App: sensor de localização, geofence e notificação | qui |
| H9 | Gerar o APK e testar em emulador e celular | qui |
| H10 | Testes: unitários (`ForecastService`, `ContextRule`, `PayloadDecryptor`, builder da config) e de integração (MockMvc 401/403 por papel, repositório com Testcontainers); unitários do app | qui/sex |

## Tarefas do Kelvin (firmware, broker, infra e documentação)

| # | Tarefa | Prazo |
|---|---|---|
| K1 | Firmware: assinar `despensa/<deviceId>/config`, decifrar, validar faixa e versão, aplicar nos limiares (hoje `#define`, passam a variáveis), salvar na NVS e publicar o ack | qua/qui |
| K2 | Firmware: reconectar e receber a config retained (falha e recuperação). O Wokwi pode não manter a NVS entre execuções; a retained cobre isso | qui |
| K3 | Atualizar `acl.txt` e `mosquitto.conf`; script de teste negativo (certificado inválido, publicar em tópico proibido) | qua |
| K4 | TimescaleDB (hypertable). A PK precisa incluir `window_end`, então o `ON CONFLICT` também muda. **Opcional**: se apertar, documentar o modelo de séries temporais e seguir com Postgres | qui |
| K5 | Testes do firmware: validação da config como função pura com teste nativo (PlatformIO/Unity) ou roteiro no Wokwi | qui |
| K6 | Diagrama de arquitetura (componentes e sequência em PlantUML, 2 produtores) e `contract.md` do marco-4 | qui |
| K7 | Documentação de implantação reproduzível (versões, certificados, compose, ordem de execução, credenciais de teste) | qui/sex |
| K8 | Roteiro e evidências de falha e recuperação (derrubar broker ou banco e mostrar o retorno); tabela de testes (passos, esperado, observado, evidência) | sex |

## Tarefas compartilhadas

| # | Tarefa | Quem |
|---|---|---|
| C1 | Artigo de 10 a 15 páginas. Kelvin: introdução, fundamentação, arquitetura, firmware e segurança. Hugo: backend, app, implementação, resultados e limitações. Revisão cruzada | ambos, qui–sex |
| C2 | Integração ponta a ponta: ESP32 → backend → app → config → ESP32 | ambos, qui à tarde |
| C3 | README apontando para tudo, contribuições individuais, declaração de uso de IA, limitações (potenciômetro simulando a célula, localização como dado pessoal etc.) | Kelvin redige, Hugo revisa |
| C4 | Vídeo de até 15 min com os dois falando e link acessível. Ordem: problema e arquitetura, fluxo com app e persistência, testes, contexto, segurança, falha e recuperação | ambos, sex |

## Cronograma

- **Quarta (25/11):** fechar contratos; H1, H2, H6 e K1, K3 em paralelo.
- **Quinta (26/11):** H3 a H5, H7, H8 e K2, K4 a K6; integração às 14h; começar o artigo.
- **Sexta (27/11), manhã:** congelar o código; testes, APK e evidências. **Tarde:** vídeo, artigo em PDF, README e entrega.

## Riscos e pendências

- **Feedback do Marco 3:** o Marco 4 exige atendê-lo e registrar; precisa ser incluído nas tarefas quando disponível.
- **App mobile:** o código não está no repositório; H1 resolve.
- **Carga do Hugo:** a maior. Cortes seguros: K4 (já opcional) e a notificação do H8, mantendo só a lista de compras na tela.
- **Sessão com cookie `__Host-` e CSRF no app:** viável com `OkHttp CookieJar`, mas é a parte mais chata do H6. Alternativa: endpoint de token Bearer.
