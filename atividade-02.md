# Atividade 02 — Modelagem de Processamento de Eventos

**Integrantes:** Hugo Santos e Kelvin Oliveira  
**Cenário:** Despensa Inteligente Doméstica

---

## Parte 1 — Eventos do Sistema

### 1. Tipos de Evento

| # | Nome | Descrição |
|---|------|-----------|
| E1 | `estoque.avaliacao` | Avaliação periódica de peso e estado publicada pelo ESP32 |
| E2 | `consumo.anomalia` | Queda brusca de peso detectada pelo backend (variação > 30% em < 30 min) |

---

### 2. Contrato dos Eventos

**E1 — `estoque.avaliacao`**

| Campo | Valor / Tipo | Unidade |
|-------|-------------|---------|
| `schemaVersion` | number (atual: `1`) | — |
| `eventId` | string (`{deviceId}-{sequence}`) | — |
| `eventType` | `estoque.avaliacao` | — |
| `deviceId` | ESP32 (id do dispositivo) | — |
| `entityId` | recipiente (ex: `pote-cafe-01`) | — |
| `eventTimestamp` | string ISO 8601 (`YYYY-MM-DDTHH:MM:SSZ`) | UTC |
| `sequence` | inteiro incremental por dispositivo | — |
| `value` | number | gramas (g) |
| `unit` | string (`g`) | — |
| `state` | `NORMAL`, `ATENCAO`, `CRITICO` ou `INVALIDO` | — |
| `persisted_ms` | number | ms |
| `notified` | boolean | — |
| `valid` | boolean | — |

**E2 — `consumo.anomalia`**

| Campo | Valor / Tipo | Unidade |
|-------|-------------|---------|
| `eventType` | `consumo.anomalia` | — |
| `producerId` | backend (microsserviço de análise) | — |
| `entityId` | recipiente | — |
| `eventTimestamp` | timestamp da leitura que disparou | UTC |
| `previousWeight` | float | g |
| `currentWeight` | float | g |
| `variationPct` | float | % |
| `eventId` | UUID gerado pelo backend | — |

---

### 3. Exemplos

**E1:**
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

**E2:**
```json
{
  "eventType": "consumo.anomalia",
  "producerId": "backend-analise",
  "entityId": "pote-cafe-01",
  "eventTimestamp": "2025-09-14T15:32:00Z",
  "previousWeight": 320.0,
  "currentWeight": 198.0,
  "variationPct": 38.1,
  "eventId": "a3f2-9c11-4e87-bb01-7fd2130c8e44"
}
```

---

### 4. Qualidade e Validação

| Problema | Critério | Ação |
|----------|----------|------|
| **Inválido** | `value < 0` ou `> capacidade_maxima` | Descartar; registrar em log de erro |
| **Duplicado** | Mesmo `deviceId` + `sequence` já recebido | Descartar silenciosamente |
| **Desatualizado** | `eventTimestamp` com atraso > 30 min ao chegar no broker | Mover para fila separada `late-events` |

---

## Parte 2 — Processamento Temporal

### 5. Caminho das Operações

```
[E1: estoque.avaliacao]
  → Validação (value válido? sequence duplicado?)
  → Filtragem (variação < 2g? ignorar ruído)
  → Transformação (value → netWeight = value - tara)
  → Agrupamento por entidade (pote)
  → Agregação em janela deslizante de 7 dias
  → Detecção: taxa de consumo diária calculada
  → Decisão: prevê data de término
  → Atuação: adiciona item à lista de compras / envia notificação
```

**Responsável por cada etapa:**

| Etapa | Quem executa |
|-------|-------------|
| Leitura | ESP32 — lê o sinal do HX711 e formata em JSON |
| Validação | Backend (nuvem) — verifica intervalo de peso e duplicidade |
| Filtragem de ruído | Backend (nuvem) — ignora variações < 2g |
| Desconto da tara | Backend (nuvem) — subtrai peso do recipiente vazio |
| Agrupamento por recipiente | Backend (nuvem) — organiza leituras por identificador do pote |
| Agregação na janela | Backend (nuvem) — acumula leituras dos últimos 7 dias |
| Cálculo da taxa | Backend (nuvem) — calcula consumo médio diário |
| Decisão | Backend (nuvem) — verifica `dias_restantes ≤ 3` e aciona lista |

---

### 6. Estado e Janela

**Regra:** *"Se a taxa de consumo projetada indicar que o item acabará em ≤ 3 dias, adicionar à lista de compras e agendar notificação para a sexta-feira."*

