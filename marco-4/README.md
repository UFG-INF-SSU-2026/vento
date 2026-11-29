# Marco 4: Despensa Inteligente Doméstica (Vento)

Disciplina: Software para Sistemas Ubíquos (UFG), Prof. Dr. Otávio Calaça Xavier
Integrantes: Kelvin de Oliveira e Hugo Santos

## O que será implementado

O Marco 4 parte da base do Marco 3 (ESP32, Mosquitto com mTLS, consumer em Spring Boot e PostgreSQL) e fecha o ciclo:

`ESP32 → backend → app → configuração → ESP32`

| Item | Descrição | Situação |
|---|---|---|
| Previsão de estoque | O backend calcula dias restantes, data prevista e prioridade | Implementado (backend) |
| App móvel | Login, estoque ao vivo, previsão, lista de compras e envio de configuração | Implementado, exceto o envio de configuração |
| Contexto | A localização do celular indica a entrada no mercado e gera a lista de compras | Implementado |
| Configuração remota | O backend envia parâmetros cifrados ao ESP32, que aplica, salva e confirma | Pronto: app → backend → ESP32 → confirmação (aba Ajustes do app) |
| Papéis de acesso | USER altera limiares. ADMIN altera a janela de envio e faz reset | Prontos, incluindo as rotas de configuração |
| Testes e documentação | Testes automatizados, diagramas, contrato e evidências de falha e recuperação | Testes do backend e do app prontos; evidências de falha e recuperação pendentes |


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
| `api.app.password.hash` | Hash da senha da conta `app`, a que o aplicativo usa (a ferramenta imprime `{bcrypt}...`; senha de 10 a 72 caracteres) |
| `api.admin.password.hash` | Hash da senha da conta `admin`. Rode a ferramenta de novo para gerar o segundo hash |

## Como executar

Escolha **uma** das opções. Não use as duas ao mesmo tempo, porque disputam as mesmas portas. Comandos em PowerShell, dentro de `marco-4`.

| Opção | Quando usar | O que instalar |
|---|---|---|
| 1. Docker (recomendada) | Subir de forma rápida | Docker Desktop |
| 2. Manual | Rodar cada parte na máquina, sem Docker | JDK 17+, Maven, Mosquitto, PostgreSQL 16 e Git for Windows |

Nas duas, o ESP32 exige VS Code com PlatformIO e Wokwi.

### Opção 1: com Docker

**Subir banco, broker e backend** (certificados e configuração são gerados automaticamente):

```powershell
docker compose up --build -d
docker compose ps -a
docker compose logs -f consumer
```

