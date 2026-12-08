#include <Arduino.h>
#include <WiFi.h>
#include <MQTT.h>
#include <esp_system.h>
#include <time.h>
#include <WiFiClientSecure.h>
#include "certs.h"
#include <mbedtls/gcm.h>
#include <ArduinoJson.h>
#include <Preferences.h>
#include "validacao_config.h"
#include "fila_eventos.h"

// ── cells (one potentiometer simulates one load cell) ────────────────────────
#define NUM_CELLS 3

// ── weight thresholds (grams) ─────────────────────────────────────────────────
#define WEIGHT_VALID_MIN    10
#define WEIGHT_VALID_MAX    480
#define PERSIST_MS          10000

// ── timing ────────────────────────────────────────────────────────────────────
#define READ_INTERVAL_MS    1000

// ── device identity ───────────────────────────────────────────────────────────
#define DEVICE_ID   "esp32-kelvin-01"

// ── network ───────────────────────────────────────────────────────────────────
#define WIFI_SSID    "Wokwi-GUEST"
#define WIFI_PASS    ""
#define MQTT_BROKER  "host.wokwi.internal"
#define MQTT_PORT    8883
#define MQTT_QOS     1

// ── configuração remota ───────────────────────────────────────────────────────
#define TOPICO_CONFIG      "despensa/" DEVICE_ID "/config"
#define TOPICO_CONFIG_ACK  "despensa/" DEVICE_ID "/config/ack"
#define TAMANHO_MAXIMO_MENSAGEM 640

// valores padrão, usados enquanto não houver configuração salva na NVS
ConfiguracaoDispositivo configuracao = { 0, 150, 50, 30000 };
Preferences armazenamento;

// a mensagem recebida é apenas guardada aqui e processada no loop()
uint8_t mensagemPendente[TAMANHO_MAXIMO_MENSAGEM];
size_t  tamanhoPendente = 0;

// eventos aguardando o broker aceitar a publicação (ficam na RAM)
FilaEventos filaEventos;

// ── MQTT client ───────────────────────────────────────────────────────────────
WiFiClientSecure wifiClient;
MQTTClient mqttClient(768);

// ── state machine ─────────────────────────────────────────────────────────────
enum State { STATE_NORMAL, STATE_WARNING, STATE_CRITICAL, STATE_INVALID };

struct Cell {
  const char*   entityId;
  int           pin;

  // state machine
  State         state;
  unsigned long conditionStartAt;
  bool          conditionActive;

  // event identity
  unsigned long sequence;

  // current window
  time_t        windowStart;
  unsigned long windowStartMs;
  long          validSum;
  int           validCount;
  int           minValue;
  int           maxValue;
  int           lastValue;
  int           readingsCount;
  int           invalidCount;
};

Cell cells[NUM_CELLS] = {
  { "pote-cafe-01", 34 },
  { "pote-cafe-02", 35 },
  { "pote-cafe-03", 32 },
};

char          bootId[9];
unsigned long lastTickAt = 0;

// ── helpers ───────────────────────────────────────────────────────────────────
const char* getStateName(State s) {
  switch (s) {
    case STATE_NORMAL:   return "NORMAL";
    case STATE_WARNING:  return "ATENCAO";
    case STATE_CRITICAL: return "CRITICO";
    case STATE_INVALID:  return "INVALIDO";
    default:             return "UNKNOWN";
  }
}

void formatIso(time_t t, char* out, size_t size) {
  strftime(out, size, "%Y-%m-%dT%H:%M:%SZ", gmtime(&t));
}

// ── network ───────────────────────────────────────────────────────────────────
// não publica nem assina aqui dentro (restrição da biblioteca MQTT)
void aoReceberMensagem(MQTTClient* cliente, char topico[], char bytes[], int tamanho) {
  if (strcmp(topico, TOPICO_CONFIG) != 0) return;
  if (bytes == nullptr || tamanho <= 0 || tamanho > TAMANHO_MAXIMO_MENSAGEM) return;
  memcpy(mensagemPendente, bytes, tamanho);
  tamanhoPendente = tamanho;
}

void connectWiFi() {
  Serial.print("{\"info\":\"Connecting to WiFi\"}");
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.println();
  Serial.print("{\"info\":\"WiFi connected\",\"ip\":\"");
  Serial.print(WiFi.localIP());
  Serial.println("\"}");
}