| Atributo | Valor |
|----------|-------|
| **Tipo de janela** | Deslizante (*sliding window*) |
| **Duração** | 7 dias |
| **Frequência de avaliação** | A cada nova leitura E1 recebida |
| **Estado mantido** | Histórico de leituras por entidade nos últimos 7 dias; peso inicial do período; taxa de consumo média diária |

---

### 7. Semântica Temporal

O sistema usa **tempo do evento** (`eventTimestamp`), não o tempo de processamento.

**Justificativa:** O ESP32 pode acumular leituras offline e enviá-las em lote ao reconectar. Usar o tempo de processamento colocaria todas essas leituras no mesmo instante, distorcendo a taxa de consumo calculada e corrompendo a janela de 7 dias.

---

### 8. Eventos Atrasados

**Política:** Aceitar com correção se dentro da tolerância; separar se fora.

| Atraso | Ação |
|--------|------|
| ≤ 30 minutos | Aceitar; reprocessar a janela afetada e corrigir a taxa calculada |
| > 30 minutos | Mover para fila `late-events`; não entra no cálculo ativo; disponível para auditoria |

**Razão:** Atrasos curtos são frequentes (instabilidade de rede, reconexão Wi-Fi) e o dado ainda é útil. Atrasos longos comprometem a integridade da janela e não justificam reprocessamento.

---

### 9. Pseudocódigo

```
// Avaliado a cada novo E1 recebido para uma entidade

FUNCTION avaliar_consumo(entityId, eventTimestamp, sequence, value):

  // Validação
  IF value < 0 OR value > capacidade_maxima(entityId):
    REJEITAR evento
    REGISTRAR erro
    RETURN

  IF is_duplicado(entityId, sequence):
    DESCARTAR silenciosamente
    RETURN

  // Tratamento de atraso
  atraso = agora() - eventTimestamp
  IF atraso > 30min:
    MOVER para fila late-events
    RETURN

  // Transformação
  netWeight = value - tara(entityId)

  // Filtragem de ruído
  ultima_leitura = carregar_ultima_leitura(entityId)
  IF abs(netWeight - ultima_leitura) < 2g:
    RETURN  // variação insignificante

  // Atualiza estado da janela deslizante
  janela = carregar_leituras(entityId, ultimos=7dias)
  janela.adicionar(eventTimestamp, netWeight)
  janela.remover_anteriores_a(eventTimestamp - 7dias)

  IF janela.tamanho() < 2:
    RETURN  // dados insuficientes para cálculo

  // Cálculo da taxa
  taxa_diaria = (janela.peso_inicial - janela.peso_atual) / janela.dias_decorridos()

  IF taxa_diaria <= 0:
    RETURN  // sem consumo detectado

  dias_restantes = janela.peso_atual / taxa_diaria

  // Decisão e atuação
  IF dias_restantes <= 3:
    IF NOT ja_na_lista(entityId):
      ADICIONAR entityId à lista_de_compras
      AGENDAR notificacao para proxima_sexta_feira(17h)
```

---

## Parte 3 — Distribuição e Resiliência

### 10. Distribuição de Responsabilidades

| Operação | Local | Estado mantido |
|----------|-------|---------------|
| Leitura do sensor, formatação JSON, publicação MQTT, buffer local, resposta a comandos | **Dispositivo** (ESP32) | Número de sequência (`sequence`); buffer de leituras em memória flash |
| Recebimento, roteamento e enfileiramento das mensagens | **Névoa** (broker MQTT local — Mosquitto) | Fila de mensagens com QoS 1 |
| Validação, detecção, janela deslizante, previsão, lista de compras | **Nuvem** (backend Spring Boot + PostgreSQL) | Histórico de leituras, estado da janela, lista de compras |

---

### 11. Justificativas

**Decisão 1 — Janela e previsão executadas na Nuvem, não no ESP32**

Critério: **capacidade e visão global.** O cálculo de taxa de consumo exige 7 dias de histórico de múltiplos recipientes simultaneamente. O ESP32 possui ~520 KB de RAM e não tem persistência entre reinícios. O backend tem acesso ao histórico completo e pode correlacionar múltiplos itens para gerar uma lista de compras consolidada.

**Decisão 2 — Broker MQTT local (névoa) em vez de broker remoto**

