#!/bin/sh
# Role used by the consumer: it can only read and insert events, so a leaked application
# password cannot change the schema, delete history or touch other data. Safe to run again.
set -e

psql -v ON_ERROR_STOP=1 \
  -v app_user="$APP_DB_USER" -v app_password="$APP_DB_PASSWORD" \
  --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN', :'app_user')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'app_user') \gexec

ALTER ROLE :"app_user" PASSWORD :'app_password';

REVOKE ALL ON TABLE telemetry_events FROM :"app_user";
GRANT SELECT, INSERT ON TABLE telemetry_events TO :"app_user";

REVOKE ALL ON TABLE forecasts, context_events FROM :"app_user";
GRANT SELECT, INSERT ON TABLE forecasts, context_events TO :"app_user";
SQL
