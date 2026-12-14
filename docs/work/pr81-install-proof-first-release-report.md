# PR #81 follow-up: install proof with no previous build (first release)

Branch `fix/install-proof-first-release`, from next `1d773f7c`. Design chat 14 Dec 02:58, answer (a). CI config and the proof script only.

## Why

On PR #81 (next → main), the install proof's two "previous package" jobs failed (run 49229680728).

- For a pull request, the upgrade step (step 8) builds the PR's base as the previous build. The base here is main `1b694322`, from before the product had a package.
- That commit has no `dev-build` profile and no production licence folder. It needs `enterprise-identity-core 0.2.0`, which no repository serves to CI.
- So the proof could never pass on a PR into main, whatever the cache did.

## What changed

- **`install-proof.yml`: new job `previous-commit`.** It picks the previous build as before: the PR base, or the previous `v*` tag, or the parent commit.
  - It checks that the commit holds `test-tools/install-proof/install-proof.mjs` and `backend/licence-build/production/META-INF/platform/licence-build.properties`.
  - If it does: the `previous` jobs run as before, on that commit.
  - If not: **no previous build (first release)**. The `previous` jobs are skipped, and the job summary gives the reason. The proof runs and is told why (`LEXAVAULT_PROOF_NO_PREVIOUS`).
  - The `issue` job doesn't count those skipped jobs as a failure. A failed `previous-commit` job still counts.
- **`install-proof.mjs`:** with `LEXAVAULT_PROOF_NO_PREVIOUS` set and no previous package, step 8 shows **SKIPPED** in the summary with the reason. Without the variable, a missing previous package still fails step 8, so it is never skipped silently.
- Once a `v*` tag exists, a release upgrades from it (option (c)); nothing more to change.
- **Map:** `14-build-ci-tools.md` Flow 4 steps 4 to 6. The stale line references into the workflow and the proof script are corrected as well.

## Run

- The new job's check, run locally on both commits:
  - main `1b694322`: `build=false`, with the reason "commit 1b694322d9ec has no test-tools/install-proof/install-proof.mjs, backend/licence-build/production/META-INF/platform/licence-build.properties".
  - next `1d773f7c`: `build=true`.
- `node --check test-tools/install-proof/install-proof.mjs`: passes.
- `check-refs.py`: 0 broken. Product-name guard: clean.
- The whole workflow runs on GitHub. A manual run on this branch proves the normal path, where there is a previous build. PR #81's own install proof proves the first-release path once this is in next.

No schema change, no dependency. No other product's name or behaviour in code.

## Second commit: the runner's Microsoft package source

The branch's install proof (run 49241032465) stopped on Linux in the Tesseract step: `packages.microsoft.com ... 403 Forbidden`, "no longer signed", and apt-get exited 100. The a11y job had met the same thing on PR #81. As the design chat said at 00:58 (CI config only, if it recurred), every apt use now drops that source first: `ci.yml` OCR engine and Playwright `--with-deps`, `install-proof.yml` Tesseract (Linux). Nothing installed comes from it. Map 14 has a note on it. Proven by the branch's CI runs.
