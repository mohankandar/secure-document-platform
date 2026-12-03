# LexaVault dependency-security hardening — 2026-10-06

Status: **VERIFIED. No accepted advisory today** (task 0185, 2026-12-03: the react-router 7 upgrade closed all four React Router advisories).

## Frontend

Validated dependency state (task 0185):

- `react-router-dom 7.18.7` (was 6.30.6)
- `react-router 7.18.7` (was 6.30.6; `@remix-run/router` is no longer a dependency, it is part of `react-router` 7)
- `vite 6.4.6` (task 0051; was 6.4.3)
- `esbuild 0.25.12`
- `source-map-js 1.2.2`

The screens use React Router in library mode only (`BrowserRouter`, `Routes`, `Route`, `Link`, `NavLink`, `Navigate` and the location, navigate, params and search-params hooks), through `react-router-dom`, which version 7 still publishes as a re-export of `react-router`. No import changed and no screen changed.

Validation completed successfully (task 0185):

- `npm audit` and `npm audit --omit=dev`: **0 vulnerabilities**;
- Trivy 0.76.2 on `package-lock.json`, High and Critical: **0**;
- `npm run build` and `npm run test:standalone`: PASS (counts in `docs/work/0185-report.md`).

Closed by the upgrade (they were accepted until round 8):

| Advisory | CVE | Severity | What | Accepted since |
|---|---|---|---|---|
| GHSA-x8j4-g9rr-8j87 | CVE-2026-139998 | High | Slow matching in `matchPath` / `matchRoutes` on trailing slashes | 2026-12-02, round 7c |
| GHSA-7m2v-44vx-v55w | CVE-2026-139997 | Moderate | Open redirect via a tab character in `redirect()` paths | 2026-12-02, round 7c |
| (2026-10-06) | | Moderate | Open redirect via backslash handling in `<Link>` / `useNavigate` | 2026-10-06 |
| (2026-10-06) | | Moderate | Constructor injection in React Router SSR hydration | 2026-10-06 |

Do **not** claim "zero vulnerabilities" for the whole product: see "Scanner limitation" below.

## Backend

Jackson was upgraded and aligned as one family at `2.18.9` across the relevant modules. The final dependency tree confirmed consistent `2.18.9` resolution for `jackson-databind`, `jackson-core`, `jackson-annotations`, `jackson-datatype-jdk8`, `jackson-datatype-jsr310`, and `jackson-module-parameter-names` where used.

Validation completed successfully:

- full Maven `clean install` across all backend modules — PASS;
- full repository build (`Build-LexaVault-All.ps1`) — PASS;
- local OIDC runtime startup — PASS;
- follow-up OSV output no longer reported the previous Jackson findings.

The initial one-artifact Jackson upgrade caused a mixed-family runtime and a `NoSuchMethodError`; the final fix centralizes the Jackson version and aligns the Jackson BOM so core/databind/annotations/datatypes resolve coherently.

## Scanner limitation / residual risk

The repository OSV scan still could not fully enrich Maven transitive dependencies because OSV's Maven resolver failed TLS/ALPN negotiation in this environment. Therefore the specific Jackson issue is verified fixed, but the backend must **not** be described as exhaustively scanned with zero vulnerabilities.

Current recorded posture:

- known critical findings from completed checks: **0**;
- previous Jackson backend finding: **remediated and verified**;
- previous frontend high-severity dev-tooling findings: **remediated and verified**;
- remaining accepted findings: **none** (task 0185 closed the 4 React Router advisories);
- backend transitive OSV coverage: **partial due to ALPN resolver limitation**.

## CI dependency gate (task 0051)

The `security-scans` job fails on a High or Critical advisory in the three jars or the screens' lock file (Trivy), or in the screens' own npm dependencies (`npm audit --omit=dev`). Advisories in development tools only (not in the built screens) are counted, not gating. An accepted advisory is listed in `.trivyignore` and here, with its reason. Trivy skips the IDs in `.trivyignore`. The `npm audit` gate counts High and Critical advisories by their GHSA ID and leaves out every GHSA ID listed in `.trivyignore` (round 7c). So one list feeds both scans.

Accepted today: **none**.

**Every acceptance expires (task 0185).** An accepted advisory is a line in `.trivyignore` with Trivy's expiry form, `<ID> exp:YYYY-MM-DD` (list both its CVE ID, for Trivy, and its GHSA ID, for the npm audit gate), plus a row here with the reason, who accepted it and the date. The date is 90 days after the acceptance unless a shorter one fits (a fix already planned). After that date neither scan accepts it any more, so the job fails again until the advisory is fixed or accepted anew. The CI fails if a line has no expiry date.

| Advisory | Severity | Package | Why accepted | Accepted (who, when) | Expires |
|---|---|---|---|---|---|
| none | | | | | |

None in development tools either: `vite` was updated 6.4.3 → 6.4.6 (a patch release, owner yes 2026-11-28; task 0051), which clears its High advisory.
