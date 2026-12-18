# AGENTS.md — Backend API (`workshop_rest_api`)

Only what the code, `CONVENTIONS.md`, and ArchUnit (`./gradlew check`) do not tell you.

## Essential Commands

- Focused local check (spotless, unit + `*ArchitectureTest`, auto OpenAPI lint `--no-export`; pass `--it "*TargetIT"` for SQL/Flyway or `--all` for full suite): `bash scripts/check-local.sh ["*TargetTest*"]`
- Lint the OpenAPI contract manually (CI enforces `.spectral.yaml` — plural first segment, kebab-case, no verbs): `bash scripts/lint-openapi.sh [--no-export]`
- Validate `.github/` workflows: `bash scripts/check-workflows.sh`
- Local DB up / down+wipe: `docker compose --project-directory . -p workshop_rest_api -f apps/api/compose/local.yml up -d` / `down --volumes`
- Local observability stack: `docker compose --project-directory . -p workshop-observability-local -f platform/observability/local/compose.yml --profile api up -d --build --wait`

## Critical Rules

- **API → Frontend compatibility:** API always deploys first — keep contracts additive and compatible with Frontend `n-1` (or ship an explicit *expand/contract* PR first). Any changed route, field, or error code must be listed under `## Impacted E2E` in the PR.
- **Flyway migrations:** Forward-only once published to PRD (never modify a published version; see [workshop-coord/GIT_AND_DEPLOY.md](../workshop-coord/GIT_AND_DEPLOY.md) §4 for unpublished Module migrations).
- **Auth & keys:** Keys in `apps/api/src/main/resources/keys/` are dev/test only. Token/auth flows are sensitive to API key status and device IDs. Respect profile isolation (`test`, `qa`, `prod`).
- **Git & Human Gates:** Follow [workshop-coord/GIT_AND_DEPLOY.md](../workshop-coord/GIT_AND_DEPLOY.md) (creating a tag deploys).

## Read On Demand

| Before you... | Read |
| :--- | :--- |
| write or review code, JDBC queries, exceptions, or tests | [CONVENTIONS.md](CONVENTIONS.md) |
| edit CI/CD workflows, actions, or deploy scripts | [.github/workflows/AGENTS.md](.github/workflows/AGENTS.md) |
| create a branch, open/merge a PR, or deploy | [workshop-coord/GIT_AND_DEPLOY.md](../workshop-coord/GIT_AND_DEPLOY.md) |
| commit | [workshop-coord/templates/commits.md](../workshop-coord/templates/commits.md) |
| create an API tag or release | [instructions/git/releases.md](instructions/git/releases.md) |
