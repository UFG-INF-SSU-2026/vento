# Marco 3: Despensa Inteligente Doméstica (segurança e criptografia)

Disciplina: Software para Sistemas Ubíquos (UFG), Prof. Dr. Otávio Calaça Xavier
Integrantes: Kelvin de Oliveira e Hugo Santos

## Visão geral

O Marco 3 evolui a integração do Marco 2 em duas frentes: o comportamento do dispositivo e a segurança da comunicação.

1. **Comportamento:** um ESP32 simulado no Wokwi monitora 3 células de carga (3 potenciômetros), acumula as leituras em janelas de 30 s e publica um resumo por célula via MQTT em QoS 1. Qualquer mudança de estado é publicada na hora.
2. **Segurança:** só quem tem um certificado assinado pela nossa CA consegue conectar ao broker (mTLS), cada cliente só faz o que a ACL permite, e o conteúdo de cada mensagem viaja cifrado (AES-256-GCM), de forma que nem o broker consegue lê-lo.

```
ESP32 (Wokwi) --WiFi, TLS 1.2 com certificado de cliente--> Mosquitto (porta 8883) --TLS 1.2 com certificado de cliente--> Consumer Java
        mensagem cifrada com AES-256-GCM (só o ESP32 e o consumer têm a chave)
```

Os potenciômetros substituem as células de carga, e o backend do sistema completo ainda não existe. O consumer Java cumpre o papel de consumidor neste marco e é a base do futuro backend.

## Mudanças em relação ao Marco 2

O Marco 2 permanece intacto na pasta `marco-2`. O contrato anterior (versão 1) está documentado lá, e o contrato desta entrega (versão 2) está em [docs/contract.md](docs/contract.md).

| Item | Marco 2 | Marco 3 |
|---|---|---|
| Células por ESP32 | 1 | 3 (uma mensagem por célula) |
| Frequência de envio | 1 evento por segundo | Resumo a cada 30 s e evento a cada mudança de estado |
| Conteúdo do evento | Leitura instantânea (`value`) | Último valor, média, mínimo, máximo e contagens da janela |
| QoS | 0 | 1, com sessão persistente no consumer |
| Duplicatas | Não tratadas | Consumer descarta `eventId` repetido (inclui `bootId` por partida) |
| Tópico | `despensa/pote-cafe-01/telemetria` | `despensa/{entityId}/telemetria`, assinado como `despensa/+/telemetria` |
| Broker | Porta 1883, sem autenticação | Porta 8883, mTLS e ACL, com persistência |
| Conteúdo da mensagem | JSON em texto claro | Cifrado com AES-256-GCM |
| LEDs e buzzer | Presentes | Removidos |
| Biblioteca MQTT do ESP32 | PubSubClient (só publica em QoS 0) | arduino-mqtt (`256dpi/MQTT`), que publica em QoS 1 |

## Componentes e responsabilidades

| Componente | Papel | Responsabilidade |
|---|---|---|
| `producer/` (ESP32 no Wokwi) | Produtor | Lê 3 potenciômetros a cada segundo, valida a faixa, executa uma máquina de estados por célula (NORMAL, ATENCAO, CRITICO, INVALIDO) com histerese e persistência de 10 s, acumula as leituras em janelas de 30 s, cifra o resumo e publica por mTLS em QoS 1. Sincroniza o horário via SNTP |
| Mosquitto | Broker (middleware) | Autentica cada cliente pelo certificado, aplica a ACL, guarda as mensagens de sessões persistentes e distribui as mensagens sem conseguir lê-las |
| `consumer-java/` (Java) | Consumidor | Conecta por mTLS, assina `despensa/+/telemetria` em QoS 1, decifra e autentica cada mensagem, descarta duplicatas, exibe cada evento no terminal e grava em `logs/events.jsonl` |
| `generate-certs` (scripts) | Utilitário | Gera a CA local, os certificados do broker, do ESP32 e do consumer, a chave do conteúdo e o cabeçalho de certificados do firmware |

## Decisões de planejamento

| Decisão | Escolha | Motivo |
|---|---|---|
| Mecanismo de comunicação | MQTT (publish/subscribe) | Desacopla produtor e consumidor e é leve |
| Tópico | `despensa/{entityId}/telemetria` | Uma mensagem por célula, com a mesma hierarquia do Marco 2 |
| QoS | 1 | Entrega pelo menos uma vez, com confirmação. A sessão persistente guarda as mensagens enquanto o consumer está fora |
| Envio | Janela de 30 s e envio imediato em mudança de estado | Reduz o tráfego sem atrasar alertas. Cada resumo é um ponto da janela de consumo de 7 dias do backend (Atividade 2) |
| Duplicatas | `eventId` = `{deviceId}-{entityId}-{bootId}-{sequence}` | O QoS 1 pode reentregar. O `bootId` aleatório evita colisão quando o `sequence` volta a 1 após um reinício |
| Formato | JSON versionado (`schemaVersion: 2`) | Contrato em [docs/contract.md](docs/contract.md) |
| Autenticação | mTLS (certificado de cliente) | Identifica quem conecta sem senha e criptografa o canal |
| Autorização | ACL por identidade do certificado | Cada cliente só faz o que lhe cabe |
| Confidencialidade ponta a ponta | AES-256-GCM sobre o JSON, em bytes puros | O broker não precisa ler o conteúdo, e uma mensagem alterada ou forjada é rejeitada |
| Persistência do consumer | Arquivo JSONL | Simples e legível, um evento por linha |

