#!/bin/bash
set -Eeuo pipefail
cd "${DEPLOY_DIR:-/home/workshop/deploy/gateway_stack}"

LOCAL_IMAGE_NAME="${LOCAL_IMAGE_NAME:-workshop/caddy-gateway}"
COMPOSE_FILE="${COMPOSE_FILE:-docker-compose-gateway.yml}"
OVERRIDE_FILE="${COMPOSE_FILE%.yml}.override.yml"

if ! docker image inspect "${LOCAL_IMAGE_NAME}:backup" >/dev/null 2>&1; then
  echo "No backup image found"
  exit 1
fi

docker tag "${LOCAL_IMAGE_NAME}:backup" "${LOCAL_IMAGE_NAME}:latest"

# Restore previous compose, .env and Caddyfile (snapshotted by the workflow snapshot step)
if [ -f "${COMPOSE_FILE}.previous" ]; then
  echo "Restoring previous compose file"
  mv "${COMPOSE_FILE}.previous" "${COMPOSE_FILE}"
fi
if [ -f ".env.previous" ]; then
  echo "Restoring previous .env"
  mv ".env.previous" ".env"
  chmod 600 .env
fi
if [ -f "infra/caddy/Caddyfile-gateway.previous" ]; then
  echo "Restoring previous Caddyfile"
  mv "infra/caddy/Caddyfile-gateway.previous" "infra/caddy/Caddyfile-gateway"
fi

# The override names the image by registry tag, and a redeploy of the same tag moves it
# to the new image. Without the override, compose runs :latest, now the backup image.
# .previous: snapshot written by older versions of deploy.sh.
rm -f "${OVERRIDE_FILE}" "${OVERRIDE_FILE}.previous"

# The deploy failed before touching the container (marker written by deploy.sh): it still
# runs the previous image, so restoring the files and the tag is enough.
if [ ! -f .container-replaced ]; then
  echo "Gateway container was not replaced, keeping it running"
  exit 0
fi

docker compose -f "${COMPOSE_FILE}" up -d --force-recreate caddy-gateway
echo "Rollback executed (alias :latest)"

# Health check pos-rollback (parity with deploy.sh)
ATTEMPTS=30
SLEEP=5
for i in $(seq 1 $ATTEMPTS); do
  STATUS=$(docker inspect --format='{{json .State.Health.Status}}' caddy-gateway 2>/dev/null | tr -d '"')
  echo "[$i/$ATTEMPTS] caddy-gateway health: ${STATUS:-unknown}"
  if [ "$STATUS" = "healthy" ]; then
    echo "Caddy is healthy after rollback"
    exit 0
  fi
  sleep $SLEEP
done

echo "Caddy did not become healthy after rollback"
docker logs --tail=200 caddy-gateway || true
exit 1
