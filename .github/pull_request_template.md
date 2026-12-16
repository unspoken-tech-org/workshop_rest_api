## Work Item

WORKS-xx

## Summary

<!-- What changed and why, in 1–3 lines. -->

## How to Test

<!-- Commands (`./gradlew check`, endpoints, migrations) and manual steps. -->

## Impacted E2E (required)

<!--
`workshop-e2e-stack` flows affected by removed/changed endpoints, payload fields, error codes,
or seed data, or `none` with justification. Do not fix E2E flows in this PR: affected
flows belong in the Module's E2E task.
For changed endpoints/fields (when not covered by `e2e-impactado.sh`):
  grep -rn "<endpoint or field>" ../workshop-e2e-stack/flows/
-->

- Affected flows: <!-- e.g. `f30_example.yaml` (`GET /api/...`, response field `x`) | none — reason -->
- Module E2E task: <!-- link WORKS-xx -->
