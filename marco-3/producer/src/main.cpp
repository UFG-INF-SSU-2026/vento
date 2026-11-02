#include <Arduino.h>
#include <WiFi.h>
#include <MQTT.h>
#include <esp_system.h>
#include <time.h>
#include <WiFiClientSecure.h>
#include "certs.h"
#include <mbedtls/gcm.h>

// ── cells (one potentiometer simulates one load cell) ────────────────────────
#define NUM_CELLS 3

// ── weight thresholds (grams) ─────────────────────────────────────────────────
#define WEIGHT_VALID_MIN    10
#define WEIGHT_VALID_MAX    480
#define THRESHOLD_WARNING   150
#define THRESHOLD_NORMAL    170
#define THRESHOLD_CRITICAL  50
#define THRESHOLD_RECOVER   70
#define PERSIST_MS          10000

// ── timing ────────────────────────────────────────────────────────────────────
#define READ_INTERVAL_MS    1000
#define WINDOW_MS           30000

// ── device identity ───────────────────────────────────────────────────────────
#define DEVICE_ID   "esp32-kelvin-01"

// ── network ───────────────────────────────────────────────────────────────────
#define WIFI_SSID    "Wokwi-GUEST"
#define WIFI_PASS    ""
#define MQTT_BROKER  "host.wokwi.internal"
#define MQTT_PORT    8883
#define MQTT_QOS     1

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

  if (mqttClient.connected()) {
    uint8_t encrypted[640];
    size_t encryptedLength = encryptPayload(json, encrypted, sizeof(encrypted));
    if (encryptedLength == 0) {
      Serial.println("{\"info\":\"Payload encryption failed\"}");
    } else {
      String topic = String("despensa/") + cell.entityId + "/telemetria";
      if (!mqttClient.publish(topic.c_str(), (const char*)encrypted, (int)encryptedLength, false, MQTT_QOS)) {
        Serial.print("{\"info\":\"MQTT publish failed, error=");
        Serial.print((int)mqttClient.lastError());
        Serial.println("\"}");
      }
    }
  }

  // the next window starts exactly where this one ended (no overlap)
  openWindow(cell, now);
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
      if (weight < THRESHOLD_WARNING) {
        if (!cell.conditionActive) { cell.conditionActive = true; cell.conditionStartAt = nowMs; }
        else if (nowMs - cell.conditionStartAt >= PERSIST_MS) return transitionTo(cell, STATE_WARNING);
      } else { cell.conditionActive = false; }
      break;
    case STATE_WARNING:
      if (weight > THRESHOLD_NORMAL) { return transitionTo(cell, STATE_NORMAL); }
      else if (weight < THRESHOLD_CRITICAL) {
        if (!cell.conditionActive) { cell.conditionActive = true; cell.conditionStartAt = nowMs; }
        else if (nowMs - cell.conditionStartAt >= PERSIST_MS) return transitionTo(cell, STATE_CRITICAL);
      } else { cell.conditionActive = false; }
      break;
    case STATE_CRITICAL:
      if (weight > THRESHOLD_RECOVER) return transitionTo(cell, STATE_WARNING);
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
  Serial.printf("[READ] %s | %d g | %s\n", cell.entityId, weight, getStateName(cell.state));

  if (stateChanged) {
    publishEvent(cell, "STATE_CHANGE");
  } else if (millis() - cell.windowStartMs >= WINDOW_MS) {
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

  connectWiFi();
  syncTime();
  wifiClient.setCACert(CA_CERT);
  wifiClient.setCertificate(ESP32_CERT);
  wifiClient.setPrivateKey(ESP32_KEY);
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
  if (!mqttClient.connected()) connectMQTT();
  mqttClient.loop();

  if (millis() - lastTickAt < READ_INTERVAL_MS) return;
  lastTickAt = millis();

  for (int i = 0; i < NUM_CELLS; i++) {
    processCell(cells[i]);
  }
}