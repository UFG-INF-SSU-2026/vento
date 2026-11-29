-- Estado da configuração remota dos dispositivos (docs/contract.md).
-- O usuário vento_app só tem SELECT e INSERT: cada mudança de estado é uma linha nova
-- e o estado atual é a linha mais recente do dispositivo.
CREATE TABLE IF NOT EXISTS device_config (
    id                 BIGSERIAL   PRIMARY KEY,
    device_id          TEXT        NOT NULL,
    config_version     INTEGER     NOT NULL,
    threshold_warning  INTEGER     NOT NULL,
    threshold_critical INTEGER     NOT NULL,
    window_ms          INTEGER     NOT NULL,
    situacao           TEXT        NOT NULL CHECK (situacao IN ('PENDENTE', 'APLICADA', 'REJEITADA')),
    motivo             TEXT,
    registrado_em      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS device_config_recente ON device_config (device_id, id DESC);

GRANT SELECT, INSERT ON device_config TO vento_app;
GRANT USAGE ON SEQUENCE device_config_id_seq TO vento_app;
