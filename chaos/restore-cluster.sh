#!/usr/bin/env bash
set -euo pipefail

# Emergency recovery script: restores yb1, yb2, yb3 preserving persistent volumes (never deletes volumes).

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "${SCRIPT_DIR}/lib.sh"

require_local_context
require_env

echo "Restoring yb1, yb2, yb3..."
compose_cmd start yb1 yb2 yb3
compose_cmd ps --all
echo "Wait for health checks, then run: EXPECTED_CONTEXT=${EXPECTED_CONTEXT} bash chaos/verify-cluster.sh"
