-- One row per event of the contract (docs/contract.md (null when no consumption was measured), schemaVersion 2).
-- event_id is the duplicate key: a redelivered or replayed event is ignored on insert.
CREATE TABLE telemetry_events (
    event_id       TEXT PRIMARY KEY,
    device_id      TEXT        NOT NULL,
    entity_id      TEXT        NOT NULL,
    boot_id        TEXT        NOT NULL,
    sequence       INTEGER     NOT NULL,
    reason         TEXT        NOT NULL,
    window_start   TIMESTAMPTZ NOT NULL,
    window_end     TIMESTAMPTZ NOT NULL,
    unit           TEXT        NOT NULL,
    last_value     INTEGER,
    avg_value      NUMERIC(7, 1),
    min_value      INTEGER,
    max_value      INTEGER,
    readings_count INTEGER     NOT NULL,
    invalid_count  INTEGER     NOT NULL,
    state          TEXT        NOT NULL,
    received_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX telemetry_events_entity_window_end ON telemetry_events (entity_id, window_end);

-- Marco 4: forecasts produced by the backend (event previsao.estoque, docs/contract.md (null when no consumption was measured)).
CREATE TABLE forecasts (
    event_id             TEXT PRIMARY KEY,
    entity_id            TEXT        NOT NULL,
    based_on_event_id    TEXT,
    generated_at         TIMESTAMPTZ NOT NULL,
    valid_until          TIMESTAMPTZ NOT NULL,
    current_grams        INTEGER,
    avg_daily_grams      NUMERIC(8, 1),
    days_remaining       NUMERIC(6, 1),
    predicted_end_date   DATE,
    state                TEXT        NOT NULL,
    priority             TEXT,
    stale                BOOLEAN     NOT NULL
);

CREATE INDEX forecasts_entity_generated_at ON forecasts (entity_id, generated_at);

-- Marco 4: location samples sent by the phone and the context decided for each one.
-- Coordinates are rounded to 3 decimals (about 110 m) before they are stored (data minimization).
CREATE TABLE context_events (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username       TEXT          NOT NULL,
    sampled_at     TIMESTAMPTZ   NOT NULL,
    received_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    lat_rounded    NUMERIC(7, 3) NOT NULL,
    lon_rounded    NUMERIC(7, 3) NOT NULL,
    accuracy_m     NUMERIC(7, 1) NOT NULL,
    context        TEXT          NOT NULL,
    changed        BOOLEAN       NOT NULL,
    ignored_reason TEXT
);

CREATE INDEX context_events_username_id ON context_events (username, id);