## Segurança

São três camadas independentes, e cada uma cobre o que as outras não cobrem.

| Camada | O que resolve | Onde é configurada |
|---|---|---|
| mTLS | Só clientes com certificado assinado pela nossa CA conectam, e o caminho entre cada cliente e o broker é criptografado. O cliente também confere que está falando com o broker verdadeiro | `mosquitto.conf`, `certs/`, `producer/src/certs.h`, `consumer-java/consumer.properties` |
| ACL | Cada cliente autenticado só publica ou assina o que lhe cabe | `acl.txt` |
| Conteúdo cifrado (AES-256-GCM) | O broker e quem estiver no caminho não leem o JSON, e mensagens alteradas ou forjadas são descartadas | `main.cpp` (cifra) e `PayloadDecryptor.java` (decifra) |

### Identidades e permissões (ACL)

O broker usa o nome do certificado como identidade.

| Cliente | Certificado | Permissão |
|---|---|---|
| ESP32 | `esp32-kelvin-01` | Só publica em `despensa/+/telemetria` |
| Consumer | `despensa-consumer-java` | Só assina `despensa/+/telemetria` |

### Formato da mensagem cifrada

Os bytes publicados no tópico são, em sequência: valor aleatório de 12 bytes (diferente a cada mensagem), o JSON cifrado e a etiqueta de integridade de 16 bytes. O broker repassa esses bytes sem conseguir interpretá-los.

### Quem vê o quê

| Quem | O que consegue ler |
|---|---|
| Alguém interceptando a rede | Nada (canal TLS) |
| O broker | Tópico, tamanho e horário da mensagem, mas não o JSON |
| Alguém que invada o broker | Idem: o JSON continua ilegível |
| ESP32 e consumer | O JSON completo |

## Contrato do evento

Campos, tipos, exemplos, regras da janela e de duplicata em [docs/contract.md](docs/contract.md). Versão atual: `2`.

## Arquitetura

O planejamento está representado em dois diagramas PlantUML, versionados em [docs/](docs/). Os arquivos `.puml` são a fonte, e os `.png` são as imagens exportadas.

### Diagrama de componentes

Mostra quem participa, as camadas de segurança e a responsabilidade de cada parte.
![Diagrama de componentes](docs/architecture-components.png)

Fonte: [docs/architecture-components.puml](docs/architecture-components.puml)

### Diagrama de sequência

Mostra a ordem das mensagens: a conexão por mTLS do consumer e do ESP32, a operação com a janela de 30 s, a decifragem e o descarte de duplicatas, e as duas condições de falha.
![Diagrama de sequência](docs/architecture-sequence.png)

Fonte: [docs/architecture-sequence.puml](docs/architecture-sequence.puml)

## Estrutura do Marco 3

