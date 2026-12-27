#!/usr/bin/env bash
set -euo pipefail

# Shared safety guards for SplitGrid local chaos scripts.
# Strictly restricted to project splitgrid-lab and services yb1, yb2, yb3.

LIB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export REPO_ROOT="$(cd "${LIB_DIR}/.." && pwd)"
export ENV_FILE="${REPO_ROOT}/infrastructure/.env"
export COMPOSE_FILE="${REPO_ROOT}/infrastructure/compose.yaml"

require_local_context() {
  test -z "${DOCKER_HOST:-}" || { echo "REFUSED: DOCKER_HOST must be unset for local lab chaos." >&2; exit 2; }
  local expected="${EXPECTED_CONTEXT:?Set EXPECTED_CONTEXT to your reviewed local Docker context}"
  local actual
  actual="$(docker context show)"
  if [[ "$actual" != "$expected" ]]; then
    echo "REFUSED: Docker context '${actual}' does not match EXPECTED_CONTEXT '${expected}'." >&2
    exit 2
  fi
}

require_env() {
  if [[ ! -f "$ENV_FILE" ]]; then
    echo "REFUSED: Missing ${ENV_FILE}." >&2
    exit 2
  fi
  set -a
  # shellcheck disable=SC1090
  source "$ENV_FILE"
  set +a
}

compose_cmd() {
  docker compose --project-name splitgrid-lab --env-file "$ENV_FILE" -f "$COMPOSE_FILE" "$@"
}

validate_target_container() {
  local target="$1"
  case "$target" in
    yb1|yb2|yb3) ;;
    *) echo "REFUSED: Invalid target '${target}'. Allowed: yb1, yb2, yb3." >&2; exit 2 ;;
  esac
  local cid
  cid="$(compose_cmd ps -q "$target")"
  test -n "$cid" || { echo "REFUSED: Container for '${target}' not found." >&2; exit 2; }
  local proj svc
  proj="$(docker inspect -f '{{index .Config.Labels "com.docker.compose.project"}}' "$cid")"
  svc="$(docker inspect -f '{{index .Config.Labels "com.docker.compose.service"}}' "$cid")"
  if [[ "$proj" != "splitgrid-lab" || "$svc" != "$target" ]]; then
    echo "REFUSED: Label mismatch (project=${proj}, service=${svc})." >&2
    exit 2
  fi
  echo "$cid"
}

map_ip_to_service() {
  local ip="$1"
  local candidate cid cip
  for candidate in yb1 yb2 yb3; do
    cid="$(compose_cmd ps -q "$candidate")"
    if [[ -n "$cid" ]]; then
      cip="$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$cid")"
      if [[ "$cip" == "$ip" ]]; then
        echo "$candidate"
        return 0
      fi
    fi
  done
  return 1
}

monotonic_ms() {
  date +%s%3N
}
