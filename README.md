# Vento: Despensa Inteligente Doméstica

Projeto da disciplina Software para Sistemas Ubíquos (UFG, Instituto de Informática), Prof. Dr. Otávio Calaça Xavier.

Integrantes: Kelvin de Oliveira e Hugo Santos

## Objetivo

Monitorar automaticamente o nível de estoque dos itens de uma despensa doméstica. O sistema percebe a variação de massa dos recipientes, interpreta se o nível está adequado, baixo ou crítico e avisa o usuário antes que o produto acabe, evitando desperdício e idas desnecessárias ao mercado.

A visão do sistema completo, definida nas Atividades 1 e 2, é:

1. Célula de carga com módulo HX711 mede o peso do recipiente.
2. Um ESP32 formata o peso em eventos JSON e os publica via MQTT.
3. Um broker MQTT local (Mosquitto) distribui os eventos.
4. Um backend (Spring Boot e PostgreSQL) processa o histórico, calcula a taxa de consumo e prevê a data de término do item.
5. Um aplicativo React exibe a lista de compras e os alertas.

Nas atividades práticas, o sistema é construído por partes, em forma de protótipos. O potenciômetro simula a célula de carga, e o backend ainda não existe.

## Estrutura do repositório

```
vento/
  atividade-03-kelvin-oliveira-202105042/ Protótipo individual (Kelvin)
  atividade-03-hugo-santos-202105036/   Protótipo individual (Hugo)
  marco-2/             Integração ESP32, MQTT e consumer
  atividade-01/        Hipótese inicial de sistema ubíquo
  atividade-02/        Modelagem de processamento de eventos
  README.md
```

| Pasta | Conteúdo                                                                                                                                                                          |
|---|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `atividade-03-hugo-santos-202105036/` | Protótipo no Wokwi com foco em comunicação e resiliência: contrato de evento, heartbeat, sequência e comportamento em desconexão                                                  |
| `atividade-03-kelvin-oliveira-202105042/` | Protótipo no Wokwi com foco em decisão e atuação: máquina de estados, histerese, persistência de 10 s, rearme do buzzer e estado inválido                                         |
| `marco-2/` | Integração real entre dois componentes: produtor ESP32 (Wokwi), broker Mosquitto e consumerJava, comunicando por MQTT                                                             |
| `atividade-01.md` | Problema, usuários, contexto, dispositivos, comunicação, processamento, resposta e riscos do sistema completo                                                                     |
| `atividade-02.md` | Contrato dos eventos, qualidade e validação, janela e estado, semântica temporal, eventos atrasados, distribuição entre dispositivo, névoa e nuvem, comportamento diante de falha |
