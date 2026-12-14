# Report: react-router 6.30.6 advisories accepted until round 8 (round 7c CI)

Date: 2026-12-02
Branch: `fix/7c-accept-react-router`, from `next` `7ae30bac` (worktree `lv-b-sec`). No task file: owner decision 2026-12-02 23:27 (QUEUE-B), after round PR #78's security scan went red (run 47029726829).
Outcome: **Done.** No dependency changed.

## Why
- The round PR's dependency scan found 1 High in the screens' lock file: GHSA-x8j4-g9rr-8j87 / CVE-2026-139998, in `react-router 6.30.6`.
- Also new: GHSA-7m2v-44vx-v55w / CVE-2026-139997, Moderate.
- Both were published 2026-12-01. The fix is react-router 7.18.3, a major upgrade.
- The owner accepted both for now: the matching runs in the browser, so a crafted link can only slow the user's own tab, with no server impact. The deadline is the react-router 7 upgrade in round 8.

## What changed
1. **`SECURITY-DEPS.md`:**
   - both advisories (ID, CVE, severity, what, fixed version), the reason, the deadline and how the gate accepts them;
   - the posture line, which now says 4 accepted React Router advisories;
   - the "CI dependency gate" section, which says how one list feeds both scans.
2. **`.trivyignore`:** both CVE IDs (Trivy names an advisory by its CVE) and both GHSA IDs, with the reason and the deadline.
3. **`.github/workflows/ci.yml`, security-scans, npm audit:**
   - **Before:** the gate read npm's package counts (`.metadata.vulnerabilities.high + .critical`), so it had no way to accept one advisory.
   - **Now:** it counts High and Critical advisories by their GHSA ID, and leaves out every GHSA ID listed in `.trivyignore`. That is the same list Trivy uses, so an advisory is accepted in one place.
   - The gate and its summary line are otherwise unchanged.
4. **The screens use none of the affected calls:** `src` calls no `redirect()`, `matchPath`, `matchRoutes` or `createBrowserRouter`.
5. **Map 14:** the security-scans entry and the shifted `ci.yml` line numbers. `check-refs`: 0 broken.

## Proof
- **npm audit gate, with jq 1.7.1 (the runner's version) in a throwaway container,** on this lock file's `npm audit --json`. The run text was taken from `ci.yml`.

  | | Accepted list | Old list |
  |---|---|---|
  | screens (`--omit=dev`) | 0 | 1 |
  | with the development tools | 0 | 1 |

- **Trivy 0.76.2 (the CI's version) in a throwaway container, on `frontend/securedoc-ui/package-lock.json`, High and Critical:**
  - with this `.trivyignore`: 0;
  - with the old one: 1 (CVE-2026-139998, react-router 6.30.6, HIGH, fixed 7.18.3 / 8.3.1).
  - Its cache volume was removed afterwards.
- **`ci.yml` parses** (PyYAML in a throwaway container).
- **Pre-merge test on `origin/next` `7ae30bac` + this branch** (merge slot):
  - `cd backend; mvn -B -Pdev-build clean verify`, with the PostgreSQL tests on against my own throwaway `postgres:16-alpine` (removed afterwards): **BUILD SUCCESS**. Per module: 176, 609, 149, 335 (2 skipped) and 1,208 (8 skipped). That is 2,477 tests with 0 failures; `PageRouting0164Test` passes here with Tesseract 5.4.0.
  - `npm ci` then `npm run test:standalone` (`LV_E2E_PORT_BASE=15275`): **one failure**, the tablet test "Review → Redact by tap, then Redact all like this by tap" on iPad 1366x1024. It hit the 60 s timeout while the backend build ran at the same time. Re-run alone (`npx playwright test --config playwright.tablet.config.ts -g "Redact by tap, then Redact all like this by tap"`): **5 of 5 pass** (every iPad size, 5.6 to 7.0 s). All the other suites pass.
  - No code changed here; the frontend run is the round rule.

No other product's name or behaviour in code.
