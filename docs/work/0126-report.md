# 0126 report: faster CI (frontend in parallel, no repeat run after the merge)

Status: DONE (round 2). Branch `feature/0126-faster-ci`, from `next` (`7fa69f9`). Queue B.

## What changed (`.github/workflows/ci.yml`, checked on the current head first)
1. **Frontend in four parallel legs** (a matrix, `fail-fast: false`, same runner, same caches):
   - `auth, vocabulary, ui-framework, oidc-signin` (with `npm run build`, Chromium);
   - `tablet` (WebKit);
   - `a11y 1 of 2` and `a11y 2 of 2` (Playwright `--shard=1/2`, `2/2`, Chromium). a11y alone took 22 min.
   Together they run exactly what `npm run test:standalone` runs, which stays as it is for local runs. Each leg installs only its browser; the browser cache key names it.
2. **`ci-passed` unchanged in name.** It still needs `frontend`, which a matrix job passes only when every leg passed.
3. **No repeat run after a merge:** the integration branch is no longer in the `push` trigger (its pull-request run already checked the same merge). `pull_request` for it stays; `main` is unchanged; `workflow_dispatch` (0123) stays.
4. `docs/install/ci.md` describes the legs and the trigger.

## Times
| Job | Before (#69's run 46194944934) | After (dispatch run 46198894176) |
|---|---|---|
| frontend | 37 min (one job: oidc-signin 8.6, tablet 5.6, a11y 22.3) | 4 legs: 9 min 21 s; 6 min 58 s; 11 min 48 s; 11 min 8 s |
| backend | 17 min | 15 min 41 s |
| build-script | 1 min | 1 min 51 s |
| product-names | 0 min | 7 s |
| **whole run** | **38 min** | **15 min** |

**The backend job is now the longest** (about 16 min, `mvn -B verify` with the PostgreSQL tests). Not changed in this task, as written.

## Proof
- Dispatch run 46198894176 on `feature/0126-faster-ci`: **green**, every leg and `ci-passed`. The legs ran the same tests as the single job: auth 10, vocabulary 259, ui-framework 19, oidc-signin 236; tablet 110; a11y 208 + 208 = 416.
- A pull request into the integration branch still produces `ci-passed`: the round-2 pull request is that check (round rule: its CI is the round's only CI).

## Rules
Small change (rule 9). No product change, so no TO-TEST entry; one line in "For the owner". No other product's name or behaviour in code.
