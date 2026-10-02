#include <Arduino.h>
#include <WiFi.h>
#include <PubSubClient.h>

// pins
#define PIN_POT 34

// device identity
#define DEVICE_ID "esp32-kelvin-01"
#define ENTITY_ID "pote-cafe-01"

// simulated weight range (potentiometer mapped to grams)
#define WEIGHT_MAX_G 500

// event contract
#define SCHEMA_VERSION 2
#define EVENT_TYPE     "estoque.avaliacao"
#define PUBLISH_PERIOD_MS 1000

// network
#define WIFI_SSID   "Wokwi-GUEST"
#define WIFI_PASS   ""
#define MQTT_BROKER "host.wokwi.internal"
#define MQTT_PORT   1883
#define MQTT_TOPIC  "despensa/pote-cafe-01/telemetria"

WiFiClient   wifiClient;
PubSubClient mqttClient(wifiClient);

unsigned long sequence = 0;

void connectWiFi() {
  Serial.println("{\"info\":\"Connecting to WiFi\"}");
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
  }
  Serial.print("{\"info\":\"WiFi connected\",\"ip\":\"");
  Serial.print(WiFi.localIP());
  Serial.println("\"}");
}

void syncTime() {
  configTime(0, 0, "pool.ntp.org");
  Serial.println("{\"info\":\"Syncing time via NTP\"}");
  while (time(nullptr) < 1000000000UL) {
    delay(100);
  }
  Serial.println("{\"info\":\"Time synced\"}");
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

String buildEventJson(int weight) {
  time_t now = time(nullptr);
  char timestamp[25];
  strftime(timestamp, sizeof(timestamp), "%Y-%m-%dT%H:%M:%SZ", gmtime(&now));

  String json = "{";
  json += "\"schemaVersion\":" + String(SCHEMA_VERSION) + ",";
  json += "\"eventId\":\"" + String(DEVICE_ID) + "-" + String(sequence) + "\",";
  json += "\"eventType\":\"" + String(EVENT_TYPE) + "\",";
  json += "\"deviceId\":\"" + String(DEVICE_ID) + "\",";
  json += "\"entityId\":\"" + String(ENTITY_ID) + "\",";
  json += "\"eventTimestamp\":\"" + String(timestamp) + "\",";
  json += "\"sequence\":" + String(sequence) + ",";
  json += "\"value\":" + String(weight) + ",";
  json += "\"unit\":\"g\"";
  json += "}";
  return json;
}

void publishEvent(const String& json) {
  if (!mqttClient.connected()) return;
  if (!mqttClient.publish(MQTT_TOPIC, json.c_str())) {
    Serial.println("{\"info\":\"MQTT publish failed\"}");
  }
}

void setup() {
  Serial.begin(115200);
  delay(1000);
  Serial.println("{\"info\":\"Smart pantry producer starting\"}");

  connectWiFi();
  syncTime();
  mqttClient.setBufferSize(512);
  connectMQTT();
}

void loop() {
  if (!mqttClient.connected()) connectMQTT();
  mqttClient.loop();

  int raw    = analogRead(PIN_POT);
  int weight = map(raw, 0, 4095, 0, WEIGHT_MAX_G);

  sequence++;
  String json = buildEventJson(weight);
  Serial.println(json);
  publishEvent(json);

  delay(PUBLISH_PERIOD_MS);
}