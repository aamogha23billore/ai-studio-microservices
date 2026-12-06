#!/bin/sh
# Invoke with sh explicitly for recovery; do not depend on executable shebang.
set -eu
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<'SQL'
\getenv kc_password KEYCLOAK_DB_PASSWORD
\getenv chat_password CHAT_DB_PASSWORD
SELECT format('CREATE ROLE keycloak LOGIN PASSWORD %L', :'kc_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='keycloak') \gexec
SELECT 'CREATE DATABASE keycloak OWNER keycloak'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname='keycloak') \gexec
REVOKE CONNECT ON DATABASE keycloak FROM PUBLIC;
SELECT format('CREATE ROLE ai_chat LOGIN PASSWORD %L', :'chat_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='ai_chat') \gexec
SELECT 'CREATE DATABASE ai_chat OWNER ai_chat'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname='ai_chat') \gexec
REVOKE CONNECT ON DATABASE ai_chat FROM PUBLIC;
SQL
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname ai_chat --file /opt/ai-studio/enable-vector.sql
