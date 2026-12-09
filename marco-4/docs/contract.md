# Contrato de Evento: Despensa Inteligente

## Versão atual da telemetria: 2 (desde o Marco 3)

Este contrato descreve o evento de telemetria publicado pelo ESP32 (simulado no Wokwi, com 3 potenciômetros simulando 3 células de carga), definido no Marco 3 e mantido no Marco 4. Ele evolui o contrato da versão 1 (Marco 2) e continua implementando o evento E1 definido na Atividade 2, agora como resumo de janela de tempo. As extensões do Marco 4 (configuração remota, confirmação, previsão, contexto e fila de reenvio) estão a partir da seção "Marco 4: previsão, contexto e configuração remota".

A versão 1 permanece documentada na pasta `marco-2` e não foi alterada.

## Transporte

| Item | Valor |
|---|---|
| Protocolo | MQTT |
| Broker | Mosquitto local, com persistência de mensagens ativada |
| Tópico de publicação | `despensa/{entityId}/telemetria` (exemplo: `despensa/pote-cafe-01/telemetria`) |
| Tópico de assinatura do consumidor | `despensa/+/telemetria` |
| QoS | 1, na publicação e na assinatura |
| Sessão do consumidor | Persistente (`cleanSession` falso, `clientId` fixo) |
| Formato | JSON, UTF-8, um evento por mensagem, uma mensagem por célula |
| Frequência | 1 resumo a cada 30 s por célula, mais 1 evento a cada mudança de estado |
| Produtor | ESP32 (`esp32-kelvin-01`), com 3 células (`pote-cafe-01`, `pote-cafe-02`, `pote-cafe-03`) |
| Consumidor | `consumer-java` (aplicação Spring Boot: exibe, descarta duplicatas, grava no PostgreSQL e em `logs/events.jsonl`, e expõe a API do dashboard) |

A segurança usa mTLS e conteúdo cifrado. Os campos descritos aqui são o texto claro antes da cifragem.

## Tipo de evento

`estoque.avaliacao`

## Campos

| Campo | Tipo | Descrição |
|---|---|---|
| schemaVersion | number | Versão do contrato. Atual: `2` |
| eventId | string | Identificador único do evento: `{deviceId}-{entityId}-{bootId}-{sequence}`. É a chave de duplicata |
| eventType | string | Sempre `estoque.avaliacao` |
| reason | string | Motivo do envio: `WINDOW_SUMMARY` (janela de 30 s fechou) ou `STATE_CHANGE` (mudança de estado) |
| deviceId | string | Identificador do dispositivo (`esp32-kelvin-01`) |
| entityId | string | Célula e recipiente monitorados (exemplo: `pote-cafe-01`) |
| bootId | string | Número aleatório de 8 caracteres hexadecimais, sorteado a cada partida do ESP32 |
| sequence | number | Contador por célula, iniciado em 1 a cada partida. Serve para detectar perda e para compor o `eventId` |
| windowStart | string | Início da janela, ISO 8601 UTC (`YYYY-MM-DDTHH:MM:SSZ`), obtido via SNTP |
| windowEnd | string | Fim da janela, no mesmo formato |
| unit | string | Unidade de medida (`g`) |
| lastValue | number ou null | Última leitura válida da janela, em gramas (inteiro) |
| avgValue | number ou null | Média das leituras válidas da janela, com uma casa decimal |
| minValue | number ou null | Menor leitura válida da janela |
| maxValue | number ou null | Maior leitura válida da janela |
| readingsCount | number | Total de leituras (válidas e inválidas) na janela |
| invalidCount | number | Quantas dessas leituras eram inválidas |
| state | string | Estado da célula ao fechar a janela: `NORMAL`, `ATENCAO`, `CRITICO` ou `INVALIDO` |

## Exemplos

Resumo periódico:

```json
{
  "schemaVersion": 2,
  "eventId": "esp32-kelvin-01-pote-cafe-01-a3f9c21e-12",
  "eventType": "estoque.avaliacao",
  "reason": "WINDOW_SUMMARY",
  "deviceId": "esp32-kelvin-01",
  "entityId": "pote-cafe-01",
  "bootId": "a3f9c21e",
  "sequence": 12,
  "windowStart": "2026-11-01T20:30:00Z",
  "windowEnd": "2026-11-01T20:30:30Z",
  "unit": "g",
  "lastValue": 212,
  "avgValue": 214.6,
  "minValue": 208,
  "maxValue": 221,
  "readingsCount": 30,
  "invalidCount": 0,
  "state": "NORMAL"
}
```

