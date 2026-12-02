# Releases and tags: API

Política geral de branches, PRs e deploys: `../workshop-coord/GIT_AND_DEPLOY.md`.

Never create, move or delete a tag unless the user asks. Workflows: `.github/workflows/deploy-api-qa.yml` and `.github/workflows/deploy-api-prod.yml`.

- **QA:** `workflow_dispatch` em `deploy-api-qa.yml` apontando para `feature/<module-slug>` (sem obrigar tag `-rc`).
- **Produção:** tag `vX.Y.Z` em commit já na `main` (ou `release/*`) com `ci.yml` verde → `deploy-api-prod.yml` → aprovação no Environment `production`.
- **Semver:** minor = feature, patch = fix, major = breaking change (contrato incompatível).
- **Migrations (Flyway):** forward-only. Sempre avisar explicitamente no PR e no release; em produção exige `allow_migrations=true` (e backup `pgBackRest < 48h`).
- **Ordem:** a API sempre sobe antes do Front, mantendo contrato aditivo compatível com o Front 1 versão atrás (ou usando *expand/contract*).
- `git tag -a vX.Y.Z -m "vX.Y.Z" <sha> && git push origin vX.Y.Z`.
