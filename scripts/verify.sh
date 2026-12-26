#!/usr/bin/env bash
# SmartDock unified verification gate (backend JUnit tags + frontend Vitest + converter tests).
# Trace: UC-SMD-04 / SMD-FS-02 / SMD-F06 (SMD-11).
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REQUIRE_DB=0
SKIP_BACKEND=0
SKIP_FRONTEND=0
SKIP_CONVERTER=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --require-db) REQUIRE_DB=1; shift ;;
    --skip-backend) SKIP_BACKEND=1; shift ;;
    --skip-frontend) SKIP_FRONTEND=1; shift ;;
    --skip-converter) SKIP_CONVERTER=1; shift ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
done

probe_tcp() {
  local host="$1"
  local port="$2"
  python3 -c "import socket, sys; s=socket.socket(); s.settimeout(1.0); sys.exit(0 if s.connect_ex(('$host', int('$port'))) == 0 else 1)" 2>/dev/null
}

PG_HOST="${PGHOST:-127.0.0.1}"
PG_PORT="${PGPORT:-5432}"
REDIS_HOST="${REDIS_HOST:-127.0.0.1}"
REDIS_PORT="${REDIS_PORT:-6379}"

if [[ -n "${VERIFY_PG_UP:-}" ]]; then
  PG_UP="$VERIFY_PG_UP"
else
  if probe_tcp "$PG_HOST" "$PG_PORT"; then PG_UP=1; else PG_UP=0; fi
fi

if [[ -n "${VERIFY_REDIS_UP:-}" ]]; then
  REDIS_UP="$VERIFY_REDIS_UP"
else
  if probe_tcp "$REDIS_HOST" "$REDIS_PORT"; then REDIS_UP=1; else REDIS_UP=0; fi
fi

if [[ "$REQUIRE_DB" -eq 1 ]]; then
  DOWN=()
  [[ "$PG_UP" -ne 1 ]] && DOWN+=("PostgreSQL")
  [[ "$REDIS_UP" -ne 1 ]] && DOWN+=("Redis")
  if [[ "${#DOWN[@]}" -gt 0 ]]; then
    echo "[FAIL] --require-db set but required store(s) unreachable: ${DOWN[*]}" >&2
    exit 1
  fi
fi

MAVEN_GROUPS="local,dev,p0probe"
EXTRA_NOTE="realdb/redteam skipped (stores unreachable)"
if [[ "$PG_UP" -eq 1 && "$REDIS_UP" -eq 1 ]]; then
  MAVEN_GROUPS="local,dev,p0probe,realdb,redteam"
  EXTRA_NOTE="realdb/redteam enabled (PostgreSQL+Redis reachable)"
fi

echo "== SmartDock Unified Verify =="
echo "Backend groups: $MAVEN_GROUPS ($EXTRA_NOTE)"

run_cmd() {
  local label="$1"
  shift
  echo "== $label =="
  if [[ "${VERIFY_DRY_RUN:-0}" == "1" ]]; then
    echo "[DRY-RUN] $*"
    return 0
  fi
  "$@"
}

if [[ "$SKIP_BACKEND" -eq 0 ]]; then
  (
    cd "$ROOT_DIR/backend"
    run_cmd "Backend Maven tests ($MAVEN_GROUPS)" mvn -DskipTests=false "-Dgroups=$MAVEN_GROUPS" -pl ruoyi-admin -am test
  )
fi

if [[ "$SKIP_FRONTEND" -eq 0 ]]; then
  (
    cd "$ROOT_DIR/frontend"
    run_cmd "Frontend Vitest suite" npx vitest run --maxWorkers=1
    run_cmd "Frontend production build" npm run build:prod
  )
fi

if [[ "$SKIP_CONVERTER" -eq 0 ]]; then
  (
    cd "$ROOT_DIR/deploy/converter"
    run_cmd "Converter unit tests" python3 -m unittest discover -s tests
  )
fi

echo ""
echo "SUMMARY: backend_groups=$MAVEN_GROUPS frontend=vitest+build converter=unittest status=PASS"
