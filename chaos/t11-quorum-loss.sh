#!/usr/bin/env bash
set -euo pipefail

# SplitGrid T11 quorum-loss script (isolated lab only).
# Stops TWO preselected nodes (default yb2 and yb3) for a bounded duration so the caller can
# verify quorum-dependent writes cannot be acknowledged while majority is absent.
# ALWAYS restores both nodes with the SAME persistent volumes on exit.
#
# Usage:
#   EXPECTED_CONTEXT=<local-context> RUN_DIR=<fresh-dir> bash chaos/t11-quorum-loss.sh [yb2] [yb3]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "${SCRIPT_DIR}/lib.sh"

require_local_context
require_env

NODE_A="${1:-yb2}"
NODE_B="${2:-yb3}"
if [[ "$NODE_A" == "$NODE_B" ]]; then
  echo "REFUSED: Choose two distinct nodes." >&2
  exit 2
fi

RUN_DIR="${RUN_DIR:?Set RUN_DIR to a fresh directory}"
mkdir -p "$RUN_DIR"
EVENT_LOG="${RUN_DIR}/t11-events.log"
DONE_FILE="${RUN_DIR}/quorum_check_done"

validate_target_container "$NODE_A" >/dev/null
validate_target_container "$NODE_B" >/dev/null

restore_both() {
  local rc=$?
  echo "restore_start_ms=$(monotonic_ms) nodes=${NODE_A},${NODE_B}" | tee -a "$EVENT_LOG"
  compose_cmd start "$NODE_A" "$NODE_B" || true
  exit "$rc"
}
trap restore_both EXIT
trap 'exit 130' INT TERM

echo "stop_majority_ms=$(monotonic_ms) nodes=${NODE_A},${NODE_B}" | tee -a "$EVENT_LOG"
compose_cmd kill -s SIGKILL "$NODE_A" "$NODE_B"
compose_cmd ps --all

echo "Waiting up to 25s for ${DONE_FILE} (write verification while quorum lost)..."
for _ in $(seq 1 125); do
  if [[ -f "$DONE_FILE" ]]; then
    echo "check_done_ms=$(monotonic_ms)" | tee -a "$EVENT_LOG"
    break
  fi
  sleep 0.2
done

echo "Restoring ${NODE_A} and ${NODE_B} with existing volumes..."
