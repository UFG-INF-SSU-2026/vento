#define PIN_POT     34
#define PIN_LED_G   25
#define PIN_LED_Y   26
#define PIN_LED_R   27
#define PIN_BUZZER  32

#define WEIGHT_VALID_MIN    10
#define WEIGHT_VALID_MAX    480
#define THRESHOLD_WARNING   150
#define THRESHOLD_NORMAL    170
#define THRESHOLD_CRITICAL  50
#define THRESHOLD_RECOVER   70
#define PERSIST_MS  10000

#define DEVICE_ID   "esp32-kelvin-01"
#define ENTITY_ID   "pote-cafe-01"


// ESTADO
enum State { STATE_NORMAL, STATE_WARNING, STATE_CRITICAL, STATE_INVALID };

State currentState    = STATE_NORMAL;
unsigned long stateEnteredAt    = 0;
unsigned long conditionStartAt  = 0;
bool conditionActive     = false;
bool notified            = false;
int  sequence            = 0;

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

void printEvent(int weight, bool valid) {
  unsigned long now         = millis();
  unsigned long persistedMs = now - stateEnteredAt;
  sequence++;

  Serial.print("{");
  Serial.print("\"eventType\":\"estoque.avaliacao\",");
  Serial.print("\"deviceId\":\"");     Serial.print(DEVICE_ID);                   Serial.print("\",");
  Serial.print("\"entityId\":\"");     Serial.print(ENTITY_ID);                   Serial.print("\",");
  Serial.print("\"eventTimeMs\":");    Serial.print(now);                         Serial.print(",");
  Serial.print("\"sequence\":");       Serial.print(sequence);                    Serial.print(",");
  Serial.print("\"value\":");          Serial.print(weight);                      Serial.print(",");
  Serial.print("\"unit\":\"g\",");
  Serial.print("\"state\":\"");        Serial.print(getStateName(currentState));  Serial.print("\",");
  Serial.print("\"persisted_ms\":");  Serial.print(persistedMs);                 Serial.print(",");
  Serial.print("\"notified\":");       Serial.print(notified ? "true" : "false"); Serial.print(",");
  Serial.print("\"valid\":");          Serial.print(valid    ? "true" : "false");
  Serial.println("}");
}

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
  unsigned long now = millis();
  switch (currentState) {
    case STATE_NORMAL:
      if (weight < THRESHOLD_WARNING) {
        if (!conditionActive) { conditionActive = true; conditionStartAt = now; }
        else if (now - conditionStartAt >= PERSIST_MS) transitionTo(STATE_WARNING);
      } else { conditionActive = false; }
      break;
    case STATE_WARNING:
      if (weight > THRESHOLD_NORMAL) { transitionTo(STATE_NORMAL); }
      else if (weight < THRESHOLD_CRITICAL) {
        if (!conditionActive) { conditionActive = true; conditionStartAt = now; }
        else if (now - conditionStartAt >= PERSIST_MS) transitionTo(STATE_CRITICAL);
      } else { conditionActive = false; }
      break;
    case STATE_CRITICAL:
      if (weight > THRESHOLD_RECOVER) transitionTo(STATE_WARNING);
      break;
    case STATE_INVALID:
      break;
  }
}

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
}

void loop() {
  int raw    = analogRead(PIN_POT);
  int weight = map(raw, 0, 4095, 0, 500);
  bool valid = (weight >= WEIGHT_VALID_MIN && weight <= WEIGHT_VALID_MAX);
  if (!valid) {
    if (currentState != STATE_INVALID) transitionTo(STATE_INVALID);
  } else {
    if (currentState == STATE_INVALID) transitionTo(STATE_NORMAL);
    evaluateState(weight);
  }
  printEvent(weight, valid);
  delay(1000);
}