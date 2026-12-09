# AGENTS.md — Backend API (`workshop_rest_api`)

Only what the code, `CONVENTIONS.md`, and ArchUnit (`./gradlew check`) do not tell you.

## Essential Commands

- Format + unit/architecture checks: `./gradlew spotlessApply && ./gradlew check`
- All API tests (unit + integration): `./gradlew :apps:api:test :apps:api:integrationTests`
- Lint the OpenAPI contract (after adding or changing a route or DTO; CI blocks on it): `bash scripts/lint-openapi.sh`
- Validate `.github/` workflows: `bash scripts/check-workflows.sh`
- Local DB up / down+wipe: `docker compose --project-directory . -p workshop_rest_api -f apps/api/compose/local.yml up -d` / `down --volumes`
- Local observability stack: `docker compose --project-directory . -p workshop-observability-local -f platform/observability/local/compose.yml --profile api up -d --build --wait`

## Critical Rules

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
