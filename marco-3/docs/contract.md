# Contrato de Evento: Despensa Inteligente

## Versão atual: 2 (Marco 3)

Este contrato descreve o evento publicado pelo protótipo do Marco 3 (ESP32 simulado no Wokwi, com 3 potenciômetros simulando 3 células de carga). Ele evolui o contrato da versão 1 (Marco 2) e continua implementando o evento E1 definido na Atividade 2, agora como resumo de janela de tempo.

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

A segurança (mTLS e conteúdo cifrado) é uma etapa posterior e não faz parte deste contrato. Quando for implementada, o conteúdo desta mensagem será o texto claro antes da cifragem.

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
4. **Fechamento por tempo:** a cada 30 s a janela fecha, o ESP32 publica `WINDOW_SUMMARY` e abre uma janela nova. O tamanho da janela é uma constante do firmware, configurável.
5. **Fechamento por estado:** toda mudança de estado fecha a janela na hora, publica `STATE_CHANGE` (janela parcial) e abre uma janela nova. O campo `state` do evento é o estado novo.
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