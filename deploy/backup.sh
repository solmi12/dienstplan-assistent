#!/usr/bin/env bash
# Backup of the whole database server (app data, Keycloak logins, roles) into backups/ as one file.
# Run from anywhere; meant for a daily cron job (see docs/installation.md, "Sicherung").
#   deploy/backup.sh            keeps the files of the last 14 days
#   KEEP_DAYS=30 deploy/backup.sh
# With BACKUP_PASSWORD (in .env or the environment) the file is encrypted: .sql.gz.enc (AES-256, key from the
# password via PBKDF2). Without it: .sql.gz and a warning. Restore: deploy/restore.sh backups/<file>
set -euo pipefail

cd "$(dirname "$0")/.."
source deploy/backup-password.sh
KEEP_DAYS="${KEEP_DAYS:-14}"
DIR="${BACKUP_DIR:-backups}"
mkdir -p "$DIR"
chmod 700 "$DIR"

file="$DIR/dienstplan-$(date +%F_%H%M).sql.gz"
if [ -n "$BACKUP_PASSWORD" ]; then
  file="$file.enc"
  protect() { openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSWORD; }
  check() { openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSWORD -in "$1" | gzip -t; }
else
  echo "Hinweis: BACKUP_PASSWORD ist nicht gesetzt, die Sicherung wird NICHT verschlüsselt (siehe .env.example)." >&2
  protect() { cat; }
  check() { gzip -t "$1"; }
fi
tmp="$file.part"
umask 077
trap 'rm -f "$tmp"' EXIT   # a half-written file never stays behind
# --clean --if-exists: the file drops and recreates the databases, so a restore gives exactly this state
if ! docker compose -f docker-compose.prod.yml exec -T postgres \
  pg_dumpall -U dienstplan --clean --if-exists | gzip | protect > "$tmp"; then
  echo "Sicherung fehlgeschlagen (siehe Meldung oben). Bitte später erneut versuchen." >&2
  exit 1
fi
# an empty or broken dump never replaces a good one (an encrypted one is decrypted once to check it)
if [ ! -s "$tmp" ] || ! check "$tmp"; then
  rm -f "$tmp"
  echo "Sicherung fehlgeschlagen: Datei leer oder beschädigt." >&2
  exit 1
fi
mv "$tmp" "$file"
echo "Sicherung gespeichert: $file ($(du -h "$file" | cut -f1))"

find "$DIR" \( -name 'dienstplan-*.sql.gz' -o -name 'dienstplan-*.sql.gz.enc' \) -type f -mtime +"$KEEP_DAYS" -print -delete | sed 's/^/Alte Sicherung gelöscht: /'
