# Sourced by backup.sh and restore.sh: BACKUP_PASSWORD from the environment, else from .env (one line
# BACKUP_PASSWORD=..., optional quotes). Exported for openssl (-pass env:), never printed or put on a command line.
if [ -z "${BACKUP_PASSWORD:-}" ] && [ -f .env ]; then
  BACKUP_PASSWORD="$(sed -n 's/^BACKUP_PASSWORD=//p' .env | tail -n 1)"
  BACKUP_PASSWORD="${BACKUP_PASSWORD%\"}"; BACKUP_PASSWORD="${BACKUP_PASSWORD#\"}"
  BACKUP_PASSWORD="${BACKUP_PASSWORD%\'}"; BACKUP_PASSWORD="${BACKUP_PASSWORD#\'}"
fi
export BACKUP_PASSWORD="${BACKUP_PASSWORD:-}"