void syncTime() {
  configTime(0, 0, "pool.ntp.org");
  Serial.println("{\"info\":\"Syncing time via NTP...\"}");
  while (time(nullptr) < 1000000000UL) delay(100);
  Serial.println("{\"info\":\"Time synced\"}");
}

void connectMQTT() {
  mqttClient.begin(MQTT_BROKER, MQTT_PORT, wifiClient);
  mqttClient.setKeepAlive(120);
  while (!mqttClient.connected()) {
    Serial.println("{\"info\":\"Connecting to MQTT broker\"}");
    if (mqttClient.connect(DEVICE_ID)) {
      Serial.println("{\"info\":\"MQTT connected\"}");
      // assina a cada conexão: o broker reenvia a configuração retida
      if (mqttClient.subscribe(TOPICO_CONFIG, MQTT_QOS)) {
        Serial.println("{\"info\":\"Config subscribed\"}");
      } else {
        Serial.println("{\"info\":\"Config subscribe failed\"}");
        mqttClient.disconnect();
        delay(2000);
      }
    } else {
      Serial.print("{\"info\":\"MQTT failed, error=");
      Serial.print((int)mqttClient.lastError());
      Serial.print(", returnCode=");
      Serial.print((int)mqttClient.returnCode());
      Serial.println(", retrying in 2s\"}");
      delay(2000);
    }
  }
}

// tenta reconectar uma vez a cada 2 s, sem prender o loop(): as leituras continuam
// e os eventos ficam na fila até o broker voltar
void reconectarSemBloquear() {
  static unsigned long ultimaTentativa = 0;
  if (millis() - ultimaTentativa < 2000) return;
  ultimaTentativa = millis();
  if (!mqttClient.connect(DEVICE_ID)) return;
  Serial.println("{\"info\":\"MQTT reconnected\"}");
  if (mqttClient.subscribe(TOPICO_CONFIG, MQTT_QOS)) {
    Serial.println("{\"info\":\"Config subscribed\"}");
  } else {
    Serial.println("{\"info\":\"Config subscribe failed\"}");
    mqttClient.disconnect();
  }
}

// ── window ────────────────────────────────────────────────────────────────────
void openWindow(Cell& cell, time_t startTime) {
  cell.windowStart   = startTime;
  cell.windowStartMs = millis();
  cell.validSum      = 0;
  cell.validCount    = 0;
  cell.minValue      = 0;
  cell.maxValue      = 0;
  cell.lastValue     = 0;
  cell.readingsCount = 0;
  cell.invalidCount  = 0;
}

void addReadingToWindow(Cell& cell, int weight, bool valid) {
  cell.readingsCount++;
  if (!valid) {
    cell.invalidCount++;
    return;
  }
  if (cell.validCount == 0) {
    cell.minValue = weight;
    cell.maxValue = weight;
  } else {
    if (weight < cell.minValue) cell.minValue = weight;
    if (weight > cell.maxValue) cell.maxValue = weight;
  }
  cell.validSum += weight;
  cell.validCount++;
  cell.lastValue = weight;
}

// ── event ─────────────────────────────────────────────────────────────────────
String buildEventJson(Cell& cell, const char* reason, time_t windowEnd) {
  char startIso[25];
  char endIso[25];
  formatIso(cell.windowStart, startIso, sizeof(startIso));
  formatIso(windowEnd, endIso, sizeof(endIso));

  String eventId = String(DEVICE_ID) + "-" + cell.entityId + "-" + bootId + "-" + String(cell.sequence);

  String json = "{";
  json += "\"schemaVersion\":2,";
  json += "\"eventId\":\"" + eventId + "\",";
  json += "\"eventType\":\"estoque.avaliacao\",";
  json += "\"reason\":\"" + String(reason) + "\",";
  json += "\"deviceId\":\"" + String(DEVICE_ID) + "\",";
  json += "\"entityId\":\"" + String(cell.entityId) + "\",";
  json += "\"bootId\":\"" + String(bootId) + "\",";
  json += "\"sequence\":" + String(cell.sequence) + ",";
  json += "\"windowStart\":\"" + String(startIso) + "\",";
  json += "\"windowEnd\":\"" + String(endIso) + "\",";
  json += "\"unit\":\"g\",";

  if (cell.validCount > 0) {
    float average = (float)cell.validSum / cell.validCount;
    json += "\"lastValue\":" + String(cell.lastValue) + ",";
    json += "\"avgValue\":" + String(average, 1) + ",";
    json += "\"minValue\":" + String(cell.minValue) + ",";
    json += "\"maxValue\":" + String(cell.maxValue) + ",";
  } else {
    json += "\"lastValue\":null,";
    json += "\"avgValue\":null,";
    json += "\"minValue\":null,";
    json += "\"maxValue\":null,";
  }

  json += "\"readingsCount\":" + String(cell.readingsCount) + ",";
  json += "\"invalidCount\":" + String(cell.invalidCount) + ",";
  json += "\"state\":\"" + String(getStateName(cell.state)) + "\"";
  json += "}";
  return json;
}

