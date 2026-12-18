#!/usr/bin/env bash
set -euo pipefail

# Focused local verification for workshop_rest_api.
# Runs spotlessApply + focused unit tests + ArchitectureTest, and auto-runs
# OpenAPI lint (exporting fresh spec if missing or --openapi is passed) when
# controller/DTO/OpenAPI files changed.
#
# Usage:
#   bash scripts/check-local.sh ["*TargetTest*"] [--it "*TargetIT"] [--openapi] [--all]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$ROOT_DIR"

UNIT_FILTER=""
IT_FILTER=""
FORCE_OPENAPI=0
RUN_ALL=0

while (( $# )); do
  case "$1" in
    --it) IT_FILTER="${2:?--it requires a test filter}"; shift 2 ;;
    --openapi) FORCE_OPENAPI=1; shift ;;
    --all) RUN_ALL=1; shift ;;
    -h|--help)
      sed -n '3,9p' "$0"
      exit 0
      ;;
    *) UNIT_FILTER="$1"; shift ;;
  esac
done

echo "==> ./gradlew spotlessApply"
./gradlew spotlessApply

if (( RUN_ALL )); then
  echo "==> ./gradlew check :apps:api:integrationTests"
  ./gradlew check :apps:api:integrationTests
else
  if [[ -n "$UNIT_FILTER" ]]; then
    echo "==> ./gradlew :apps:api:test --tests \"$UNIT_FILTER\" --tests \"*ArchitectureTest\""
    ./gradlew :apps:api:test --tests "$UNIT_FILTER" --tests "*ArchitectureTest"
  else
    echo "==> ./gradlew :apps:api:test --tests \"*ArchitectureTest\""
    ./gradlew :apps:api:test --tests "*ArchitectureTest"
  fi
  if [[ -n "$IT_FILTER" ]]; then
    echo "==> ./gradlew :apps:api:integrationTests --tests \"$IT_FILTER\""
    ./gradlew :apps:api:integrationTests --tests "$IT_FILTER"
  fi
fi

CHANGED="$(git status --porcelain 2>/dev/null || true)"
if (( FORCE_OPENAPI )) || grep -Eq '(controller|dto|openapi|\.spectral\.yaml)' <<< "$CHANGED"; then
  if [[ -f "apps/api/build/openapi/openapi.json" ]] && (( ! FORCE_OPENAPI )); then
    echo "==> bash scripts/lint-openapi.sh --no-export"
    bash scripts/lint-openapi.sh --no-export
  else
    echo "==> bash scripts/lint-openapi.sh"
    bash scripts/lint-openapi.sh
  fi
fi
