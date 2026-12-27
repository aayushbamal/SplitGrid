#!/usr/bin/env bash
set -euo pipefail

# SplitGrid cluster placement & database/role bootstrap script (WSL2 / Bash)
# Run AFTER yb1, yb2, yb3 containers are healthy.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
ENV_FILE="${REPO_ROOT}/infrastructure/.env"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "ERROR: Missing ${ENV_FILE}. Copy infrastructure/.env.example and set local secrets." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

lab=(docker compose --project-name splitgrid-lab --env-file "$ENV_FILE" -f "${REPO_ROOT}/infrastructure/compose.yaml")

echo "[1/4] Configuring zone-level data placement (RF=3)..."
"${lab[@]}" exec -T yb1 bin/yugabyted configure data_placement --fault_tolerance=zone --base_dir=/mnt/yugabyte

echo "[2/4] Verifying cluster membership via yb_servers()..."
"${lab[@]}" exec -T yb1 env PGPASSWORD="$DB_SUPER_PASSWORD" \
  bin/ysqlsh -h "${YB1_IP}" -p 5433 -U yugabyte -d yugabyte -c "SELECT host, port, cloud, region, zone FROM yb_servers() ORDER BY host;"

echo "[3/4] Checking master & tablet-server node status..."
"${lab[@]}" exec -T yb1 bin/yugabyted status --base_dir=/mnt/yugabyte

echo "[4/4] Creating splitgrid database and least-privilege roles (sg_owner, sg_setup, sg_app)..."
"${lab[@]}" exec -T yb1 env PGPASSWORD="$DB_SUPER_PASSWORD" \
  bin/ysqlsh -h "${YB1_IP}" -p 5433 -U yugabyte -d yugabyte -v ON_ERROR_STOP=1 \
  -v "owner_pw=${DB_OWNER_PASSWORD}" \
  -v "setup_pw=${DB_SETUP_PASSWORD}" \
  -v "app_pw=${DB_PASSWORD}" \
  < "${REPO_ROOT}/infrastructure/sql/00_bootstrap_db_and_roles.sql"

echo "Bootstrap complete. Next: run migrate, apply-grants.sh, then seed."
