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

## Situação atual

Nas atividades práticas, o sistema é construído por partes, em forma de protótipos. O ESP32 é simulado no Wokwi e potenciômetros substituem as células de carga.

| Entrega | O que traz |
|---|---|
| Marco 3 | Comunicação protegida com certificados dos dois lados (mTLS), permissões por tópico (ACL) e conteúdo cifrado (AES-256-GCM), além do consumidor Java com banco PostgreSQL e API HTTPS com login |
| Marco 4 (em andamento) | Aplicativo Android, previsão de término do estoque, contexto de localização com lista de compras, configuração remota do ESP32 com confirmação, fila de reenvio de eventos no firmware, perfis de acesso (USER e ADMIN) e execução do banco, broker e backend com Docker |

Ciclo fechado no Marco 4: `ESP32 → backend → app → configuração → ESP32`. Pendentes: relatório final, artigo e vídeo.

## Como executar

A versão mais recente está na pasta `marco-4`:

1. [README do Marco 4](marco-4/README.md): como subir o projeto com Docker ou manualmente e como instalar o aplicativo.
2. [Guia de implantação](marco-4/docs/implantacao.md): versões das ferramentas, certificados e credenciais de teste.
3. [Contrato das mensagens](marco-4/docs/contract.md): tópicos, formatos e regras.

## Estrutura do repositório

```
vento/
  atividade-01.md                              Hipótese inicial de sistema ubíquo
  atividade-02.md                              Modelagem de processamento de eventos
  atividade-03-hugo-santos-202105036/          Protótipo individual (Hugo)
  atividade-03-kelvin-oliveira-202105042/      Protótipo individual (Kelvin)
  marco-2/                                     Integração ESP32, MQTT e consumidor Java
  marco-3/                                     Segurança e criptografia da integração
  marco-4/                                     Aplicativo, previsão, contexto e configuração remota
  README.md
```

| Caminho | Conteúdo |
|---|---|
| `atividade-01.md` | Problema, usuários, contexto, dispositivos, comunicação, processamento, resposta e riscos do sistema completo |
| `atividade-02.md` | Contrato dos eventos, qualidade e validação, janela e estado, semântica temporal, eventos atrasados, distribuição entre dispositivo, névoa e nuvem, comportamento diante de falha |
| `atividade-03-hugo-santos-202105036/` | Protótipo no Wokwi com foco em comunicação e resiliência: contrato de evento, heartbeat, sequência e comportamento em desconexão |
| `atividade-03-kelvin-oliveira-202105042/` | Protótipo no Wokwi com foco em decisão e atuação: máquina de estados, histerese, persistência de 10 s, rearme do buzzer e estado inválido |
| `marco-2/` | Integração real entre dois componentes: produtor ESP32 (Wokwi), broker Mosquitto e consumidor Java, comunicando por MQTT |
| `marco-3/` | Evolução do Marco 2 com segurança: 3 células por ESP32, QoS 1 com sessão persistente, janelas de envio de 30 s, descarte de duplicatas, mTLS, ACL e conteúdo cifrado (AES-256-GCM). O [README da pasta](marco-3/README.md) traz o passo a passo para gerar os certificados, executar e testar |
| `marco-4/` | Evolução do Marco 3 descrita em [Situação atual](#situação-atual) |
