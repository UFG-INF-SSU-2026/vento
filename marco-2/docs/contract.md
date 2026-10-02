# Contrato de Evento: Despensa Inteligente

## Versão atual: 2 (Marco 2)

Este contrato descreve o evento publicado pelo ESP32 e o processamento aplicado a ele pelo consumidor no Marco 2. Ele implementa o evento E1 definido na Atividade 2.

### Histórico de versões

| Versão | O que mudou |
|---|---|
| 1 | O ESP32 publicava, além da leitura, os campos `state`, `persisted_ms`, `notified` e `valid`, calculados no próprio dispositivo (máquina de estados da Atividade 3) |
| 2 | O ESP32 publica apenas a leitura bruta. Validação, duplicidade e máquina de estados passam a ser responsabilidade do consumidor. O campo `notified` deixa de existir, porque não há buzzer |

## Transporte

| Item | Valor |
|---|---|
| Protocolo | MQTT |
| Broker | Mosquitto local, porta 1883, sem autenticação (ambiente de desenvolvimento) |
| Configuração do broker | `persistence true` e `queue_qos0_messages true` (ver `mosquitto.conf`) |
| Tópico | `despensa/pote-cafe-01/telemetria` |
| QoS de publicação | 0 |
| Sessão do consumidor | Persistente (`cleanSession=false`), `clientId` `despensa-consumer-java` |
| Formato | JSON, UTF-8, um evento por mensagem |
| Frequência | 1 evento por segundo |
| Produtor | ESP32 (`esp32-kelvin-01`) |
| Consumidor | `Consumer.java` (assina o tópico exato, processa o evento, exibe no terminal e persiste em `logs/events.jsonl`) |

## Tipo de evento

`estoque.avaliacao`

## Campos publicados pelo ESP32

| Campo | Tipo | Descrição |
|---|---|---|
| schemaVersion | number | Versão do contrato. Atual: `2` |
| eventId | string | Identificador do evento (`{deviceId}-{sequence}`) |
| eventType | string | Sempre `estoque.avaliacao` |
| deviceId | string | Identificador do dispositivo (`esp32-kelvin-01`) |
| entityId | string | Entidade monitorada (`pote-cafe-01`) |
| eventTimestamp | string | Instante do evento em ISO 8601 UTC, formato `YYYY-MM-DDTHH:MM:SSZ`, obtido via SNTP (`configTime`) |
| sequence | number | Contador sequencial iniciado em 1 a cada boot do ESP32, para detecção de perda e repetição de mensagens |
| value | number | Peso lido em gramas (inteiro, de 0 a 500 no protótipo) |
| unit | string | Unidade de medida (`g`) |

## Campos acrescentados pelo consumidor

O consumidor acrescenta estes campos ao mesmo JSON antes de gravá-lo no `logs/events.jsonl`. Eles não trafegam no MQTT.

| Campo | Tipo | Descrição |
|---|---|---|
| state | string | Estado calculado pela máquina de estados (`NORMAL`, `ATENCAO`, `CRITICO`, `INVALIDO`) |
| valid | boolean | Se a leitura está dentro da faixa válida (10g a 480g, inclusive) |
| persisted_ms | number | Tempo em ms desde a entrada no estado atual, calculado com o `eventTimestamp` |

## Exemplos

Evento publicado pelo ESP32:

```json
{
  "schemaVersion": 2,
  "eventId": "esp32-kelvin-01-17",
  "eventType": "estoque.avaliacao",
  "deviceId": "esp32-kelvin-01",
  "entityId": "pote-cafe-01",
  "eventTimestamp": "2026-10-02T19:08:46Z",
  "sequence": 17,
  "value": 136,
  "unit": "g"
}
```

Mesmo evento depois do processamento pelo consumidor, como gravado no log:

```json
{
  "schemaVersion": 2,
  "eventId": "esp32-kelvin-01-17",
  "eventType": "estoque.avaliacao",
  "deviceId": "esp32-kelvin-01",
  "entityId": "pote-cafe-01",
  "eventTimestamp": "2026-10-02T19:08:46Z",
  "sequence": 17,
  "value": 136,
  "unit": "g",
  "state": "ATENCAO",
  "persisted_ms": 2300,
  "valid": true
}
```

## Processamento no consumidor

### Validação do evento

| Situação | Ação |
|---|---|
| JSON inválido | Descartado, com aviso no terminal |
| Falta `deviceId`, `entityId`, `sequence`, `value` ou `eventTimestamp`, ou o `eventTimestamp` não é uma data válida | Descartado, com aviso no terminal |
| `sequence` igual ao último recebido do mesmo `deviceId` | Descartado como duplicado, com aviso |
| `sequence` menor que o último recebido | Assume reinício do dispositivo, avisa e aceita o evento |
| `sequence` maior que o último mais 1 | Avisa o salto (eventos perdidos) e aceita o evento |
| `value` fora da faixa de 10g a 480g | Aceito e gravado com `valid: false` e `state: INVALIDO` |

### Regras que definem o campo `state`

A máquina de estados é mantida pelo consumidor, por `entityId`, e usa o `eventTimestamp` (tempo do evento), não o relógio do consumidor. Os limiares e a persistência de 10 s vêm da Atividade 3.

