# CI/CD Conventions (`workshop_rest_api/.github`)

Reference guide for workflows, composite actions, and remote deploy scripts.

## Naming & Layout

- **Workflows:** `deploy-{service}-{qa|prod}.yml` (checked by `scripts/check-workflows.sh`).
- **Composite actions:** `.github/actions/<group>/<action>/action.yml`.
- **Remote scripts:** `.github/scripts/<group>/{deploy,rollback,verify,cleanup,common}.sh`.
- **Stack isolation:** each stack has its own `concurrency` group, deploy directory, and Compose project.
- **Archived pieces:** `deploy-observability-prod.yml`, `actions/observability/`, and `scripts/observability/` refuse to run; extend `observability-control-plane` or `observability-edge` instead.

## Transport & Secrets

- **SSH over Tailscale:** use `tailscale/github-action` (`tags: tag:ci`) + Tailscale SSH. Never put private SSH keys in workflows; host keys come from `*_SSH_KNOWN_HOSTS` via `shared/setup-ssh-known-hosts`.
- **Secrets naming:** reuse existing prefixes: `PRD_*`/`PROD_*`, `QA_*`, `OBS_*` (Tailscale: `*_TS_OAUTH_CLIENT_ID`, `*_TS_OAUTH_SECRET`, `TS_TAILSCALE_IP`/`QA_TS_TAILSCALE_IP`; SSH: `*_SSH_USER`, `*_SSH_KNOWN_HOSTS`).
- **Observability secrets:** ship new observability secrets as files under `.secrets/` (never via CLI args or echoed in logs).

## PRD Dispatch & Releases

- Pass `--ref <tag>` when dispatching PRD (e.g., `gh workflow run deploy-api-prod.yml --ref v1.2.0 -f allow_migrations=true`).
- PRD workflows take no `ref` input; QA `ref` input is optional.
- Tag deploys run `.github/actions/shared/github-release` (pre-release for `-rc.N`).

## Workflow Environments

- `production`: `deploy-api-prod.yml` (final `vX.Y.Z` tags on `main`/`release/*`), `deploy-gateway-prod.yml` (tags `v*.*.*`, `release/*`).
- `qa` (no reviewer): `deploy-api-qa.yml` (tags `vX.Y.Z-rc.N` or dispatch).
- `qa-observability` / `production-observability` / `observability-terraform-apply`: `main` only (`deploy-observability-*`, `terraform-*`).
- No Environment: `ci.yml`, `deploy-gateway-qa.yml`, `restore-test.yml`, `trivy-db-cache.yml`.
