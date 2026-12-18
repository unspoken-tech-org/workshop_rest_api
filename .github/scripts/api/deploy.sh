#!/bin/bash
set -Eeuo pipefail
cd "${DEPLOY_DIR:?DEPLOY_DIR is required}"

# Cleanup secrets/credentials on exit (success or failure)
trap 'rm -rf "${DEPLOY_DIR}/.tmp"' EXIT

# The swap marker holds this run id, so rollback.sh reverts only this run's swap.
if [[ ! "${DEPLOY_RUN_ID:-}" =~ ^[0-9]+$ ]]; then
  echo "DEPLOY_RUN_ID must be the numeric workflow run id" >&2
  exit 1
fi

# A snapshot or swap marker left by an older run must not drive this run's rollback.
# Cleared before the digest check, so a failed check cannot leave a stale marker.
rm -f "${COMPOSE_FILE}.previous" .api-swapped

# Deploy the exact image the build pushed; a registry tag can be moved.
if [[ ! "${IMAGE_DIGEST}" =~ ^sha256:[0-9a-f]{64}$ ]]; then
  echo "IMAGE_DIGEST must be sha256:<64 hex>" >&2
  exit 1
fi
IMAGE_REF="${REGISTRY}/${IMAGE_NAME}@${IMAGE_DIGEST}"

# Approval to apply pending Flyway migrations (deploy-api-prod input allow_migrations).
ALLOW_MIGRATIONS="${ALLOW_MIGRATIONS:-false}"
if [[ ! "${ALLOW_MIGRATIONS}" =~ ^(true|false)$ ]]; then
  echo "ALLOW_MIGRATIONS must be true or false" >&2
  exit 1
fi
# WAL is archived continuously (archive_mode=on), so a restore reaches any point
# before the deploy; the base backup age only bounds how much WAL to replay. 48h
# covers Monday before the 20:00 diff, when the latest is Sunday's 03:00 full.
MAX_BACKUP_AGE_SECONDS=$(( 48 * 3600 ))

# Setup .env
mv "${DEPLOY_DIR}/.tmp/.env" ./ 2>/dev/null || mv .tmp/.env ./ 2>/dev/null || true
chmod 600 .env

# Setup JWT keys
mkdir -p config/keys
chmod 755 config config/keys
mv "${DEPLOY_DIR}/.tmp/private-pkcs8.pem" config/keys/ 2>/dev/null || mv .tmp/private-pkcs8.pem config/keys/ 2>/dev/null || true
chmod 644 config/keys/private-pkcs8.pem
mv "${DEPLOY_DIR}/.tmp/public.pem" config/keys/ 2>/dev/null || mv .tmp/public.pem config/keys/ 2>/dev/null || true
chmod 644 config/keys/public.pem

# Setup scrape identity hash (file secret; the API runs as a non-root user, so
# the file is world-readable inside the private config/observability directory)
mkdir -p config/observability
chmod 700 config/observability
mv "${DEPLOY_DIR}/.tmp/scrape_password_hash" config/observability/scrape_password_hash 2>/dev/null || mv .tmp/scrape_password_hash config/observability/scrape_password_hash
chmod 444 config/observability/scrape_password_hash

# Setup DB password and pgBackRest repository (file secrets, never container env;
# the containers run as non-root users, so the files are world-readable inside
# the private config/secrets directory)
mkdir -p config/secrets
chmod 700 config/secrets
mv "${DEPLOY_DIR}/.tmp/db_password" config/secrets/db_password
chmod 444 config/secrets/db_password
# Chave do WAHA: a API lê este arquivo pelo configtree. O container do WAHA recebe
# só o sha512, exportado na invocação do Compose abaixo, então a chave em claro
# nunca entra no Config.Env de um container (o coletor da borda lê esse valor).
mv "${DEPLOY_DIR}/.tmp/waha_api_key" config/secrets/waha_api_key
chmod 444 config/secrets/waha_api_key
# Credenciais do bucket de fotos: a API as lê pelo configtree. Vazias enquanto o
# armazenamento de fotos estiver desligado (o Compose exige que os arquivos existam).
for secret in photos_storage_access_key photos_storage_secret_key; do
  mv "${DEPLOY_DIR}/.tmp/${secret}" "config/secrets/${secret}"
  chmod 444 "config/secrets/${secret}"
