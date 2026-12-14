# Report 0145: outbound address rule and sign-in on every route (REGISTER LV-004, LV-012)

Date: 2026-11-30
Branch: `feature/0145-outbound-signin`, from `next` at `797476f5` (round 6, after 0144)
Outcome: **DONE**, with two owner questions open (they change nothing already built; see the end)

## Plan check (also in QUEUE-C.md)
Both entries matched the code. `OutboundAddressRule.check` returned "allowed" for a listed name before the https check and any lookup. The rule is used on save, in the draft test and right before each request by polling, the destination profiles and derived delivery. The OIDC chain authenticated `/api/v1/**` and permitted everything else. Every controller already maps under `/api/v1`. Actuator exposes only health. The browser app is served apart and signs in itself, so the server has no sign-in callback, page or static file of its own to keep open.

## What changed
1. **Outbound (LV-004).** The allow-list no longer skips the checks:
   - Every name is resolved, listed or not.
   - Cloud metadata and link-local addresses are refused for every host, with a new refusal `METADATA_ADDRESS`. These are 169.254/16, fe80::/10, the IPv6 metadata address fd00:ec2::254 and 100.100.100.200.
   - The allow-list now only allows other internal addresses.
   - https is required for a listed host too, unless IT writes the entry as `http://host`. That is IT's explicit choice of plain http for that host. Save accepts this form; an address, a port, a path or `https://` is still refused.
   - The connection's save audit counts the listed hosts and the plain-http hosts (`allowedHosts=N,plainHttpHosts=M`).
   - The Integrations screen hint says how to allow plain http.
2. **Sign-in (LV-012).** Deny by default:
   - The OIDC chain opens only `SecurityConfig.PUBLIC_PATHS` (`/actuator/health`, `/actuator/health/**`) and Spring's error dispatch.
   - Every other address needs a valid token, inside `/api/v1` or not.
   - The LOCAL chain (development builds only) is unchanged.

## Tests
- `OutboundAddressRuleTest`:
  - New: a listed host that resolves to a metadata address is refused (IPv4 and IPv6); a listed name is resolved too.
  - New: plain http is refused for a listed host unless its entry is `http://host`.
  - Changed with the rule: metadata and link-local addresses now expect `METADATA_ADDRESS` instead of `INTERNAL_ADDRESS`; "listed host with http" now expects `NOT_HTTPS`.
- `IntegrationConnectionServiceTest`: changed with the rule. An http address is saved only with `http://host`. A bare listed host with http is refused. `http://host` is no longer a refused entry; `http://127.0.0.1`, `https://host` and `http://host/x` are refused.
- `OidcFilterChainTest`:
  - New `everyAddressNeedsSignInButTheHealthAddress`: `/some-new-handler`, `/admin`, `/actuator/env`, `/index.html` and `/api/v1/...` are refused without a token (401) and never reach the application; health passes.
  - `theProtectedResourceMetadataAddressIsNotThere` changed: that address is now refused with 401 instead of passed to the application, and still no metadata answers.
- `EveryEndpointHasARuleTest.everyHandlerIsUnderTheApi`: walks every handler mapping, not only those under `/api/v1`.
- Fixtures changed:
  - `ProfileDestinationDeliveryTest` and `test-tools/intake-paths` allow `http://localhost`, because their local test servers are plain http.
  - `PollingAnswerSizeLimitTest`, `SecretReferencesApprovedNamesTest` and `DerivedDestinationDeliveryAdapterTest` resolve their names through a stub resolver (a new package-level seam in the two adapters). Their stubbed client never connects, and the rule now resolves every name.
- Frontend `integrationRules.test.ts`: `http://host` entries are kept as typed.

## Proof
- Backend: `mvn -o -Pdev-build verify` in `backend/` (reactor only; PostgreSQL tests on a throwaway `lv-c-0145-pg`, removed): **BUILD SUCCESS**. Domain 139, application 487, scan bridge 145, infrastructure 272 (2 skipped), API 1106 (8 skipped): 0 failures.
- Frontend (owner: the Integrations screen's tests plus the build; CI runs the rest): `npm run build` passes; `integrationRules.test.ts` and `destinationRules.test.ts` 20 of 20; `e2e-oidc/adminIntegrations.spec.ts` 13 of 13 (`LV_E2E_PORT_BASE=15375`).
- `check-refs.py`: 0 broken.

## Owner answers (14:23) and what changes for an existing local setup
1. **No data migration.** Nothing is installed at a customer, and quietly approving today's http connections would undo the rule. A connection saved before 0145 with a bare allowed host and an `http://` address is refused on save (LV-CFG-003) and at connect time ("must use https…") until IT re-saves the host as `http://host`.
   - **Existing local setup:** a polling source or destination created by hand on a local database with an `http://localhost…` address must be opened in Admin › Integrations and its host re-saved as `http://localhost`. Nothing else changes.
   - **The tools approve their own http hosts:** `test-tools/intake-paths` (the only tool that creates an outbound http connection, a mock polling source on localhost) now sends `http://localhost`. Owner-run and B's benchmark create no outbound http connection (watched folder in, local folder out). The local start creates none either. The AI link (0139) does not go through this rule. So the benchmark and the local start work as before.
2. **No HTTP library change.** The rule runs right before every request and always refuses metadata and link-local addresses. The remaining gap (the address of a name can change between the check and the connection) is recorded in REGISTER LV-038 as a known risk, with the fix that would close it (a client that connects only to the checked address).

## TO-TEST entry (for B, at round end)
`## 2026-11-30 · 0145 · Outbound addresses and sign-in`
- What changed: a connection's allowed internal hosts no longer switch off the address checks. Cloud metadata addresses are always refused, and plain http needs the host written as `http://host`. Every server address except health now needs sign-in.
- How to test:
  1. Admin › Integrations: open a polling or destination connection with an `http://` address and a host under "Internal hosts allowed"; Save. It is refused. Write the host as `http://host`; Save works.
  2. In a browser that is not signed in, open `http://localhost:8080/anything` (OIDC start). It answers 401. `/actuator/health` still answers.
- What you should see: refusal text "must use https, or its host must be in the allowed hosts as http://host"; the app works as before after re-saving.
- What would be a failure: an http connection saved with a bare host; any address other than health answering without sign-in in OIDC mode.

No other product's name or behaviour in code.
