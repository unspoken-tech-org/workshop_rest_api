#!/bin/bash
set -Eeuo pipefail
cd /home/workshop/deploy/workshop_rest_api

# Counts ERROR records per logger name. Messages are never printed: they can carry data.
logger_counts() {
  sed -n 's/.*"logger"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | sort | uniq -c
}

# API canary runs first, on the server so no new connection is opened from CI.
# Exit 42 is reserved for canary failures: the workflow rolls back on that code only.
echo ">>> Checking API canary..."
API_HEALTH=$(docker inspect --format='{{json .State.Health.Status}}' workshop-api 2>/dev/null | tr -d '"') || true
if [ "${API_HEALTH}" != "healthy" ]; then
  echo "ERROR: workshop-api health is ${API_HEALTH:-unknown}, expected healthy" >&2
  exit 42
fi

# busybox wget ships in the JRE image (the compose healthcheck uses it too).
if ! API_BODY=$(docker exec workshop-api wget -q -T 10 -O - http://localhost:8080/actuator/health); then
  echo "ERROR: GET /actuator/health failed inside workshop-api" >&2
  exit 42
fi
if ! printf '%s' "${API_BODY}" | grep -Eq '^\{[[:space:]]*"status"[[:space:]]*:[[:space:]]*"UP"'; then
  echo "ERROR: /actuator/health does not report status UP" >&2
  exit 42
fi

# Production logs are JSON. ERROR records since the current start fail the canary,
# unless they carry a requestId (set per HTTP request): those only warn, because
# some client errors are logged as ERROR.
if ! API_STARTED_AT=$(docker inspect --format='{{.State.StartedAt}}' workshop-api); then
  echo "ERROR: could not inspect workshop-api" >&2
  exit 42
fi
if ! API_LOGS=$(docker logs --since "${API_STARTED_AT}" workshop-api 2>&1); then
  echo "ERROR: could not read workshop-api logs" >&2
  exit 42
fi
API_ERRORS=$(printf '%s\n' "${API_LOGS}" | grep -E '"level"[[:space:]]*:[[:space:]]*"ERROR"' || true)
if [ -n "${API_ERRORS}" ]; then
  REQUEST_ERRORS=$(printf '%s\n' "${API_ERRORS}" | grep -E '"requestId"[[:space:]]*:' || true)
  OUTSIDE_ERRORS=$(printf '%s\n' "${API_ERRORS}" | grep -vE '"requestId"[[:space:]]*:' || true)
  if [ -n "${REQUEST_ERRORS}" ]; then
    echo "::warning::workshop-api logged $(printf '%s\n' "${REQUEST_ERRORS}" | wc -l) ERROR record(s) inside requests since start"
  fi
  if [ -n "${OUTSIDE_ERRORS}" ]; then
    echo "ERROR: workshop-api logged $(printf '%s\n' "${OUTSIDE_ERRORS}" | wc -l) ERROR record(s) outside requests since start, by logger:" >&2
    printf '%s\n' "${OUTSIDE_ERRORS}" | logger_counts >&2
    exit 42
  fi
fi
echo "API canary OK"

# pgBackRest and PostgreSQL checks run after the canary: their failures exit 1 and do not roll back.
PG_CID=$(docker compose -f docker-compose-production.yml ps -q workshop_db)
if [ -z "$PG_CID" ]; then
  echo "Postgres container not found"
  exit 1
fi

# A missing stanza is only created on an explicit bootstrap (STANZA_BOOTSTRAP=true,
# the bootstrap_stanza workflow_dispatch input). Otherwise it fails the verification:
# recreating it in silence leaves an empty repository and loses the PITR history.
echo ">>> Checking stanza..."
if docker exec -u postgres "$PG_CID" bash -c 'pgbackrest --stanza=workshop --log-level-console=info check'; then
  echo "stanza OK"
else
  # pgbackrest info status codes 1 (missing stanza path) and 3 (missing stanza data) mean no stanza.
  STANZA_CODE=$(docker exec -u postgres "$PG_CID" bash -c 'pgbackrest --stanza=workshop --output=json info' \
    | jq -r '.[0].status.code // empty' 2>/dev/null) || STANZA_CODE=""
  if [ "${STANZA_CODE}" != "1" ] && [ "${STANZA_CODE}" != "3" ]; then
    echo "ERROR: pgbackrest check failed and info does not report the stanza as missing (status ${STANZA_CODE:-unknown}); not recreating it" >&2
    exit 1
  fi
  if [ "${STANZA_BOOTSTRAP:-false}" != "true" ]; then
    echo "ERROR: stanza workshop not found in the pgBackRest repository (info status ${STANZA_CODE})." >&2
    echo "Restore the repository, or, on a first install only, re-run with bootstrap_stanza=true to create it." >&2
    exit 1
  fi
  echo "STANZA_BOOTSTRAP=true: creating stanza workshop..."
  docker exec -u postgres "$PG_CID" bash -c 'pgbackrest --stanza=workshop --log-level-console=info stanza-create'
  docker exec -u postgres "$PG_CID" bash -c 'pgbackrest --stanza=workshop --log-level-console=info check'
  echo "stanza created and OK"
fi

docker exec -u postgres "$PG_CID" bash -c 'pgbackrest info' || true

STATUS=$(docker inspect --format="{{json .State.Health.Status}}" "$PG_CID" 2>/dev/null | tr -d '"')
echo "PostgreSQL health: ${STATUS:-unknown}"

# R2 (parity with QA): an unhealthy or healthcheck-less database fails the verification.
if [ "${STATUS}" != "healthy" ]; then
  echo "ERROR: PostgreSQL container is not healthy"
  exit 1
fi

# WAHA sustenta as notificações automáticas de WhatsApp: com ele fora, a API grava
# cada envio como FAILED. Exit 1, como o PostgreSQL: a API segue servindo e não há
# rollback (só o canário da API, exit 42, reverte a imagem).
# Até ~90s (45 x 2s): um WAHA recém-recriado ainda está em "starting".
WAHA_HEALTH=""
for i in $(seq 1 45); do
  WAHA_HEALTH=$(docker inspect --format='{{json .State.Health.Status}}' workshop-waha 2>/dev/null | tr -d '"') || true
  echo "[$i/45] WAHA health: ${WAHA_HEALTH:-unknown}"
  if [ "${WAHA_HEALTH}" = "healthy" ]; then
    break
  fi
  sleep 2
done
if [ "${WAHA_HEALTH}" != "healthy" ]; then
  echo "ERROR: WAHA container is not healthy" >&2
  exit 1
fi

echo "=== FINAL CONTAINERS STATUS ==="
docker compose -f docker-compose-production.yml ps

# Everything passed: the snapshot and the swap marker are no longer needed for rollback.
rm -f docker-compose-production.yml.previous .api-swapped

# Telemetry canary runs last: a request straight to the API (401 without credentials,
# never filtered as noise) must reach the collector as an accepted OTLP/HTTP span
# within 60 s. Exit 43 fails the job without rollback: the API keeps serving when the
# telemetry path is down. The gateway also sends OTLP/HTTP spans, so the check proves
# the path is open, not which producer used it.
echo ">>> Checking telemetry canary..."
# Operational switches (OTEL_JAVAAGENT_ENABLED=false or OTEL_TRACES_EXPORTER=none):
# no span is expected, so the canary is skipped with a warning. Only these two
# variables are read from the container env; nothing else is printed.
API_ENV=$(docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' workshop-api) || API_ENV=""
OTEL_AGENT_SWITCH=$(printf '%s\n' "${API_ENV}" | sed -n 's/^OTEL_JAVAAGENT_ENABLED=//p' | tail -n 1)
OTEL_TRACES_SWITCH=$(printf '%s\n' "${API_ENV}" | sed -n 's/^OTEL_TRACES_EXPORTER=//p' | tail -n 1)
if [ "${OTEL_AGENT_SWITCH}" = "false" ] || [ "${OTEL_TRACES_SWITCH}" = "none" ]; then
  echo "::warning::telemetry canary skipped: OTEL_JAVAAGENT_ENABLED=${OTEL_AGENT_SWITCH:-unset} OTEL_TRACES_EXPORTER=${OTEL_TRACES_SWITCH:-unset} (operational switch)"
  exit 0
fi
COLLECTOR_PROBE=$(docker ps -q --filter label=com.docker.compose.project=workshop-edge \
  --filter label=com.docker.compose.service=otel-collector-probe | head -n 1)
collector_spans() {
  local metrics
  metrics=$(docker exec "${COLLECTOR_PROBE}" wget -q -T 5 -O - http://otel-collector:8888/metrics) || return 1
  printf '%s\n' "${metrics}" \
    | awk '/^otelcol_receiver_accepted_spans(_total)?\{/ && /receiver="otlp"/ && /transport="http"/ { s += $NF } END { printf "%d\n", s }'
}
if [ -z "${COLLECTOR_PROBE}" ] || ! SPANS_BEFORE=$(collector_spans); then
  echo "ERROR: telemetry canary could not read the collector metrics" >&2
  exit 43
fi
docker exec workshop-api wget -q -T 10 -O /dev/null http://localhost:8080/v1/brand >/dev/null 2>&1 || true
for _ in $(seq 1 12); do
  sleep 5
  SPANS_AFTER=$(collector_spans) || continue
  if [ "${SPANS_AFTER}" -gt "${SPANS_BEFORE}" ]; then
    echo "Telemetry canary OK"
    exit 0
  fi
done
echo "ERROR: no span from workshop-api reached the collector within 60 s" >&2
exit 43
