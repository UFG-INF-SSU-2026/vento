# Atividade 03: Protótipo Individual com ESP32 e Wokwi

**Disciplina:** Software para Sistemas Ubíquos  
**Professor:** Dr. Otávio Calaça Xavier  
**Universidade Federal de Goiás — Instituto de Informática**  
**Estudante:** Kelvin de Oliveira  
**Matrícula:** 202105042  
**Projeto do grupo:** Despensa Inteligente Doméstica  
**Integrantes:** Kelvin de Oliveira e Hugo Santos

---

## 1. Identificação  Projeto do Grupo

O projeto do grupo propõe uma solução IoT para monitorar o nível de estoque de itens de uma despensa doméstica. A ideia é que o sistema perceba automaticamente quando um item está com quantidade baixa ou crítica, emitindo alertas antes que o produto acabe por completo. Isso permite que o usuário seja avisado com antecedência e faça o reabastecimento de forma proativa, sem precisar checar manualmente os itens. 

---

## 2. Responsabilidade Individual Negociada

A responsabilidade que assumi nesta atividade é o perfil de **Decisão e Atuação**. O foco está em como o sistema decide quando agir e em como essa ação se manifesta de forma observável e segura.

Na prática, implementei os seguintes mecanismos:

- **Histerese:** limiares diferentes para entrar e sair de cada estado, evitando oscilação quando o valor está próximo de um limite
- **Persistência:** a condição deve se manter por pelo menos 10 segundos contínuos antes de qualquer transição de estado
- **Rearme do buzzer:** o alerta sonoro é emitido apenas uma vez por ciclo CRÍTICO e só é reiniciado quando o sistema retorna ao estado NORMAL
- **Estado INVÁLIDO:** comportamento seguro e explícito quando a leitura está fora da faixa permitida, com todos os LEDs apagados
- **Prevenção de oscilação:** nenhuma atuação é repetida enquanto o estado não mudar

O integrante Hugo Santos ficou com o perfil de **Comunicação e Resiliência**, com foco no contrato de evento, heartbeat, sequência e comportamento do sistema durante uma eventual desconexão.

---

## 3. Relação do Protótipo com as Atividades 01 e 02

Na **Atividade 01**, identificamos como fenômeno central a variação de peso de itens em potes monitorados. Definimos que o sistema deveria perceber a massa de um produto, interpretar se o nível estava adequado, baixo ou crítico, e emitir alertas ou registrar eventos estruturados. Mapeamos os usuários, o contexto de uso e os principais riscos do projeto.

Na **Atividade 02**, modelamos os contratos de evento do sistema, descrevendo os campos obrigatórios de cada mensagem, as regras de transição de estado e como o processamento se distribuiria entre o dispositivo (ESP32), a borda (broker MQTT local) e a nuvem (análise histórica de consumo). Definimos os limiares de peso, a lógica de histerese e a necessidade de persistência temporal para evitar falsos acionamentos.

Este protótipo implementa o recorte definido nessas duas atividades: a leitura do sensor (aqui simulada por potenciômetro), a validação do valor, a máquina de estados com persistência e histerese, e a atuação por LEDs e buzzer. 

---

## 4. Fenômeno, Sensor/Entrada, Unidade e Faixa

**Fenômeno observado:** variação da massa de um item de despensa (modelando um pote de café)

**Entrada utilizada:** potenciômetro conectado ao pino D34 do ESP32

**Grandeza representada:** massa em gramas (g)

**Mapeamento:** o valor analógico lido pelo ADC (0 a 4095) é convertido para uma faixa de 0 a 500g pela expressão `weight = (raw / 4095.0) * 500.0`.

**Faixa válida:** 10g a 480g. Valores fora dessa faixa são tratados como leitura inválida.

**Declaração sobre a entrada substituta:** o potenciômetro não é uma célula de carga. Ele gera valores numéricos dentro da faixa esperada para fins de simulação, mas não há aquisição nem validação da grandeza física real. Não existem tara, calibração, ruído de sensor real ou comportamento elétrico equivalente ao de um strain gauge. Em um ambiente de produção, seria necessário utilizar uma célula de carga com o amplificador HX711, realizar a calibração com massas conhecidas e implementar filtragem de ruído.

---

## 5. Circuito e Componentes

**Componentes utilizados:**

