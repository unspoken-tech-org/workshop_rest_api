# Releases and Tags: API

General branch, PR, and deploy policy: [workshop-coord/GIT_AND_DEPLOY.md](../../../workshop-coord/GIT_AND_DEPLOY.md).

Never create, move, or delete a tag unless the user explicitly asks. Workflows: `.github/workflows/deploy-api-qa.yml` and `.github/workflows/deploy-api-prod.yml`.

- **QA:** `workflow_dispatch` on `deploy-api-qa.yml` targeting `feature/<module-slug>` (or optional `vX.Y.Z-rc.N` tag).
- **Production:** final `vX.Y.Z` tag on a commit already on `main` (or `release/*`) with green `ci.yml` → `deploy-api-prod.yml` → approval in the `production` Environment.
- **Semver:** minor = feature, patch = fix, major = breaking change (incompatible contract).
- **Flyway migrations:** forward-only once published to PRD. Always call out migrations explicitly in the PR and release; PRD requires `allow_migrations=true` (and a `pgBackRest` backup `< 48h`).
- **Deploy order:** API always deploys before Front, keeping additive contracts compatible with Front 1 version behind (or using *expand/contract*).
- **Tag command:** `git tag -a vX.Y.Z -m "vX.Y.Z" <sha> && git push origin vX.Y.Z`.