| Transição | Condição |
|---|---|
| NORMAL para ATENCAO | `value` abaixo de 150g por 10s contínuos |
| ATENCAO para NORMAL | `value` acima de 170g |
| ATENCAO para CRITICO | `value` abaixo de 50g por 10s contínuos |
| CRITICO para ATENCAO | `value` acima de 70g |
| qualquer estado para INVALIDO | `value` abaixo de 10g ou acima de 480g |
| INVALIDO para NORMAL | `value` volta à faixa válida |

Leituras inválidas não são descartadas: o consumidor as grava com `valid: false` e `state: INVALIDO`.

---

## Relação com a Atividade 2

A Atividade 2 define o contrato conceitual do sistema completo, com dois eventos: E1 `estoque.avaliacao` (produzido pelo ESP32) e E2 `consumo.anomalia` (produzido pelo backend). Os nomes de campos do E1 na Atividade 2 são os mesmos deste contrato.

### O que o protótipo do Marco 2 implementa e o que fica para o sistema completo

O Marco 2 valida uma fronteira real de comunicação (produtor, broker e consumidor). O backend ainda não existe, e o potenciômetro substitui a célula de carga. O `Consumer.java` faz o papel de uma versão reduzida do backend. Por isso, algumas decisões da Atividade 2 aparecem simplificadas no protótipo.

| Aspecto | Atividade 2 (sistema completo) | Marco 2 (protótipo) |
|---|---|---|
| Sensor | Célula de carga com HX711 | Potenciômetro no pino D34 (entrada substituta) |
| Evento produzido | E1 `estoque.avaliacao` e E2 `consumo.anomalia` | Apenas E1 |
| Papel do ESP32 | Leitura, formatação JSON, publicação MQTT, buffer local | Leitura, formatação JSON e publicação MQTT. Sem buffer local |
| Validação de faixa | Backend descarta valor inválido | Consumidor valida e grava com `valid: false` e `state: INVALIDO`, sem descartar |
| Classificação de estado (histerese e persistência de 10 s) | Não definida. A decisão da nuvem é a previsão de dias restantes, com janela deslizante de 7 dias | Consumidor, com tempo do evento. Os limiares vêm da Atividade 3. A janela de 7 dias e a previsão não estão implementadas |
| Duplicidade | Backend (`deviceId` + `sequence`) | Consumidor: descarta `sequence` igual ao último, avisa salto e reinício |
| Eventos atrasados | Backend, com fila `late-events` (tolerância de 30 min) | Não implementado |
| Atuação | Aplicativo React (atuador virtual) | Terminal colorido por estado e log. LEDs e buzzer existiram só na Atividade 3 |
| Consumidor | Backend Spring Boot + PostgreSQL | `Consumer.java` (Java, cliente Paho): exibe e persiste em arquivo JSONL |
| QoS | 1 | Publicação com QoS 0. Para o consumidor, sessão persistente e fila no broker |
| Buffer offline no ESP32 | Memória flash | Não implementado |
| Timestamp | ISO 8601 UTC | ISO 8601 UTC via SNTP |

### Diferenças de campos em relação à Atividade 2

O E1 da Atividade 2 trazia `state`, `persisted_ms`, `notified` e `valid` como campos publicados pelo ESP32. Na versão 2 deste contrato:

- `state`, `persisted_ms` e `valid` deixam de ser publicados pelo ESP32 e passam a ser calculados e gravados pelo consumidor.
- `notified` deixa de existir, porque não há buzzer no Marco 2.
- `schemaVersion` e `eventId` continuam presentes e permitem versionar o contrato e rastrear cada evento.

## Condição de falha considerada

**Consumidor iniciado com o broker indisponível:** o `Consumer.java` tenta reconectar a cada 5 segundos até conseguir e, ao conectar, assina o tópico e passa a processar e persistir os eventos.

**Queda do broker ou do consumidor depois de conectado:** o cliente MQTT (Paho) reconecta automaticamente, com intervalo crescente entre as tentativas, e refaz a assinatura. Como o consumidor usa sessão persistente e o broker enfileira também mensagens QoS 0, os eventos publicados enquanto o consumidor estava ausente são entregues quando ele volta, com a sequência contínua. Se o broker é que está fora, o ESP32 fica tentando reconectar a cada 2 segundos e não gera eventos nesse período.

## Limitações conhecidas

- **`sequence` e `eventId` após reinício do ESP32:** o `sequence` volta a 1 a cada boot, então o `eventId` (`{deviceId}-{sequence}`) deixa de ser único depois de um reinício. O consumidor trata um `sequence` menor que o último como reinício do dispositivo e continua aceitando os eventos. Uma solução completa exigiria, por exemplo, um identificador de boot no evento ou guardar o último `sequence` na memória flash.
- **Perda de eventos com QoS 0:** a publicação do ESP32 para o broker não tem confirmação, então uma mensagem perdida nesse trecho não é recuperada. A fila do broker para o consumidor também tem limite (padrão do Mosquitto de cerca de 1000 mensagens, ou seja, uns 16 minutos a 1 evento por segundo), e acima disso há perda. Saltos de sequência são detectados e avisados, mas não recuperados.
- **Estado do consumidor em memória:** a máquina de estados e o controle de `sequence` ficam na memória do consumidor. Ao reiniciar o consumidor, o estado recomeça em `NORMAL`.
- **Sem buffer offline no ESP32:** não há reenvio de leituras depois de uma queda de rede do dispositivo. Isso, assim como QoS 1 no ESP32 (que exigiria trocar a biblioteca PubSubClient), fica para o sistema completo.