Mudança de estado (janela parcial):

```json
{
  "schemaVersion": 2,
  "eventId": "esp32-kelvin-01-pote-cafe-01-a3f9c21e-13",
  "eventType": "estoque.avaliacao",
  "reason": "STATE_CHANGE",
  "deviceId": "esp32-kelvin-01",
  "entityId": "pote-cafe-01",
  "bootId": "a3f9c21e",
  "sequence": 13,
  "windowStart": "2026-11-01T20:30:30Z",
  "windowEnd": "2026-11-01T20:30:41Z",
  "unit": "g",
  "lastValue": 144,
  "avgValue": 146.2,
  "minValue": 138,
  "maxValue": 151,
  "readingsCount": 11,
  "invalidCount": 0,
  "state": "ATENCAO"
}
```

Célula inválida (sem estatísticas):

```json
{
  "schemaVersion": 2,
  "eventId": "esp32-kelvin-01-pote-cafe-02-a3f9c21e-4",
  "eventType": "estoque.avaliacao",
  "reason": "STATE_CHANGE",
  "deviceId": "esp32-kelvin-01",
  "entityId": "pote-cafe-02",
  "bootId": "a3f9c21e",
  "sequence": 4,
  "windowStart": "2026-11-01T20:31:00Z",
  "windowEnd": "2026-11-01T20:31:12Z",
  "unit": "g",
  "lastValue": null,
  "avgValue": null,
  "minValue": null,
  "maxValue": null,
  "readingsCount": 12,
  "invalidCount": 12,
  "state": "INVALIDO"
}
```

## Regras da janela de envio

1. **Leitura:** o ESP32 lê cada célula 1 vez por segundo.
2. **Validade:** leitura entre 10 g e 480 g (inclusive) é válida. Fora disso é inválida.
3. **Estatísticas:** `lastValue`, `avgValue`, `minValue` e `maxValue` consideram só leituras válidas. Se a janela não tiver nenhuma, os quatro campos vão como `null`, e `invalidCount` igual a `readingsCount` indica o motivo.
4. **Fechamento por tempo:** ao fim da janela, o ESP32 gera o evento `WINDOW_SUMMARY`, coloca-o na fila de reenvio e abre uma janela nova. O tamanho da janela é de 30 s por padrão e pode ser alterado pela configuração remota (`windowMs`, entre 10 e 120 s).
5. **Fechamento por estado:** toda mudança de estado fecha a janela na hora, gera o evento `STATE_CHANGE` (janela parcial), coloca-o na fila de reenvio e abre uma janela nova. O campo `state` do evento é o estado novo.
6. **Sem sobreposição:** o `windowStart` de uma janela é igual ao `windowEnd` da anterior.
7. **Independência entre células:** cada célula tem a própria janela, a própria máquina de estados e o próprio `sequence`.

## Regras que definem o campo `state`

Limiares, histerese e persistência são os mesmos da versão 1. A diferença é a entrada: as regras são avaliadas sobre a **leitura instantânea de 1 s**, e não sobre a média da janela.

| Transição | Condição (leitura de 1 s) |
|---|---|
| NORMAL para ATENCAO | Abaixo de 150 g por 10 s contínuos |
| ATENCAO para NORMAL | Acima de 170 g |
| ATENCAO para CRITICO | Abaixo de 50 g por 10 s contínuos |
| CRITICO para ATENCAO | Acima de 70 g |
| Qualquer estado para INVALIDO | Abaixo de 10 g ou acima de 480 g |
| INVALIDO para NORMAL | Leitura volta à faixa válida |

Toda transição da tabela gera um evento `STATE_CHANGE`.

## Regra de duplicata

O QoS 1 garante entrega pelo menos uma vez, então o consumidor pode receber a mesma mensagem mais de uma vez. O consumidor descarta qualquer `eventId` já recebido.

O `sequence` volta a 1 quando o ESP32 reinicia. Para que isso não gere colisão com eventos antigos, o `eventId` inclui o `bootId`, que muda a cada partida.

