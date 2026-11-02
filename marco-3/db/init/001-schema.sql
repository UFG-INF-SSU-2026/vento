-- One row per event of the contract (docs/contract.md, schemaVersion 2).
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
