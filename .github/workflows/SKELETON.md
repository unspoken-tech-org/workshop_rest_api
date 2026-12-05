# Skeleton Technique for `workflow_dispatch`

GitHub only registers a `workflow_dispatch` workflow when its file exists on the default branch (`main`). Without it, the UI does not list the workflow and `gh workflow run` fails with `could not find any workflows named ...`.

When dispatched with `--ref <branch>`, GitHub runs the version of the file **from that ref**, not from `main`. The copy on `main` only registers the trigger.

## Procedure

1. Open a small PR to `main` with a skeleton that has:
   - the **same file name** as the real workflow;
   - the **same `name:`** and **`on.workflow_dispatch.inputs`**, so the dispatch form matches;
   - one no-op job that fails with a clear message, so a run from `main` never looks like a successful deploy;
   - `permissions: contents: read` and no secrets.
2. Keep the real implementation on the feature branch.
3. Dispatch from the feature branch:
   ```bash
   gh workflow run <workflow>.yml --ref <feature-branch> -f confirm=DEPLOY
   ```
4. When the feature branch merges, its version replaces the skeleton. On merge conflict, keep the feature-branch side.

## Limits

- Does not work for workflows gated to `main` (`github.ref == 'refs/heads/main'` or an Environment allowing only `main`). Merge those workflows instead.
- Repository-level secrets are accessible to any dispatched branch by someone with write access. Prefer Environments with required reviewers for deploys or credentials.
- Do not keep skeletons indefinitely; track the feature PR replacing each one.