## Relação com a Atividade 2

| Aspecto | Atividade 2 (sistema completo) | Marco 2 (v1) | Marco 3 (v2) |
|---|---|---|---|
| Sensor | Célula de carga com HX711 | 1 potenciômetro (D34) | 3 potenciômetros simulando 3 células |
| Evento produzido | E1 e E2 | Apenas E1 | Apenas E1 |
| Frequência do E1 | A cada leitura | 1 por segundo | Resumo a cada 30 s e evento por mudança de estado |
| Validação de faixa | Backend descarta valor inválido | ESP32 classifica e publica | ESP32 classifica e publica (conta em `invalidCount`) |
| Duplicidade | Backend (`deviceId` + `sequence`) | Não implementado | Consumidor, por `eventId` com `bootId` |
| Eventos atrasados (`late-events`) | Backend | Não implementado | Não implementado |
| Consumidor | Backend Spring Boot + PostgreSQL | Consumer Java simples | `consumer-java` em Spring Boot com PostgreSQL, Spring Security e consumo diário (a janela deslizante de 7 dias e a previsão de término ficam para o backend completo) |
| QoS | 1 | 0 | 1, com sessão persistente |
| Buffer offline no ESP32 | Memória flash | Não implementado | Não implementado |
| Timestamp | ISO 8601 UTC | ISO 8601 UTC via SNTP | ISO 8601 UTC via SNTP, em `windowStart` e `windowEnd` |

A janela de envio do ESP32 (30 s) não substitui a janela de consumo deslizante de 7 dias da Atividade 2. A de envio reduz o tráfego, e cada resumo recebido vira um ponto da janela de consumo, calculada no backend.

## Mudanças em relação à versão 1

| Item | v1 | v2 |
|---|---|---|
| `schemaVersion` | 1 | 2 |
| `eventId` | `{deviceId}-{sequence}` | `{deviceId}-{entityId}-{bootId}-{sequence}` |
| Peso | `value` (leitura instantânea) | `lastValue`, `avgValue`, `minValue`, `maxValue` |
| Tempo | `eventTimestamp` | `windowStart` e `windowEnd` |
| Tópico | `despensa/pote-cafe-01/telemetria` (exato) | `despensa/{entityId}/telemetria`, assinado com `despensa/+/telemetria` |
| QoS | 0 | 1 |
| Células por dispositivo | 1 | 3 |
| Campos novos | não existiam | `reason`, `bootId`, `readingsCount`, `invalidCount` |
| Campos removidos | `value`, `eventTimestamp`, `persisted_ms`, `notified`, `valid` | `notified` saiu junto com o buzzer. `valid` foi substituído por `invalidCount` e `state`. `persisted_ms` saiu porque o resumo já carrega o período |
| LEDs e buzzer | Presentes | Removidos |

## Condições de falha consideradas

1. **Consumidor iniciado com o broker indisponível:** o consumer tenta reconectar a cada 5 segundos até conseguir. Ao conectar, assina o tópico e passa a persistir os eventos. Após a primeira conexão, uma queda do broker é tratada pela reconexão automática do cliente Paho.
2. **Consumidor fora do ar com o ESP32 publicando:** como a sessão é persistente e o QoS é 1, o broker guarda as mensagens e as entrega quando o consumidor volta. Mensagens reentregues são descartadas pela regra de duplicata, caso já tenham sido processadas.
3. **Broker fora do ar com o ESP32 publicando:** o ESP32 continua lendo, guarda os eventos na fila de reenvio (seção "Fila de reenvio do ESP32") e os publica em ordem quando reconecta, com o `eventId` e os horários originais.

# Marco 4: previsão, contexto e configuração remota

As seções acima continuam válidas para a telemetria (`schemaVersion: 2`). No Marco 4, o conteúdo da telemetria segue cifrado com AES-256-GCM, como no Marco 3.

Os itens abaixo são o acordo a ser implementado.

## Tópicos e permissões

| Tópico | Sentido | QoS | Retida |
|---|---|---|---|
| `despensa/{entityId}/telemetria` | ESP32 → backend | 1 | Não |
| `despensa/{deviceId}/config` | Backend → ESP32 | 1 | Sim |
| `despensa/{deviceId}/config/ack` | ESP32 → backend | 1 | Não |

