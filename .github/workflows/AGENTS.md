# AGENTS.md — CI/CD (`workshop_rest_api/.github`)

Applies to `.github/` (workflows, composite actions, scripts). Root [AGENTS.md](../../AGENTS.md) still applies.

## Essential Commands

- Validate SHA pinning, version parity, naming, `permissions`, `concurrency`, `confirm` defaults, archived paths, and secret leaks: `bash scripts/check-workflows.sh`

## Critical Rules

- **Pinning & guards:** Pin third-party actions by full 40-char SHA + version comment and upgrade together; keep top-level `permissions: contents: read`; enforce `concurrency` per stack and `confirm` default `CANCEL` on manual deploys (checked by `scripts/check-workflows.sh`).
- **Approval & refs:** Never relax a ref guard or GitHub Environment policy to make a run pass.
- **Public logs & transport:** Never print secrets, Terraform plans, or `.env` values, and never pass secrets on the CLI. SSH uses Tailscale only (no private SSH keys).
- **PRD dispatch:** Always pass `--ref <tag>` (PRD workflows take no `ref` input).

## Read On Demand

| Before you... | Read |
| :--- | :--- |
| check naming, Environments, secrets prefixes, or archived paths | [CONVENTIONS.md](./CONVENTIONS.md) |
| test a new `workflow_dispatch` from a feature branch | [SKELETON.md](./SKELETON.md) |
| coordinate releases or deploys across repos | [workshop-coord/GIT_AND_DEPLOY.md](../../../workshop-coord/GIT_AND_DEPLOY.md) |
