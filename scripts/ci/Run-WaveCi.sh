#!/usr/bin/env bash
# Task 0123 (Run-WaveCi.ps1 for Windows): one full CI run on a branch (default: the wave branch `next`), waited for, with the result.
# Starts .github/workflows/ci.yml (workflow_dispatch), waits, prints `ci-passed`, the failed jobs and the failed tests
# in their logs. Needs `gh` signed in and `jq`. Changes nothing. Exit 0 when ci-passed succeeded, 1 otherwise.
# Steps around it: docs/process/WAVE-MERGE.md.
set -euo pipefail
ref="${1:-next}"

head=$(gh api "repos/{owner}/{repo}/commits/$ref" --jq '.sha')
echo "CI on $ref at $head"
started=$(date -u -d '-5 seconds' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u +%Y-%m-%dT%H:%M:%SZ)
gh workflow run ci.yml --ref "$ref" >/dev/null

run_id=""
for _ in $(seq 1 30); do
  sleep 5
  run_id=$(gh run list --workflow ci.yml --branch "$ref" --event workflow_dispatch --limit 5 \
    --json databaseId,headSha,createdAt \
    --jq "[.[] | select(.headSha == \"$head\" and .createdAt >= \"$started\")][0].databaseId // empty")
  [ -n "$run_id" ] && break
done
[ -n "$run_id" ] || { echo "The CI run on $ref did not appear within 150 seconds." >&2; exit 1; }
echo "Run $run_id started; waiting (about 30 minutes)."

until [ "$(gh run view "$run_id" --json status --jq .status)" = "completed" ]; do sleep 60; done

result=$(gh run view "$run_id" --json jobs --jq '[.jobs[] | select(.name == "ci-passed")][0].conclusion // "missing"')
echo "ci-passed: $result (run $run_id, $ref at $head)"
gh run view "$run_id" --json jobs \
  --jq '.jobs[] | select(.name != "ci-passed" and .conclusion != null and .conclusion != "success" and .conclusion != "skipped") | "\(.databaseId) \(.name) \(.conclusion)"' |
while read -r job name conclusion; do
  echo "Failed job: $name ($conclusion)"
  gh run view "$run_id" --job "$job" --log 2>/dev/null | grep -E '<<< (FAILURE|ERROR)!|✘|##\[error\]' | head -20 |
    awk -F'\t' '{print "  " $NF}' || true
done
[ "$result" = "success" ]