ACL (`acl.txt`):

```
user esp32-kelvin-01
topic write despensa/+/telemetria
topic write despensa/+/config/ack
topic read despensa/+/config

user despensa-consumer-java
topic read despensa/+/telemetria
topic read despensa/+/config/ack
topic write despensa/+/config
```

Configuração e confirmação são cifradas com a mesma chave e o mesmo formato da telemetria: IV de 12 bytes, texto cifrado e etiqueta de 16 bytes.

## Configuração (backend → ESP32)

```json
{
  "schemaVersion": 1,
  "eventType": "dispositivo.config",
  "deviceId": "esp32-kelvin-01",
  "configVersion": 3,
  "thresholdWarning": 150,
  "thresholdCritical": 50,
  "windowMs": 30000
}
```

| Campo | Regra | Padrão |
|---|---|---|
| `thresholdCritical` | Inteiro, no mínimo 20 g | 50 |
| `thresholdWarning` | Inteiro, de `thresholdCritical + 20` até 460 g | 150 |
| `windowMs` | Inteiro, de 10000 a 120000 | 30000 |
| `configVersion` | Inteiro crescente por dispositivo, começando em 1 | 0 no ESP32 sem configuração salva |

Regras:

1. A configuração vale para as 3 células e é sempre enviada completa.
2. Histerese: o ESP32 volta de ATENCAO para NORMAL acima de `thresholdWarning + 20` e de CRITICO para ATENCAO acima de `thresholdCritical + 20`.
3. `eventType` ou `deviceId` diferente do esperado, ou mensagem que não decifra: ignorar, sem confirmação.
4. Versão maior que a salva: validar, aplicar, salvar na NVS e confirmar.
5. Versão igual à salva: não reaplicar, apenas reenviar a confirmação `APLICADA`.
6. Versão menor que a salva: rejeitar com `VERSAO_ANTIGA`.
7. Valor fora da faixa: rejeitar a mensagem inteira com `FORA_DA_FAIXA`, mantendo a configuração atual.
8. Reset: o backend envia os valores padrão com uma versão nova.

## Confirmação (ESP32 → backend)

```json
{
  "schemaVersion": 1,
  "eventType": "dispositivo.config.ack",
  "deviceId": "esp32-kelvin-01",
  "configVersion": 3,
  "status": "APLICADA",
  "reason": null,
  "bootId": "a3f9c21e"
}
```

| Campo | Valores |
|---|---|
| `configVersion` | Versão da mensagem recebida |
| `status` | `APLICADA` ou `REJEITADA` |
| `reason` | `null`, `FORA_DA_FAIXA` ou `VERSAO_ANTIGA` |

Estados no backend: `PENDENTE`, `APLICADA` e `REJEITADA`. Sem confirmação em 60 s, o backend reenvia a mesma versão, no máximo 3 vezes. Depois disso, ela continua `PENDENTE`.

## API de configuração

| Rota | Papel | Corpo |
|---|---|---|
| `GET /api/devices/{id}/config` | USER ou ADMIN | Sem corpo. Retorna a última configuração e o estado |
| `POST /api/devices/{id}/config` | USER ou ADMIN | `{"thresholdWarning":150,"thresholdCritical":50}` |
| `POST /api/devices/{id}/config/admin` | ADMIN | `{"windowMs":30000}` ou `{"reset":true}` |

Respostas: `202` com `configVersion` e `status`, `400` para valor inválido, `401` sem login e `403` sem permissão ou sem token CSRF. O teste de autorização é um USER chamando a rota `/admin` e recebendo `403`.

## Previsão de estoque (backend → app)

Evento SSE com nome `forecast`, em `GET /api/stream`:

```json
{
  "eventId": "0b8f6c1e-5a43-4a8e-9d0a-2f6c9a1b7e10",
  "eventType": "previsao.estoque",
  "entityId": "pote-cafe-01",
  "generatedAt": "2026-11-27T12:00:00Z",
  "validUntil": "2026-11-27T13:00:00Z",
  "daysRemaining": 2.5,
  "predictedEndDate": "2026-11-30",
  "priority": "ALTA"
}
```

`priority` é `ALTA` quando `daysRemaining` é menor ou igual a 3 e `NORMAL` nos demais casos. A previsão vale por 1 hora. Sem consumo medido, `daysRemaining`, `predictedEndDate` e `priority` são `null`.

