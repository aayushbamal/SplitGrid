#!/usr/bin/env bash
set -euo pipefail

# SplitGrid T10 guarded single-node kill runner (matches DEMO_SCRIPT.md & TEST_PLAN.md).
# Usage:
#   EXPECTED_CONTEXT=<local-context> RUN_DIR=<fresh-dir> bash chaos/interrupt-m2.sh
#
# Waits for the one-shot lab barrier signal file (${RUN_DIR}/barrier.json) emitted by the API
# after the first M2 posting write and before commit, maps inet_server_addr() to yb1|yb2|yb3,
# sends SIGKILL to ONLY that container, releases the barrier, holds the node down up to 30s
# until ${RUN_DIR}/observed exists, and ALWAYS restores the container on exit.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "${SCRIPT_DIR}/lib.sh"

require_local_context
require_env

RUN_DIR="${RUN_DIR:?Set RUN_DIR to a fresh, private run directory inside chaos/runs/}"
mkdir -p "$RUN_DIR"
chmod 700 "$RUN_DIR" 2>/dev/null || true

SIGNAL_FILE="${RUN_DIR}/barrier.json"
RELEASE_FILE="${RUN_DIR}/release"
OBSERVED_FILE="${RUN_DIR}/observed"
EVENT_LOG="${RUN_DIR}/events.log"

if [[ -e "$SIGNAL_FILE" || -e "$RELEASE_FILE" || -e "$OBSERVED_FILE" ]]; then
  echo "REFUSED: RUN_DIR must be clean with no previous signal/release/observed files." >&2
  exit 2
fi

echo "Verifying all 3 database containers before arming..."
for n in yb1 yb2 yb3; do
  validate_target_container "$n" >/dev/null
done

echo "Armed at $(monotonic_ms) ms. Waiting up to 120s for M2 barrier signal at ${SIGNAL_FILE}..."
found=0
for _ in $(seq 1 600); do
  if [[ -f "$SIGNAL_FILE" ]]; then
    found=1
    break
  fi
  sleep 0.2
done

if [[ "$found" -ne 1 ]]; then
  echo "INCONCLUSIVE: Barrier signal not received within timeout. No container killed." | tee -a "$EVENT_LOG"
  exit 3
fi

# Extract server_ip, operation_id, and stage without relying on jq or python.
SERVER_IP="$(sed -n 's/.*"serverAddr"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$SIGNAL_FILE" | head -n 1)"
OP_ID="$(sed -n 's/.*"operationId"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$SIGNAL_FILE" | head -n 1)"
STAGE="$(sed -n 's/.*"stage"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$SIGNAL_FILE" | head -n 1)"

if [[ "$STAGE" != "M2_PRE_COMMIT" || -z "$SERVER_IP" || -z "$OP_ID" ]]; then
  echo "INCONCLUSIVE: Invalid barrier signal (stage=${STAGE}, ip=${SERVER_IP}, op=${OP_ID}). Releasing without kill." | tee -a "$EVENT_LOG"
  touch "$RELEASE_FILE"
  exit 3
fi

TARGET="$(map_ip_to_service "$SERVER_IP" || true)"
if [[ -z "$TARGET" ]]; then
  echo "INCONCLUSIVE: Could not map serverAddr=${SERVER_IP} to yb1|yb2|yb3. Releasing without kill." | tee -a "$EVENT_LOG"
  touch "$RELEASE_FILE"
  exit 3
fi

validate_target_container "$TARGET" >/dev/null

restore_node() {
  local rc=$?
  echo "restore_start_ms=$(monotonic_ms) target=${TARGET}" | tee -a "$EVENT_LOG"
  compose_cmd start "$TARGET" || true
  touch "$RELEASE_FILE" || true
  exit "$rc"
}
trap restore_node EXIT
trap 'exit 130' INT TERM

KILL_MS="$(monotonic_ms)"
echo "kill_issued_ms=${KILL_MS} target=${TARGET} server_ip=${SERVER_IP} operation_id=${OP_ID}" | tee -a "$EVENT_LOG"
compose_cmd kill -s SIGKILL "$TARGET"
touch "$RELEASE_FILE"
compose_cmd ps --all

echo "Holding ${TARGET} down up to 30s waiting for ${OBSERVED_FILE}..."
for _ in $(seq 1 150); do
  if [[ -f "$OBSERVED_FILE" ]]; then
    echo "observed_ms=$(monotonic_ms) target=${TARGET}" | tee -a "$EVENT_LOG"
    break
  fi
  sleep 0.2
done

echo "T10 script exiting; trap will restore ${TARGET}."
