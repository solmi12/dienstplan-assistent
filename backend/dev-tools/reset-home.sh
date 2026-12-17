#!/usr/bin/env bash
# DEV ONLY: resets ONE home in the local dev database (docker compose) to empty.
# Usage: backend/dev-tools/reset-home.sh <home-id>
# Example (dev home): backend/dev-tools/reset-home.sh a0000000-0000-4000-8000-000000000001
# Home ids: docker exec dienstplan-postgres psql -U dienstplan -d dienstplan_db -c 'SELECT id, name FROM home'
set -euo pipefail
home="${1:-}"
if [[ ! "$home" =~ ^[0-9a-fA-F-]{36}$ ]]; then
  echo "Usage: $0 <home-id (uuid)>" >&2
  exit 1
fi
here="$(cd "$(dirname "$0")" && pwd)"
{ echo "SET dev.reset_home = '$home';"; cat "$here/reset-home.sql"; } \
  | docker exec -i dienstplan-postgres psql -U dienstplan -d dienstplan_db -v ON_ERROR_STOP=1 -q
echo "Home $home is empty now (logins and audit log kept)."
