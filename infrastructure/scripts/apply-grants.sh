#!/usr/bin/env bash
set -euo pipefail

# Applies least-privilege runtime grants & wallet-insert trigger as sg_owner AFTER Flyway migrations.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
ENV_FILE="${REPO_ROOT}/infrastructure/.env"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "ERROR: Missing ${ENV_FILE}." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

lab=(docker compose --project-name splitgrid-lab --env-file "$ENV_FILE" -f "${REPO_ROOT}/infrastructure/compose.yaml")

echo "Applying runtime grants and wallet-insert guard as ${DB_OWNER_USER}..."
"${lab[@]}" exec -T yb1 env PGPASSWORD="$DB_OWNER_PASSWORD" \
  bin/ysqlsh -h "${YB1_IP}" -p 5433 -U "${DB_OWNER_USER}" -d "${DB_NAME}" -v ON_ERROR_STOP=1 \
  < "${REPO_ROOT}/infrastructure/sql/01_runtime_grants.sql"

echo "Grants applied."