done
# API key do extrator de etiquetas: a API lê pelo configtree.
mv "${DEPLOY_DIR}/.tmp/label_scan_extractor_api_key" config/secrets/label_scan_extractor_api_key
chmod 444 config/secrets/label_scan_extractor_api_key
# Once the repository is encrypted, a deploy without the cipher would send backups
# back to the old unencrypted path: the marker makes that deploy fail instead.
CIPHER_MARKER=config/secrets/pgbackrest-cipher-required
if grep -q '^repo1-cipher-type=' "${DEPLOY_DIR}/.tmp/pgbackrest-repo1.conf"; then
  touch "${CIPHER_MARKER}"
elif [ -f "${CIPHER_MARKER}" ]; then
  echo "pgBackRest repository is encrypted but this deploy has no cipher; set PGBACKREST_REPO1_CIPHER_PASS and PGBACKREST_REPO1_PATH" >&2
  exit 1
fi
mv "${DEPLOY_DIR}/.tmp/pgbackrest-repo1.conf" config/secrets/pgbackrest-repo1.conf
chmod 444 config/secrets/pgbackrest-repo1.conf

# Setup pgbackrest config
if [ -f "${DEPLOY_DIR}/.tmp/pgbackrest.conf" ]; then
  DB_USER=$(grep '^DB_USERNAME=' .env | cut -d'=' -f2)
  sed -i "s/DB_USER_PLACEHOLDER/${DB_USER}/g" "${DEPLOY_DIR}/.tmp/pgbackrest.conf"
  mv "${DEPLOY_DIR}/.tmp/pgbackrest.conf" /srv/pgbackrest/conf/pgbackrest.conf
  chmod 644 /srv/pgbackrest/conf/pgbackrest.conf
elif [ -f ".tmp/pgbackrest.conf" ]; then
  DB_USER=$(grep '^DB_USERNAME=' .env | cut -d'=' -f2)
  sed -i "s/DB_USER_PLACEHOLDER/${DB_USER}/g" ".tmp/pgbackrest.conf"
  mv ".tmp/pgbackrest.conf" /srv/pgbackrest/conf/pgbackrest.conf
  chmod 644 /srv/pgbackrest/conf/pgbackrest.conf
fi

# Backup schedule: the script reads its Healthchecks ping URLs from file secrets.
# The managed crontab block is replaced as a whole; lines of the old hand-written
# schedule (pgbackrest called straight from cron) are dropped so no backup runs twice.
mkdir -p bin
mv "${DEPLOY_DIR}/.tmp/backup.sh" bin/pgbackrest-backup.sh
chmod 755 bin/pgbackrest-backup.sh
for type in full diff; do
  mv "${DEPLOY_DIR}/.tmp/healthchecks-backup-${type}-url" "config/secrets/healthchecks-backup-${type}-url"
  chmod 400 "config/secrets/healthchecks-backup-${type}-url"
done
sed "s#DEPLOY_DIR_PLACEHOLDER#${DEPLOY_DIR}#g" "${DEPLOY_DIR}/.tmp/backup.crontab" > "${DEPLOY_DIR}/.tmp/backup.crontab.rendered"
{
  crontab -l 2>/dev/null | awk '
    /^# BEGIN workshop pgbackrest/ { skip = 1; next }
    /^# END workshop pgbackrest/ { skip = 0; next }
    skip { next }
    /workshop-db pgbackrest --stanza=workshop/ { next }
    /^# (Backup Full|Backup Diff|Expire) \(/ { next }
    { print }'
  cat "${DEPLOY_DIR}/.tmp/backup.crontab.rendered"
} | crontab -
if [ "$(crontab -l | grep -c 'pgbackrest-backup.sh')" != 3 ]; then
  echo "crontab does not hold the three managed pgbackrest entries" >&2
  exit 1
fi
echo "Backup schedule installed"
# First textfile for the edge node-exporter; later runs of the script refresh it.
bin/pgbackrest-backup.sh metrics || echo "Backup metrics not written yet; the next backup run writes them" >&2

