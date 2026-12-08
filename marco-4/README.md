# Marco 4: Despensa Inteligente Doméstica (Vento)

Disciplina: Software para Sistemas Ubíquos (UFG), Prof. Dr. Otávio Calaça Xavier
Integrantes: Kelvin de Oliveira e Hugo Santos

## O que foi implementado

O Marco 4 parte da base do Marco 3 (ESP32, Mosquitto com mTLS, consumer em Spring Boot e PostgreSQL) e fecha o ciclo:

`ESP32 → backend → app → configuração → ESP32`

| Item | Descrição | Situação |
|---|---|---|
| Previsão de estoque | O backend calcula dias restantes, data prevista e prioridade, e o app mostra | Implementado |
| App móvel | Login, estoque ao vivo, previsão, lista de compras e envio de configuração | Implementado |
| Contexto | A localização do celular indica a entrada no mercado e gera a lista de compras | Implementado |
| Configuração remota | O backend envia parâmetros cifrados ao ESP32, que aplica, salva e confirma | Implementado: app → backend → ESP32 → confirmação (aba Ajustes do app) |
| Fila de reenvio no firmware | Com o broker fora do ar, o ESP32 continua lendo e guarda até 30 eventos, que reenvia em ordem com o identificador e os horários originais | Implementado |
| Papéis de acesso | USER altera limiares. ADMIN altera a janela de envio e faz reset | Implementados, incluindo as rotas de configuração |
| Ordem das localizações | O backend ordena as leituras pelo horário em que foram feitas: uma localização atrasada na rede não substitui a atual | Implementado (`OUT_OF_ORDER`) |
| Testes e documentação | Testes automatizados (unitários e de integração da API), diagramas, contrato e evidências de falha e recuperação | Implementados |


## Como executar

Escolha **uma** das opções. Não use as duas ao mesmo tempo, porque disputam as mesmas portas. Comandos em PowerShell no Windows, dentro de `marco-4`. Os caminhos citados no texto partem da raiz do projeto. Para Linux e macOS com Docker, veja [marco-4/docs/implantacao.md](/marco-4/docs/implantacao.md) (ainda não testado).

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

Um arquivo `.env`, se existir, tem prioridade sobre os valores de teste (modelo em `marco-4/.env.example`). Detalhes em [marco-4/docs/implantacao.md](/marco-4/docs/implantacao.md).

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
& $psql -U postgres -d vento -f db\init\003-configuracao.sql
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

> **Precisa de ajuda para preparar o ambiente?** Veja o [manual de instalação do VS Code, PlatformIO e Wokwi](/marco-4/helper/manual.md).

## Aplicativo Android

A aba **Ajustes** altera os limites de atenção e crítico: o app envia ao backend, que repassa ao ESP32 (cifrado), e a tela mostra "aguardando" até o dispositivo confirmar. A janela de envio e o reset são só do ADMIN (por `curl`, veja `marco-4/docs/implantacao.md`).

O aplicativo está em [marco-4/mobile/](/marco-4/mobile/) (Kotlin e Jetpack Compose). Ele confia **só** na CA do projeto (`marco-4/certs/ca.crt`), copiada para dentro do app na compilação, e recusa qualquer outro certificado. Por isso um APK só conversa com o backend cujos certificados o geraram: depois de gerar ou regerar os `marco-4/certs/`, compile de novo.

Requisitos: JDK 17, Android SDK (plataforma 34) e um emulador ou celular com depuração USB. Com o backend no ar:

```powershell
cd mobile
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb reverse tcp:8080 tcp:8080
& $adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Abra a pasta `mobile` no Android Studio ao menos uma vez antes, para ele criar o `local.properties` com o caminho do SDK.

O `adb reverse` faz o app acessar `https://localhost:8080`, o único nome aceito pelo certificado da API e pelo backend. Entre com `app` / `vento-app-2026`. No emulador, para mudar o contexto (longitude primeiro):

```powershell
& $adb emu geo fix -122.0840 37.4220   # casa
& $adb emu geo fix -122.1710 37.4430   # mercado
```

