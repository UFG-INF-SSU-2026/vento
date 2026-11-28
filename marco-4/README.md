# Marco 4: Despensa Inteligente Doméstica (Vento)

Disciplina: Software para Sistemas Ubíquos (UFG), Prof. Dr. Otávio Calaça Xavier
Integrantes: Kelvin de Oliveira e Hugo Santos

## O que será implementado

O Marco 4 parte da base do Marco 3 (ESP32, Mosquitto com mTLS, consumer em Spring Boot e PostgreSQL) e fecha o ciclo:

`ESP32 → backend → app → configuração → ESP32`

| Item | Descrição | Situação |
|---|---|---|
| Previsão de estoque | O backend calcula dias restantes, data prevista e prioridade | A implementar |
| App móvel | Login, estoque ao vivo, previsão, lista de compras e envio de configuração | A implementar |
| Contexto | A localização do celular indica a entrada no mercado e gera a lista de compras | A implementar |
| Configuração remota | O backend envia parâmetros cifrados ao ESP32, que aplica, salva e confirma | A implementar |
| Papéis de acesso | USER altera limiares. ADMIN altera a janela de envio e faz reset | A implementar |
| Testes e documentação | Testes automatizados, diagramas, contrato e evidências de falha e recuperação | A implementar |

Hoje a pasta funciona como o Marco 3. Os documentos em `docs/` ainda descrevem o Marco 3.

## Pré-requisitos

| Ferramenta | Uso |
|---|---|
| Git for Windows | Código e script de certificados (bash e OpenSSL) |
| Docker Desktop | Banco PostgreSQL |
| JDK 17 ou superior e Maven | Consumer |
| Mosquitto | Broker |
| VS Code com PlatformIO IDE e Wokwi (licença ativa) | Producer |

Os comandos abaixo são para **PowerShell no Windows**, a partir da pasta `marco-4`. Para Linux e macOS, consulte `../marco-3/README.md`.

## Preparação (somente na primeira vez)

Certificados, senhas e arquivos locais não vão para o Git. Cada pessoa gera os seus.

### 1. Certificados

```powershell
.\generate-certs.cmd
```

Cria a pasta `certs/` e o arquivo `producer/src/certs.h`.

### 2. Arquivo `.env`

```powershell
Copy-Item .env.example .env
notepad .env
```

Defina suas senhas em `POSTGRES_PASSWORD` e `APP_DB_PASSWORD`.

### 3. Arquivo `consumer.properties`

```powershell
Copy-Item .\consumer-java\consumer.example.properties .\consumer-java\consumer.properties
cd consumer-java
mvn -q compile exec:java "-Dexec.mainClass=com.despensa.consumer.security.HashPasswordTool"
notepad consumer.properties
cd ..
```

No arquivo, preencha:

| Chave | Valor |
|---|---|
| `db.password` | O mesmo de `APP_DB_PASSWORD` do `.env` |
| `api.password.hash` | A linha gerada pelo `HashPasswordTool` (senha de 10 a 72 caracteres) |

## Como executar

Ordem: **banco, broker, consumer e producer**.

### Banco (necessário para o consumer)

```powershell
docker compose up -d
docker compose ps
```

Se houver conflito com o nome `vento-postgres` (contêiner de outro marco):

```powershell
docker stop vento-postgres
docker rm vento-postgres
```

### Broker (terminal 1)

```powershell
& "C:\Program Files\mosquitto\mosquitto.exe" -c .\mosquitto.conf -v
```

Esperado: porta `8883` aberta e `mosquitto version ... running`.

### Consumer (terminal 2)

```powershell
cd consumer-java
mvn spring-boot:run
```

Esperado:

```
Tomcat started on port 8080 (https)
Connected to broker localhost:8883
Subscribed to 'despensa/+/telemetria' (QoS 1)
Waiting for events...
```

### Producer (VS Code)

1. Abra a pasta `marco-4/producer` no VS Code.
2. Pressione F1, execute `PlatformIO: New Terminal` e compile:

```powershell
pio run
```

> **Precisa de ajuda para preparar o ambiente?** Veja o [manual de instalação do VS Code, PlatformIO e Wokwi](helper/manual.md).

3. Pressione F1 e execute `Wokwi: Start Simulator`.

Esperado no serial: `WiFi connected`, `Time synced` e `MQTT connected`. O consumer passa a exibir os eventos das três células.

## Como encerrar

Pare a simulação, use `Ctrl+C` no consumer e no broker e pare o banco:

```powershell
docker compose stop
```

## Problemas comuns

| Sintoma | O que fazer |
|---|---|
| `certs.h: No such file` | Execute `.\generate-certs.cmd` |
| Broker volta ao prompt sem saída | A porta 8883 está ocupada. Pare o outro Mosquitto |
| Consumer não conecta ao banco | Rode `docker compose up -d` e confira `db.password` |
| `Message discarded ... could not decrypt or authenticate` | Recompile o producer com `pio run` e reinicie broker e consumer |

## Referências

1. `../marco-3/README.md`: segurança, testes e limitações conhecidas.
2. `docs/contract.md`: contrato dos eventos (versão 2).