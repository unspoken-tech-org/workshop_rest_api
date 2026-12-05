#!/usr/bin/env bash
set -euo pipefail

# Static guardrails for .github/ workflows and actions in workshop_rest_api.
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

python3 - "$REPO_ROOT" <<'PY'
import glob, os, re, sys

root = sys.argv[1]
errors = []

wf_files = sorted(glob.glob(os.path.join(root, ".github/workflows/*.yml")))
act_files = sorted(glob.glob(os.path.join(root, ".github/actions/**/action.yml"), recursive=True))
all_yaml = wf_files + act_files

uses_re = re.compile(r"^\s*-?\s*uses:\s*([^\s#]+)(?:\s*(#.*))?$")
sha_re = re.compile(r"^([^@]+)@([0-9a-f]{40})$")

# Track action -> set of (sha, file:line)
seen_actions: dict[str, dict[str, list[str]]] = {}

for yf in all_yaml:
    rel = os.path.relpath(yf, root)
    text = open(yf, encoding="utf-8").read()
    for idx, line in enumerate(text.splitlines(), 1):
        m = uses_re.match(line)
        if not m:
            continue
        ref, comment = m.group(1), (m.group(2) or "").strip()
        if ref.startswith("./") or ref.startswith("docker://"):
            continue
        sm = sha_re.match(ref)
        if not sm:
            errors.append(f"{rel}:{idx}: action '{ref}' must be pinned by full 40-char commit SHA")
            continue
        if not comment:
            errors.append(f"{rel}:{idx}: pinned action '{ref}' must include a trailing version comment")
        action_name, sha = sm.group(1), sm.group(2)
        seen_actions.setdefault(action_name, {}).setdefault(sha, []).append(f"{rel}:{idx}")

for action_name, sha_map in sorted(seen_actions.items()):
    if len(sha_map) > 1:
        details = ", ".join(f"{sha[:10]} ({locs[0]})" for sha, locs in sha_map.items())
        errors.append(f"action '{action_name}' pinned to multiple SHAs: {details}")

for wf in wf_files:
    rel = os.path.relpath(wf, root)
    base = os.path.basename(wf)
    text = open(wf, encoding="utf-8").read()

    if not re.search(r"^permissions:", text, flags=re.M):
        errors.append(f"{rel}: missing top-level 'permissions:'")

    if base.startswith("deploy-"):
        if not re.match(r"^deploy-[a-z0-9-]+-(qa|prod)\.yml$", base):
            errors.append(f"{rel}: deploy workflow must follow deploy-{{service}}-{{qa|prod}}.yml")
        if base != "deploy-observability-prod.yml":
            if not re.search(r"^concurrency:", text, flags=re.M):
                errors.append(f"{rel}: deploy workflow missing top-level 'concurrency:'")

    # If workflow has a 'confirm:' input under workflow_dispatch, its default must be CANCEL
    cm = re.search(r"(?ms)^\s+confirm:\n((?:\s{6,}.*\n)*)", text)
    if cm:
        block = cm.group(1)
        if not re.search(r"default:\s*['\"]?CANCEL['\"]?", block):
            errors.append(f"{rel}: 'confirm' input must default to CANCEL")

# Cross-file security and archived-pieces checks
archived_ref_re = re.compile(r"\.github/(?:actions|scripts)/observability/")
echo_secret_re = re.compile(r"\b(?:echo|printf)\b[^\n]*\$\{\{\s*secrets\.")
priv_key_re = re.compile(r"BEGIN [A-Z ]*PRIVATE KEY")

for yf in all_yaml:
    rel = os.path.relpath(yf, root)
    base = os.path.basename(yf)
    text = open(yf, encoding="utf-8").read()
    is_archived = base == "deploy-observability-prod.yml" or rel.startswith(".github/actions/observability/")

    for idx, line in enumerate(text.splitlines(), 1):
        if not is_archived and archived_ref_re.search(line):
            errors.append(f"{rel}:{idx}: references archived observability path; use observability-control-plane or observability-edge")
        if echo_secret_re.search(line):
            errors.append(f"{rel}:{idx}: never echo/printf secrets directly in workflow logs")
        if priv_key_re.search(line):
            errors.append(f"{rel}:{idx}: private SSH/TLS keys are forbidden in workflows")

if errors:
    for e in errors:
        print(f"FAIL: {e}")
    sys.exit(1)

print(f"check-workflows.sh PASSED ({len(wf_files)} workflows, {len(act_files)} actions)")
PY
