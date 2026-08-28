# Atividade 01 - Hipótese Inicial de Sistema Ubíquo



**Integrantes:** Hugo Santos e Kelvin Oliveira

**Cenário Escolhido:** Despensa Inteligente Doméstica



## Parte 1: Compreensão do Problema



**1. Problema e usuários:** 

O sistema resolve a falta de gestão de mantimentos básicos, evitando o desperdício por perda de validade e as idas desnecessárias ao mercado por esquecimento. Os usuários são famílias ou profissionais com rotinas ágeis que precisam automatizar o controle do próprio estoque doméstico.



**2. Contexto:** 

Para a solução funcionar, é necessário perceber a variação de massa (peso) dos recipientes, o tipo de mantimento armazenado e o contexto temporal (dias da semana) para definir o momento ideal e menos invasivo de notificar o usuário.



**3. Dispositivos e comunicação:** 

Células de carga (sensores de peso) acopladas a módulos conversores HX711 transmitem o sinal para um microcontrolador ESP32. A comunicação do ESP32 (gateway) com o servidor ocorrerá via rede Wi-Fi local utilizando o protocolo leve MQTT.



**4. Processamento e resposta:** 

Os dados viajam por um broker MQTT até um backend remoto estruturado para alta disponibilidade (utilizando ecossistema Spring Boot e PostgreSQL para persistência). O sistema processa o histórico de consumo, prevê a data de término do produto e gera automaticamente uma lista de compras consolidada na interface.



**5. Risco principal:** 

A **confiabilidade dos dados (calibração mecânica)**. Como as células de carga ficarão sob peso constante a longo prazo, elas podem sofrer fadiga de material e perder a precisão (desvio de tara), gerando alertas falsos de despensa vazia.



## Parte 2: Modelagem do Sistema



**6. Sensores, atuadores e gateway:**

*   **Sensor:** Célula de carga, responsável por medir a deformação física gerada pela massa do alimento.

*   **Gateway:** ESP32, atua localmente processando o sinal digital do sensor e publicando os dados formatados na rede.

*   **Atuador:** Virtual; o aplicativo construído em React atua recebendo notificações push e atualizando a interface visual do usuário.



**7. Classificação do Sistema:**

Pode ser classificado como **IoT** (por conectar objetos físicos à internet enviando telemetria) e **Aplicação Ubíqua** (pois opera de forma invisível no ambiente, inferindo necessidades e se adaptando ao usuário sem exigir que ele faça inventários manuais).



**8. Contexto e adaptação:**

*   **Adaptação de Anomalia:** Se o consumo de um item acelerar drasticamente em um fim de semana (ex: visitas em casa), o sistema entende a mudança de contexto e gera um alerta imediato de falta, mas não utiliza esse pico para distorcer a média normal de consumo mensal.

*   **Adaptação de Rotina:** Em vez de notificar o usuário a cada grama consumida, o sistema consolida os itens que acabarão em breve e envia uma única lista adaptada na sexta-feira à tarde, facilitando a rotina de compras do fim de semana.



## Fluxo da Informação



O caminho do dado desde a prateleira até a resposta final:



1. **Fenômeno físico:** Variação de massa do alimento no pote.

2. **Sensor:** Célula de carga altera sua resistência elétrica.

3. **Gateway/Comunicação:** O ESP32 formata o peso em JSON e publica em um tópico MQTT via Wi-Fi.

4. **Processamento:** Um microsserviço no backend compara o peso atual com o histórico armazenado no banco de dados.

5. **Decisão:** O algoritmo calcula a taxa de consumo e prevê que o café acabará em três dias.

6. **Resposta/Atuador:** O aplicativo notifica o usuário com a sugestão de reposição adicionada à lista de compras.

