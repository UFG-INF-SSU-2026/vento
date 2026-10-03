# Marco 2: Despensa Inteligente Doméstica

Disciplina: Software para Sistemas Ubíquos (UFG), Prof. Dr. Otávio Calaça Xavier
Integrantes: Kelvin de Oliveira e Hugo Santos

## Visão geral

O Marco 2 valida uma fronteira real de comunicação entre dois componentes do projeto. Um ESP32 simulado no Wokwi monitora o peso de um pote de café e publica eventos via MQTT. Um consumidor Java recebe, exibe e persiste esses eventos.
```
ESP32 (Wokwi) --WiFi--> Mosquitto (broker local, porta 1883) --> Consumer Java
```
O potenciômetro substitui a célula de carga, e o backend do sistema completo ainda não existe. O consumer Java cumpre o papel de consumidor neste marco.

## Componentes e responsabilidades

| Componente | Papel | Responsabilidade |
|---|---|---|
| `producer/` (ESP32 no Wokwi) | Produtor | Lê o peso (potenciômetro), valida a faixa, executa a máquina de estados (NORMAL, ATENCAO, CRITICO, INVALIDO) com histerese e persistência de 10 s, aciona LEDs e buzzer, sincroniza o horário via SNTP e publica 1 evento JSON por segundo |
| Mosquitto | Broker (middleware) | Recebe as publicações e as distribui aos assinantes do tópico. Sem autenticação, apenas para desenvolvimento |
| `consumer-java/` (Java) | Consumidor | Assina o tópico, exibe cada evento no terminal com cor por estado e grava cada evento em `logs/events.jsonl` (um JSON por linha) |

## Decisões de planejamento

| Decisão | Escolha | Motivo |
|---|---|---|
| Mecanismo de comunicação | MQTT (publish/subscribe) | Desacopla produtor e consumidor, é leve e é o protocolo previsto desde a Atividade 2 |
| Tópico | `despensa/pote-cafe-01/telemetria` | Hierarquia por domínio, entidade e finalidade (telemetria) |
| QoS | 0 | O evento é telemetria frequente e periódica, e a perda ocasional é tolerável no protótipo |
| Formato | JSON versionado (`schemaVersion: 1`) | Contrato em [contract.md](docs/contract.md) |
| Identificação do evento | `eventId` = `{deviceId}-{sequence}` | Rastreabilidade e detecção de perda ou repetição |
| Validação | No ESP32 | O backend não existe neste marco. O ESP32 classifica a leitura e publica com `valid: false` e `state: INVALIDO` |
| Persistência | Arquivo JSONL | Simples e legível, um evento por linha |

## Condição de falha considerada

