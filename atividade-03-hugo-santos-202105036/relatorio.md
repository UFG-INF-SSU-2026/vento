# Atividade 03 — Protótipo individual com ESP32 e Wokwi

## 1. Identificação

- **Estudante:** Hugo Santos
- **Matrícula:** 202105036
- **Projeto do grupo:** Despensa Inteligente Doméstica (Hugo Santos e Kelvin Oliveira)

## 2. Responsabilidade individual negociada

**Perfil: Sensoriamento e Qualidade.** Meu foco é garantir que o valor que entra no sistema é confiável: leitura do sensor, faixa válida, desconto da tara, filtragem de ruído e detecção de sensor silencioso. O Kelvin assumiu *Decisão e Atuação* (máquina de estados NORMAL/ATENCAO/CRITICO/INVALIDO, histerese, persistência e rearme); ele decide o que fazer com o dado, eu garanto que o dado é confiável.

Diferenças verificáveis em relação ao protótipo do Kelvin:

| | Hugo (Sensoriamento e Qualidade) | Kelvin (Decisão e Atuação) |
|---|---|---|
| Entradas | Potenciômetro + botão que simula sensor ausente | Potenciômetro |
| Atuadores | 2 LEDs (válido/inválido) + buzzer | 3 LEDs (estado) + buzzer |
| `eventType` | `peso.leitura` (E1 da Atividade 02) | `estoque.avaliacao` |
| Mecanismos | faixa válida, tara, filtro de ruído, timeout de silêncio | persistência de 10 s, histerese, rearme |
| Adversarial | final 6: leitura ausente/impossível/fora da faixa | final 2: mudanças rápidas |

## 3. Relação com as Atividades 01 e 02

- **Atividade 01:** o risco principal era a *confiabilidade dos dados* (desvio de tara e perda de precisão da célula de carga, gerando alertas falsos de despensa vazia). Este protótipo ataca exatamente esse risco: se o dado não é confiável, ele é marcado como inválido antes de chegar à decisão.
- **Atividade 02:** implementa localmente, no ESP32, as etapas do caminho de operações: **Validação** (peso entre 0 e a capacidade), **Filtragem** (variação < 2 g é ignorada) e **Transformação** (`peso_liquido = peso_bruto − tara`). O evento reproduz o E1 `peso.leitura` (mesmo `entityId` `pote-cafe-01`, `sequence`, tempo). Na Atividade 02 essas etapas rodavam no backend; aqui foram trazidas ao dispositivo para o recorte executável. A detecção de silêncio corresponde ao comportamento diante de falha descrito no item 12 da Atividade 02.
- **Integração com o Kelvin:** o `value` (peso líquido válido) é a entrada da máquina de estados dele. Eventos com `valid:false` devem levá-lo ao estado INVALIDO.

## 4. Fenômeno, entrada, unidade e faixa

- **Fenômeno simulado:** massa de café dentro de um pote em uma balança.
- **Entrada:** potenciômetro no pino 34 (ADC 12 bits, 0–4095) **representando** a célula de carga + HX711. **Não houve aquisição nem validação de grandeza física real.** Botão no pino 18 (INPUT_PULLUP) simula falha/ausência do sensor.
- **Conversão:** `peso_bruto = map(adc, 0, 4095, 0, 500)` g; `peso_liquido = peso_bruto − 50 g` (tara do recipiente).
- **Unidade:** gramas (g).
- **Faixa válida (peso líquido):** 0 a 400 g (capacidade do pote). Fora disso a leitura é impossível → inválida.
- **Ruído:** variação < 2 g em relação à última leitura aceita é filtrada.
- **Silêncio:** sensor sem leitura por ≥ 10 s → `sensor_silent:true`.

## 5. Circuito e componentes

| Componente | Pino ESP32 | Função |
|---|---|---|
| ESP32 DevKit v1 | — | Processamento |
| Potenciômetro | D34 (SIG), 3V3, GND | Simula o peso |
| Botão vermelho | D18 e GND (pull-up interno) | Simula sensor ausente (pressionado = sem leitura) |
| LED verde | D25 | Leitura válida |
| LED vermelho | D26 | Leitura inválida / sensor ausente |
| Buzzer | D32 | Alertas sonoros |

