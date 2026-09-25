import json
import os
import sys
import time
from datetime import datetime, timezone

import paho.mqtt.client as mqtt

#  configuration
BROKER_HOST   = "localhost"
BROKER_PORT   = 1883
TOPIC         = "despensa/pote-cafe-01/telemetria"
RETRY_DELAY_S = 5
LOG_DIR       = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "logs")
LOG_FILE      = os.path.join(LOG_DIR, "events.jsonl")

#  terminal colors
COLOR_MAP = {
    "NORMAL":   "\033[92m",
    "ATENCAO":  "\033[93m",
    "CRITICO":  "\033[91m",
    "INVALIDO": "\033[90m",
}
RESET = "\033[0m"
BOLD  = "\033[1m"


def format_line(payload: dict) -> str:
    state    = payload.get("state", "UNKNOWN")
    color    = COLOR_MAP.get(state, "")
    device   = payload.get("deviceId", "?")
    seq      = payload.get("sequence", "?")
    value    = payload.get("value", "?")
    unit     = payload.get("unit", "g")
    event_ts = payload.get("eventTimestamp", "?")
    p_ms     = payload.get("persisted_ms", "?")
    event_id = payload.get("eventId", "")

    timestamp = datetime.now(timezone.utc).strftime("%H:%M:%S")

    return (
        f"{BOLD}[{timestamp}]{RESET} "
        f"{device} | "
        f"seq={seq} | "
        f"{color}{BOLD}{state}{RESET} | "
        f"{value}{unit} | "
        f"persisted={p_ms}ms | "
        f"event_time={event_ts}"
        + (f" | id={event_id}" if event_id else "")
    )


def persist_event(raw: str) -> None:
    os.makedirs(LOG_DIR, exist_ok=True)
    with open(LOG_FILE, "a", encoding="utf-8") as f:
        f.write(raw + "\n")


# MQTT callbacks
def on_connect(client, userdata, flags, rc):
    if rc == 0:
        print(f"[INFO] Connected to broker {BROKER_HOST}:{BROKER_PORT}")
        print(f"[INFO] Subscribed to '{TOPIC}'")
        print(f"[INFO] Logging to {os.path.abspath(LOG_FILE)}")
        print("[INFO] Waiting for events... (Ctrl+C to stop)\n")
        client.subscribe(TOPIC)
    else:
        print(f"[ERROR] Connection refused by broker (rc={rc})", file=sys.stderr)


def on_message(client, userdata, msg):
    raw = msg.payload.decode("utf-8")
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        print(f"[WARN] Non-JSON on {msg.topic}: {raw}", file=sys.stderr)
        return

    print(format_line(payload))
    persist_event(raw)


def on_disconnect(client, userdata, rc):
    if rc != 0:
        print(f"\n[WARN] Lost connection to broker (rc={rc}). Reconnecting...", file=sys.stderr)


#  connection with retry
def connect_with_retry(client: mqtt.Client) -> None:
    attempt = 0
    while True:
        attempt += 1
        try:
            print(f"[INFO] Connecting to {BROKER_HOST}:{BROKER_PORT} (attempt {attempt})...")
            client.connect(BROKER_HOST, BROKER_PORT, keepalive=60)
            return
        except (ConnectionRefusedError, OSError):
            print(
                f"[WARN] Broker not reachable. Retrying in {RETRY_DELAY_S}s...",
                file=sys.stderr,
            )
            time.sleep(RETRY_DELAY_S)


def main():
    os.makedirs(LOG_DIR, exist_ok=True)

    client = mqtt.Client(client_id="despensa-consumer")
    client.on_connect    = on_connect
    client.on_message    = on_message
    client.on_disconnect = on_disconnect

    connect_with_retry(client)

    try:
        client.loop_forever()
    except KeyboardInterrupt:
        print("\n[INFO] Consumer stopped.")
        client.disconnect()


if __name__ == "__main__":
    main()