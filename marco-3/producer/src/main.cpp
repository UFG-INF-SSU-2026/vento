#include <Arduino.h>
#include <WiFi.h>
#include <PubSubClient.h>

// ── pins ──────────────────────────────────────────────────────────────────────
#define PIN_POT     34
#define PIN_LED_G   25
#define PIN_LED_Y   26
#define PIN_LED_R   27
#define PIN_BUZZER  32

// ── weight thresholds (grams) ─────────────────────────────────────────────────
#define WEIGHT_VALID_MIN    10
#define WEIGHT_VALID_MAX    480
#define THRESHOLD_WARNING   150
#define THRESHOLD_NORMAL    170
#define THRESHOLD_CRITICAL  50
#define THRESHOLD_RECOVER   70
#define PERSIST_MS          10000

// ── device identity ───────────────────────────────────────────────────────────
#define DEVICE_ID   "esp32-kelvin-01"
#define ENTITY_ID   "pote-cafe-01"

// ── network ───────────────────────────────────────────────────────────────────
#define WIFI_SSID    "Wokwi-GUEST"
#define WIFI_PASS    ""
#define MQTT_BROKER  "host.wokwi.internal"
#define MQTT_PORT    1883
#define MQTT_TOPIC   "despensa/pote-cafe-01/telemetria"

// ── MQTT client ───────────────────────────────────────────────────────────────
WiFiClient   wifiClient;
PubSubClient mqttClient(wifiClient);

// ── state machine ─────────────────────────────────────────────────────────────
enum State { STATE_NORMAL, STATE_WARNING, STATE_CRITICAL, STATE_INVALID };

State         currentState     = STATE_NORMAL;
unsigned long stateEnteredAt   = 0;
unsigned long conditionStartAt = 0;
bool          conditionActive  = false;
bool          notified         = false;
int           sequence         = 0;

// ── helpers ───────────────────────────────────────────────────────────────────
String getStateName(State s) {
  switch (s) {
    case STATE_NORMAL:   return "NORMAL";
    case STATE_WARNING:  return "ATENCAO";
    case STATE_CRITICAL: return "CRITICO";
    case STATE_INVALID:  return "INVALIDO";
    default:             return "UNKNOWN";
  }
}

void updateLEDs(State s) {
  digitalWrite(PIN_LED_G, s == STATE_NORMAL   ? HIGH : LOW);
  digitalWrite(PIN_LED_Y, s == STATE_WARNING  ? HIGH : LOW);
  digitalWrite(PIN_LED_R, s == STATE_CRITICAL ? HIGH : LOW);
  if (s == STATE_INVALID) {
    digitalWrite(PIN_LED_G, LOW);
    digitalWrite(PIN_LED_Y, LOW);
    digitalWrite(PIN_LED_R, LOW);
  }
}

void buzzAlert() {
  digitalWrite(PIN_BUZZER, HIGH);
  delay(500);
  digitalWrite(PIN_BUZZER, LOW);
}