Arquivo: `diagram.json`.

## 6. Contrato do evento

Enviado no monitor serial a cada 1 s, uma linha JSON:

```json
{"eventType":"peso.leitura","deviceId":"esp32-hugo-01","entityId":"pote-cafe-01","eventTimeMs":5012,"sequence":3,"value":200,"unit":"g","state":"VALIDO","raw_value":250,"tare_g":50,"valid":true,"filtered":false,"sensor_silent":false}
```

| Campo | Descrição |
|---|---|
| `eventType` | `peso.leitura` |
| `deviceId`, `entityId` | Dispositivo e recipiente observado |
| `eventTimeMs` | Milissegundos desde o início da simulação (sem relógio externo; ver limitações) |
| `sequence` | Contador incremental por evento |
| `value` | Peso líquido em g; `null` se não há leitura |
| `unit` | `g` |
| `state` | `VALIDO`, `FILTRADO`, `INVALIDO`, `SEM_LEITURA` ou `SENSOR_SILENCIOSO` |
| `raw_value` | Peso bruto em g; `null` se não há leitura |
| `tare_g` | Tara descontada |
| `valid` | Leitura dentro da faixa e sensor presente |
| `filtered` | Variação < 2 g em relação à última leitura aceita |
| `sensor_silent` | Sensor sem leitura há ≥ 10 s |

## 7. Estado, regra e atuação

Estado mantido: `lastNetWeight` (última leitura aceita), `lastValidReadingAt` (instante da última leitura válida), `sensorSilent`, `wasInvalid`.

| Situação | Regra | `state` | LED | Buzzer |
|---|---|---|---|---|
| Líquido em [0, 400] g e variação ≥ 2 g | Aceita e atualiza `lastNetWeight` | VALIDO | verde | — |
| Líquido válido, variação < 2 g | Ignora variação (ruído) | FILTRADO | verde | — |
| Líquido < 0 ou > 400 g | Descarta o valor | INVALIDO | vermelho | 1 bipe curto só na transição (sem repetir) |
| Botão pressionado, < 10 s | Sem leitura; não reaproveita valor antigo | SEM_LEITURA | vermelho | — |
| Botão pressionado, ≥ 10 s desde a última leitura válida | Sensor silencioso | SENSOR_SILENCIOSO | vermelho | 3 bipes, uma única vez |
| Botão solto / valor volta à faixa | Retoma leitura | VALIDO/FILTRADO | verde | — |

A regra usa **qualidade e tempo** (faixa, filtro, expiração/silêncio), não só uma comparação instantânea. Comportamento seguro: com dado inválido ou ausente o valor vira `null`/marcado inválido, o LED verde apaga e nada é enviado como se fosse peso confiável.

## 8. Testes

Convenção do potenciômetro (`peso_liquido ≈ 5 × %pot − 50`): 5 % → −25 g; 50 % → ≈200 g; 95 % → 425 g.

### Teste 1 — Estado normal
- **Estado inicial:** simulação recém-iniciada, potenciômetro em 50 %, botão solto.
- **Entradas:** nenhuma alteração por ~5 s.
- **Esperado:** LED verde aceso, vermelho apagado, sem buzzer. Primeiro evento `valid:true, filtered:false, state:VALIDO`, `value≈200`; eventos seguintes com o potenciômetro parado `filtered:true, state:FILTRADO` (variação 0 g < 2 g). `sensor_silent:false`.
- **Observado:** com o potenciômetro parado em `raw_value:96` (≈19 %), aos ~10 s de simulação o serial mostra eventos com `"value":46,"state":"FILTRADO","valid":true,"filtered":true,"sensor_silent":false` (sequências 5 a 9, `eventTimeMs` 5560 a 9608). LED verde aceso, LED vermelho apagado. Resultado igual ao esperado, exceto o valor (46 g em vez de ≈200 g), pois a posição do potenciômetro era outra. Evidência: `evidencias/teste-normal.png`
- **Explicação:** o valor está dentro da faixa e o sistema não atua; leituras idênticas são ruído/repetição e são marcadas como filtradas.

