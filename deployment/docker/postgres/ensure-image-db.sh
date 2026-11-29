#!/bin/sh
set -eu
: "${IMAGE_DB_PASSWORD:?Set IMAGE_DB_PASSWORD in deployment/docker/.env}"
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres --set=image_password="$IMAGE_DB_PASSWORD" <<'SQL'
SELECT format('CREATE ROLE ai_image LOGIN PASSWORD %L', :'image_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'ai_image') \gexec
SELECT 'CREATE DATABASE ai_image OWNER ai_image'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'ai_image') \gexec
REVOKE CONNECT ON DATABASE ai_image FROM PUBLIC;
SQL