Critério: **conectividade e disponibilidade.** Se a internet cair, o broker local continua recebendo as leituras do ESP32 com QoS 1, garantindo entrega. As mensagens ficam enfileiradas e são entregues ao backend quando a conexão for reestabelecida, sem perda de dados durante o período offline.

---

### 12. Comportamento Diante de Falha

**Falha escolhida: Queda de rede entre o broker local e a nuvem (internet indisponível)**

| Camada | Comportamento |
|--------|--------------|
| **ESP32** | Continua publicando no broker local via Wi-Fi doméstico sem alteração |
| **Broker MQTT (névoa)** | Armazena mensagens com QoS 1 na fila persistente local |
| **Backend (nuvem)** | Detecta ausência de novos pacotes; ao detectar silêncio por tempo configurável, registra o gap e mantém a última lista de compras gerada disponível no app |
| **App (usuário)** | Exibe aviso "dados desatualizados desde HH:MM"; última lista permanece acessível |
| **Reconexão** | Backend percebe retorno da conexão e publica comando no tópico `despensa/{id}/comando`; broker entrega ao ESP32; ESP32 envia leituras do buffer com `eventTimestamp` originais; backend reprocessa eventos dentro da tolerância de 30 min; demais vão para `late-events` |

**Degradação:** o sistema perde temporariamente a capacidade de gerar novas previsões, mas não perde dados históricos, não interrompe a coleta local e não trava a interface do usuário.

> **Nota sobre o mecanismo de polling:** O backend mantém controle do timestamp do último pacote recebido por dispositivo. Ao detectar silêncio, publica um comando MQTT no tópico que o ESP32 assina (`despensa/{id}/comando`). O ESP32 responde enviando as leituras armazenadas no buffer local. Isso permite ao backend saber exatamente qual período está faltando, evitando reenvio desnecessário.

---

### 13. Diagrama de Fluxo

```
┌─────────────────────────────────────────────────────────────────────┐
│  DISPOSITIVO (ESP32)                                                │
│                                                                     │
│  [Célula de carga] → [HX711] → formata JSON → publica MQTT         │
│                                                                     │
│  Em falha de rede: armazena leituras em buffer (memória flash)      │
│  Assina tópico de comandos: recebe polling do backend               │
│                                                                     │
│  Estado local: seq incremental | buffer de leituras                 │
└──────────────────────────┬──────────────────────────────────────────┘
                           │ MQTT (Wi-Fi local, QoS 1)
┌──────────────────────────▼──────────────────────────────────────────┐
│  NÉVOA (Broker MQTT local — Mosquitto)                              │
│                                                                     │
│  Roteamento de tópicos                                              │
│  Fila persistente durante falha de internet (QoS 1)                │
│  Repasse de comandos do backend para o ESP32                        │
└──────────────────────────┬──────────────────────────────────────────┘
                           │ TCP/IP (internet)
┌──────────────────────────▼──────────────────────────────────────────┐
│  NUVEM (Backend Spring Boot + PostgreSQL)                           │
│                                                                     │
│  [Validação] → [Filtragem ruído] → [Desconto da tara]              │
│       ↓                                                             │
│  [Agrupamento por recipiente]                                       │
│       ↓                                                             │
│  [Janela deslizante 7 dias / por entidade]  ←── ESTADO             │
│       ↓                                                             │
│  [Cálculo: taxa de consumo diária]                                  │
│       ↓                                                             │
│  [Detecção: dias_restantes ≤ 3?]                                    │
│       ↓ SIM                                                         │
│  [Adicionar à lista de compras]                                     │
│  [Agendar notificação → sexta-feira 17h]                            │
│                                                                     │
│  Polling: detecta silêncio → publica comando → ESP32 reenvia buffer │
└──────────────────────────┬──────────────────────────────────────────┘
                           │ Push notification / REST API
┌──────────────────────────▼──────────────────────────────────────────┐
│  ATUADOR VIRTUAL (App React)                                        │
│                                                                     │
│  Exibe lista de compras consolidada                                 │
│  Exibe alertas de anomalia de consumo                               │
│  Exibe aviso de dados desatualizados em caso de falha               │
└─────────────────────────────────────────────────────────────────────┘

Eventos atrasados (> 30 min):
  → fila late-events (auditoria; não entra na janela ativa)
```

---

## Referências
- HiveMQ. *MQTT Quality of Service Levels*. Disponível em: https://www.hivemq.com/blog/mqtt-essentials-part-6-mqtt-quality-of-service-levels/
- Eclipse Mosquitto. Disponível em: https://mosquitto.org/