```
marco-3/
  README.md
  mosquitto.conf
  acl.txt
  generate-certs.cmd
  generate-certs.sh
  helper/
    manual.md
  consumer-java/
    consumer.example.properties
    pom.xml
    src/
      main/
        java/com/despensa/consumer/
          ConsumerApplication.java      Aplicação Spring Boot
          Config.java
          mqtt/                         MqttIngest, TelemetryCallback, TlsSocketFactoryProvider,
                                        PayloadDecryptor, DuplicateFilter, EventFormatter
          store/                        EventRepository (JDBC), EventLogger, WeightStore, WeightSample,
                                        ConsumptionCalculator, HistoryLoader
          security/                     SecurityConfig (Spring Security), LoginThrottle, LoginThrottleFilter,
                                        LoginAttemptListener, HashPasswordTool
          web/                          CellsController, SessionController, StreamController, StreamBroadcaster
        resources/
          application.properties
          static/                       index.html, dashboard.css, dashboard.js
      test/                             Testes de segurança (MockMvc) e do cálculo de consumo
  db/init/                              Schema e usuário de banco (executados na criação do container)
  docker-compose.yml                    PostgreSQL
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

Arquivos gerados localmente e que **não** vão para o Git: `certs/`, `producer/src/certs.h`, `consumer-java/consumer.properties`, `mosquitto.db` e `logs/`.

O repositório completo (`vento`) também contém as Atividades 1 e 2, o Marco 2 e as pastas da Atividade 3 de cada integrante. Este README trata apenas da pasta `marco-3`.

## Requisitos mínimos

| Item | Detalhe |
|---|---|
| Sistema operacional | Windows, Linux ou macOS |
| Git | Para clonar o repositório. No Windows, o Git também fornece o bash e o OpenSSL usados pelo script de certificados |
| OpenSSL | Gera os certificados. No Linux e no macOS costuma já estar instalado |
| JDK | Java 17 ou superior |
| Maven | Gerencia dependências e build do consumer (instalação abaixo) |
| Mosquitto | Broker MQTT (instalação abaixo) |
| Visual Studio Code | Editor onde o produtor é compilado e simulado |
| Extensão PlatformIO IDE | Compila o firmware do ESP32 |
| Extensão Wokwi for VS Code | Simula o ESP32 |
| Licença do Wokwi | Ativada no VS Code |
| Internet | Necessária para o Wokwi, para o download das bibliotecas do PlatformIO e para o SNTP (`pool.ntp.org`) |

**Precisa de ajuda para preparar o ambiente?** Veja o [manual de instalação do VS Code, PlatformIO e Wokwi](helper/manual.md).

## Instalação

### 1. Clonar o repositório

```bash
git clone https://github.com/UFG-INF-SSU-2026/vento.git
cd vento/marco-3
```

Todos os comandos abaixo partem da pasta `marco-3`, exceto quando indicado.

### 2. Instalar o Mosquitto

**Windows** (PowerShell):

```powershell
winget install EclipseMosquitto.Mosquitto
```

O executável fica em `C:\Program Files\mosquitto\mosquitto.exe`, que normalmente não está no PATH. Os comandos deste README usam o caminho completo.

O instalador cria um serviço do Windows que pode ocupar a porta do broker. Se você já tiver o Mosquitto instalado como serviço, pare-o antes, em um PowerShell como administrador:

```powershell
Stop-Service mosquitto
```

**Linux (Debian/Ubuntu):**

```bash
sudo apt update
sudo apt install mosquitto mosquitto-clients
sudo systemctl stop mosquitto
```

O último comando para o serviço, para permitir usar o `mosquitto.conf` do projeto.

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

### 4. Gerar os certificados e as chaves

Esta etapa é obrigatória e precisa ser feita **antes** de subir qualquer componente, porque os certificados não ficam no repositório. Cada pessoa gera os seus.

**Windows** (PowerShell, dentro de `marco-3`):

```powershell
.\generate-certs.cmd
```

Se o PowerShell bloquear a execução, rode antes `Set-ExecutionPolicy -Scope Process Bypass`. O script usa o bash que vem com o Git for Windows.

**Linux e macOS:**

```bash
bash generate-certs.sh
```

O script cria:

| Arquivo | Função |
|---|---|
| `certs/ca.crt` e `certs/ca.key` | Autoridade certificadora local. Só o `ca.crt` é distribuído aos clientes |
| `certs/broker.crt` e `certs/broker.key` | Certificado do broker (válido para `host.wokwi.internal`, `localhost` e `127.0.0.1`) |
| `certs/esp32.crt` e `certs/esp32.key` | Certificado do ESP32 (identidade `esp32-kelvin-01`) |
| `certs/consumer.crt`, `certs/consumer.key` e `certs/consumer.p12` | Certificado do consumer (identidade `despensa-consumer-java`) e o keystore usado pelo Java |
| `certs/api.crt`, `certs/api.key` e `certs/api.p12` | Certificado HTTPS do dashboard e da API (válido para `localhost`, `127.0.0.1` e `::1`) e o keystore usado pelo Java |
| `certs/payload.key` | Chave de 256 bits usada para cifrar e decifrar o conteúdo |
| `producer/src/certs.h` | Cabeçalho com a CA, o certificado e a chave do ESP32 e a chave do conteúdo, para o firmware |

Para refazer tudo, acrescente `--force` (por exemplo, `.\generate-certs.cmd --force`). Depois de regenerar, **reinicie o broker, o consumer e recompile o firmware**, porque os certificados e a chave mudam.

Os certificados valem por 365 dias.

### 5. Configurar o consumer

O consumer lê os caminhos do keystore e a senha de um arquivo local. Copie o arquivo de exemplo, dentro de `consumer-java`:

**Windows:**

```powershell
Copy-Item .\consumer-java\consumer.example.properties .\consumer-java\consumer.properties
```

**Linux e macOS:**

```bash
cp consumer-java/consumer.example.properties consumer-java/consumer.properties
```

Os valores de exemplo já funcionam com os certificados gerados pelo script (a senha `changeit` é a do keystore de desenvolvimento).

## Como executar

Você usará **três terminais** e o **VS Code**. A ordem importa: certificados, broker, consumer e só depois a simulação.

### Terminal 1: broker

Na pasta `marco-3`:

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

Deve aparecer `Opening ipv4 listen socket on port 8883` e `mosquitto version ... running`. Se o comando voltar ao prompt sem saída, a porta provavelmente está ocupada por outro Mosquitto (veja [Problemas comuns](#problemas-comuns)).

### Terminal 2: consumer

Entre na pasta `marco-3/consumer-java` e execute:

```bash
mvn spring-boot:run
```

O consumer é uma aplicação Spring Boot. Deve aparecer `Tomcat started on port 8080 (https)`, `Connected to broker localhost:8883`, `Subscribed to 'despensa/+/telemetria' (QoS 1)` e `Waiting for events...`. No terminal do broker aparece a conexão de `despensa-consumer-java`. O banco precisa estar no ar antes (veja [Banco de dados](#banco-de-dados-postgresql-no-docker)).

Para gerar um jar executável: `mvn package` e depois `java -jar target/consumer.jar`, sempre a partir da pasta `consumer-java`.

### VS Code: compilar e iniciar a simulação

1. Abra a pasta `producer` no VS Code (File > Open Folder, ou `code producer` a partir de `marco-3`). É importante abrir **a pasta `producer`**, porque é ali que estão `platformio.ini` e `wokwi.toml`.
2. Se ainda não ativou a licença do Wokwi neste computador, pressione F1 e execute `Wokwi: Request a New License`.
3. Confirme que o arquivo `producer/src/certs.h` existe (foi gerado no passo 4). Sem ele a compilação falha.
4. Compile o firmware: pressione F1, execute `PlatformIO: New Terminal` e, no terminal que abrir, rode:

```bash
pio run
```

O resultado deve terminar em `SUCCESS`. 

1. Inicie a simulação: pressione F1 e execute `Wokwi: Start Simulator`.


## Banco de dados (PostgreSQL no Docker)

O consumer grava cada evento na tabela `telemetry_events` (schema em [db/init/001-schema.sql](db/init/001-schema.sql)). O `eventId` é a chave primária, então uma mensagem reentregue ou reprocessada é ignorada pelo banco, o que também protege contra duplicatas depois de reiniciar o consumer.

Pré-requisito: Docker com Docker Compose. Na pasta `marco-3`:

```powershell
Copy-Item .env.example .env
```

Troque `change-me` em `POSTGRES_PASSWORD` por uma senha sua. O `.env` não vai para o Git. Depois suba o banco **antes do consumer**:

```powershell
docker compose up -d
```

No `consumer-java/consumer.properties`, preencha `db.url`, `db.user` e `db.password` com `APP_DB_USER` e `APP_DB_PASSWORD` do `.env` (o `consumer.example.properties` traz o modelo). O consumer usa o usuário `vento_app`, que só consegue `SELECT` e `INSERT` na tabela de eventos (veja [Segurança do backend](#segurança-do-backend-api-e-banco)). A porta no host é a `5436`, para não colidir com outros Postgres locais. O banco escuta só em `127.0.0.1`.

Ao iniciar, o consumer importa o que houver em `logs/events.jsonl` (sem repetir o que já está no banco) e recarrega o histórico do banco. O `events.jsonl` continua sendo gravado como cópia de segurança: se uma gravação no banco falhar, o evento é recuperado na próxima partida.

| Comando | O que faz |
|---|---|
| `docker compose ps` | Mostra o estado do banco |
| `docker compose stop` | Para o banco, mantendo os dados |
| `docker compose down -v` | Apaga o banco e os dados (o schema é recriado na próxima subida) |
| `docker exec -it vento-postgres psql -U vento -d vento` | Abre o console SQL |

## API e dashboard do backend

O consumer também sobe um servidor **HTTPS** em `https://localhost:8080/`, acessível só na máquina local e protegido por login. Ao iniciar, ele recarrega o histórico do banco.

