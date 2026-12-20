# P1-C: enterprise sweep of access and roles (read-only)

Phase 1, session C, after the delivery sweep (C's areas in the execution order: intake, delivery, access, support).
Read-only: nothing was changed, built or run. Base: next `f36583b3`. Second look: A or B. Fixes come in rounds, only
after the design chat's yes.

**Checklist** (BUILD-PLAN "Enterprise sweep"): crash, retry, timeout, full disk, wrong setting, malicious input, two at
once, expired credential; fails closed; IT can see why.

**Method.** Two reviewers read the code side by side: one the authorization (every endpoint's rule, entity isolation
on every id, platform operations' reach, machine routes, refusal audit, LOCAL mode), the other sign-in and entity
admission (token checks, entity choice, group-to-role, machine admission, Admin › Sign-in, the browser's sign-in,
sender certificates). C checked the must and the shoulds marked (checked) at the lines named. A **must** lets a person
or machine into data, an entity or a capability it should not have, or stops sign-in for everyone without IT seeing
why; a **should** is a gap to close in Phase 1; a **note** is a fact with no action yet.

Paths: `api/`, `app/`, `inf/` are the API, application and infrastructure source roots
(`backend/securedoc-*/src/main/java/com/securedoc/platform/<module>/`).

This report changes no code, so there is no other product's name or behaviour in code.

**Not provable in this repo.** The entity selection, machine admission, sign-in connection drafts and the claims
normaliser run in platform-core's identity modules; Spring decides accepted algorithms and clock skew. Those were
read only where this repo calls them.

## Summary

| Area | State | Musts |
|---|---|---|
| Every endpoint has a rule (deny by default, open list kept by a test) | built | 0 |
| Entity isolation on ids | built (sampled) | 0 |
| Platform operations' reach | built (no case content) | 0 |
| Person sign-in: token checks, entity choice | built | 0 |
| Machine admission | gap | 1 |
| Group-to-role read | gap | 0 |
| Admin › Sign-in (drafts, lock-out guard) | built, audit gap | 0 |
| Revocation and session end | partly | 0 |
| Refusal audit | built | 0 |
| LOCAL mode | built (refused in production builds) | 0 |

## Musts

1. **One entity's IT admin can claim another entity's machine client.** A push or scanner connection's client name is
   checked for uniqueness within the saving entity only (`app/integration/IntegrationConnectionService.java:293-298`,
   `existsByTenantIdAndClientPrincipal`; the database key is per entity too, changelog 014 :42-43), though the error
   text says "already bound to another tenant integration source". At sign-in, the machine's entity is the one ACTIVE
   entity with an enabled connection naming that client; none or several is refused
   (`api/context/RequestContextResolver.java:233-236`, `inf/identity/PlatformIdentityReads.java:54-63,137-143`). So
   the IT admin of entity B can name entity A's client:
   - while both connections are enabled, A's sender is refused as ambiguous, and A's intake stops;
   - once A's connection is disabled (or A is suspended), A's sender is admitted into B and its documents land in B.

   *Malicious input, wrong setting.* Fix: make the client name unique across the installation for PUSH_API and SCANNER
   (check on save, a database key without the entity), and audit the binding in both entities' logs. A's look (20 Dec 03:26): the refusal must never
   name or hint at the other entity, and the database key across entities is a schema change, so it needs the owner's
   yes first.

## Shoulds

**Sign-in and admission**
- (checked) **One bad group-to-role row locks every person out of every entity, as a 409.** The grant read takes all
  of the customer's grants and throws AUT-007 at the first unknown role in any entity, even for a person not in that
  group (`inf/identity/PlatformIdentityReads.java:92-117`). That exception is not an admission refusal, so
  `api/security/oidc/IdentityAdmissionMapping.java:54-60` does not turn it into a sign-in refusal; it answers 409
  `INVALID_STATE`, with nothing audited; `GET /me/tenants` fails the same way. Grants written through the library are
  checked against `ProductEntityRoleCatalog` (inferred), so a bad row needs a database edit or a role renamed in an
  upgrade; hence a should. *Wrong setting; IT can see why.* Fix: skip and log a bad row (entity, group), or refuse only
  for the caller's own groups, as a sign-in refusal with AUT-007.
- **The sign-in key fetch has no timeout, and an unknown key id forces a fetch every time.** The decoder is built
  without its own HTTP client (`api/security/SecurityConfig.java:116`; Spring's defaults, inferred: no timeouts), and
  `api/security/IssuerKeyCache.java:36-56` is synchronized with a forced refetch after `invalidate()`. Tokens with
  random key ids from anyone make one fetch per request, all behind one lock; a hanging login system hangs every token
  check. *Timeout, malicious input, two at once.* Fix: an HTTP client with ~5 s timeouts; at most one forced refetch
  per 30 s.
- (checked) **Persons and machines are told apart only by claims, in one direction.** Machine routes refuse a token
  with person claims (`RequestContextResolver.java:246-254`), but person routes admit any token by its `groups` claim
  (:256-280), so a client-credentials token whose service account sits in a granted group would be admitted as a
  person (depends on the login system's setup; no test for this direction). Machines are also bound by
  `preferred_username` (:233-235), not by `azp`/`client_id` and `sub`. *Malicious input.* Fix: on person routes refuse
  a token whose `azp`/`client_id` is a stored push or scanner client, or that has no interactive sign-in claim; bind
  machines on `azp` and `sub`.
- **A sign-in connection change is recorded in the acting person's entity only, after the switch.** The connection
  is installation-wide (`api/identity/LoginConnectionService.java:73-75`), the audit goes to the caller's entity
  (:235-243), and it is written after the library's activate (:162-165) with no transaction, so a failed audit leaves
  the switch with only the library's own history. Fix: record it in every active entity's log (or a platform log), in
  the same transaction.
- **No early revocation.** Groups come from the token (`RequestContextResolver.java:259,263`): a person removed from a
  group or disabled in the login system keeps access until the token expires, plus Spring's default clock skew
  (inferred). Grants removed in LexaVault apply on the next request. Sign-out clears storage and calls the end-session
  address but does not revoke the refresh token (`frontend/securedoc-ui/src/api/auth.ts:260-279`). Fix: require short
  access tokens (5 minutes or less) in the install guide; revoke the refresh token on sign-out.
- **Tokens sit in `sessionStorage` and the screens have no Content-Security-Policy** (`auth.ts:3-9,225-237`; only the
  API's answers carry one). Map 10's suspect 10 still stands. A's look: `install/cluster/nginx-lexavault.conf` has no
  `add_header` at all, so the screens get no security headers. Fix: in the kit's nginx files (B's install area).

## Notes

- **Empty security mode.** `SECUREDOC_SECURITY_MODE=""` matches neither chain (`SecurityConfig.java:73,83`), so Spring's
  default chain runs without LexaVault's headers; `RequestContextResolver` still refuses anything that is not a
  verified token (:346-351), so it fails closed. Fix: refuse to start unless the mode is exactly OIDC or LOCAL.
- **A refused delivery hold is audited twice:** DENIED in `DeliveryHoldService.java:123-129,152-156`, then
  AUTHORIZATION_FAILED again because the controller rethrows without marking the request
  (`api/.../DeliveryHoldController.java:126-127,141-142`). Fix: `AccessDeniedAuditRecorder.markRecorded(request)`.
- **The compliance report checks its input before the capability** (`ComplianceReportController.java:68-72`): a caller
  without the capability gets 400, unaudited.
- **The support incident action** is annotated with a view capability and checks the action's capability inside
  (`SupportIncidentController.java:91-118`); it works, but the rule is not on the annotation.
- **Unused:** `RequireRole` and `RoleAuthorizationInterceptor` are not registered (`WebMvcConfig.java:33-43`);
  `ArtifactAccessRequestController` (LOCAL only) has three methods with no rule, refused by default. Deleting them
  needs the owner's yes.
- **Issuer compared as exact text** in the lock-out guard (`LoginConnectionService.java:159-161,180-195`): a trailing
  `/` refuses a switch. Fails closed.
- **Sender certificate header** is read only from the trusted proxies' own address (`getRemoteAddr`,
  `api/intake/sender/SenderCertificateReader.java:61-67`); no forward-headers setting exists, and nginx empties the
  header elsewhere (`install/cluster/nginx-lexavault.conf:64`). Turning forward headers on later would undo this: a
  guard test is worth adding.
- **Browser sign-in** sends no nonce and never validates the ID token, but uses it only for display and
  `id_token_hint` (`auth.ts:368-380`). If an install set the API audience to the browser's client id, ID tokens would
  pass as access tokens (inferred): the install guide should say they must differ.

## Built and proven (kept as is)

- **Deny by default:** a handler with no `@RequireCapability` is refused and audited `NO_RULE` unless marked
  `@OpenEndpoint` (`api/.../CapabilityAuthorizationInterceptor.java:52-63`); the open list is kept by
  `EveryEndpointHasARuleTest`. Without sign-in only the health checks answer. Tests:
  `CapabilityAuthorizationInterceptorTest`, `OidcFilterChainTest`.
- **Entity isolation:** findings, connections, routing rules, export jobs, incidents, certificates, holds and push
  status are looked up with the caller's entity; an id from the request is trusted only under platform operations.
  Tests: `TenantBoundaryInterceptorTest`, `TenantBoundaryGuardTest`, `IntegrationAuthorizationContractTest`.
- **Entity choice:** `X-Selected-Tenant-Id` against the admitted entities only; forged, unknown or inactive refused;
  the last entity only marks a choice. Tests: `RequestContextResolverSharedIssuerTest`, `OidcTenantMembershipResolverTest`,
  `LastEntityPostgresTest`.
- **Platform operations:** only from a platform-wide grant, never from an entity's groups; no dashboard, review or
  sensitive-field capability. Tests: `PlatformOperationsAuthorizationContractTest`, `SupportIncidentControllerAuthorizationTest`.
- **Token checks:** signature, issuer, audience, time; other key or algorithm refused; token from the header only.
  Tests: `SignInTokenRulesTest`, `JwtBoundaryTest`, `IssuerKeyCacheTest` (bridges a 15-minute outage).
- **Machine routes:** only the push and scanner intake routes take a machine token; a person's token is refused there.
  Test: `RequestContextResolverSharedIssuerTest.aPersonsTokenIsNeverAMachineCaller`.
- **Admin › Sign-in:** drafts, test, the lock-out guard, the token never stored. Tests: `LoginConnectionServiceTest`,
  `SignInConnectionTestTest`, `EnterpriseIdentityAuthorizationContractTest`.
- **Refusals audited** with capability, method and route, or the boundary reason; sign-in refusals logged by reason
  and audited when the entity and person are known. Tests: `AccessDeniedAuditRecorderTest`,
  `BearerTokenRefusalEntryPointTest`.
- **LOCAL mode** refused in a production build, any spelling. Tests: `LocalModeDevelopmentBuildsOnlyTest`,
  `LocalEntityControllerTest`.

## Proposed fix order (for the design chat's yes)

1. Must 1, with the person/machine should: client names unique across the installation, machines bound on `azp`
   and `sub`, person routes refuse a stored machine client.
2. The lock-out and fetch pair: a bad grant row skipped and logged as a sign-in refusal; key fetch timeouts and a
   refetch limit.
3. Sign-in change audit in every entity, in one transaction; revoke the refresh token on sign-out; the install guide's
   short-token and audience rules; a CSP on the screens.
4. The notes as small items.