# Build PostgreSQL image locally if it doesn't exist
PG_IMAGE="workshop/postgres16-pgbackrest:16.16-pgbackrest-2.60.0"
if ! docker image inspect "${PG_IMAGE}" >/dev/null 2>&1; then
  echo "PostgreSQL image ${PG_IMAGE} not found, building from Dockerfile.pgbackrest..."
  docker build -f "${DEPLOY_DIR}/Dockerfile.pgbackrest" -t "${PG_IMAGE}" "${DEPLOY_DIR}"
  echo "PostgreSQL image built: ${PG_IMAGE}"
else
  echo "PostgreSQL image ${PG_IMAGE} already exists, skipping build"
fi

# Pull by digest; the local compose tag is set only after the Flyway gate
docker --config "${DEPLOY_DIR}/.tmp/docker" pull "${IMAGE_REF}"
# Tag at once: pulled by digest the image has no tag, so any image prune on the host
# (another stack's cleanup, for one) would delete it before the gate below runs
CANDIDATE="${LOCAL_IMAGE_NAME}:candidate"
docker tag "${IMAGE_REF}" "${CANDIDATE}"
EXPECTED_IMAGE_ID=$(docker image inspect --format '{{.Id}}' "${CANDIDATE}")

# Backup the image the running API container uses, not the tag: :latest may have
# moved since. rollback.sh restores :backup only when this run swaps the API.
# The backup tag and the compose file that runs it are one pair: set_backup moves both,
# so rollback never pairs the backup image with a compose file that needs the agent.
BACKUP_SNAPSHOT="${COMPOSE_FILE}.backup"
set_backup() {
  # Stage the snapshot before the tag moves: if the copy fails, the old pair stays.
  if [ -f "${COMPOSE_FILE}" ]; then
    cp -p "${COMPOSE_FILE}" "${BACKUP_SNAPSHOT}.tmp"
  else
    rm -f "${BACKUP_SNAPSHOT}.tmp"
  fi
  docker tag "$1" "${LOCAL_IMAGE_NAME}:backup"
  if [ -f "${BACKUP_SNAPSHOT}.tmp" ]; then
    mv "${BACKUP_SNAPSHOT}.tmp" "${BACKUP_SNAPSHOT}"
  else
    # First deploy: no compose file to pair, so a stale snapshot must not survive
    rm -f "${BACKUP_SNAPSHOT}"
  fi
}
PREV_ID=$(docker inspect --format '{{.Image}}' workshop-api 2>/dev/null || true)
# Redeploying the running image (e.g. a re-run) keeps the existing backup and its snapshot
if [ -n "${PREV_ID}" ] && [ "${PREV_ID}" = "${EXPECTED_IMAGE_ID}" ]; then
  echo "workshop-api already runs ${IMAGE_REF}, keeping the existing backup"
elif [ -n "${PREV_ID}" ]; then
  set_backup "${PREV_ID}"
  echo "Backup created from workshop-api: ${LOCAL_IMAGE_NAME}:backup (paired with ${BACKUP_SNAPSHOT})"
elif docker image inspect "${LOCAL_IMAGE_NAME}:latest" >/dev/null 2>&1; then
  set_backup "${LOCAL_IMAGE_NAME}:latest"
  echo "Backup created: ${LOCAL_IMAGE_NAME}:backup (paired with ${BACKUP_SNAPSHOT})"
else
  echo "No previous image found, skipping backup"
fi

# Flyway gate: the migrations in the NEW image must match the database history
# before the API is swapped. A rollback restores the image only, never the schema.
if ! JAR_LISTING=$(docker run --rm --network none --entrypoint unzip "${CANDIDATE}" -l /app/app.jar); then
  echo "Could not list migrations in ${IMAGE_REF}" >&2
  exit 1
fi
# Migration versions have no leading zeros here (V1..Vn), so sort -V orders them.
IMAGE_VERSIONS=$(printf '%s\n' "${JAR_LISTING}" \
  | grep -o 'BOOT-INF/classes/db/migration/postgresql/V[0-9][0-9_.]*__' \
  | sed -e 's#.*/V##' -e 's#__$##' -e 's/_/./g' | sort -uV || true)