// layout of the encrypted message: iv (12 bytes) + ciphertext + tag (16 bytes)
// returns the message size, or 0 on failure
size_t encryptPayload(const String& plain, uint8_t* out, size_t outSize) {
  const size_t IV_LENGTH  = 12;
  const size_t TAG_LENGTH = 16;
  size_t plainLength = plain.length();
  if (outSize < IV_LENGTH + plainLength + TAG_LENGTH) return 0;

  for (size_t i = 0; i < IV_LENGTH; i += 4) {
    uint32_t randomValue = esp_random();
    memcpy(out + i, &randomValue, 4);
  }

  mbedtls_gcm_context gcm;
  mbedtls_gcm_init(&gcm);
  int result = mbedtls_gcm_setkey(&gcm, MBEDTLS_CIPHER_ID_AES, PAYLOAD_KEY, 256);
  if (result == 0) {
    result = mbedtls_gcm_crypt_and_tag(&gcm, MBEDTLS_GCM_ENCRYPT, plainLength,
                                       out, IV_LENGTH, NULL, 0,
                                       (const uint8_t*)plain.c_str(), out + IV_LENGTH,
                                       TAG_LENGTH, out + IV_LENGTH + plainLength);
  }
  mbedtls_gcm_free(&gcm);
  return result == 0 ? IV_LENGTH + plainLength + TAG_LENGTH : 0;
}




void publishEvent(Cell& cell, const char* reason) {
  time_t now = time(nullptr);
  cell.sequence++;

  String json = buildEventJson(cell, reason, now);
  Serial.println(json);

  // o evento vai para a fila com o eventId e os horários originais; quem publica é enviarFila()
  String topic = String("despensa/") + cell.entityId + "/telemetria";
  ResultadoEmpilhar resultado = empilhar(filaEventos, topic.c_str(), json.c_str());
  if (resultado == EMPILHADO_DESCARTANDO_MAIS_ANTIGO) {
    Serial.println("{\"info\":\"Event queue full, oldest event discarded\"}");
  } else if (resultado == RECUSADO_TAMANHO) {
    Serial.println("{\"info\":\"Event too large for the queue, discarded\"}");
  }

  // o evento já está guardado, então a próxima janela pode começar (sem sobreposição)
  openWindow(cell, now);
}

// publica o evento mais antigo da fila e só o remove quando o broker aceita (QoS 1)
void enviarFila() {
  static unsigned long proximaTentativa = 0;
  const EntradaFila* entrada = frenteDaFila(filaEventos);
  if (entrada == nullptr || !mqttClient.connected()) return;
  if (millis() < proximaTentativa) return;

  uint8_t cifrado[TAMANHO_MAXIMO_MENSAGEM];
  size_t tamanho = encryptPayload(String(entrada->json), cifrado, sizeof(cifrado));
  if (tamanho == 0) {
    Serial.println("{\"info\":\"Payload encryption failed, event discarded\"}");
    removerDaFila(filaEventos);
    return;
  }
  if (mqttClient.publish(entrada->topico, (const char*)cifrado, (int)tamanho, false, MQTT_QOS)) {
    removerDaFila(filaEventos);
  } else {
    Serial.print("{\"info\":\"MQTT publish failed, event kept in queue, error=");
    Serial.print((int)mqttClient.lastError());
    Serial.println("\"}");
    proximaTentativa = millis() + 2000;
  }
}

// ── configuração remota ───────────────────────────────────────────────────────
// operação inversa de encryptPayload: iv (12) + texto cifrado + etiqueta (16)
bool decifrarMensagem(const uint8_t* entrada, size_t tamanho, uint8_t* saida, size_t* tamanhoSaida) {
  const size_t TAMANHO_IV       = 12;
  const size_t TAMANHO_ETIQUETA = 16;
  if (tamanho <= TAMANHO_IV + TAMANHO_ETIQUETA) return false;
  size_t tamanhoTexto = tamanho - TAMANHO_IV - TAMANHO_ETIQUETA;

  mbedtls_gcm_context gcm;
  mbedtls_gcm_init(&gcm);
  int resultado = mbedtls_gcm_setkey(&gcm, MBEDTLS_CIPHER_ID_AES, PAYLOAD_KEY, 256);
  if (resultado == 0) {
    resultado = mbedtls_gcm_auth_decrypt(&gcm, tamanhoTexto,
                                         entrada, TAMANHO_IV, NULL, 0,
                                         entrada + TAMANHO_IV + tamanhoTexto, TAMANHO_ETIQUETA,
                                         entrada + TAMANHO_IV, saida);
  }
  mbedtls_gcm_free(&gcm);
  *tamanhoSaida = tamanhoTexto;
  return resultado == 0;
}