| Componente | ID no Wokwi | Pino do ESP32 | Função |
|---|---|---|---|
| ESP32 DevKit v1 | esp32 | (processamento) | Unidade de processamento principal |
| Potenciômetro | pot1 | D34 (ADC) | Simula célula de carga e peso |
| LED verde | led_green | D25 | Indica estado NORMAL |
| LED amarelo | led_yellow | D26 | Indica estado ATENÇÃO |
| LED vermelho | led_red | D27 | Indica estado CRÍTICO |
| Buzzer | bz1 | D32 | Alerta sonoro na entrada do estado CRÍTICO |

**Conexões principais:**

- Potenciômetro: VCC em 3V3, GND em GND.1, sinal em D34
- LEDs: anodo no pino de saída digital, catodo em GND (convenção `:C` no Wokwi)
- Buzzer: pino 1 em D32, pino 2 em GND.2
- Monitor serial: pinos TX0 e RX0 conectados ao `$serialMonitor`


---

## 6. Contrato do Evento

O contrato da Atividade 02 usava campos em português com estrutura voltada para a modelagem conceitual do sistema completo (`nome`, `produtor`, `entidade`, `peso_bruto`, `evento_ts` em ISO 8601, `seq`). Para a implementação no ESP32, a estrutura foi adaptada para atender os requisitos da Atividade 03, com nomes em inglês e campos adicionais que refletem o estado interno da máquina.

O protótipo emite um único tipo de evento, `estoque.avaliacao`, a cada segundo. O estado atual é informado dentro do próprio evento pelo campo `state`.

**Campos do evento:**

| Campo | Tipo | Descrição |
|---|---|---|
| eventType | string | Sempre `estoque.avaliacao` |
| deviceId | string | Identificador do dispositivo (`esp32-kelvin-01`) |
| entityId | string | Entidade monitorada (`pote-cafe-01`) |
| eventTimeMs | number | Tempo desde o início da simulação em ms |
| sequence | number | Contador sequencial para detecção de perda de mensagens |
| value | number | Peso lido em gramas (inteiro) |
| unit | string | Unidade de medida (`g`) |
| state | string | Estado atual da máquina de estados |
| persisted_ms | number | Tempo que o sistema permanece no estado atual |
| notified | boolean | Se o buzzer já foi acionado neste ciclo CRÍTICO |
| valid | boolean | Se a leitura está dentro da faixa válida |

**Exemplo de evento:**

```json
{
  "eventType": "estoque.avaliacao",
  "deviceId": "esp32-kelvin-01",
  "entityId": "pote-cafe-01",
  "eventTimeMs": 18420,
  "sequence": 17,
  "value": 136,
  "unit": "g",
  "state": "ATENCAO",
  "persisted_ms": 2300,
  "notified": false,
  "valid": true
}
```

**Limitação:** como o ESP32 não está sincronizado com um servidor NTP na simulação, o campo `eventTimeMs` representa o tempo desde o início da execução via `millis()`, e não um timestamp de calendário real. Isso está documentado e será corrigdo em produção/versão final do projeto.

O campo `sequence` permite que um sistema consumidor detecte se algum evento foi perdido ou chegou fora de ordem, o que é relevante para o perfil de Comunicação e Resiliência implementado pelo Hugo.
---

## 7. Estado, Regra e Atuação

### Diagrama da máquina de estados

```
INVALIDO <---> NORMAL <---> ATENCAO <---> CRITICO
```

O estado INVÁLIDO pode ser atingido a partir de qualquer outro estado e retorna ao NORMAL quando a leitura volta à faixa válida.

### Limiares e histerese

| Transição | Condição de entrada | Condição de saída |
|---|---|---|
| NORMAL para ATENÇÃO | peso abaixo de 150g por 10s | peso acima de 170g |
| ATENÇÃO para CRÍTICO | peso abaixo de 50g por 10s | peso acima de 70g |
| qualquer para INVÁLIDO | peso abaixo de 10g ou acima de 480g | peso volta à faixa |

**Histerese:** são usados limiares diferentes para entrar e sair de cada estado. O sistema só entra em ATENÇÃO quando o peso cai abaixo de 150g, mas só retorna ao NORMAL quando o peso sobe acima de 170g. Essa diferença de 20g é a zona de histerese e evita que o sistema fique alternando entre estados quando o valor oscila próximo ao limite.

**Persistência:** nenhuma transição ocorre de forma instantânea. A condição deve se manter por pelo menos 10 segundos contínuos. Se o valor oscilar e sair da faixa de risco antes dos 10 segundos, o cronômetro de persistência é reiniciado.

**Rearme:** o buzzer é acionado apenas uma vez por ciclo CRÍTICO. A flag `notified` impede que o buzzer toque novamente enquanto o sistema permanece no estado CRÍTICO. O rearme ocorre somente quando o estado retorna ao NORMAL.