## Contexto de localização (app → backend)

`POST /api/context`, com login e token CSRF:

```json
{ "lat": -16.6000, "lon": -49.2600, "accuracy": 15, "timestamp": "2026-11-27T12:00:00Z" }
```

Resposta:

```json
{ "atMarket": true, "shoppingList": [ { "entityId": "pote-cafe-01", "state": "CRITICO" } ] }
```

Regras:

1. O backend decide se o usuário está no mercado, comparando a distância até as coordenadas do `consumer.properties`: `context.markets[N].lat`, `context.markets[N].lon` e `context.markets[N].radius-meters` (padrão 150; vários mercados, estar em qualquer um conta).
2. Localização com mais de 5 min é considerada vencida e não gera lista.
3. A lista contém os itens em `ATENCAO` ou `CRITICO` e só é preenchida quando o usuário está no mercado.
4. A localização é dado pessoal e deve constar na declaração do projeto.

## Fila de reenvio do ESP32

O ESP32 não publica o evento diretamente. Ao fechar a janela, ele monta o JSON do evento (com `eventId`, `windowStart` e `windowEnd`) e o coloca em uma fila, e a próxima janela começa em seguida. O evento só sai da fila depois que o broker aceita a publicação (QoS 1).

1. Se a publicação falhar ou o broker estiver fora do ar, o evento permanece na fila, e o ESP32 continua lendo as células.
2. O reenvio é feito em ordem, do mais antigo para o mais novo, e o evento mantém o `eventId` e os horários originais. O consumidor descarta repetições pela regra de duplicata.
3. A fila guarda até 30 eventos (cerca de 5 minutos em operação normal, com três células e janela de 30 s). Quando enche, descarta o mais antigo e registra o aviso no serial.
4. A fila fica na RAM e não sobrevive a um reinício do ESP32.
5. O ESP32 tenta reconectar ao broker a cada 2 s, sem interromper as leituras.

## Limitação conhecida

Se o banco for apagado, a versão volta a 1 e o ESP32 com uma versão maior salva rejeita a configuração. Nesse caso, apague também a NVS do ESP32.

# Estado da configuração no banco 

O usuário `vento_app` tem apenas `SELECT` e `INSERT`. Para manter essa restrição, **não use `UPDATE`**: cada mudança de estado é uma nova linha, e o estado atual é a linha mais recente do dispositivo. A tabela é a `device_config` do plano.

Arquivo: `db/init/003-configuracao.sql`

```sql
CREATE TABLE device_config (
    id                 BIGSERIAL   PRIMARY KEY,
    device_id          TEXT        NOT NULL,
    config_version     INTEGER     NOT NULL,
    threshold_warning  INTEGER     NOT NULL,
    threshold_critical INTEGER     NOT NULL,
    window_ms          INTEGER     NOT NULL,
    situacao           TEXT        NOT NULL CHECK (situacao IN ('PENDENTE', 'APLICADA', 'REJEITADA')),
    motivo             TEXT,
    registrado_em      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX device_config_recente ON device_config (device_id, id DESC);

GRANT SELECT, INSERT ON device_config TO vento_app;
GRANT USAGE ON SEQUENCE device_config_id_seq TO vento_app;
```

Os scripts de `db/init` só rodam na criação do banco. Em um banco já criado, execute uma vez, dentro de `marco-4`:

```powershell
docker exec vento-postgres psql -U vento -d vento -f /docker-entrypoint-initdb.d/003-configuracao.sql
```
# Extensões do backend (implementadas)

Campos e regras que o backend acrescentou sem mudar o acordo acima. Quem lê só o contrato continua funcionando.

## Previsão (`previsao.estoque`)

Além dos campos do contrato, o evento traz `schemaVersion` (1), `producer` (`backend-java`), `basedOnEventId`, `unit`, `currentGrams`, `avgDailyConsumptionGrams`, `state` e `stale` (última leitura com mais de 2 min: o sensor pode estar offline).

