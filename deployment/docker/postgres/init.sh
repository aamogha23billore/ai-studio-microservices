#!/bin/sh
set -eu
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres --set=kc_password="$KEYCLOAK_DB_PASSWORD" --set=chat_password="$CHAT_DB_PASSWORD" <<'SQL'
CREATE ROLE keycloak LOGIN PASSWORD :'kc_password';
CREATE DATABASE keycloak OWNER keycloak;
REVOKE CONNECT ON DATABASE keycloak FROM PUBLIC;
CREATE ROLE ai_chat LOGIN PASSWORD :'chat_password';
CREATE DATABASE ai_chat OWNER ai_chat;
REVOKE CONNECT ON DATABASE ai_chat FROM PUBLIC;
SQL

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname ai_chat --file /opt/ai-studio/enable-vector.sql

if [ -n "${IMAGE_DB_PASSWORD:-}" ]; then
    sh /opt/ai-studio/ensure-image-db.sh
fi