### Atuação por estado

| Estado | LED verde | LED amarelo | LED vermelho | Buzzer |
|---|---|---|---|---|
| NORMAL | Aceso | Apagado | Apagado | Silencioso |
| ATENÇÃO | Apagado | Aceso | Apagado | Silencioso |
| CRÍTICO | Apagado | Apagado | Aceso | Um bipe longo na entrada do estado |
| INVÁLIDO | Apagado | Apagado | Apagado | Dois bipes curtos na entrada do estado |

### Código 

Disponível no arquivo `sketch.ino`

---

## 8. Resultados dos Três Testes

### Teste 1: Estado Normal

**Estado inicial:** sistema recém iniciado, potenciômetro próximo ao centro (valor alto, simulando pote cheio)

**Sequência de entradas aplicada:** manter o potenciômetro em uma posição que produza valor acima de 170g (aproximadamente no meio para cima da escala)

**Valores e tempos relevantes:** peso lido de aproximadamente 307g, muito acima dos limiares de ATENÇÃO (150g) e CRÍTICO (50g)

**Resultado esperado:** LED verde aceso, estado NORMAL, nenhuma transição, nenhuma atuação de alarme

**Resultado observado:** LED verde aceso. Monitor serial exibindo eventos `estoque.avaliacao` com `"state":"NORMAL"` e `value` acima de 300g. O campo `persisted_ms` crescia continuamente, confirmando que o sistema estava estável nesse estado.

**Explicação:** como o peso lido está muito acima do limiar de ATENÇÃO (150g), a condição de transição nunca é ativada. O sistema permanece em NORMAL indefinidamente, emitindo leituras periódicas a cada segundo.

![Teste Normal](evidencias/teste-normal.png)

---

### Teste 2: Decisão e Atuação (sequência NORMAL → ATENÇÃO → CRÍTICO)

**Estado inicial:** sistema em NORMAL com peso acima de 170g

**Sequência de entradas aplicada:**
1. Mover o potenciômetro para produzir peso abaixo de 150g (aproximadamente 136g) e manter por mais de 10 segundos
2. Após a transição para ATENÇÃO, mover o potenciômetro para produzir peso abaixo de 50g (aproximadamente 40g) e manter por mais de 10 segundos

**Valores e tempos relevantes:**
- Peso na entrada de ATENÇÃO: ~136g, `persisted_ms` zerado na transição
- Peso na entrada de CRÍTICO: ~40g, com buzzer acionado uma vez

**Resultado esperado:** transição para ATENÇÃO após 10s com LED amarelo; transição para CRÍTICO após mais 10s com LED vermelho e bipe do buzzer

**Resultado observado:** exatamente o esperado. O LED amarelo acendeu após a persistência ser satisfeita. Em seguida, o LED vermelho acendeu e o buzzer emitiu um bipe na entrada do estado CRÍTICO. O monitor serial exibia eventos `estoque.avaliacao` com `"state":"ATENCAO"` e depois `"state":"CRITICO"`, com `"notified":true` após o acionamento do buzzer.

**Explicação:** a persistência de 10 segundos foi satisfeita em ambas as transições. O buzzer tocou apenas uma vez, confirmando o mecanismo de rearme. O evento emitido continha `"state":"CRITICO"` e `"notified":true`.

![Teste Decisão ATENÇÃO](evidencias/teste-decisao-atencao.png)

![Teste Decisão CRÍTICO](evidencias/teste-decisao-critico.png)

---

### Teste 3: Adversarial (matrícula 202105042, dígito final 2)

**Situação obrigatória (dígito 2):** mudanças rápidas, ruído ou acionamentos repetidos

**Por que uma implementação ingênua poderia falhar:** se a regra fosse apenas `if (weight < 150) { setState(WARNING); }`, qualquer leitura instantânea abaixo de 150g causaria a transição imediata, mesmo que o valor oscile para cima logo em seguida. O sistema ficaria entrando e saindo de ATENÇÃO várias vezes por segundo, gerando alertas falsos e atuações desnecessárias.

**Mecanismo implementado para tratar o problema:** o cronômetro de persistência (`conditionStartAt`) é reiniciado sempre que o valor volta a subir acima do limiar antes dos 10 segundos. Assim, oscilações rápidas não satisfazem a condição de permanência e nenhuma transição ocorre.

**Estado inicial:** sistema em NORMAL com peso em torno de ~161g