- Taxa: média diária de consumo dos últimos 7 dias, contando só dias com 2 ou mais leituras válidas.
- `daysRemaining = currentGrams / taxa`, com 1 casa; `predictedEndDate = hoje + floor(daysRemaining)`.
- Leituras atrasadas (mais de 2 min, reentrega depois de queda ou leitura do banco na partida) não geram evento. Um novo evento sai quando o estado da célula muda ou passam 60 s do último.
- Também calculada na hora em `GET /api/forecasts` e `GET /api/cells/{id}/forecast`. Gravada na tabela `forecasts`.

## Contexto (`POST /api/context`)

Resposta com campos extras: `context` (`EM_CASA`, `NO_MERCADO`, `EM_TRANSITO` ou `DESCONHECIDO`), `changed`, `ignoredReason`, `validUntil` e `shouldNotify` (no mercado e com pelo menos um item de leitura fresca). Cada item da lista traz também `currentGrams`, `daysRemaining`, `predictedEndDate` e `stale`.

- Nomes e raios de casa: `context.home.lat`, `context.home.lon`, `context.home.radius-meters`, além dos de mercado.
- Amostra com mais de 5 min (`context.validity-seconds`): ignorada, `ignoredReason = STALE_SAMPLE`. Precisão pior que 150 m (`context.max-accuracy-meters`): `LOW_ACCURACY`. Amostra com `timestamp` anterior ao da última amostra aceita do mesmo usuário: `OUT_OF_ORDER`. Nos três casos o contexto anterior é mantido.
- Ordem pelo horário da leitura, não pela chegada: se o celular saiu de casa e chegou ao mercado, uma leitura "em casa" que ficou atrasada na rede e chega depois é ignorada e não faz o contexto voltar para casa. Horários iguais são aceitos. A amostra ignorada continua gravada em `context_events`, com o motivo.
- Histerese: entrar num lugar exige estar dentro do raio; sair exige passar de `raio x context.exit-margin` (1,2).
- O contexto expira 5 min depois da amostra que o criou e volta a `DESCONHECIDO`.
- `400` para campo faltando, valor fora da faixa ou `timestamp` mais de 60 s no futuro.
- O banco guarda as coordenadas arredondadas a 3 casas (cerca de 110 m) em `context_events`.

## Rotas e papéis já protegidos

| Rota | Papel |
|---|---|
| `GET /api/forecasts`, `/api/cells/{id}/forecast`, `/api/shopping-list`, `GET/POST /api/context` | USER ou ADMIN |
| `GET /api/admin/context/history?limit=` (trilha de localização de todos) | Só ADMIN |
| `GET/POST /api/devices/{id}/config` | USER ou ADMIN |
| `POST /api/devices/{id}/config/admin` | Só ADMIN |

O stream SSE `/api/stream` envia `weight` e `forecast`. A localização nunca vai pelo stream.

## Configuração remota (implementada)

Segue o acordo acima, com estes detalhes:

- `GET /api/devices/{id}/config` sem nenhuma configuração enviada responde 200 com `configVersion: 0`, os valores padrão e `status: "PADRAO"`. A resposta traz `deviceId`, `configVersion`, `thresholdWarning`, `thresholdCritical`, `windowMs`, `status`, `reason` e `registeredAt`.
- O USER só envia `thresholdWarning` e `thresholdCritical`; a janela continua a da última versão. O ADMIN envia `windowMs` ou `{"reset":true}` (padrões 150, 50 e 30000, como versão nova). Corpo com os dois campos do ADMIN, ou nenhum, é 400.
- O backend valida as mesmas faixas do firmware e responde 400 antes de enviar. O `{id}` aceita só letras, números, `_` e `-` (vira parte do tópico MQTT).
- Cada mudança de estado é uma linha nova em `device_config`; o estado atual é a linha de **maior versão** (uma confirmação atrasada de uma versão antiga não esconde a nova).
- A confirmação só vale se `eventType`, `deviceId` (igual ao do tópico), `configVersion` e `status` baterem e a versão ainda estiver `PENDENTE`; confirmação repetida é ignorada. `reason` fora de `FORA_DA_FAIXA` e `VERSAO_ANTIGA` vira `DESCONHECIDO`.
- Sem confirmação em 60 s, a mesma versão é reenviada (no máximo 3 envios; a contagem é em memória). Se o broker estiver fora do ar, o pedido é aceito (202) e fica `PENDENTE`; o envio ocorre quando a conexão volta, sem esperar os 60 s.
- Falha no banco responde 503.
