#!/usr/bin/env bash
# Puts a backup from deploy/backup.sh back: ALL current data (plans, people, logins) is replaced by the backup.
#   deploy/restore.sh backups/dienstplan-2027-03-01_0200.sql.gz.enc   (or .sql.gz, unencrypted)
# An encrypted file needs the BACKUP_PASSWORD it was made with (from .env, the environment, or typed in).
# Backend and Keycloak are stopped meanwhile and started again afterwards.
set -euo pipefail

if [ $# -ne 1 ] || [ ! -f "$1" ]; then
  echo "Aufruf: deploy/restore.sh <Sicherungsdatei .sql.gz.enc oder .sql.gz>" >&2
  exit 1
fi
file="$(realpath "$1")"
cd "$(dirname "$0")/.."
source deploy/backup-password.sh
if [[ "$file" == *.enc ]]; then
  if [ -z "$BACKUP_PASSWORD" ]; then
    read -r -s -p "Passwort der Sicherung (BACKUP_PASSWORD): " BACKUP_PASSWORD; echo
    export BACKUP_PASSWORD
  fi
  unpack() { openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSWORD -in "$file" | gunzip -c; }
else
  unpack() { gunzip -c "$file"; }
fi
unpack > /dev/null 2>&1 || { echo "Die Datei ist beschädigt oder das Passwort stimmt nicht." >&2; exit 1; }

echo "ACHTUNG: Alle jetzigen Daten werden durch die Sicherung $(basename "$file") ersetzt."
if [ "${RESTORE_CONFIRM:-}" != "JA" ]; then
  read -r -p "Zum Fortfahren JA eingeben: " answer
  [ "$answer" = "JA" ] || { echo "Abgebrochen, nichts geändert."; exit 1; }
fi

compose=(docker compose -f docker-compose.prod.yml)
"${compose[@]}" stop backend keycloak
"${compose[@]}" up -d --wait postgres
# Connected to the "postgres" database, so the app and Keycloak databases can be dropped and recreated.
# The only expected messages are about the owner role itself ("current user cannot be dropped",
# "role ... already exists"): it stays as it is.
unpack | "${compose[@]}" exec -T postgres psql -q -o /dev/null -U dienstplan -d postgres 2>&1 \
  | grep -v -E 'current user cannot be dropped|role "dienstplan" already exists' || true
"${compose[@]}" start keycloak backend
echo "Wiederhergestellt aus $(basename "$file"). Backend und Keycloak starten neu (ca. 1 Minute)."