### Teste 2 — Decisão e atuação
- **Estado inicial:** estado do teste 1 (≈200 g, LED verde).
- **Entradas:** (a) potenciômetro para 5 % por ~5 s; (b) para 95 % por ~5 s; (c) volta para 50 %.
- **Esperado:** (a) `value≈−25`, `valid:false, state:INVALIDO`, LED vermelho, um único bipe curto; (b) `value≈425`, `valid:false`, LED vermelho, sem novo bipe (já estava inválido; o bipe só ocorre na transição); (c) `valid:true`, LED verde de volta (filtrado ou não, conforme a variação).
- **Observado:** com o potenciômetro no mínimo (`raw_value:9`), aos ~54 s o serial mostra `"value":-41,"state":"INVALIDO","valid":false,"filtered":false,"sensor_silent":false` repetido (sequências 49 a 52). LED vermelho aceso e LED verde apagado. Evidência: `evidencias/teste-decisao.png`. 
- **Explicação:** peso líquido negativo (abaixo da tara) ou acima da capacidade é fisicamente impossível; o sistema descarta o valor, sinaliza e não repete o alarme a cada segundo.

### Teste 3 — Adversarial (final 6: leitura ausente/impossível/fora da faixa)
- **Estado inicial:** potenciômetro em 50 %, leituras válidas há mais de 10 s.
- **Entradas:** pressionar e **segurar** o botão por ~15 s; soltar.
- **Esperado:** desde o 1º segundo `value:null, raw_value:null, valid:false, state:SEM_LEITURA`, LED vermelho. Após ≥ 10 s sem leitura: `sensor_silent:true, state:SENSOR_SILENCIOSO` e 3 bipes (uma vez só). Ao soltar: volta `valid:true`, LED verde, `sensor_silent:false`.
- **Observado:** [PREENCHER] — ver `evidencias/teste-adversarial.png`.
- **Por que uma implementação ingênua erraria:** reaproveitar o último peso (200 g) ou tratar a ausência como 0 g faria o sistema afirmar que a despensa está vazia, ou que está normal, quando na verdade não há dado — justamente o alerta falso da Atividade 01.
- **Mecanismo implementado:** ausência vira `null` + `valid:false`; `lastValidReadingAt` mede o tempo sem leitura; ao passar de 10 s marca `sensor_silent` e alerta uma vez.
- **Saída observada:** com o botão segurado, aos ~48 s o serial mostra `"value":null,"state":"SENSOR_SILENCIOSO","raw_value":null,"valid":false,"filtered":false,"sensor_silent":true` (sequências 45 e 46, `eventTimeMs` 47340 e 48352). LED vermelho aceso e LED verde apagado. Evidência: `evidencias/teste-adversarial.png`.

## 9. Limitações da simulação

- Potenciômetro **não é** célula de carga: não há HX711, deriva de tara, temperatura, vibração nem histerese mecânica reais. Ruído real precisaria ser caracterizado em hardware.
- O botão é uma falha idealizada (tudo ou nada); falhas reais incluem leituras congeladas, saturadas ou intermitentes.
- `eventTimeMs` é o tempo desde o início da simulação (sem NTP/RTC); não serve para ordenar eventos entre dispositivos.
- O loop usa `delay(1000)`: a detecção do botão e o timeout têm resolução de ~1 s e os bipes bloqueiam o loop.
- A tara é constante (50 g); não há recalibração.
- Nada é publicado por MQTT/HTTP; só serial.
- Wokwi não valida tempos, consumo de energia nem ruído elétrico reais.

## 10. Declaração de uso de IA generativa

- **Ferramenta:** Claude (Claude Code, Anthropic).
- **Partes:** revisão do código do sensoriamento, ajuste do contrato do evento, estrutura deste relatório.
- **Síntese dos prompts:** enviei o enunciado, meu código, o circuito e o código do Kelvin e pedi ajuda para fechar a atividade (código + relatório + roteiro dos testes).
- Eu sou responsável por entender, testar e explicar o código entregue.

## 11. Link do projeto no Wokwi

https://wokwi.com/projects/476069279836774401
