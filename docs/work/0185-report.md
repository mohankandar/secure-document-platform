# Report 0185: react-router 7, and expiry dates on accepted advisories

Date: 2026-12-03
Branch: `feature/0185-react-router-7`, from `next` `059b70e3`.
Outcome: **DONE.** It goes into `next` under the slot; the slot line gives the pre-merge test.

## Plan check
The plan check is in QUEUE-A at 13:23. In short:
- `react-router-dom` 6.30.6 is used in library mode only, in 23 files (21 of them in `src/studio`).
- There is one `BrowserRouter`, there are no data APIs, and every path is absolute, including the one splat route.
- Two react-router advisories were in `.trivyignore`, and two older moderate ones were below the gate.
- CI's npm audit gate ignored expiry dates.

## Change
- **`react-router-dom` 6.30.6 → 7.18.7**, pinned exactly; it brings `react-router` 7.18.7.
  - 7.18.7 is the current 7.x; the advisories were fixed in 7.18.3.
  - `@remix-run/router` is gone, because it is part of `react-router` 7.
  - New small dependencies: `cookie` 1.1.1 and `set-cookie-parser` 2.7.3.
  - **No import changed and no screen changed:** `react-router-dom` 7 re-exports `react-router`. The frozen Case File screens are untouched.
  - The future flags did not need turning on first: no relative splat paths and no data APIs are used. `startTransition` is covered by the browser suites.
- **`.trivyignore`:** no accepted entries. Its header states the rule: every accepted line is `<ID> exp:YYYY-MM-DD`, 90 days by default, and lists both the CVE ID and the GHSA ID.
- **`ci.yml`, `security-scans`:**
  - the npm audit gate leaves out a GHSA ID only while its line is in date;
  - the job fails when an accepted line has no `exp:` date.
  - Trivy's own `--ignorefile` already honours `exp:`.
- **`SECURITY-DEPS.md`:** the new versions, the four closed advisories, "no accepted advisory today", and the expiry rule with a table (reason, who, when, expires).
- **`Test-Security-Deps.ps1`:** `npm ls` no longer names `@remix-run/router`.
- **Maps:**
  - 14: the gate's expiry rule.
  - 15: item 7, "lock file without integrity for the router packages", is fixed: every package in the lock file now has `integrity`.

## Proof
- `npm audit` and `npm audit --omit=dev`: 0 vulnerabilities.
- **npm audit gate**, the text from `ci.yml`, run with jq 1.7.1 (the runner's version) in a throwaway container:

| `.trivyignore` | High/Critical counted |
|---|---|
| none accepted (2 advisories in the made-up audit) | 2 |
| both accepted, in date | 0 |
| one expired | 1 |
| one commented out | 1 |
| one without a date | 1 (and the undated-line check counts 1, so the job fails) |
| this branch's real `npm audit --json`, new `.trivyignore` | 0 |

- **Trivy 0.76.2** (the CI's version, throwaway container; its cache volume removed), on the lock file, High and Critical:

| Lock file | Accepted | Counted |
|---|---|---|
| new | none | 0 |
| old, react-router 6.30.6 | `CVE-2026-139998`, expired | 1 |
| old, react-router 6.30.6 | `CVE-2026-139998`, in date | 0 |

- `ci.yml` parses (PyYAML, throwaway container). check-refs: 0 broken.
- Frontend:
  - type check and `vite build` pass;
  - `test:auth` 10, `test:vocabulary` 294, `test:ui-framework` 8: 0 failed;
  - `test:oidc-signin` 240, `test:tablet` 110 (WebKit, iPad), `test:a11y` 456: 0 failed.
- **Pre-merge**, on the branch with `next` `c9b1c791` merged in (no conflict), under the slot: `npm ci`, the build, and `npm run test:standalone`:
  - auth 10, vocabulary 294, ui-framework 8, oidc-signin 240, tablet 110, a11y 456: **0 failed**;
  - npm audit: 0 vulnerabilities;
  - no backend change, so no backend build.

No other product's name or behaviour in code.