void carregarConfiguracao() {
  ConfiguracaoDispositivo salva;
  armazenamento.begin("config", false);
  if (armazenamento.getBytesLength("dados") == sizeof(salva)
      && armazenamento.getBytes("dados", &salva, sizeof(salva)) == sizeof(salva)
      && faixaValida(salva.thresholdWarning, salva.thresholdCritical, salva.windowMs)) {
    configuracao = salva;
  }
  Serial.printf("{\"info\":\"Config version=%u warning=%d critical=%d windowMs=%u\"}\r\n",
                (unsigned)configuracao.configVersion, (int)configuracao.thresholdWarning,
                (int)configuracao.thresholdCritical, (unsigned)configuracao.windowMs);
}

// gravada em um único bloco, para não ficar pela metade
bool salvarConfiguracao() {
  return armazenamento.putBytes("dados", &configuracao, sizeof(configuracao)) == sizeof(configuracao);
}

void publicarConfirmacao(uint32_t versao, const char* status, const char* motivo) {
  JsonDocument documento;
  documento["schemaVersion"] = 1;
  documento["eventType"]     = "dispositivo.config.ack";
  documento["deviceId"]      = DEVICE_ID;
  documento["configVersion"] = versao;
  documento["status"]        = status;
  documento["reason"]        = motivo;   // nullptr vira null
  documento["bootId"]        = bootId;

  String json;
  serializeJson(documento, json);
  Serial.println(json);

  uint8_t cifrado[TAMANHO_MAXIMO_MENSAGEM];
  size_t tamanho = encryptPayload(json, cifrado, sizeof(cifrado));
  if (tamanho == 0
      || !mqttClient.publish(TOPICO_CONFIG_ACK, (const char*)cifrado, (int)tamanho, false, MQTT_QOS)) {
    // na reconexão a configuração retida chega de novo e a confirmação é refeita
    Serial.println("{\"info\":\"Config ack publish failed\"}");
  }
}

void processarConfiguracao() {
  if (tamanhoPendente == 0) return;

  uint8_t texto[TAMANHO_MAXIMO_MENSAGEM];
  size_t  tamanhoTexto = 0;
  bool decifrou = decifrarMensagem(mensagemPendente, tamanhoPendente, texto, &tamanhoTexto);
  tamanhoPendente = 0;
  if (!decifrou) {
    Serial.println("{\"info\":\"Config ignored: could not decrypt or authenticate\"}");
    return;
  }

  JsonDocument documento;
  if (deserializeJson(documento, (const char*)texto, tamanhoTexto)
      || documento["schemaVersion"].as<int>() != 1
      || documento["eventType"].as<String>() != "dispositivo.config"
      || documento["deviceId"].as<String>() != DEVICE_ID
      || !documento["configVersion"].is<uint32_t>()
      || documento["configVersion"].as<uint32_t>() == 0) {
    Serial.println("{\"info\":\"Config ignored: unexpected content\"}");
    return;
  }

  uint32_t versao = documento["configVersion"].as<uint32_t>();
  // campo ausente ou que não é inteiro vira -1, que está fora de qualquer faixa
  int32_t thresholdWarning  = documento["thresholdWarning"]  | -1;
  int32_t thresholdCritical = documento["thresholdCritical"] | -1;
  int32_t windowMs          = documento["windowMs"]          | -1;

  switch (avaliarConfig(configuracao.configVersion, versao, thresholdWarning, thresholdCritical, windowMs)) {
    case APLICAR:
      configuracao = { versao, thresholdWarning, thresholdCritical, (uint32_t)windowMs };
      // recomeça a contagem de persistência com os novos limiares
      for (int i = 0; i < NUM_CELLS; i++) cells[i].conditionActive = false;
      if (!salvarConfiguracao()) Serial.println("{\"info\":\"Config could not be saved to NVS\"}");
      publicarConfirmacao(versao, "APLICADA", nullptr);
      break;
    case REENVIAR_CONFIRMACAO:
      publicarConfirmacao(versao, "APLICADA", nullptr);
      break;
    case REJEITAR_VERSAO_ANTIGA:
      publicarConfirmacao(versao, "REJEITADA", "VERSAO_ANTIGA");
      break;
    case REJEITAR_FORA_DA_FAIXA:
      publicarConfirmacao(versao, "REJEITADA", "FORA_DA_FAIXA");
      break;
  }
}

