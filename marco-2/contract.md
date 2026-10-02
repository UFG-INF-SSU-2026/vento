# Contrato de Evento: Despensa Inteligente

## Versão atual: 1 (Marco 2)

Este contrato descreve o evento efetivamente publicado pelo protótipo do Marco 2 (ESP32 simulado no Wokwi). Ele implementa o evento E1 definido na Atividade 2.

## Transporte

| Item | Valor |
|---|---|
| Protocolo | MQTT |
| Broker | Mosquitto local, porta 1883, sem autenticação (ambiente de desenvolvimento) |
| Tópico | `despensa/pote-cafe-01/telemetria` |
| QoS de publicação | 0 |
| Formato | JSON, UTF-8, um evento por mensagem |
| Frequência | 1 evento por segundo |
| Produtor | ESP32 (`esp32-kelvin-01`) |
| Consumidor | `Consumer.java` (assina o tópico exato, exibe e persiste em `logs/events.jsonl`) |

## Tipo de evento

`estoque.avaliacao`

## Campos

| Campo | Tipo | Descrição |
|---|---|---|
| schemaVersion | number | Versão do contrato. Atual: `1` |
| eventId | string | Identificador único do evento (`{deviceId}-{sequence}`) |
| eventType | string | Sempre `estoque.avaliacao` |
| deviceId | string | Identificador do dispositivo (`esp32-kelvin-01`) |
| entityId | string | Entidade monitorada (`pote-cafe-01`) |
| eventTimestamp | string | Instante do evento em ISO 8601 UTC, formato `YYYY-MM-DDTHH:MM:SSZ`, obtido via SNTP (`configTime`) |
| sequence | number | Contador sequencial iniciado em 1 a cada boot, para detecção de perda de mensagens |
| value | number | Peso lido em gramas (inteiro) |
| unit | string | Unidade de medida (`g`) |
| state | string | Estado atual da máquina de estados (`NORMAL`, `ATENCAO`, `CRITICO`, `INVALIDO`) |
| persisted_ms | number | Tempo em ms desde a entrada no estado atual (calculado com `millis()`) |
| notified | boolean | Se o buzzer já foi acionado ao entrar em CRITICO. Volta a `false` ao retornar a NORMAL |
| valid | boolean | Se a leitura está dentro da faixa válida (10g a 480g, inclusive) |

## Exemplo

```json
{
  "schemaVersion": 1,
  "eventId": "esp32-kelvin-01-17",
  "eventType": "estoque.avaliacao",
  "deviceId": "esp32-kelvin-01",
  "entityId": "pote-cafe-01",
  "eventTimestamp": "2026-09-25T19:50:21Z",
  "sequence": 17,
  "value": 136,
  "unit": "g",
  "state": "ATENCAO",
  "persisted_ms": 2300,
  "notified": false,
  "valid": true
}
```

## Regras que definem o campo `state`

| Transição | Condição |
|---|---|
| NORMAL para ATENCAO | `value` abaixo de 150g por 10s contínuos |
| ATENCAO para NORMAL | `value` acima de 170g |
| ATENCAO para CRITICO | `value` abaixo de 50g por 10s contínuos |
| CRITICO para ATENCAO | `value` acima de 70g |
| qualquer estado para INVALIDO | `value` abaixo de 10g ou acima de 480g |
| INVALIDO para NORMAL | `value` volta à faixa válida |

Leituras inválidas não são descartadas: o ESP32 publica o evento com `valid: false` e `state: INVALIDO`.

---

## Relação com a Atividade 2

A Atividade 2 define o contrato conceitual do sistema completo, com dois eventos: E1 `estoque.avaliacao` (produzido pelo ESP32) e E2 `consumo.anomalia` (produzido pelo backend). Os nomes de campos do E1 na Atividade 2 são os mesmos deste contrato.


### O que o protótipo do Marco 2 implementa e o que fica para o sistema completo

O Marco 2 valida uma fronteira real de comunicação (produtor, broker e consumidor). O backend ainda não existe, e o potenciômetro substitui a célula de carga. Por isso, algumas decisões da Atividade 2 aparecem simplificadas no protótipo.

| Aspecto | Atividade 2 (sistema completo) | Marco 2 (protótipo) |
|---|---|---|
| Sensor | Célula de carga com HX711 | Potenciômetro no pino D34 (entrada substituta) |
| Evento produzido | E1 `estoque.avaliacao` e E2 `consumo.anomalia` | Apenas E1 |
| Validação de faixa | Backend descarta valor inválido | ESP32 classifica e publica com `valid: false` e `state: INVALIDO` |
| Duplicidade e atraso | Backend (`deviceId` + `sequence`, `late-events`) | Não implementado |
| Consumidor | Backend Spring Boot + PostgreSQL | `Consumer.java`: exibe e persiste em arquivo JSONL |
| QoS | 1 | 0 |
| Buffer offline no ESP32 | Memória flash | Não implementado |
| Timestamp | ISO 8601 UTC | ISO 8601 UTC via SNTP |

### Campos adicionais em relação ao conceito original

**`state`, `persisted_ms`, `notified` e `valid`:** refletem o estado interno da máquina de estados implementada na Atividade 3 e permitem que o consumidor entenda o contexto de cada leitura sem reprocessar o histórico.

**`schemaVersion` e `eventId`:** permitem versionamento do contrato e rastreabilidade individual de cada evento.

## Condição de falha considerada

Consumidor iniciado com o broker indisponível: o `Consumer.java` tenta reconectar a cada 5 segundos até conseguir e, ao conectar, assina o tópico e passa a persistir os eventos. Após a primeira conexão bem-sucedida, uma eventual queda do broker é tratada pela reconexão automática do cliente MQTT (Paho), sem intervalo fixo.