if [ -z "${IMAGE_VERSIONS}" ]; then
  echo "No Flyway migrations found in ${IMAGE_REF}" >&2
  exit 1
fi

db_query() {
  docker exec workshop-db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "$1"' sh "$1"
}
if docker container inspect workshop-db >/dev/null 2>&1; then
  DB_RUNNING=$(docker inspect --format '{{.State.Running}}' workshop-db)
else
  DB_RUNNING=missing
fi
case "${DB_RUNNING}" in
  true) HAS_HISTORY=$(db_query "SELECT to_regclass('public.flyway_schema_history') IS NOT NULL") ;;
  missing) echo "workshop-db not found: first deploy, no Flyway history"; HAS_HISTORY=f ;;
  *) echo "workshop-db is not running; cannot verify Flyway history" >&2; exit 1 ;;
esac

APPLIED_VERSIONS=""
if [ "${HAS_HISTORY}" = "t" ]; then
  HISTORY=$(db_query "SELECT success, version FROM public.flyway_schema_history")
  FAILED=$(printf '%s\n' "${HISTORY}" | grep '^f|' || true)
  if [ -n "${FAILED}" ]; then
    echo "Failed migrations in flyway_schema_history (success = false):" >&2
    echo "${FAILED}" >&2
    exit 1
  fi
  APPLIED_VERSIONS=$(printf '%s\n' "${HISTORY}" | grep '^t|.' | cut -d'|' -f2 || true)
else
  echo "No flyway_schema_history table yet"
fi

declare -A IN_IMAGE=() APPLIED=()
for v in ${IMAGE_VERSIONS}; do IN_IMAGE[$v]=1; done
for v in ${APPLIED_VERSIONS}; do APPLIED[$v]=1; done

# Applied in the database but absent from the image: downgrade or removed migration.
AHEAD=""
for v in ${APPLIED_VERSIONS}; do
  if [ -z "${IN_IMAGE[$v]:-}" ]; then AHEAD="${AHEAD} ${v}"; fi
done
if [ -n "${AHEAD}" ]; then
  echo "Applied migrations missing from ${IMAGE_REF}:${AHEAD}" >&2
  exit 1
fi

PENDING=""
for v in ${IMAGE_VERSIONS}; do
  if [ -z "${APPLIED[$v]:-}" ]; then PENDING="${PENDING} ${v}"; fi
done
# Pending migrations change the schema, and a rollback reverts the image only: they
# need an explicit approval (allow_migrations=true, a workflow_dispatch input) and a
# recent pgBackRest backup to restore from. A tag push has no inputs, so it blocks.
if [ -n "${PENDING}" ]; then
  echo "Pending migrations (in image, not applied):${PENDING}"
  echo "WARNING: rolling back the image does NOT revert schema changes"
  if [ "${ALLOW_MIGRATIONS}" != "true" ]; then
    echo "Pending migrations need explicit approval; nothing was swapped." >&2
    echo "Re-run via workflow_dispatch: gh workflow run deploy-api-prod.yml --ref ${IMAGE_TAG:-vX.Y.Z} -f allow_migrations=true" >&2
    exit 1
  fi
  if [ "${DB_RUNNING}" = "missing" ]; then
    echo "allow_migrations=true; no database yet, so no backup to require"
  else
    # Stop time of the latest backup without error, of any type (full, diff or incr).
    if ! LAST_BACKUP=$(docker exec -u postgres workshop-db pgbackrest --stanza=workshop --output=json info \
      | jq -er '[.[0].backup[] | select(.error | not) | .timestamp.stop] | max // empty'); then
      echo "Could not read the latest pgBackRest backup; refusing to apply migrations" >&2
      exit 1
    fi
    BACKUP_AGE=$(( $(date +%s) - LAST_BACKUP ))
    if [ "${BACKUP_AGE}" -ge "${MAX_BACKUP_AGE_SECONDS}" ]; then
      echo "Latest pgBackRest backup is $(( BACKUP_AGE / 3600 ))h old (limit $(( MAX_BACKUP_AGE_SECONDS / 3600 ))h); run a backup before applying migrations" >&2
      exit 1
    fi
    # Point-in-time restore depends on WAL archiving: pgbackrest check forces a WAL
    # switch and waits for that segment to reach the repository.
    if ! docker exec -u postgres workshop-db pgbackrest --stanza=workshop check; then
      echo "pgBackRest WAL archiving check failed; refusing to apply migrations" >&2
      exit 1
    fi
    echo "allow_migrations=true; latest pgBackRest backup is $(( BACKUP_AGE / 3600 ))h old and WAL archiving works"
  fi