| Rota | Login | Descrição |
|---|---|---|
| `/` | Não | Página (login, peso atual de cada célula ao vivo e consumo diário dos últimos 7 dias). Não contém dados |
| `POST /api/login` | Não | Corpo JSON `{"username","password"}`. Cria a sessão (cookie) |
| `POST /api/logout` | Sim | Encerra a sessão e fecha os streams dela |
| `GET /api/session` | Sim | Responde 200 se a sessão é válida |
| `GET /api/cells` | Sim | Última leitura de cada célula: peso, média, estado e horário |
| `GET /api/cells/{entityId}/consumption/daily?days=7` | Sim | Consumo por dia (1 a 90 dias, padrão 7), do mais antigo ao de hoje |
| `GET /api/stream` | Sim | Stream SSE (`event: weight`) com cada novo evento recebido |

**Consumo diário:** soma das quedas de peso entre leituras válidas consecutivas (`lastValue`) da célula. Aumentos de peso são reabastecimentos e aparecem à parte em `refilledGrams`, sem abater do consumo. Janelas inválidas são ignoradas. Os dias seguem o fuso horário da máquina.

**Peso em tempo real:** o ESP32 publica um resumo a cada 30 s e um evento a cada mudança de estado, então o peso na tela se atualiza nesses momentos, não a cada segundo.

## Segurança do backend (API e banco)

