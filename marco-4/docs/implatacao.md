# Marco 4: documentação de implantação

Banco, broker e backend sobem com Docker Compose. O ESP32 roda no Wokwi, pelo VS Code. Há comandos para **Windows (PowerShell)** e para **Linux e macOS (bash ou zsh)**. O projeto foi executado somente no Windows: os comandos de Linux e macOS ainda não foram testados.

Blocos sem indicação de sistema valem para todos.

## 1. Versões

Ambiente em que o sistema foi executado. As versões do Windows, do Git, do Docker, do JDK e do Mosquitto são as da máquina usada, e **não o mínimo exigido**.

**Não é preciso instalar JDK, Maven ou Mosquitto para executar o sistema. É necessário acesso à internet.**


| Componente | Versão | Necessário para |
|---|---|---|
| Windows | 11 (64 bits) | |
| Git for Windows | 2.46.0 | Código e scripts |
| Docker | 28.3.2 | Banco, broker e backend |
| Docker Compose | 2.39.1 | Banco, broker e backend |
| PostgreSQL | imagem `postgres:16-alpine` | Container |
| Mosquitto | imagem `eclipse-mosquitto:2` | Container |
| Compilação do backend | imagem `maven:3.9-eclipse-temurin-17` | Container |
| Execução do backend | imagem `eclipse-temurin:17-jre` | Container |
| Spring Boot | 3.3.5 | Backend |
| Eclipse Paho MQTT | 1.2.5 | Backend |
| PlatformIO, plataforma Espressif 32 | 7.1.3 | ESP32 |
| Biblioteca 256dpi/MQTT | 2.6.0 | ESP32 |
| ArduinoJson | 7.4.3 | ESP32 |
| VS Code: PlatformIO IDE e Wokwi | (preencher) | ESP32 (Wokwi exige licença) |
| JDK | 21.0.4 | Somente para a ferramenta de teste da seção 8 |
| Mosquitto (clientes) | 2.1.2 | Somente para os testes das seções 7 e 8 |



## 2. Obter o código

```powershell
git clone https://github.com/UFG-INF-SSU-2026/vento.git
cd vento/marco-4
```

Os comandos partem da pasta `marco-4`.

## 3. Subir banco, broker e backend

Com o Docker em execução (Docker Desktop no Windows e no macOS; Docker Engine com o plugin Compose no Linux):

```
docker compose up --build -d
docker compose ps -a
```

Esperado: `preparacao` com `Exited (0)` e `postgres`, `mosquitto` e `consumer` em execução. A primeira execução demora.

| Ordem automática | Serviço | O que faz |
|---|---|---|
| 1 | `preparacao` | Gera certificados (se não existirem) e a configuração do backend |
| 2 | `postgres` e `mosquitto` | Banco e broker |
| 3 | `consumer` | Backend, após o banco estar saudável |

| Porta | Serviço | Acesso |
|---|---|---|
| 8883 | Broker (mTLS) | Rede, somente com certificado |
| 8080 | API (HTTPS) | Somente a própria máquina |
| 5436 | Banco | Somente a própria máquina |

Se houver um Mosquitto local na porta 8883, pare-o:

| Sistema | Comando |
|---|---|
| Windows (como administrador) | `Stop-Service mosquitto` |
| Linux | `sudo systemctl stop mosquitto` |
| macOS | `brew services stop mosquitto` |

Se o nome `vento-postgres` já estiver em uso, execute `docker rm -f vento-postgres`.

## 4. Certificados

O serviço `preparacao` gera os certificados automaticamente.

| Arquivo | Uso |
|---|---|
| `certs/ca.crt`, `certs/ca.key` | Autoridade certificadora local |
| `certs/broker.crt`, `certs/broker.key` | Identidade do broker |
| `certs/esp32.crt`, `certs/esp32.key` | Identidade `esp32-kelvin-01` |
| `certs/consumer.p12` | Identidade `despensa-consumer-java` (backend) |
| `certs/api.p12` | HTTPS da API |
| `certs/payload.key` | Chave AES-256 do conteúdo |
| `producer/src/certs.h` | Certificados e chave embutidos no firmware |

Para gerar novamente (depois, recompile o firmware):

**Windows:**

```powershell
docker compose down
Remove-Item -Recurse -Force certs
docker compose up -d
```

**Linux e macOS** (no Linux, os arquivos criados pelo container pertencem ao `root`, por isso o `sudo`):

```bash
docker compose down
sudo rm -rf certs
docker compose up -d
```

## 5. Credenciais de teste

Valores **somente para avaliação** em ambiente local.

