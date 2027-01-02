#!/usr/bin/env bash
# SMD-3 / SMD-15: Unified free, local-first PR CI gate runner.
# Runs identically locally and on free hosted GitHub Actions runners.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PY="${PYTHON_BIN:-python3}"

"${PY}" "${ROOT}/scripts/ci_gate.py" --repo-root "${ROOT}" "$@"
"${PY}" "${ROOT}/scripts/ci_governance_gate.py" --repo-root "${ROOT}" "$@"
