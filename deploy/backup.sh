#!/usr/bin/env bash
# Backup of the whole database server (app data, Keycloak logins, roles) into backups/ as one .sql.gz file.
# Run from anywhere; meant for a daily cron job (see docs/installation.md, "Sicherung").
#   deploy/backup.sh            keeps the files of the last 14 days
#   KEEP_DAYS=30 deploy/backup.sh
# Restore: deploy/restore.sh backups/<file>
set -euo pipefail

cd "$(dirname "$0")/.."
KEEP_DAYS="${KEEP_DAYS:-14}"
DIR="${BACKUP_DIR:-backups}"
mkdir -p "$DIR"
chmod 700 "$DIR"

file="$DIR/dienstplan-$(date +%F_%H%M).sql.gz"
tmp="$file.part"
umask 077
trap 'rm -f "$tmp"' EXIT   # a half-written file never stays behind
# --clean --if-exists: the file drops and recreates the databases, so a restore gives exactly this state
if ! docker compose -f docker-compose.prod.yml exec -T postgres \
  pg_dumpall -U dienstplan --clean --if-exists | gzip > "$tmp"; then
  echo "Sicherung fehlgeschlagen (siehe Meldung oben). Bitte später erneut versuchen." >&2
  exit 1
fi
# an empty or broken dump never replaces a good one
if [ ! -s "$tmp" ] || ! gzip -t "$tmp"; then
  rm -f "$tmp"
  echo "Sicherung fehlgeschlagen: Datei leer oder beschädigt." >&2
  exit 1
fi
mv "$tmp" "$file"
echo "Sicherung gespeichert: $file ($(du -h "$file" | cut -f1))"

find "$DIR" -name 'dienstplan-*.sql.gz' -type f -mtime +"$KEEP_DAYS" -print -delete | sed 's/^/Alte Sicherung gelöscht: /'