**Subir o ESP32:** veja [ESP32](#esp32-nas-duas-opções).

**Login da API (somente para testes):** `app` / `vento-app-2026` (a conta do aplicativo) e `admin` / `vento-teste-2026` (administração, nunca dentro do aplicativo).

**Encerrar:** `docker compose down`

Detalhes em [docs/implantacao.md](docs/implantacao.md).

### Opção 2: manual, sem Docker

#### 1. Certificados

```powershell
.\generate-certs.cmd
```

Se a pasta `certs` já existir, pule este passo.

#### 2. Banco (PostgreSQL instalado na máquina, só na primeira vez)

```powershell
winget install PostgreSQL.PostgreSQL.16
$psql = "C:\Program Files\PostgreSQL\16\bin\psql.exe"
& $psql -U postgres -c "CREATE DATABASE vento;"
& $psql -U postgres -d vento -f db\init\001-schema.sql
& $psql -U postgres -d vento -c "CREATE ROLE vento_app LOGIN PASSWORD 'TesteApp2026';"
& $psql -U postgres -d vento -c "GRANT SELECT, INSERT ON telemetry_events, forecasts, context_events TO vento_app;"
```

O `psql` pede a senha do usuário `postgres`, definida na instalação.

#### 3. Configuração do backend (só na primeira vez)

```powershell
Copy-Item .\consumer-java\consumer.example.properties .\consumer-java\consumer.properties
cd consumer-java
mvn -q compile exec:java "-Dexec.mainClass=com.despensa.consumer.security.HashPasswordTool"
notepad consumer.properties
cd ..
```

| Chave no `consumer.properties` | Valor |
|---|---|
| `db.url` | `jdbc:postgresql://localhost:5432/vento` |
| `db.user` | `vento_app` |
| `db.password` | `TesteApp2026` |
| `api.app.password.hash` e `api.admin.password.hash` | Hashes gerados pelo comando acima, um para cada conta (você escolhe as senhas) |

#### 4. Broker (terminal 1)

```powershell
& "C:\Program Files\mosquitto\mosquitto.exe" -c .\mosquitto.conf -v
```

#### 5. Backend (terminal 2)

```powershell
cd consumer-java
mvn spring-boot:run
```

#### 6. ESP32

Siga a seção abaixo. Para encerrar, use `Ctrl+C` no backend e no broker.

### ESP32 (nas duas opções)

1. Abra a pasta `marco-4/producer` no VS Code.
2. No terminal do PlatformIO, execute `pio run`.
3. Pressione F1 e execute `Wokwi: Start Simulator`.

Esperado no serial: `MQTT connected` e `Config subscribed`.

> **Precisa de ajuda para preparar o ambiente?** Veja o [manual de instalação do VS Code, PlatformIO e Wokwi](helper/manual.md).

## Aplicativo Android

A aba **Ajustes** altera os limites de atenção e crítico: o app envia ao backend, que repassa ao ESP32 (cifrado), e a tela mostra "aguardando" até o dispositivo confirmar. A janela de envio e o reset são só do ADMIN (por `curl`, veja `docs/implatacao.md`).

O aplicativo está em [mobile/](mobile/) (Kotlin e Jetpack Compose). Ele confia **só** na CA do projeto (`certs/ca.crt`), copiada para dentro do app na compilação, e recusa qualquer outro certificado. Por isso um APK só conversa com o backend cujos certificados o geraram: depois de gerar ou regerar os `certs/`, compile de novo.

Requisitos: JDK 17, Android SDK (plataforma 34) e um emulador ou celular com depuração USB. Com o backend no ar:

```bash
cd mobile
echo "sdk.dir=$HOME/Android/Sdk" > local.properties    # no Windows: sdk.dir=C\:\\Users\\...\\AppData\\Local\\Android\\Sdk
./gradlew assembleDebug                                 # no Windows: .\gradlew.bat assembleDebug
adb reverse tcp:8080 tcp:8080
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

O `adb reverse` faz o app acessar `https://localhost:8080`, o único nome aceito pelo certificado da API e pelo backend. Entre com `app` / `vento-app-2026`. No emulador, para mudar o contexto (longitude primeiro):

```bash
adb emu geo fix -122.0840 37.4220   # casa
adb emu geo fix -122.1710 37.4430   # mercado
```

As coordenadas de casa são `context.home.*` e as dos mercados são `context.markets[0].*`, `context.markets[1].*` etc. (qualquer mercado conta; `radius-meters` é opcional, padrão 150). O padrão é o ponto do emulador e um mercado a cerca de 6 km. O app envia a localização no máximo a cada 20 s e só com o app aberto.

## Testes automatizados

| Comando | Cobre |
|---|---|
| `cd consumer-java && mvn test` | Regra de contexto, previsão, lista de compras, produtor de previsão, papéis e CSRF, segurança de sessão, consumo diário e repositórios em PostgreSQL real (Testcontainers; exige Docker) |
| `cd mobile && ./gradlew testDebugUnitTest` | Cliente da API (login com CSRF, parsing, falhas, SSE), limitador de envio, estado e textos da interface |

Relatórios: `consumer-java/target/surefire-reports/` e `mobile/app/build/test-results/testDebugUnitTest/`. O `docker compose up --build` compila o backend sem rodar os testes.

## Simulador do ESP32 (sem Wokwi)

`tools/Sim.java` publica, por mTLS e cifrado, 3 dias de histórico e uma leitura atual das 3 células. Útil para testar o backend e o app sem o Wokwi:

```bash
cd certs && openssl pkcs12 -export -in esp32.crt -inkey esp32.key -certfile ca.crt -out esp32.p12 -passout pass:changeit && cd ..
java -cp ~/.m2/repository/org/eclipse/paho/org.eclipse.paho.client.mqttv3/1.2.5/org.eclipse.paho.client.mqttv3-1.2.5.jar tools/Sim.java certs/esp32.p12
```

O jar do Paho já está em `~/.m2` depois de um `mvn compile`. Acrescente `now-only` para enviar só a leitura atual.

## Notas de desenvolvimento

1. **Docker:** após mudar o backend, use `docker compose up --build -d`. A imagem compila sem rodar os testes. A API escuta em `0.0.0.0` dentro do container (`SERVER_ADDRESS`). O `docker/config/consumer.properties` é recriado a cada subida a partir do `consumer.example.properties`, então **chave nova vai no exemplo**.
2. O endereço do broker vem da variável `BROKER_HOST` (padrão `localhost`), lida no `Config.java`.
3. O certificado do broker inclui o nome `mosquitto`. Pastas `certs` antigas precisam ser apagadas e o firmware recompilado.
4. Ao assinar o `config/ack`, o `TelemetryCallback` precisará separar as mensagens por tópico.
5. O arquivo `db/init/003-configuracao.sql` está apenas sugerido em `docs/contract.md` e ainda precisa ser criado.
6. `index.html`, `dashboard.css` e `dashboard.js` não estão no repositório, e o `SecurityConfigTest` espera por eles.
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