// ── state machine ─────────────────────────────────────────────────────────────
bool transitionTo(Cell& cell, State newState) {
  if (newState == cell.state) return false;
  cell.state           = newState;
  cell.conditionActive = false;
  return true;
}

bool evaluateState(Cell& cell, int weight) {
  unsigned long nowMs = millis();
  switch (cell.state) {
    case STATE_NORMAL:
      if (weight < configuracao.thresholdWarning) {
        if (!cell.conditionActive) { cell.conditionActive = true; cell.conditionStartAt = nowMs; }
        else if (nowMs - cell.conditionStartAt >= PERSIST_MS) return transitionTo(cell, STATE_WARNING);
      } else { cell.conditionActive = false; }
      break;
    case STATE_WARNING:
      if (weight > configuracao.thresholdWarning + MARGEM_HISTERESE) { return transitionTo(cell, STATE_NORMAL); }
      else if (weight < configuracao.thresholdCritical) {
        if (!cell.conditionActive) { cell.conditionActive = true; cell.conditionStartAt = nowMs; }
        else if (nowMs - cell.conditionStartAt >= PERSIST_MS) return transitionTo(cell, STATE_CRITICAL);
      } else { cell.conditionActive = false; }
      break;
    case STATE_CRITICAL:
      if (weight > configuracao.thresholdCritical + MARGEM_HISTERESE) return transitionTo(cell, STATE_WARNING);
      break;
    case STATE_INVALID:
      break;
  }
  return false;
}

// ── per-cell processing (runs once per second) ────────────────────────────────
void processCell(Cell& cell) {
  int  raw    = analogRead(cell.pin);
  int  weight = map(raw, 0, 4095, 0, 500);
  bool valid  = (weight >= WEIGHT_VALID_MIN && weight <= WEIGHT_VALID_MAX);

  bool stateChanged = false;
  if (!valid) {
    stateChanged = transitionTo(cell, STATE_INVALID);
  } else {
    if (cell.state == STATE_INVALID) stateChanged = transitionTo(cell, STATE_NORMAL);
    if (evaluateState(cell, weight)) stateChanged = true;
  }

  addReadingToWindow(cell, weight, valid);
  Serial.printf("[READ] %s | %d g | %s\r\n", cell.entityId, weight, getStateName(cell.state));

  if (stateChanged) {
    publishEvent(cell, "STATE_CHANGE");
  } else if (millis() - cell.windowStartMs >= configuracao.windowMs) {
    publishEvent(cell, "WINDOW_SUMMARY");
  }
}

// ── arduino lifecycle ─────────────────────────────────────────────────────────
void setup() {
  Serial.begin(115200);
  delay(1000);
  Serial.println("{\"info\":\"=== DESPENSA INTELIGENTE INICIANDO ===\"}");

  snprintf(bootId, sizeof(bootId), "%08x", (unsigned int)esp_random());
  Serial.print("{\"info\":\"bootId=");
  Serial.print(bootId);
  Serial.println("\"}");

  carregarConfiguracao();
  connectWiFi();
  syncTime();
  wifiClient.setCACert(CA_CERT);
  wifiClient.setCertificate(ESP32_CERT);
  wifiClient.setPrivateKey(ESP32_KEY);
  mqttClient.onMessageAdvanced(aoReceberMensagem);
  connectMQTT();

  time_t now = time(nullptr);
  for (int i = 0; i < NUM_CELLS; i++) {
    cells[i].state    = STATE_NORMAL;
    cells[i].sequence = 0;
    openWindow(cells[i], now);
  }
  lastTickAt = millis();
}

void loop() {
  if (!mqttClient.connected()) reconectarSemBloquear();
  mqttClient.loop();
  processarConfiguracao();
  enviarFila();

  if (millis() - lastTickAt < READ_INTERVAL_MS) return;
  lastTickAt = millis();

  for (int i = 0; i < NUM_CELLS; i++) {
    processCell(cells[i]);
  }
}