Consumer iniciado com o broker indisponível: o consumer tenta reconectar a cada 5 segundos até o broker estar no ar. Ao conectar, assina o tópico e passa a persistir os eventos. Após essa primeira conexão, uma eventual queda do broker é tratada pela reconexão automática do cliente MQTT (Paho), sem intervalo fixo. Veja o passo a passo em [Teste de falha](#teste-de-falha-consumer-sem-broker).

## Arquitetura

O planejamento da integração está representado em dois diagramas PlantUML, versionados em [docs/](docs/). Os arquivos `.puml` são a fonte, e os `.png` são as imagens exportadas.

### Diagrama de componentes

Mostra quem participa da integração e qual é a responsabilidade de cada parte. O ESP32 (simulado no Wokwi) lê o peso no potenciômetro, valida a faixa, executa a máquina de estados, aciona LEDs e buzzer, sincroniza o horário via SNTP e publica os eventos. O Mosquitto, na máquina local, recebe as publicações e as distribui aos assinantes do tópico `despensa/pote-cafe-01/telemetria`. O consumer Java assina esse tópico, exibe cada evento no terminal com cor por estado e grava cada evento em `logs/events.jsonl`. O diagrama também indica o QoS 0 da publicação, o acesso ao broker pelo Private Gateway do Wokwi (`host.wokwi.internal`) e a condição de falha considerada.
![Diagrama de componentes](docs/architecture-components.png)

Fonte: [docs/architecture-components.puml](docs/architecture-components.puml)

### Diagrama de sequência

Mostra a ordem das mensagens ao longo do tempo. Começa pela condição de falha: o consumer iniciado com o broker fora do ar tenta conectar a cada 5 segundos até obter resposta. Com o broker no ar, o consumer conecta e assina o tópico. Em seguida o ESP32 conecta ao WiFi, sincroniza o horário via SNTP e conecta ao broker. Na operação normal, a cada segundo o ESP32 avalia o estado e publica um evento `estoque.avaliacao`, o broker o entrega ao consumer, e o consumer o exibe e o grava no log.
![Diagrama de sequência](docs/architecture-sequence.png)

Fonte: [docs/architecture-sequence.puml](docs/architecture-sequence.puml)


## Contrato do evento

Campos, tipos, exemplo e regras de estado em [contract.md](docs/contract.md). Versão atual: `1`.

## Estrutura do Marco 2

```
marco-2/
  README.md
  mosquitto.conf
  helper/
    manual.md
  consumer-java/
    src/
      main/
        java/
          Consumer.java
    pom.xml
  producer/
    platformio.ini
    wokwi.toml
    diagram.json
    src/
      main.cpp
   docs/
   contract.md
   architecture-components.png
   architecture-components.puml
   architecture-sequence.png
   architecture-sequence.puml
   

```

O repositório completo (`vento`) também contém as Atividades 1 e 2 e as pastas da Atividade 3 de cada integrante. Este README trata apenas da pasta `marco-2`.

## Requisitos mínimos

| Item | Detalhe |
|---|---|
| Sistema operacional | Windows, Linux ou macOS |
| Git | Para clonar o repositório |
| JDK | Java 17 ou superior |
| Maven | Gerencia dependências e build do consumer (instalação abaixo) |
| Mosquitto | Broker MQTT (instalação abaixo) |
| Visual Studio Code | Editor onde o produtor é compilado e simulado |
| Extensão PlatformIO IDE | Compila o firmware do ESP32 |
| Extensão Wokwi for VS Code | Simula o ESP32 |
| Licença do Wokwi | Ativada no VS Code
| Internet | Necessária para o Wokwi, para o download das bibliotecas do PlatformIO e para o SNTP (`pool.ntp.org`) |


**Precisa de ajuda para preparar o ambiente?** Veja o [manual de instalação do VS Code, PlatformIO e Wokwi](helper/manual.md).

## Instalação

### 1. Clonar o repositório

```bash
git clone https://github.com/UFG-INF-SSU-2026/vento.git
cd vento/marco-2
```

Todos os comandos abaixo partem da pasta `marco-2`, exceto quando indicado.

### 2. Instalar o Mosquitto

**Windows** (PowerShell):

```powershell
winget install EclipseMosquitto.Mosquitto
```

O executável fica em `C:\Program Files\mosquitto\mosquitto.exe`, que normalmente não está no PATH. Os comandos deste README usam o caminho completo, então não é necessário alterá-lo.

O instalador cria um serviço do Windows que pode ocupar a porta 1883. Se você já tiver o Mosquitto instalado como serviço, pare-o antes, em um PowerShell como administrador:

```powershell
Stop-Service mosquitto
```

**Linux (Debian/Ubuntu):**

```bash
sudo apt update
sudo apt install mosquitto mosquitto-clients
sudo systemctl stop mosquitto
```

O pacote inicia o Mosquitto como serviço. O último comando o para, para liberar a porta 1883 e permitir usar o `mosquitto.conf` do projeto.

**macOS** (Homebrew):

```bash
brew install mosquitto
```

### 3. Instalar o JDK e o Maven

**Windows:**

```powershell
winget install Microsoft.OpenJDK.17
winget install Apache.Maven
```

**Linux (Debian/Ubuntu):**

```bash
sudo apt update
sudo apt install openjdk-17-jdk maven
```

**macOS** (Homebrew):

```bash
brew install openjdk@17 maven
```

Confirme as instalações:

```bash
java -version
mvn -version
```

As dependências do consumer (cliente MQTT Paho e biblioteca JSON) ficam declaradas em `consumer-java/pom.xml` e são baixadas automaticamente pelo Maven na primeira execução.

## Como executar

Você usará **dois terminais** e o **VS Code**. Mantenha os terminais abertos durante todo o teste. A ordem importa: broker, consumer e só depois a simulação.

### Terminal 1: broker

Na pasta `marco-2`:

**Windows:**

```powershell
& "C:\Program Files\mosquitto\mosquitto.exe" -c .\mosquitto.conf -v
```

**Linux:**

```bash
mosquitto -c ./mosquitto.conf -v
```

**macOS** (Apple Silicon; em Mac Intel, troque `/opt/homebrew` por `/usr/local`):

```bash
/opt/homebrew/opt/mosquitto/sbin/mosquitto -c ./mosquitto.conf -v
```

Deve aparecer `mosquitto version ... running`. Se o comando voltar ao prompt sem saída, a porta 1883 provavelmente está ocupada por outro Mosquitto (veja [Problemas comuns](#problemas-comuns)).

### Terminal 2: consumer

Abra outro terminal, entre na pasta `marco-2/consumer-java` e execute:

```bash
mvn exec:java
```

Na primeira execução, o Maven baixa as dependências e leva alguns minutos.

Deve aparecer `Connected to broker`, `Subscribed to 'despensa/pote-cafe-01/telemetria'` e `Waiting for events...`. No terminal do broker aparece a conexão de `despensa-consumer-java`.

### VS Code: compilar e iniciar a simulação

1. Abra a pasta `producer` no VS Code. Pode ser pelo menu File > Open Folder, ou por um terceiro terminal, a partir de `marco-2`:

```bash
   code producer
```

   É importante abrir **a pasta `producer`** (não a raiz do repositório), porque é ali que estão `platformio.ini` e `wokwi.toml`.

2. Se ainda não ativou a licença do Wokwi neste computador, pressione F1 e execute `Wokwi: Request a New License`. Quem já ativou antes não precisa repetir.

3. Compile o firmware: pressione F1, execute `PlatformIO: New Terminal` e, no terminal que abrir, rode:

```bash
   pio run
```

   O resultado deve terminar em `SUCCESS`. Na primeira execução, o PlatformIO baixa as dependências e leva alguns minutos. Refaça esse passo sempre que alterar o `main.cpp`.

4. Inicie a simulação: pressione F1 e execute `Wokwi: Start Simulator`.

### O que deve acontecer

1. **Serial do Wokwi:** `WiFi connected`, `Time synced` e `MQTT connected`, seguidos de um evento JSON por segundo.
2. **Terminal do broker:** `New client connected ... as esp32-kelvin-01` e, a cada segundo, `Received PUBLISH` no tópico `despensa/pote-cafe-01/telemetria`.
3. **Terminal do consumer:** um evento por segundo, colorido por estado (verde, amarelo, vermelho, cinza).
4. **Arquivo de log:** `logs/events.jsonl` é criado na pasta `marco-2` e cresce a cada evento.

Para conferir o log:

**Windows:**

```powershell
Get-Content .\logs\events.jsonl -Tail 5
```

**Linux e macOS:**

```bash
tail -n 5 logs/events.jsonl
```

## Testando os estados

No Wokwi, gire o potenciômetro (clique nele e ajuste o controle) e observe o campo `state` e os LEDs.

| Peso lido | Resultado |
|---|---|
| Acima de 170 g | NORMAL, LED verde |
| Abaixo de 150 g por 10 s | ATENCAO, LED amarelo |
| Abaixo de 50 g por 10 s (a partir de ATENCAO) | CRITICO, LED vermelho e um bipe do buzzer |
| Abaixo de 10 g ou acima de 480 g | INVALIDO, todos os LEDs apagados e dois bipes |

Para sair de ATENCAO de volta a NORMAL, o peso precisa passar de 170 g. Para sair de CRITICO para ATENCAO, precisa passar de 70 g (histerese). Regras completas em [contract.md](docs/contract.md).

## Teste de falha: consumer sem broker

1. Pare tudo com Ctrl+C: o consumer, o broker e a simulação do Wokwi.
2. Inicie **somente o consumer** (Terminal 2), com o broker desligado. Ele deve repetir, a cada 5 segundos, `[WARN] Broker not reachable. Retrying in 5s...`.
3. Aguarde pelo menos duas tentativas e suba o broker (Terminal 1).
4. Na tentativa seguinte, o consumer deve mostrar `[INFO] Connected to broker` e `[INFO] Subscribed to ...`.
5. Inicie a simulação no Wokwi e confirme que os eventos chegam ao consumer e ao log.

## Encerrando

Pare a simulação no Wokwi e use Ctrl+C no consumer e no broker.

## Problemas comuns

| Sintoma | Causa provável | O que fazer |
|---|---|---|
| Erro de build no Maven (dependência não encontrada) | Sem acesso à internet na primeira execução, ou repositório Maven bloqueado | Verifique a conexão com a internet e rode `mvn exec:java` novamente |
| Broker volta ao prompt sem saída | Porta 1883 ocupada por outro Mosquitto, ou serviço ativo | Pare o serviço (`Stop-Service mosquitto` no Windows, `sudo systemctl stop mosquitto` no Linux) e rode de novo |
| Serial do Wokwi mostra `MQTT failed, rc=-2` | O simulador não alcança o broker | Confira `gateway = true` no `producer/wokwi.toml`, o host `host.wokwi.internal` no `main.cpp`, a licença do Wokwi e se o broker está no ar |
| Broker sem nenhum `PUBLISH` apesar de `MQTT connected` | Payload maior que o buffer do cliente MQTT | Confira `mqttClient.setBufferSize(512)` no `setup()` do `main.cpp` |
| Wokwi não conecta mesmo com tudo certo | Firewall bloqueando a porta 1883 | Libere a porta 1883 de entrada (no Windows: `New-NetFirewallRule -DisplayName "Mosquitto 1883" -Direction Inbound -Protocol TCP -LocalPort 1883 -Action Allow`, em PowerShell como administrador) |
| `pio` não é reconhecido | O comando não está no PATH | Use F1 e `PlatformIO: New Terminal`, onde o `pio` já funciona |
| `ModuleNotFoundError: paho` | Dependências do consumer não instaladas | Repita o passo 3 da instalação |
| `Time synced` nunca aparece | Sem acesso ao servidor SNTP | Verifique a conexão com a internet |