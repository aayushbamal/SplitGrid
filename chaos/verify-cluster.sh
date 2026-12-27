#!/usr/bin/env bash
set -euo pipefail

# Verifies 3-node YugabyteDB membership, RF=3 placement health, and service states.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "${SCRIPT_DIR}/lib.sh"

require_local_context
require_env

echo "=== Compose service status ==="
compose_cmd ps --all

echo "=== Validating yb1, yb2, yb3 labels ==="
for node in yb1 yb2 yb3; do
  cid="$(validate_target_container "$node")"
  echo "${node}: container ${cid:0:12} OK"
done

echo "=== Checking yb_servers() across cluster ==="
server_count="$(compose_cmd exec -T yb1 env PGPASSWORD="$DB_SUPER_PASSWORD" \
  bin/ysqlsh -h "${YB1_IP}" -p 5433 -U yugabyte -d yugabyte -Atc "SELECT COUNT(*) FROM yb_servers();")"
echo "yb_servers() count: ${server_count}"
test "$server_count" -eq 3 || { echo "FAIL: Expected 3 servers in yb_servers(), got ${server_count}." >&2; exit 1; }

echo "=== Node locations ==="
compose_cmd exec -T yb1 env PGPASSWORD="$DB_SUPER_PASSWORD" \
  bin/ysqlsh -h "${YB1_IP}" -p 5433 -U yugabyte -d yugabyte -c "SELECT host, port, cloud, region, zone FROM yb_servers() ORDER BY host;"

echo "=== yugabyted cluster status ==="
compose_cmd exec -T yb1 bin/yugabyted status --base_dir=/mnt/yugabyte

echo "Cluster verification PASSED."