else
  echo "No pending migrations"
fi

# Retag after the Flyway gate, so a failed gate never moves :latest
docker tag "${CANDIDATE}" "${LOCAL_IMAGE_NAME}:latest"

# Mark that this run swapped the API: rollback.sh reverts only when the marker holds this run id
printf '%s\n' "${DEPLOY_RUN_ID}" > .api-swapped

# Swap in the staged compose file (rollback.sh restores the snapshot)
if [ -f "${COMPOSE_FILE}" ]; then
  cp -p "${COMPOSE_FILE}" "${COMPOSE_FILE}.previous"
fi
mv "${DEPLOY_DIR}/.tmp/${COMPOSE_FILE}" "${COMPOSE_FILE}"

# Restart the services. waha entra junto com a API: o primeiro deploy deste Compose
# precisa subi-lo, e a cada deploy ele confirma o hash da chave. O pareamento do
# WhatsApp fica no volume waha_sessions, então recriar o container não pede QR.
# O hash também fica no .env (600): um `docker compose up` posterior (manual ou do
# rollback) interpola o mesmo valor em vez de subir o WAHA com chave vazia.
# production.yml usa ${WAHA_API_KEY_HASH:-}, então um .env antigo sem a linha segue válido.
WAHA_API_KEY_HASH="sha512:$(sha512sum config/secrets/waha_api_key | cut -d' ' -f1)"
sed -i '/^WAHA_API_KEY_HASH=/d' .env
printf 'WAHA_API_KEY_HASH=%s\n' "${WAHA_API_KEY_HASH}" >> .env
chmod 600 .env
WAHA_API_KEY_HASH="${WAHA_API_KEY_HASH}" \
  docker compose -f "${COMPOSE_FILE}" up -d --remove-orphans workshop_spring_app waha

# A recreated workshop-db loses the runtime-only workshop-db-metrics network that
# the edge deploy attaches (postgres-exporter); reattach it when the network exists.
# Runs before the image check below, which can exit, so a failed deploy still reattaches.
if docker network inspect workshop-db-metrics >/dev/null 2>&1 && \
  [ -z "$(docker inspect --format '{{if index .NetworkSettings.Networks "workshop-db-metrics"}}yes{{end}}' workshop-db)" ]; then
  docker network connect workshop-db-metrics workshop-db || echo "WARNING: could not reattach workshop-db to workshop-db-metrics"
fi

RUNNING_IMAGE_ID=$(docker inspect --format '{{.Image}}' workshop-api)
if [ "${RUNNING_IMAGE_ID}" != "${EXPECTED_IMAGE_ID}" ]; then
  echo "workshop-api runs ${RUNNING_IMAGE_ID}, expected ${EXPECTED_IMAGE_ID} (${IMAGE_REF})" >&2
  exit 1
fi
echo "workshop-api runs ${IMAGE_REF}"
docker compose -f "${COMPOSE_FILE}" ps

# Health check: same 150s budget, polled every 2s to match start_interval.
ATTEMPTS=75
SLEEP=2
for i in $(seq 1 $ATTEMPTS); do
  STATUS=$(docker inspect --format='{{json .State.Health.Status}}' workshop-api 2>/dev/null | tr -d '"')
  echo "[$i/$ATTEMPTS] workshop-api health: ${STATUS:-unknown}"
  if [ "$STATUS" = "healthy" ]; then
    echo "API is healthy"
    exit 0
  fi
  sleep $SLEEP
done
echo "API did not become healthy"
docker logs --tail=200 workshop-api || true
exit 1