| Item | Valor |
|---|---|
| Conta do aplicativo (papel USER) | `app` / `vento-app-2026` |
| Conta administrativa (papel ADMIN, fora do app) | `admin` / `vento-teste-2026` |
| Senha do dono do banco | `TesteDono2026` |
| Senha do usuário `vento_app` | `TesteApp2026` |
| Senha dos arquivos `.p12` | `changeit` |

>**note** Quaisquer variaveis de ambiente definidas em `.env` dele têm prioridade. 

## 6. ESP32

Depois do passo 3, porque o `certs.h` precisa existir:

1. Abra a pasta `marco-4/producer` no VS Code.
2. No terminal do PlatformIO, execute `pio run`.
3. Pressione F1 e execute `Wokwi: Start Simulator`.

Esperado no serial: `MQTT connected` e `Config subscribed`.


> **Precisa de ajuda para preparar o ambiente?** Veja o [manual de instalação do VS Code, PlatformIO e Wokwi](../helper/manual.md).

## 7. Verificação

**Telemetria no backend:**

```powershell
docker compose logs -f consumer
```

Esperado: `Subscribed to 'despensa/+/telemetria'` e linhas `WINDOW_SUMMARY` das três células.

**API sem login**, esperado `401`:

**Windows:**

```powershell
curl.exe -s --ssl-no-revoke --cacert certs\ca.crt -o NUL -w "%{http_code}" https://localhost:8080/api/cells
```

**Linux e macOS:**

```bash
curl -s --cacert certs/ca.crt -o /dev/null -w "%{http_code}" https://localhost:8080/api/cells
```

**Segurança do broker**, esperado `6 de 6`. Exige os clientes do Mosquitto:

| Sistema | Instalação |
|---|---|
| Windows | `winget install EclipseMosquitto.Mosquitto` |
| Linux (Debian e Ubuntu) | `sudo apt install mosquitto-clients` |
| macOS | `brew install mosquitto` |

**Windows:**

```powershell
.\teste-negativo.cmd
```

**Linux e macOS:**

```bash
bash teste-negativo.sh
```

## 8. Configuração remota (ferramenta de teste)

Enquanto o backend não publica a configuração. Os argumentos são `configVersion`, `thresholdWarning`, `thresholdCritical` e `windowMs`.

**Windows:**

```powershell
java testes/PublicarConfig.java 1 300 100 10000
& "C:\Program Files\mosquitto\mosquitto_pub.exe" -h localhost -p 8883 --cafile certs\ca.crt --cert certs\consumer.crt --key certs\consumer.key -t despensa/esp32-kelvin-01/config -q 1 -r -f certs\config.bin
```

**Linux e macOS** (no Linux, a pasta `certs` pertence ao `root`; libere a escrita antes com `sudo chown -R "$USER" certs`):

```bash
java testes/PublicarConfig.java 1 300 100 10000
mosquitto_pub -h localhost -p 8883 --cafile certs/ca.crt --cert certs/consumer.crt --key certs/consumer.key -t despensa/esp32-kelvin-01/config -q 1 -r -f certs/config.bin
```

Esperado no serial: `"status":"APLICADA"`. Ao final, apague a mensagem retida.

**Windows:**

```powershell
& "C:\Program Files\mosquitto\mosquitto_pub.exe" -h localhost -p 8883 --cafile certs\ca.crt --cert certs\consumer.crt --key certs\consumer.key -t despensa/esp32-kelvin-01/config -q 1 -r -n
```

**Linux e macOS:**

```bash
mosquitto_pub -h localhost -p 8883 --cafile certs/ca.crt --cert certs/consumer.crt --key certs/consumer.key -t despensa/esp32-kelvin-01/config -q 1 -r -n
```

## 9. Encerrar

```powershell
docker compose stop
```

Para apagar também os dados do banco e do broker: `docker compose down -v`.

## Configuração remota

O app (aba Ajustes) envia os limiares ao backend (`POST /api/devices/esp32-kelvin-01/config`). O backend publica a configuração cifrada e retida em `despensa/esp32-kelvin-01/config` e acompanha a confirmação em `.../config/ack`. O estado (`PENDENTE`, `APLICADA` ou `REJEITADA`) fica na tabela `device_config`.

- Em um banco criado antes desta versão, aplique o script uma vez: `docker exec vento-postgres psql -U vento -d vento -f /docker-entrypoint-initdb.d/003-configuracao.sql`.
- Sem o Wokwi, `java -cp <paho-jar> tools/Sim.java certs/esp32.p12 device` faz o papel do firmware para essa troca. Não rode junto com o Wokwi (mesmo client id).
- Por `curl`, a conta `admin` muda a janela: `POST /api/devices/esp32-kelvin-01/config/admin` com `{"windowMs":60000}` ou `{"reset":true}`.

## 10. Pendências

| Item | Depende de |
|---|---|
| APK gerado com a CA da demonstração (veja o README, "Aplicativo Android") | App |