O broker e as mensagens já são protegidos por mTLS, ACL e AES-GCM (veja [Segurança](#segurança)). Esta seção cobre o que o consumer expõe: a API e o banco.

| Proteção | Como funciona |
|---|---|
A segurança da API usa **Spring Security** (configuração em [SecurityConfig.java](consumer-java/src/main/java/com/despensa/consumer/security/SecurityConfig.java)).

| Proteção | Como funciona |
|---|---|
| HTTPS | O Tomcat embutido usa o certificado `certs/api.p12`, assinado pela CA do projeto (TLS 1.2 e 1.3). HTTP puro é recusado |
| Só na máquina local | O servidor escuta em `127.0.0.1`. O `StrictHttpFirewall` do Spring Security recusa (400) qualquer `Host` que não seja `localhost`, `127.0.0.1` ou `[::1]` (DNS rebinding) e qualquer método fora de GET, HEAD e POST, além de caminhos suspeitos |
| Login | Formulário em `POST /api/login`. A senha é guardada como hash bcrypt (`{bcrypt}...`, via `DelegatingPasswordEncoder`) em `api.password.hash`, nunca em texto. Usuário inexistente e senha errada recebem a mesma resposta (401) |
| Sessão | Sessão no servidor (cookie `__Host-JSESSIONID`: `Secure`, `HttpOnly`, `SameSite=Strict`). O ID é trocado no login (proteção contra fixação de sessão). Dura 8 h e termina no logout |
| Força bruta | 5 falhas de login em 15 min bloqueiam o endereço por 15 min (resposta 429), mesmo com a senha certa |
| CSRF | Token do Spring Security em todo `POST`: a página pede o token em `GET /api/csrf` e o envia no cabeçalho `X-CSRF-TOKEN`. Sem ele, o `POST` é recusado, mesmo com a senha certa. O token é renovado no login. Soma-se o `SameSite=Strict` do cookie |
| Cabeçalhos | CSP restritiva (sem scripts ou estilos inline), `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy: no-referrer`, `Cross-Origin-Resource-Policy`, HSTS e `Cache-Control: no-store` |
| Acesso | Só a página, o CSS, o JS e o `GET /api/csrf` são públicos, e nenhum deles traz dados. Todo o resto exige login e responde 401 sem sessão (nunca redireciona). Não existe página de login gerada pelo Spring |
| Streams ao vivo | Cada stream SSE pertence a uma sessão e é fechado no logout ou quando a sessão expira. No máximo 20 abertos |
| Entradas | `days` limitado a 90, ids de célula só com letras, números, `_` e `-`, cabeçalhos e formulários com tamanho máximo, mensagens de erro sem detalhes internos, sem cabeçalho `Server` |
| Banco | O consumer usa o usuário `vento_app`, só com `SELECT` e `INSERT`. Ele não consegue apagar, alterar ou criar tabelas. As consultas usam parâmetros do JDBC (`JdbcTemplate`) |

### Configurar

1. **Certificado da API.** Quem gerou os certificados antes desta versão não precisa regerar tudo (isso exigiria recompilar o firmware). Basta, na pasta `marco-3`:

```powershell
.\generate-certs.cmd --api-only
```

2. **Usuário do banco.** O `.env` precisa de `APP_DB_USER` e `APP_DB_PASSWORD` (veja `.env.example`). Em um banco novo, o script `db/init/002-app-role.sh` cria o usuário sozinho. Em um banco que já existe, rode uma vez depois de `docker compose up -d`:

```powershell
docker exec vento-postgres sh /docker-entrypoint-initdb.d/002-app-role.sh
```

3. **Login do dashboard.** Gere o hash bcrypt da sua senha (de 10 a 72 caracteres) em `consumer-java`:

```powershell
mvn -q compile exec:java "-Dexec.mainClass=com.despensa.consumer.security.HashPasswordTool"
```

Digite a senha e copie a linha `api.password.hash={bcrypt}...` para o `consumer.properties`, junto com `api.user`, `api.tls.keystore.path` e `api.tls.keystore.password` (modelo em `consumer.example.properties`). Reinicie o consumer. Se for colar a senha por um pipe no PowerShell 5.1, atenção: ele acrescenta um BOM ao texto, e o hash sairia errado. Digite a senha direto no prompt.

### Confiar na CA no navegador

Como a CA é local, o navegador avisa que o certificado não é confiável. Você pode seguir mesmo assim ou instalar a CA na sua conta de usuário do Windows (o Windows pede confirmação):

```powershell
certutil -user -addstore Root certs\ca.crt
```

Faça isso só no seu computador de desenvolvimento, e remova a CA do repositório de certificados se ela vazar.

### Testar a segurança da API

Com o consumer rodando, na pasta `marco-3` (PowerShell):

```powershell
curl.exe -s --ssl-no-revoke --cacert certs\ca.crt -o NUL -w "%{http_code}" https://localhost:8080/api/cells
```

Esperado: `401`. Com `-H "Host: evil.example:8080"` em `/`, esperado `400`. Um `POST` em `/api/logout` com sessão, mas sem o cabeçalho `X-CSRF-TOKEN`, retorna `403`.

Os testes automatizados da cadeia de segurança (login, CSRF, sessão, bloqueio, firewall e cabeçalhos) rodam sem precisar do broker nem do banco, na pasta `consumer-java`:

```powershell
mvn test
```

## Testando o comportamento

No Wokwi, gire cada potenciômetro (clique nele e ajuste o controle). Cada potenciômetro é uma célula: o primeiro é `pote-cafe-01`, o segundo `pote-cafe-02` e o terceiro `pote-cafe-03`. Use o campo `ultimo` do consumer para saber o peso atual.

| Teste | O que fazer | Resultado esperado |
|---|---|---|
| Estado normal | Não mexa por 30 s simulados | 3 linhas `WINDOW_SUMMARY`, uma por célula, estado NORMAL |
| Atenção | Deixe um potenciômetro abaixo de 150 g por mais de 10 s | `STATE_CHANGE` com ATENCAO só dessa célula |
| Crítico | A partir de ATENCAO, deixe abaixo de 50 g por mais de 10 s | `STATE_CHANGE` com CRITICO |
| Recuperação | Suba acima de 70 g, depois acima de 170 g | `ATENCAO` e depois `NORMAL`, cada um com `STATE_CHANGE` |
| Inválido | Deixe um potenciômetro abaixo de 10 g ou acima de 480 g | `STATE_CHANGE` com INVALIDO e `ultimo`, `media`, `min` e `max` como `n/a` |
| Oscilação rápida | Alterne entre 120 g e 160 g sem ficar 10 s abaixo de 150 g | O estado continua NORMAL, sem `STATE_CHANGE` |

Para sair de ATENCAO de volta a NORMAL, o peso precisa passar de 170 g. Para sair de CRITICO para ATENCAO, precisa passar de 70 g (histerese). Regras completas em [docs/contract.md](docs/contract.md).

## Testando a segurança

Estes testes usam os clientes do Mosquitto (`mosquitto_sub` e `mosquitto_pub`) com os certificados gerados. Rode a partir de `marco-3`, com o broker no ar. No Windows, use o caminho completo (`& "C:\Program Files\mosquitto\mosquitto_sub.exe" ...`). No Linux e no macOS, use `mosquitto_sub` e `mosquitto_pub` diretamente.

### 1. O broker recusa quem não tem certificado

```bash
mosquitto_sub -h localhost -p 8883 --cafile certs/ca.crt -t "despensa/+/telemetria" -q 1 -v
```

Esperado: a conexão é recusada, e o terminal do broker registra o erro de handshake.

### 2. O broker aceita quem tem certificado

```bash
mosquitto_sub -h localhost -p 8883 --cafile certs/ca.crt --cert certs/consumer.crt --key certs/consumer.key -t "despensa/+/telemetria" -q 1 -v
```

Esperado: a conexão é aceita e o comando fica aguardando mensagens.

### 3. O broker não consegue ler o conteúdo

Com o ESP32 simulado publicando, o comando do teste 2 mostra os tópicos, mas o conteúdo aparece como bytes ilegíveis, e não como JSON. É isso que o broker enxerga.

### 4. A ACL impede o que não é permitido

1. **Consumer não publica:** publique com o certificado do consumer, com o teste 2 rodando em outro terminal.

```bash
mosquitto_pub -h localhost -p 8883 --cafile certs/ca.crt --cert certs/consumer.crt --key certs/consumer.key -t "despensa/teste/telemetria" -q 1 -m "teste"
```

Esperado: a mensagem não aparece no terminal do teste 2.

2. **ESP32 não assina:** repita o teste 2 trocando `consumer.crt` e `consumer.key` por `esp32.crt` e `esp32.key`. Esperado: nenhuma mensagem é recebida.

### 5. Mensagem forjada é descartada

Publique um texto simples com o certificado do ESP32 (que tem permissão de publicar), com o consumer rodando:

```bash
mosquitto_pub -h localhost -p 8883 --cafile certs/ca.crt --cert certs/esp32.crt --key certs/esp32.key -t "despensa/pote-teste/telemetria" -q 1 -m "mensagem forjada sem cifragem, com mais de vinte e oito bytes"
```

Esperado no consumer: `[WARN] Message discarded on despensa/pote-teste/telemetria: could not decrypt or authenticate`. A mensagem tem de ter pelo menos 28 bytes. Com menos, o aviso é `message too short`.

### 6. O consumer não sobe sem o keystore

1. Pare o consumer e renomeie `certs/consumer.p12`.
2. Rode `mvn spring-boot:run`.
3. Esperado: `[ERROR] TLS setup failed: File not found ...` e o consumer encerra.
4. Volte o nome do arquivo.

### 7. O ESP32 não conecta com o certificado inválido

1. Pare a simulação e altere uma letra no meio do bloco `ESP32_CERT` do `producer/src/certs.h`.
2. Rode `pio run` e inicie a simulação.
3. Esperado: o serial mostra `MQTT failed`, o broker registra erro de handshake e não há conexão de `esp32-kelvin-01`.
4. Para voltar ao normal, desfaça a alteração ou gere os certificados de novo.

## Testes de falha

### Consumer iniciado com o broker indisponível

1. Pare tudo com Ctrl+C: o consumer, o broker e a simulação do Wokwi.
2. Inicie **somente o consumer**, com o broker desligado. Ele deve repetir, a cada 5 segundos, `[WARN] Broker not reachable. Retrying in 5s...`.
3. Aguarde pelo menos duas tentativas e suba o broker.
4. Na tentativa seguinte, o consumer deve mostrar `Connected to broker` e `Subscribed to ...`.
5. Inicie a simulação no Wokwi e confirme que os eventos chegam ao consumer e ao log.

### Consumer fora do ar com o ESP32 publicando (QoS 1 e sessão persistente)

1. Com tudo rodando, pare **só o consumer** (Ctrl+C).
2. Aguarde alguns resumos (de 2 a 3 minutos reais) com a simulação rodando.
3. Suba o consumer de novo. Ele deve receber de uma só vez as mensagens que ficaram na fila, com o `seq` de cada célula contínuo e sem buracos.
4. Se alguma mensagem for reentregue, o consumer mostra `[DUP] Duplicate discarded: ...`.

### Persistência do broker

Pare o broker (Ctrl+C) e suba de novo. O arquivo `mosquitto.db` deve existir na pasta onde o broker é executado. O broker o salva a cada 10 s.

## Limitações conhecidas

Este é um protótipo acadêmico. As limitações abaixo estão documentadas para serem tratadas na evolução do projeto e no backend completo.

### Segurança

| Limitação | Detalhe e evolução |
|---|---|
| Chaves gravadas no firmware | A chave privada do ESP32 e a chave do conteúdo ficam no `certs.h`, dentro do firmware, e podem ser extraídas por quem tiver acesso físico ao dispositivo. Evolução: flash encryption e secure boot do ESP32, provisionamento fora da compilação, chip de segurança dedicado |
| Chave do conteúdo única e sem rotação | Todos os dispositivos usariam a mesma chave. Quem a extrair de um dispositivo lê as mensagens de todos, inclusive as já capturadas, e pode forjar mensagens. Evolução: uma chave por dispositivo, com identificador da chave na mensagem, e rotação periódica |
| CA local e certificados sem ciclo de vida | A CA é criada localmente e só serve para desenvolvimento. Os certificados valem 365 dias, e depois disso as conexões falham. Não há renovação automática, e não há revogação: um certificado vazado continua aceito até expirar. O Mosquitto permite uma lista de revogação (CRL), que não foi configurada |
| Senha do keystore de desenvolvimento | O `consumer.p12` usa a senha `changeit`. Em produção, a senha deve ser secreta e vir de um cofre de segredos |
| Nome do dispositivo ligado a três lugares | `esp32-kelvin-01` aparece no `DEVICE_ID` do firmware, no nome comum do certificado do ESP32 e no `acl.txt`. Para vários ESP32, é preciso um certificado e uma entrada de ACL por dispositivo, e o script atual gera um só |
| Login do dashboard simples | Há um único usuário (`InMemoryUserDetailsManager`), sem papéis, sem segundo fator e sem troca de senha pela tela. Os bloqueios e as sessões ficam em memória e se perdem ao reiniciar. Como o endereço de origem é sempre `127.0.0.1`, 5 falhas bloqueiam o login de todos na máquina por 15 min. Evolução: usuários no banco (`JdbcUserDetailsManager`), papéis, 2FA e sessões compartilhadas (Spring Session) |
| Dados em repouso sem criptografia | O `logs/events.jsonl` guarda os eventos em texto claro, e o volume do PostgreSQL não é criptografado. Evolução: criptografia de disco e remoção do arquivo JSONL quando o banco for a única fonte |
| Senhas locais em arquivos | `.env`, `consumer.properties` e `api-credentials.txt` guardam segredos em texto, só com proteção do sistema de arquivos (e fora do Git). Evolução: cofre de segredos |
| O broker ainda enxerga metadados | O conteúdo é cifrado, mas o broker vê o tópico, o tamanho e o horário de cada mensagem |

### Evolução prevista (firmware e backend)

Itens previstos na Atividade 2 ou identificados durante o Marco 3, não implementados neste protótipo.

| Item | Onde | Situação atual e evolução |
|---|---|---|
| Filtro de duplicatas persistente | Backend | Hoje o consumer guarda os `eventId` só em memória, com limite de 10.000. Se reiniciar, esquece os IDs, e uma mensagem reentregue pode ser gravada de novo. A proteção contra replay depende do mesmo filtro. Evolução: chave única no banco (por exemplo, `eventId` no PostgreSQL) |
| Buffer offline | Firmware | Se o broker estiver fora, o evento aparece no serial, mas não é reenviado, e a janela recomeça. Evolução: guardar as janelas não enviadas na RAM ou na flash e reenviá-las quando a conexão voltar |
| Comandos de reenvio (`despensa/{id}/comando`) | Firmware e backend | O backend detectaria o silêncio de um dispositivo e publicaria um comando para o ESP32 reenviar o período que faltou. Depende do buffer offline, e a ACL atual não permite esse tópico. Evolução: o ESP32 assinar o tópico, o backend monitorar a última mensagem de cada dispositivo, permissões na ACL (ESP32 lê e backend escreve em `despensa/+/comando`) e cifragem do comando com o mesmo mecanismo do conteúdo |
| Eventos atrasados (`late-events`) | Backend | O consumer não separa eventos antigos. Evolução: gravar à parte os eventos com atraso maior que 30 minutos, sem usá-los no cálculo ativo. Antes é preciso definir qual atraso conta, porque mensagens guardadas pela sessão persistente enquanto o consumer estava fora também chegam atrasadas, mas são legítimas |

### Simulador e entrada

| Limitação | Detalhe |
|---|---|
| Wokwi mais lento que o tempo real | O relógio do simulador anda mais devagar que o do broker. Por isso o ESP32 pode ser desconectado por inatividade (cerca de 90 s reais sem publicar) e reconecta sozinho, sem perda de mensagens. O keep alive foi aumentado para 120 s para reduzir isso. Em um ESP32 real, não deve ocorrer |
| Escala do potenciômetro | O peso lido é cerca de metade do valor do atributo `value` do potenciômetro no Wokwi (observado nos testes, sem documentação oficial). Use o campo `ultimo` do consumer como referência |
| Potenciômetro não é célula de carga | Não há tara, calibração, ruído nem comportamento elétrico real. A janela e os limiares precisariam ser recalibrados com o hardware real |

### Operação

| Limitação | Detalhe |
|---|---|
| Certificados não ficam no repositório | Cada pessoa gera os seus. Se algum arquivo de `certs/`, o `certs.h` ou o `consumer.properties` for commitado por engano, regere todos os certificados |
| Regerar exige reiniciar tudo | Depois de `--force`, reinicie o broker e o consumer e recompile o firmware. Uma chave de conteúdo diferente entre o firmware e o consumer faz o consumer descartar todas as mensagens |
| Scripts testados só no Windows | O `generate-certs.sh` não foi testado em Linux e macOS. Se o Git converter os finais de linha para CRLF, o script falha com `\r: command not found`. Uma regra `*.sh text eol=lf` em um `.gitattributes` evita isso |
| Arquivos locais do broker | O `mosquitto.db` é gerado na pasta de execução do broker e é ignorado pelo Git |

## Problemas comuns

| Sintoma | Causa provável | O que fazer |
|---|---|---|
| Erro de build no Maven (dependência não encontrada) | Sem acesso à internet na primeira execução | Verifique a conexão e rode `mvn spring-boot:run` novamente |
| Consumer não sobe: `Failed to configure a DataSource` ou erro de conexão com o banco | O banco não está no ar, ou `db.*` está errado no `consumer.properties` | Rode `docker compose up -d` e confira `db.url`, `db.user` e `db.password` |
| Consumer não sobe: `Could not resolve placeholder 'api.user'` (ou outra chave `api.*`, `db.*`) | Falta uma chave no `consumer.properties` | Compare com o `consumer.example.properties` |
| Login do dashboard sempre recusa | O `api.password.hash` não é um hash `{bcrypt}` válido, ou foi gerado com BOM | Gere de novo com o `HashPasswordTool`, digitando a senha no prompt |
| `POST` do dashboard retorna 401 ou 403 | Token CSRF ausente ou sessão expirada | Recarregue a página e entre de novo |
| Consumer: `Configuration file not found ... consumer.properties` | O arquivo local não foi criado | Copie o `consumer.example.properties` (passo 5 da instalação) |
| Consumer: `File not found for 'tls.keystore.path'` | Os certificados não foram gerados | Rode o script de certificados (passo 4 da instalação) |
| Consumer: `keystore password was incorrect` | A senha do `consumer.properties` não é a do script | Use `changeit` ou ajuste a senha |
| Consumer: `Message discarded ... could not decrypt or authenticate` em todas as mensagens | A chave do conteúdo do firmware e a do consumer são de gerações diferentes | Regere os certificados, recompile o firmware (`pio run`) e reinicie tudo |
| Broker volta ao prompt sem saída | Porta 8883 ocupada por outro Mosquitto, ou serviço ativo | Pare o serviço (`Stop-Service mosquitto` no Windows, `sudo systemctl stop mosquitto` no Linux) e rode de novo |
| Broker não encontra `certs/ca.crt` | O broker foi iniciado fora da pasta `marco-3`, ou os certificados não foram gerados | Rode o broker a partir de `marco-3`, depois do passo 4 |
| Erro de compilação `certs.h: No such file` | O cabeçalho não foi gerado | Rode o script de certificados (passo 4 da instalação) |
| Serial do Wokwi mostra `MQTT failed` | O simulador não alcança o broker, ou o handshake TLS falhou | Confira `gateway = true` no `producer/wokwi.toml`, o host `host.wokwi.internal` e a porta 8883 no `main.cpp`, a licença do Wokwi, se o broker está no ar e se os certificados do firmware são da mesma geração dos do broker |
| Broker registra erro de handshake (`unknown ca`, `certificate verify failed`) | Certificados de gerações diferentes entre broker, ESP32 e consumer | Regere tudo com `--force`, reinicie o broker e o consumer e recompile o firmware |
| Handshake falha por certificado expirado ou ainda não válido | Horário incorreto no ESP32, ou certificados com mais de 365 dias | Confirme que `Time synced` aparece no serial, ou regere os certificados |
| Wokwi não conecta mesmo com tudo certo | Firewall bloqueando a porta 8883 | Libere a porta de entrada (no Windows: `New-NetFirewallRule -DisplayName "Mosquitto 8883" -Direction Inbound -Protocol TCP -LocalPort 8883 -Action Allow`, em PowerShell como administrador) |
| ESP32 reconecta de tempos em tempos (`exceeded timeout` no broker) | Simulador mais lento que o tempo real | Esperado no Wokwi, sem perda de mensagens (veja Limitações) |
| `pio` não é reconhecido | O comando não está no PATH | Use F1 e `PlatformIO: New Terminal`, onde o `pio` já funciona |
| `generate-certs.cmd` diz que o Git não foi encontrado | Git for Windows não instalado, ou instalado em outro local | Instale o Git for Windows ou rode o `generate-certs.sh` em um bash |
| `\r: command not found` ao rodar o `.sh` | O arquivo foi baixado com finais de linha CRLF | Converta o arquivo para LF (por exemplo, `*.sh text eol=lf` no `.gitattributes`) |
| `Time synced` nunca aparece | Sem acesso ao servidor SNTP | Verifique a conexão com a internet |

