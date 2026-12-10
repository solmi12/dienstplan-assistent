#!/bin/sh
# Runs once, on the first start with an empty data volume: a separate database and user for Keycloak (logins).
# The app's own users are made by the backend (Flyway V2 creates dienstplan_app).
set -e
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
     -v kc_password="$KEYCLOAK_DB_PASSWORD" <<'SQL'
CREATE ROLE keycloak LOGIN PASSWORD :'kc_password';
CREATE DATABASE keycloak OWNER keycloak;
SQL
