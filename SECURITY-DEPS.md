# LexaVault dependency-security hardening — 2026-10-06

Status: **VERIFIED / FROZEN WITH 2 ACCEPTED MODERATE FRONTEND FINDINGS**.

## Frontend

Validated dependency state:

- `react-router-dom 6.30.6`
- `react-router 6.30.6`
- `@remix-run/router 1.23.4`
- `vite 6.4.6` (task 0051; was 6.4.3)
- `esbuild 0.25.12`
- `source-map-js 1.2.2`

Validation completed successfully:

- `npm run build` — PASS
- `npm run test:ui-framework` — 17/17 PASS
- `npm run test:auth` — 8/8 PASS
- `npm audit` — 2 moderate findings remain
- `npm audit --omit=dev` — the same 2 moderate findings remain

The previous Vite/esbuild/source-map high-severity dev-tooling findings were cleared without a major framework upgrade.

Two React Router advisories remain:

1. open redirect via backslash handling in `<Link>` / `useNavigate`;
2. arbitrary constructor injection in React Router SSR hydration.

Current LexaVault routing uses internally constructed SPA routes and does not use React Router SSR hydration. These findings are therefore documented as low-applicability / non-applicable to the current implementation. React Router 7 migration is deferred because the available npm remediation is a breaking major upgrade and should be handled as a separate compatibility change.

Two more React Router advisories against `react-router 6.30.6`, published 2026-12-01, are **accepted for now (owner decision 2026-12-02 23:27, round 7c)**:

| Advisory | CVE | Severity | What | Fixed in |
|---|---|---|---|---|
| GHSA-x8j4-g9rr-8j87 | CVE-2026-139998 | High | Slow (polynomial-time) matching in `matchPath` / `matchRoutes` on trailing slashes | react-router 7.18.3 |
| GHSA-7m2v-44vx-v55w | CVE-2026-139997 | Moderate | Open redirect via a tab character in `redirect()` paths | react-router 7.18.3 |

- **Why it is accepted:** the matching runs in the browser, on the screens' own routes. A crafted link can only slow the tab of the user who opens it. There is no server impact, and no other user is affected. LexaVault does not call `redirect()` from React Router's data APIs.
- **Deadline:** upgrade to react-router 7 in **round 8**. There is no 6.x fix.
- **How the gate accepts them:** both IDs are in `.trivyignore`. The CI's `npm audit` gate leaves out the GHSA IDs listed there; see "CI dependency gate" below.

Do **not** claim "zero vulnerabilities".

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
- remaining accepted findings: **4 React Router advisories** (3 moderate, 1 High; the High and one moderate until round 8);
- backend transitive OSV coverage: **partial due to ALPN resolver limitation**.

## CI dependency gate (task 0051)

The `security-scans` job fails on a High or Critical advisory in the three jars or the screens' lock file (Trivy), or in the screens' own npm dependencies (`npm audit --omit=dev`). Advisories in development tools only (not in the built screens) are counted, not gating. An accepted advisory is listed in `.trivyignore` and here, with its reason. Trivy skips the IDs in `.trivyignore`. The `npm audit` gate counts High and Critical advisories by their GHSA ID and leaves out every GHSA ID listed in `.trivyignore` (round 7c). So one list feeds both scans.

Accepted today:

- the 2 moderate React Router advisories from 2026-10-06 above (below the gate);
- GHSA-x8j4-g9rr-8j87 (High) and GHSA-7m2v-44vx-v55w (Moderate) in `react-router 6.30.6`, until the react-router 7 upgrade in round 8 (owner 2026-12-02 23:27; see Frontend);
- none in development tools: `vite` was updated 6.4.3 → 6.4.6 (a patch release, owner yes 2026-11-28; task 0051), which clears its High advisory.