As coordenadas de casa são `context.home.*` e as dos mercados são `context.markets[0].*`, `context.markets[1].*` etc. (qualquer mercado conta; `radius-meters` é opcional, padrão 150). O padrão é o ponto do emulador e um mercado a cerca de 6 km. O app envia a localização no máximo a cada 20 s e só com o app aberto.

## Testes automatizados

| Comando | Cobre |
|---|---|
| `cd consumer-java && mvn test` | 98 testes. Integração da API (`ApiIntegrationTest`, Spring completo e PostgreSQL real): identidade inválida (401), operação sem permissão (403), histórico após reinício, recuperação com o banco fora do ar e localização atrasada. Também: regra de contexto, previsão, lista de compras, produtor de previsão, papéis e CSRF, segurança de sessão, consumo diário e repositórios em PostgreSQL real (Testcontainers; exige Docker) |
| `cd mobile && ./gradlew testDebugUnitTest` | Cliente da API (login com CSRF, parsing, falhas, SSE), limitador de envio, estado e textos da interface |

Resultados do último `mvn test`: 98 testes, 0 falhas (8 em `ApiIntegrationTest`). Relatórios: `marco-4/consumer-java/target/surefire-reports/` e `marco-4/mobile/app/build/test-results/testDebugUnitTest/`. O `docker compose up --build` compila o backend sem rodar os testes.

O firmware não tem testes automatizados próprios: ele é verificado por execução no Wokwi.

## Simulador do ESP32 (sem Wokwi)

`marco-4/tools/Sim.java` publica, por mTLS e cifrado, 3 dias de histórico e uma leitura atual das 3 células. Útil para testar o backend e o app sem o Wokwi:

```bash
cd certs && openssl pkcs12 -export -in esp32.crt -inkey esp32.key -certfile ca.crt -out esp32.p12 -passout pass:changeit && cd ..
java -cp ~/.m2/repository/org/eclipse/paho/org.eclipse.paho.client.mqttv3/1.2.5/org.eclipse.paho.client.mqttv3-1.2.5.jar tools/Sim.java certs/esp32.p12
```

O jar do Paho já está em `~/.m2` depois de um `mvn compile`. Acrescente `now-only` para enviar só a leitura atual.

## Notas de desenvolvimento

1. **Docker:** após mudar o backend, use `docker compose up --build -d`. A imagem compila sem rodar os testes. A API escuta em `0.0.0.0` dentro do container (`SERVER_ADDRESS`). O `marco-4/docker/config/consumer.properties` é recriado a cada subida a partir do `consumer.example.properties`, então **chave nova vai no exemplo**.
2. O endereço do broker vem da variável `BROKER_HOST` (padrão `localhost`), lida no `Config.java`.
3. O certificado do broker inclui o nome `mosquitto`. Pastas `certs` antigas precisam ser apagadas e o firmware recompilado.
4. Os scripts de `marco-4/db/init` só rodam na criação do banco. Em um banco já existente, aplique a configuração remota com `docker exec vento-postgres psql -U vento -d vento -f /docker-entrypoint-initdb.d/003-configuracao.sql`.

## Como encerrar

Pare a simulação no VS Code. Na opção 1, use `docker compose down`. Na opção 2, use `Ctrl+C` no backend e no broker.

## Problemas comuns

| Sintoma | O que fazer |
|---|---|
| `certs.h: No such file` | Opção 1: execute `docker compose up -d`. Opção 2: execute `.\generate-certs.cmd` |
| Broker não sobe ou volta ao prompt sem saída | A porta 8883 está ocupada. Pare o outro Mosquitto |
| Backend não conecta ao banco | Confira `db.url` (porta `5436` no Docker, `5432` no banco local) e `db.password` |
| `Message discarded ... could not decrypt or authenticate` | Recompile o producer com `pio run` e reinicie broker e backend |
| App não conecta | Repita o `adb reverse`. Se os certificados mudaram, gere o APK de novo |