void buzzInvalid() {
  for (int i = 0; i < 2; i++) {
    digitalWrite(PIN_BUZZER, HIGH);
    delay(100);
    digitalWrite(PIN_BUZZER, LOW);
    delay(100);
  }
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

void connectMQTT() {
  mqttClient.setServer(MQTT_BROKER, MQTT_PORT);
  while (!mqttClient.connected()) {
    Serial.println("{\"info\":\"Connecting to MQTT broker\"}");
    if (mqttClient.connect(DEVICE_ID)) {
      Serial.println("{\"info\":\"MQTT connected\"}");
    } else {
      Serial.print("{\"info\":\"MQTT failed, rc=");
      Serial.print(mqttClient.state());
      Serial.println(", retrying in 2s\"}");
      delay(2000);
    }
  }
}

// ── event ─────────────────────────────────────────────────────────────────────
String buildEventId() {
  return String(DEVICE_ID) + "-" + String(sequence);
}

String buildEventJson(int weight, bool valid) {
  time_t now = time(nullptr);;
  unsigned long persistedMs = millis() - stateEnteredAt;

  String json = "{";
  json += "\"schemaVersion\":1,";
  json += "\"eventId\":\"" + buildEventId() + "\",";
  json += "\"eventType\":\"estoque.avaliacao\",";
  json += "\"deviceId\":\"" + String(DEVICE_ID) + "\",";
  json += "\"entityId\":\"" + String(ENTITY_ID) + "\",";

  char timestamp[25];
  strftime(timestamp, sizeof(timestamp), "%Y-%m-%dT%H:%M:%SZ", gmtime(&now));
  json += "\"eventTimestamp\":\"" + String(timestamp) + "\",";

  json += "\"sequence\":" + String(sequence) + ",";
  json += "\"value\":" + String(weight) + ",";
  json += "\"unit\":\"g\",";
  json += "\"state\":\"" + getStateName(currentState) + "\",";
  json += "\"persisted_ms\":" + String(persistedMs) + ",";
  json += "\"notified\":" + String(notified ? "true" : "false") + ",";
  json += "\"valid\":" + String(valid ? "true" : "false");
  json += "}";
  return json;
}

void publishEvent(const String& json) {
  if (!mqttClient.connected()) return;
  if (!mqttClient.publish(MQTT_TOPIC, json.c_str())) {
    Serial.println("{\"info\":\"MQTT publish failed\"}");
  }
}

void printEvent(int weight, bool valid) {
  sequence++;
  String json = buildEventJson(weight, valid);
  Serial.println(json);
  publishEvent(json);
}

// ── state machine ─────────────────────────────────────────────────────────────
void transitionTo(State newState) {
  if (newState == currentState) return;
  currentState    = newState;
  stateEnteredAt  = millis();
  conditionActive = false;
  if (newState == STATE_NORMAL) notified = false;
  updateLEDs(currentState);
  if (newState == STATE_CRITICAL && !notified) { buzzAlert(); notified = true; }
  if (newState == STATE_INVALID) buzzInvalid();
}

void evaluateState(int weight) {
  unsigned long nowMs = millis();
  switch (currentState) {
    case STATE_NORMAL:
      if (weight < THRESHOLD_WARNING) {
        if (!conditionActive) { conditionActive = true; conditionStartAt = nowMs; }
        else if (nowMs - conditionStartAt >= PERSIST_MS) transitionTo(STATE_WARNING);
      } else { conditionActive = false; }
      break;
    case STATE_WARNING:
      if (weight > THRESHOLD_NORMAL) { transitionTo(STATE_NORMAL); }
      else if (weight < THRESHOLD_CRITICAL) {
        if (!conditionActive) { conditionActive = true; conditionStartAt = nowMs; }
        else if (nowMs - conditionStartAt >= PERSIST_MS) transitionTo(STATE_CRITICAL);
      } else { conditionActive = false; }
      break;
    case STATE_CRITICAL:
      if (weight > THRESHOLD_RECOVER) transitionTo(STATE_WARNING);
      break;
    case STATE_INVALID:
      break;
  }
}


void syncTime() {
  configTime(0, 0, "pool.ntp.org");
  Serial.println("{\"info\":\"Syncing time via NTP...\"}");
  while (time(nullptr) < 1000000000UL) delay(100);
  Serial.println("{\"info\":\"Time synced\"}");
}

// ── arduino lifecycle ─────────────────────────────────────────────────────────
void setup() {
  Serial.begin(115200);
  delay(1000);
  Serial.println("{\"info\":\"=== DESPENSA INTELIGENTE INICIANDO ===\"}");
  pinMode(PIN_LED_G,  OUTPUT);
  pinMode(PIN_LED_Y,  OUTPUT);
  pinMode(PIN_LED_R,  OUTPUT);
  pinMode(PIN_BUZZER, OUTPUT);
  stateEnteredAt = millis();
  updateLEDs(currentState);

  connectWiFi();
  syncTime(); 
  mqttClient.setBufferSize(512);
  connectMQTT();
}

void loop() {
  if (!mqttClient.connected()) connectMQTT();
  mqttClient.loop();

  int  raw    = analogRead(PIN_POT);
  int  weight = map(raw, 0, 4095, 0, 500);
  bool valid  = (weight >= WEIGHT_VALID_MIN && weight <= WEIGHT_VALID_MAX);

  if (!valid) {
    if (currentState != STATE_INVALID) transitionTo(STATE_INVALID);
  } else {
    if (currentState == STATE_INVALID) transitionTo(STATE_NORMAL);
    evaluateState(weight);
  }

  printEvent(weight, valid);
  delay(1000);
}