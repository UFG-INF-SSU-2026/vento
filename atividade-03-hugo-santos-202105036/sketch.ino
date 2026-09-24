// Atividade 03 - Hugo - Sensoriamento e Qualidade
// Despensa Inteligente: leitura de peso (potenciometro simulando celula de carga + HX711)
#include <Arduino.h>

#define PIN_POT         34
#define PIN_BTN_FAIL    18
#define PIN_LED_VALID   25
#define PIN_LED_INVALID 26
#define PIN_BUZZER      32

// Tara: peso do recipiente vazio (g)
#define TARE_G          50

// Faixa valida do peso liquido (g). Acima da capacidade do pote = impossivel.
#define NET_WEIGHT_MIN  0
#define NET_WEIGHT_MAX  400

// Filtro de ruido: variacoes menores que isso sao ignoradas
#define NOISE_THRESHOLD_G  2

// Sensor silencioso: sem leitura por este tempo
#define SILENCE_TIMEOUT_MS  10000

#define DEVICE_ID  "esp32-hugo-01"
#define ENTITY_ID  "pote-cafe-01"

int  lastNetWeight       = -1;
int  sequence            = 0;
unsigned long lastValidReadingAt = 0;
bool sensorSilent        = false;
bool wasInvalid          = false;

void buzzSilenceAlert() {
  for (int i = 0; i < 3; i++) {
    digitalWrite(PIN_BUZZER, HIGH);
    delay(200);
    digitalWrite(PIN_BUZZER, LOW);
    delay(200);
  }
}

void buzzInvalidAlert() {
  digitalWrite(PIN_BUZZER, HIGH);
  delay(100);
  digitalWrite(PIN_BUZZER, LOW);
}

void setLeds(bool valid) {
  digitalWrite(PIN_LED_VALID,   valid ? HIGH : LOW);
  digitalWrite(PIN_LED_INVALID, valid ? LOW : HIGH);
}

// rawWeight/netWeight = nullable via flag hasReading (sensor ausente -> null)
void printEvent(bool hasReading, int rawWeight, int netWeight,
                const char* state, bool valid, bool filtered, bool silent) {
  sequence++;
  unsigned long now = millis();

  Serial.print("{");
  Serial.print("\"eventType\":\"peso.leitura\",");
  Serial.print("\"deviceId\":\"");      Serial.print(DEVICE_ID);                Serial.print("\",");
  Serial.print("\"entityId\":\"");      Serial.print(ENTITY_ID);                Serial.print("\",");
  Serial.print("\"eventTimeMs\":");     Serial.print(now);                      Serial.print(",");
  Serial.print("\"sequence\":");        Serial.print(sequence);                 Serial.print(",");
  Serial.print("\"value\":");           if (hasReading) Serial.print(netWeight); else Serial.print("null"); Serial.print(",");
  Serial.print("\"unit\":\"g\",");
  Serial.print("\"state\":\"");         Serial.print(state);                    Serial.print("\",");
  Serial.print("\"raw_value\":");       if (hasReading) Serial.print(rawWeight); else Serial.print("null"); Serial.print(",");
  Serial.print("\"tare_g\":");          Serial.print(TARE_G);                   Serial.print(",");
  Serial.print("\"valid\":");           Serial.print(valid    ? "true" : "false"); Serial.print(",");
  Serial.print("\"filtered\":");        Serial.print(filtered ? "true" : "false"); Serial.print(",");
  Serial.print("\"sensor_silent\":");   Serial.print(silent   ? "true" : "false");
  Serial.println("}");
}

void setup() {
  Serial.begin(115200);
  delay(1000);
  Serial.println("{\"info\":\"=== SENSORIAMENTO INICIANDO ===\"}");

  pinMode(PIN_LED_VALID,   OUTPUT);
  pinMode(PIN_LED_INVALID, OUTPUT);
  pinMode(PIN_BUZZER,      OUTPUT);
  pinMode(PIN_BTN_FAIL,    INPUT_PULLUP);

  lastValidReadingAt = millis();
}

void loop() {
  unsigned long now = millis();

  // Botao pressionado simula sensor ausente (teste adversarial, final 6)
  bool sensorFailed = (digitalRead(PIN_BTN_FAIL) == LOW);

  if (sensorFailed) {
    // Sem leitura: nao reaproveita o ultimo valor; conta o silencio
    if (now - lastValidReadingAt >= SILENCE_TIMEOUT_MS && !sensorSilent) {
      sensorSilent = true;
      buzzSilenceAlert();
    }
    setLeds(false);
    wasInvalid = true;
    printEvent(false, 0, 0, sensorSilent ? "SENSOR_SILENCIOSO" : "SEM_LEITURA",
               false, false, sensorSilent);
    delay(1000);
    return;
  }

  // Leitura normal
  sensorSilent = false;
  int raw       = analogRead(PIN_POT);
  int rawWeight = map(raw, 0, 4095, 0, 500);
  int netWeight = rawWeight - TARE_G;

  // Validacao de faixa
  bool valid = (netWeight >= NET_WEIGHT_MIN && netWeight <= NET_WEIGHT_MAX);

  if (!valid) {
    setLeds(false);
    if (!wasInvalid) buzzInvalidAlert();  // bipe so na transicao, sem repetir
    wasInvalid = true;
    printEvent(true, rawWeight, netWeight, "INVALIDO", false, false, false);
    delay(1000);
    return;
  }

  // Leitura valida (mesmo se filtrada, prova que o sensor esta vivo)
  wasInvalid = false;
  lastValidReadingAt = now;
  setLeds(true);

  // Filtro de ruido
  bool filtered = (lastNetWeight != -1 && abs(netWeight - lastNetWeight) < NOISE_THRESHOLD_G);
  if (!filtered) lastNetWeight = netWeight;

  printEvent(true, rawWeight, netWeight, filtered ? "FILTRADO" : "VALIDO", true, filtered, false);
  delay(1000);
}