**Sequência de entradas aplicada:** mover o potenciômetro rapidamente entre valores de ~112g (abaixo de 150g) e ~159g (acima de 150g), várias vezes, sem manter nenhum dos valores por 10 segundos

**Resultado esperado:** estado permanece NORMAL, sem transição para ATENÇÃO, mesmo com o valor cruzando o limiar várias vezes

**Resultado observado:** o monitor serial mostrou eventos `estoque.avaliacao` com o valor oscilando entre 112g e 159g. O campo `"state"` permaneceu `"NORMAL"` em todos os eventos. O campo `persisted_ms` resetava quando o valor voltava acima de 150g, confirmando que o cronômetro foi reiniciado. Nenhum LED amarelo foi acionado.

**Explicação:** a persistência de 10 segundos funciona como um filtro temporal. Variações rápidas ao redor do limiar não ativam transições. Só uma condição sustentada por tempo suficiente gera mudança de estado.

![Teste Adversarial](evidencias/teste-adversarial.png)

---

## 9. Limitações da Simulação

**Entrada substituta:** o potenciômetro representa uma célula de carga mas não tem as mesmas características elétricas. Não há tara, calibração, ruído de conversão analógica real, flutuação térmica ou histerese mecânica. Em hardware real, seria necessário implementar filtragem (média móvel ou mediana) para suavizar o sinal do HX711.

**Tempo sem NTP:** o campo `eventTimeMs` usa `millis()` desde o início da simulação. Em produção, o ESP32 precisaria sincronizar com um servidor NTP via SNTP para emitir timestamps reais, essenciais para correlacionar eventos com outros sistemas.

**Wokwi VS Code sem plano pago:** o editor visual do `diagram.json` exige plano pago. Toda edição do circuito foi feita diretamente no JSON em modo texto (clique com botão direito na aba e selecionar "Reopen Editor With... Text Editor").

**Ausência de broker MQTT:** a integração com o broker MQTT local (Mosquitto) e a camada de névoa foram modeladas na Atividade 02 mas não implementadas neste protótipo, pois o Wokwi não suporta conexão de rede com o ambiente externo sem configuração adicional. Essa camada permanece como evolução futura.

---

## 10. Declaração de Uso de Inteligência Artificial Generativa

Utilizei a ferramenta **Claude (Anthropic)** em partes pontuais desta atividade.

**Partes em que a ferramenta foi utilizada:**

- **Geração do `diagram.json`:** a ferramenta gerou a estrutura inicial do arquivo com todos os componentes (ESP32, potenciômetro, três LEDs e buzzer), as atribuições de pinos (D34, D25, D26, D27, D32) e as conexões entre eles, incluindo as ligações com o `$serialMonitor` para que a saída serial fosse exibida corretamente no ambiente VS Code com PlatformIO.

- **Sugestão dos limiares de histerese:** a ferramenta sugeriu os valores de 150g e 170g para a zona de histerese do estado ATENÇÃO e de 50g e 70g para o estado CRÍTICO, considerando o contexto da despensa (potes de café com capacidade típica entre 250g e 500g). Os valores foram aceitos e mantidos após os testes confirmarem o comportamento esperado.

- **Configuração do ambiente de desenvolvimento local:** a ferramenta auxiliou na instalação e configuração do VS Code com as extensões PlatformIO e Wokwi for VS Code, na criação dos arquivos `platformio.ini` e `wokwi.toml`, e na resolução de problemas que surgiram durante o processo, como o monitor serial em branco e o comportamento incorreto dos LEDs.

- **Estruturação dos testes:**  pedi sugestões de como estruturar os testes a fim de cobrir todo o cenário e contexto pedido no enunciado. 

- **Dúvidas sobre o código e conceitos da disciplina:** a ferramenta esclareceu dúvidas sobre a implementação da máquina de estados, o funcionamento do cronômetro de persistência, a lógica de rearme do buzzer e a relação do protótipo com conceitos apresentados nas aulas, como histerese, janela temporal, contrato de evento e distribuição do processamento entre dispositivo, borda e nuvem.

**Sugestões aceitas:** os limiares de histerese, a estrutura do `diagram.json` e a organização dos testes foram aceitos como ponto de partida e ajustados conforme necessário durante a execução.


---

## 11. Link do Projeto Wokwi

[https://wokwi.com/projects/475239250363384833](https://wokwi.com/projects/475239250363384833)

O link acima dá acesso ao projeto completo com o circuito e o código. Os arquivos desta pasta constituem a versão oficial da entrega. O link serve para facilitar a execução e a inspeção durante a correção.