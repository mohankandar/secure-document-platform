# Map: Security and sign-in
_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

## What this area does (plain English, 5-15 lines)
This area decides **who is calling** and **what they may do**.
- In production, people sign in with the customer's own login system (OIDC). The browser gets a signed token. The server checks the signature, the issuer, the audience and the time on every call. No server session, no cookie.
- The token does not say which entity (tenant) the person is in. LexaVault looks up the customer's stored login connection and the group grants per entity (the platform-identity library's `idn_` tables). A person may enter only an entity where one of their groups has a grant. Their roles come only from that entity's grants.
- Six roles (Document Processor, Document Supervisor, Business Administrator, Report Viewer, IT Administrator, Platform Operations Administrator) map to a fixed list of capabilities. Every API endpoint names the capability it needs, or is listed as "open". An endpoint with neither is refused (deny by default).
- Every refusal is written to the entity's audit log with fixed codes only (no token, name, e-mail or header value).
- Machines (push-intake clients and scanners) sign in with a machine token; their entity comes from an enabled integration connection naming that client.
- A "LOCAL" mode (identity from request headers, a test-role switch in the menu) exists for development only. A production build refuses to start in LOCAL mode.
- Error answers carry a fixed text per error code; exception messages that may contain data are never sent or logged.
- IT Admin manages the sign-in connection (draft, test, switch, go back). Business Admin manages entity slots (activate, name, suspend, resume, time zone).
- CI runs secret, code, dependency and web scans (task 0051), and a product-name guard (public repository rule).
- `api/protection` is **not** request protection: it holds the file-encryption and erase-log start rules and the "no work while the erase log is closed" gate (task 0060). There is **no rate limiting** of API callers (search below).

## Main flows (numbered steps per flow: what calls what, in order, file:line)

### Flow A: a person's API call in OIDC mode (the normal production path)
1. Spring Security filter chain `oidcSecurityFilterChain` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/SecurityConfig.java:82-106`): headers (`:168-179`), CSRF off (`:86`), CORS (`:87`, source `:136-166`), stateless (`:88`), `/actuator/health` open, `/api/v1/**` must be authenticated, everything else open (`:92-95`).
2. Token read from the `Authorization` header only; a second token in an `access_token` parameter is refused (`OneBearerTokenResolver.java:20-32`, task 0056).
3. Token checked by `jwtDecoder` (`SecurityConfig.java:108-121`): keys from the issuer (cached by `IssuerKeyCache.java:16-93`: refetch after 5 min, bridge outages up to 15 min), issuer + time (`JwtValidators.createDefaultWithIssuer`), audience (`RequiredAudienceValidator`). Missing issuer/audience setting stops start-up (`SecurityConfig.java:113-115`).
4. A bad or missing token: 401 body `AUTHENTICATION_REQUIRED` / `LV-AUT-001` with correlation id; log `AUTHENTICATION_REJECTED reason=<category>` (`BearerTokenRefusalEntryPoint.java:47-68`, categories `:71-102`, task 0023 C5).
5. MVC interceptors, in order (`api/config/WebMvcConfig.java:32-44`): `WorkGateInterceptor` (all paths) → `TenantBoundaryInterceptor` (`/api/v1/**`) → `CapabilityAuthorizationInterceptor` (`/api/v1/**`) → `IntakeSpaceInterceptor` (intake paths; intake area) → `SenderCertificateInterceptor` (the two sender paths, task 0309b; step 5a).
5a. **Sender certificate (task 0309b)** — `SenderCertificateInterceptor.preHandle` (`api/intake/sender/SenderCertificateInterceptor.java:57`): `SenderCertificateReader.read` (`api/intake/sender/SenderCertificateReader.java:61`) takes the `X-Client-Cert` header (URL-escaped PEM, set by nginx after its own check) only from `securedoc.intake.client-certificate.trusted-proxies` (address literals or ranges; empty default = never read); from any other address the header is LV-AUT-011; an unreadable one LV-AUT-012. The app computes SHA-256 and dates itself. Then, unless the port is `SenderCertificates.NONE` (only a context without the store, tests), the push or scanner connection is resolved; task 0309b part 2: the port is `SenderCertificateService` (`application/integration/SenderCertificateService.java`), which asks only when the connection's `require_sender_certificate` is on (off for every connection; one read, `JdbcSenderCertificateStore.acceptedIfRequired`): the CURRENT fingerprint and a NEXT one from its switch time, each within its dates and `SenderCertificateCheck.check` (`application/integration/SenderCertificateCheck.java`) refuses MISSING / NOT_ACCEPTED / EXPIRED / NOT_YET_VALID as LV-AUT-012, audited `AUTHORIZATION_FAILED` on `IntegrationConnection` with the fingerprint only (never the certificate) and marked so `AccessDeniedAuditRecorder` adds no second record. Always in addition to the token, never instead of it (design chat 0309b Q2). Wiring `api/intake/sender/SenderCertificateConfig.java`. Tests: SenderCertificateCheckTest, SenderCertificateReaderTest, SenderCertificateInterceptorTest, SenderCertificateServiceTest (6), SenderCertificateStorePostgresTest (6).
6. `TenantBoundaryInterceptor.preHandle` (`security/TenantBoundaryInterceptor.java:19-32`): `GET /api/v1/me/tenants` skips; machine routes resolve the machine principal; all others call `RequestContextResolver.resolvePrincipal` and `TenantBoundaryGuard.requireProvisionedTenant` (entity row exists and ACTIVE, `TenantBoundaryGuard.java:18-24` → `application/service/TenantContextService.java:29-41`). A miss is `TenantBoundaryDeniedException` (LV-AUT-003).
7. `RequestContextResolver.resolvePrincipal` (`api/context/RequestContextResolver.java:106-123`): once per request (cached in a request attribute, `:112-115`). OIDC path `resolveOidcPrincipal` (`:241-265`):
   1. needs an authenticated `JwtAuthenticationToken` (`:331-337`);
   2. normalises claims with the library's `OidcJwtIdentityNormalizer` (claims from settings, `SecurityConfig.java:124-134`);
   3. refuses if `persistent-connection-enabled=false` (`:245-247`);
   4. `OidcTenantMembershipResolver.authorizedTenants(jwt, groups)` (`security/oidc/OidcTenantMembershipResolver.java:92-114`) → library `EntityMembershipResolver` over `PlatformIdentityReads.activeGrants` / `findCandidates` (`infrastructure/identity/PlatformIdentityReads.java:83-119`) + platform-wide grants (`:121-125`, task 0054) which add `PLATFORM_OPERATIONS_ADMIN` in every ACTIVE entity of the customer (`OidcTenantMembershipResolver.java:101-113`);
   5. none admitted → `NO_VERIFIED_MEMBERSHIP` (audited in the one entity when the customer has exactly one, `RequestContextResolver.java:249-255`);
   6. picks the entity named in header `X-Selected-Tenant-Id` (library `EntitySelection.select`, `:256-257`); roles = that entity's roles only (`:258`);
   7. actor id = `StableIdentityId(issuer, subject)` (`security/oidc/TrustedActorResolver.java:17-24`);
   8. binds the display name for audit (`:262`) and puts tenantId/actorId in the log context (`:120-121`).
8. `CapabilityAuthorizationInterceptor.preHandle` (`security/CapabilityAuthorizationInterceptor.java:48-75`): `@RequireCapability` present → allowed if the principal's roles give any listed capability (`ProductAuthorizationPolicy.has`, `ProductAuthorizationPolicy.java:84-86`); else audit DENIED `AUTHORIZATION_FAILED` with `capability=…, method=…, route=<pattern>` and 403. No annotation → `@OpenEndpoint` passes; anything else is refused with `NO_RULE` (task 0110, `:53-64`).
9. Controller runs; it calls `resolvePrincipal` again (cached) and passes `principal.tenantId()` into the service (entity separation is by this id; see Flow G).
10. Exceptions go to `GlobalExceptionHandler` (`api/exception/GlobalExceptionHandler.java`): `SecurityContextException` → 403 `SECURITY_CONTEXT_INVALID` + log/audit by `SecurityContextRefusalRecorder` (`:203-216`); `AccessDeniedException` → 403 + `AccessDeniedAuditRecorder.recordIfNotYet` (`:272-277`).

### Flow B: sign-in in the browser and entity choice (screens)
1. Browser start: `frontend/securedoc-ui/src/api/auth.ts:308-325` `beginOidcLogin` (Authorization Code + PKCE S256, random `state`, verifier in `sessionStorage`).
2. Callback: `handleOidcCallback` / `completeOidcCallback` (`auth.ts:72-151`): checks state and verifier, exchanges the code at the token endpoint, stores tokens in `sessionStorage` (`:213-225`), never logs token values; IdP error bodies reduced to the OAuth error word (`:23-30`, task 0023 B6).
3. Refresh before expiry (`auth.ts:159-180`, single-flight; 400/401 ends the session `:200-206`). Sign-out: clears storage, calls the IdP end-session endpoint (`:286-306`).
4. Every API call sends `Authorization: Bearer` and, once chosen, `X-Selected-Tenant-Id` (`src/api/config.ts:52-65`).
5. `GET /api/v1/me/tenants` → `OidcTenantDiscoveryController.list` (`api/controller/OidcTenantDiscoveryController.java:78-102`): refuses outside OIDC (`:81-83`); `RequestContextResolver.resolveAvailableOidcTenants` (`RequestContextResolver.java:149-157`); keeps only ACTIVE entity rows, logs/audits left-out ones (`TENANT_NOT_ACTIVE`/`TENANT_MISSING`, `:89-98,112-117`); marks the last-used entity from `person_last_entity` (`:87`); tells notifications which roles the person holds where (`:105-110`, task 0059). `no-store` cache header.
6. The screen picks: one choice → enter; several → last used, else chooser (`frontend/securedoc-ui/src/App.tsx` lines ~96-111 of the effect; see `enterTenant` ~189-201).
7. `GET /api/v1/me` with the chosen header (`api/controller/CurrentUserController.java:31-41`): username, roles, entity name/slug, mode, capability names (`ProductAuthorizationPolicy.capabilityNamesFor`), time zone. The UI shows/hides surfaces from these names only (`src/security/uiAuthorization.ts:16-28`); the server is the boundary.
8. `POST /api/v1/me/entity` (`api/identity/EnteredEntityController.java:37-50`): remembers the entity in `person_last_entity` (`infrastructure/identity/LastEntityStore.java:33-42`, row locked) and writes `ENTITY_SWITCHED` into the entered and the left entity's logs (direction only, no other entity named, `EnteredEntityController.java:44-56`).

### Flow C: a machine call (push intake `/api/v1/external-intakes/**`, scanner `/api/v1/scanner-intakes/**`)
1. Route recognised by `MachineRoutes.machine/scanner` (`security/MachineRoutes.java:12-23`, task 0075).
2. `TenantBoundaryInterceptor` calls `resolveIntegrationPrincipal` (`RequestContextResolver.java:130-142`) → `resolveOidcIntegrationPrincipal` (`:204-224`):
   1. token must have none of the "person" claims (`requireMachine`, `:231-239`; claims list `SecurityProperties.java:21-23,55-61`, task 0054 SEC-7);
   2. entity = the one whose enabled PUSH_API (or SCANNER) ingestion connection with JWT or OAuth2-client-credentials auth names this client (`PlatformIdentityReads.java:54-66,127-165`), must be unique (library `MachineEntityAdmission.requireUnique`);
   3. no roles; audit records carry no display name (`:138`).
3. All seven machine endpoints (task 0154 added the scanner's attention summary) are `@OpenEndpoint` ("machine caller, admitted by machine admission"), so the capability interceptor lets them through (`OpenEndpoint.java:21-35`).

### Flow D: a refusal is recorded (never twice)
1. Capability refusal: recorded by the interceptor, request marked (`CapabilityAuthorizationInterceptor.java:70-74`, `AccessDeniedAuditRecorder.markRecorded` `AccessDeniedAuditRecorder.java:41-43`).
2. Any other `AccessDeniedException` reaching the handler: `AccessDeniedAuditRecorder.recordIfNotYet` (`:50-65`) with `reason=TENANT_BOUNDARY|SERVICE` (`:67-72`); failure to identify or save is logged `AUTHORIZATION_FAILED_NOT_RECORDED` and the 403 stays.
3. Sign-in admission refusal (`SecurityContextException`): `SecurityContextRefusalRecorder.recordRefusal` (`SecurityContextRefusalRecorder.java:38-69`) audits `SECURITY_CONTEXT_INVALID` only when entity and person are trusted, always logs `SECURITY_CONTEXT_REFUSED reason=… route=… audited=…`.
4. LV code for each admission reason: `LvErrorCodes.forAdmissionReason` (`application/error/LvErrorCodes.java:73-75`; error-code area). Every reason code used in this area is mapped (checked by grep of each code name in `LvErrorCodes.java`).

### Flow E: IT Admin changes the sign-in connection (Admin › Sign-in, task 0058)
1. Screen `frontend/securedoc-ui/src/studio/admin/IdentityArea.tsx` (not read line by line; it calls the endpoints below through `src/api/client.ts`).
2. Endpoints in `api/identity/EnterpriseIdentityAdminController.java:54-139`, all `TENANT_AUTH_MANAGE`. No connection id, customer or entity is taken from the browser.
3. Overview: active, draft, previous, last 20 history lines (`:54-61`, `LoginConnectionService.active/draft/previous/history` `LoginConnectionService.java:77-103`); secret reference never in the view (`ConnectionView`, `EnterpriseIdentityAdminController.java:154-164`).
4. Test of the active connection (`:67-88`) → `SignInConnectionTest.run` (`identity/SignInConnectionTest.java:66-88`): platform `OidcTestSignIn` reads the issuer's discovery document and keys through the platform `Outbound` rules (`OutboundRulesConfig.java:50-58`); http only on this machine under a development-key licence (`StoredLicenceKey.java:42-53`); one test per connection at a time, answer kept 10 s (`:35,68-71`). Audited with codes only.
5. Draft start/save/discard/test/activate (`LoginConnectionService.java:105-167`): library `LoginConnections`; a pasted test token ≤ 32 KiB, never stored, logged or returned (`:136-155`, `DraftTestRequest.toString` hides it `EnterpriseIdentityAdminController.java:141-146`); one draft test at a time server-wide (`ReentrantLock`, `:61,144-153`).
6. "Nobody is locked out": activate and roll back are refused with `SIGN_IN_SETTINGS_DIFFER` when the connection's provider id / issuer / audience differ from this server's settings (`LoginConnectionService.java:159-161,180-182,188-195`).
7. Roll back needs the active version the person saw (`:170-178`).
8. Every step audited (`write`, `:235-243`).

### Flow F: Business Admin manages entity slots (Admin › Entities, task 0058) and first-entity command (task 0075)
1. `EntitySlotController` (`identity/EntitySlotController.java:42-92`), all `TENANT_POLICY_MANAGE`.
2. `EntitySlotService` (`identity/EntitySlotService.java`): a Business Admin sees and changes the entity they are in, and other slots of the same customer only where their verified groups have `BUSINESS_ADMIN` by that slot's own grants (`managed`, `:268-275` → `EntitySlotStore.slotsAdministeredBy` `infrastructure/identity/EntitySlotStore.java:81-92`). Other slots: 403 "You don't manage this entity", audited independently, no hint whether it exists (`requireManaged`, `EntitySlotService.java:251-266`).
3. Cannot suspend the entity you are in (`ENTITY_IN_USE_HERE`, `:137-146`).
4. LexaVault's own `tenants` row follows the slot in the same transaction (`EntitySlotStore.mirror`, `:100-119`); first activation inserts the 7 V1 tenant capabilities (`:40-42,114-117`) and a default redaction policy (`EntitySlotService.java:216-219`).
5. Audit in the log of the entity the person is in and of the entity concerned; names never in the detail (`:239-248`).
6. `--activate-first-entity --entity-slot=… --entity-name=…` (`identity/FirstEntityCommand.java:17-63`): only while no entity was ever activated (`EntitySlotService.activateFirst`, `EntitySlotService.java:176-206`), recorded as fixed actor `…0075` (`EntitySlotService.java:170`). A process started with this option takes no work (`EraseLogWorkGate.java:32-34`).

### Flow G: entity separation in queries
1. Every person request is bound to one entity in step A7; controllers pass `principal.tenantId()` into services and ports. The ports' query methods take `TenantId` except system-wide job queries and platform storage queries (search: `grep -n "find\w*(" application/port/out/*.java | grep -v TenantId` → only scheduler/platform methods, e.g. `PackageRepository.findByStatus`, `PollingRunRepository.findLatest(connectionId)` used by `PollingIntakeService.java:116` after the source is chosen per tenant).
2. Platform Operations endpoints that take a `{tenantId}` path or `tenantId` parameter: `BrandingController` `/api/v1/platform/branding/tenants/{tenantId}` (`BrandingController.java:43-80`), `ProcessingStorageController` tenant overrides, `SupportIncidentController.resolveTenant` (`SupportIncidentController.java:123-131`, needs `PLATFORM_OPERATIONS`; mutations never cross, `:118-121`).
3. Proof: `EntitySeparationAppPostgresTest` (calls every endpoint as entity A with entity B's ids; task 0051).

### Flow H: LOCAL development mode and the test-role switch
1. `securedoc.security.mode=LOCAL` selects `localSecurityFilterChain` (`SecurityConfig.java:72-80`): everything permitted at filter level; interceptors still run.
2. `resolveLocalPrincipal` (`RequestContextResolver.java:184-194`): `X-Tenant-Id`, `X-Actor-Id` (UUIDs, else 403), `X-Actor-Roles` (each must be a known role name or alias, `:351-366`); defaults: demo entity/actor from `securedoc.demo.*` (`application.yml:109-111`), role `DOCUMENT_PROCESSOR`.
3. The screens send these headers in LOCAL (`src/api/config.ts:52-59`); the account menu shows "Test role · local only" with the six roles (`src/studio/AccountMenu.tsx:145-156`, `ROLE_OPTIONS` `src/security/uiAuthorization.ts:3-10`); choosing one calls `handleRoleChange` (`src/App.tsx:174-176`) which resets capabilities and refetches `/me`.
3b. **Test entity (task 0272, design chat 2026-12-07 01:03):** `GET /api/v1/local/entities` (`api/identity/LocalEntityController.java:52-61`, open endpoint) lists the active entities of the demo entity's customer (id, name, demo), only in LOCAL mode of a development build (`offered` `:64-66`); anywhere else 404. The account menu's "Test entity · local only" (`src/studio/AccountMenu.tsx:158-174`, with two entities or more) keeps the pick for the browser tab (`setLocalEntity` `src/api/config.ts:29-33`, `lexavault.local.entity`) and reloads; `X-Tenant-Id` is then `localEntity()` (`:20-22`), the demo entity by default or when the stored id is malformed (`src/security/localEntity.ts`). A pick that can no longer be picked falls back to the demo entity before `/me` is read (`src/App.tsx:164-165`). Nothing new is trusted: LOCAL mode already took any `X-Tenant-Id`. Test: `LocalEntityControllerTest` (LOCAL + development lists; OIDC or production 404), `localEntity.test.ts` (test:auth), `entitySwitch.spec.ts` (no picker and no list call outside LOCAL).
4. Guard: `DevelopmentBuildOnly.refuseLocalModeOutsideDevelopment` runs after all beans and refuses a production build asking for LOCAL in any spelling (`DevelopmentBuildOnly.java:33-49`, bean `SecurityConfig.java:65-70`, LV-SYS-005).

### Flow I: CI security self-test (task 0051) and public-repository guard
1. Job `security-scans` (`.github/workflows/ci.yml:192-280`): gitleaks over the whole history with `.gitleaksignore` (`:206-219`), Semgrep `p/java p/typescript p/react p/secrets`, fails on any result (`:220-229`), Trivy on three jars and the UI lock file + `npm audit --omit=dev`, fails on High/Critical (`:258-280`). Counts only are printed (public repository).
2. Job `web-scan` (`ci.yml:284-346`): builds jars, writes an OpenAPI description from the controllers (`ApiDescriptionForScanTest`), runs `test-tools/web-scan/web-scan.mjs`: schema step, setup with demo files, demo step, starts the app in **LOCAL** mode with all five entity roles in headers (`web-scan.mjs:26-28,45-62`), ZAP baseline + API scan, fails on any High (`:86-98`).
3. Job `product-names` (`ci.yml:186-188`) runs `scripts/ci/check-product-names.sh` (names in `scripts/ci/product-names.txt`, `docs/` excluded).
4. `ci-passed` needs all of them (`ci.yml:349-356`).

## Features and rules (one entry each)
- **R27-C2: one entity's documents never land where another entity's are** — an entity's own main-destination folder may not be inside or hold another connection's folder (any entity; a retired one still counts for other entities) or LexaVault's own folders, after links and `..`; checked on save, on switching on and before each delivery (`inf/delivery/MainDestinationFolders.java:48-121`, `MainDestinationDeliveryAdapter.java:97-104`). The refusal names the reason, never the path. IN USE. Test: MainDestinationFoldersTest, MainDestinationDeliveryAdapterTest. LV-339: split folders are under the same rule, on save, on switching on and before each delivery (`DerivedDestinationDeliveryAdapter.java:214-219`). Test: IntegrationConnectionServiceTest, DerivedDestinationDeliveryAdapterTest.
- **Secure default mode is OIDC** — without a setting the app uses token sign-in. `SecurityProperties.java:11,16`; `application.yml:114`; `SecurityConfig.java:83,103` (`matchIfMissing=true`). IN USE. Test: `RequestContextResolverSecurityTest.securityModeDefaultsToOidcFailClosedDirection`.
- **LOCAL mode only in development builds** — a production build with LOCAL in any spelling does not start. `DevelopmentBuildOnly.java:44-49`. Hardening (0054/0113). IN USE. Test: `LocalModeDevelopmentBuildsOnlyTest` (production refuses, with or without key service, any case/spaces; dev build starts; plain files use the same check).
- **Token from header only; one token** — `OneBearerTokenResolver.java:15-32`. Task 0056. IN USE. Test: `OidcFilterChainTest.theTokenIsReadFromTheHeaderOnly`, `.aSecondTokenInAParameterIsRefused`.
- **No public "protected resource metadata" address** — Spring Security 7's filter removed. `SecurityConfig.java:102-104`. Task 0056. IN USE. Test: `OidcFilterChainTest.theProtectedResourceMetadataAddressIsNotThere`.
- **Token checks: signature, issuer, audience, time** — `SecurityConfig.java:110-121`. IN USE. Tests: `SignInTokenRulesTest` (unsigned, altered, other key/algorithm, other audience/issuer, out of time refused), `JwtBoundaryTest`.
- **Login-system keys cache 5 min / 15 min outage bridge** — `IssuerKeyCache.java:18-49`. Task 0056. IN USE. Test: `IssuerKeyCacheTest` (refetch after 5 min, bridge 15 min and no longer, unknown key fetched at once without dropping others).
- **401 body with reason category in log only** — `BearerTokenRefusalEntryPoint.java:47-102`. Task 0023 C5 (#252). IN USE. Test: `BearerTokenRefusalEntryPointTest` (each category; token never logged).
- **Browser protection headers** — nosniff, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, CSP `default-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'self'`, HSTS 1 year incl. subdomains (on https), both modes. `SecurityConfig.java:168-179`. Task 0051. IN USE. Test: `ResponseHeaderRulesTest.everyAnswerCarriesTheBrowserProtectionsInBothModes`.
- **CSRF off** — the API takes bearer tokens and sets no cookie, so cross-site form posts carry no credentials. `SecurityConfig.java:76,83`. IN USE. Test: `ResponseHeaderRulesTest.noCookieIsSetAndNoSessionIsKept`.
- **No server session** — `SessionCreationPolicy.STATELESS` in OIDC (`SecurityConfig.java:88`); LOCAL chain sets none but creates none (test proves no cookie). IN USE. Test: same as above.
- **CORS: listed origins only, no credentials** — `securedoc.security.cors.allowed-origins` (comma list); methods GET/POST/PUT/DELETE/OPTIONS; OIDC allows only `Authorization, Content-Type, X-Correlation-Id, X-Selected-Tenant-Id`; LOCAL also the identity headers; credentials false; max-age 1 h; only `/api/**`. `SecurityConfig.java:136-166`. IN USE. Test: `ResponseHeaderRulesTest.browserCallsComeFromTheListedOriginOnlyAndNeverWithCredentials`.
- **Refused origin is logged (safe form only)** — `CORS_ORIGIN_REJECTED origin=<scheme://host:port|unrecognised>`; empty list in OIDC logs `CORS_ALLOWED_ORIGINS_EMPTY` at start. `SecurityConfig.java:38-59,139-143`. Task 0023 C7 (#327). IN USE. Test: `OidcStartupAndCorsLoggingTest`.
- **Sign-in only through the stored connection** — `persistent-connection-enabled` true by default; false refuses everybody (`SHARED_ISSUER_REQUIRES_PERSISTED_CONNECTIONS`). `SecurityProperties.java:28-29`, `RequestContextResolver.java:245-247`. Task 0058. IN USE. Test: `SharedIssuerModeConfigurationTest`.
- **Entity admission by group grants** — an entity is admitted only with an ACTIVE connection AND a matching verified group grant; roles only from that entity's grants; group names compared exactly. Library `EntityMembershipResolver` via `OidcTenantMembershipResolver.java:83-89`. IN USE. Tests: `OidcTenantMembershipResolverTest` (isolation of roles, invalid grant not silent, inactive entity, other issuer, no groups), `RequestContextResolverSecurityTest.groupNamesAreComparedExactly`.
- **Entity must also be ACTIVE in LexaVault's own `tenants` row** — `PlatformIdentityReads.java:167-178`. IN USE. Test: `PlatformIdentityReadsTest`, `RequestContextResolverSharedIssuerTest.anInactiveEntityIsNeitherListedNorEnterable`.
- **A grant role must be a canonical entity role or an exact alias (USER, REVIEWER → Processor; APPROVER → Supervisor); anything else refuses (LV-AUT-007)** — `LexaVaultProduct.java:15-39`, `PlatformIdentityReads.java:104-113`. Task 0037. IN USE. Test: `PlatformIdentityReadsTest`.
- **Platform Operations never through an entity grant; only through a platform-wide grant, then in every ACTIVE entity** — `ProductEntityRoleCatalog.java:21-23`, `OidcTenantMembershipResolver.java:44-55,99-113`. Task 0054. IN USE. Test: `RequestContextResolverSharedIssuerTest.thePlatformRoleCannotComeThroughAnEntityGroup`, `RequestContextResolverSecurityTest.aPlatformWideGrantGivesThePlatformRoleInTheConfiguredEntity`.
- **Entity choice by header `X-Selected-Tenant-Id`, checked against admitted entities** — `RequestContextResolver.java:256-257`. Task 0058. IN USE. Test: `RequestContextResolverSharedIssuerTest` (one entity opens, two need a choice, forged/unknown choice refused).
- **Spoofed identity headers ignored in OIDC** — `RequestContextResolver.java:116-118` (LOCAL branch only reads them). IN USE. Test: `RequestContextResolverSecurityTest.oidcUsesVerifiedClaimsAndIgnoresSpoofedIdentityHeaders`.
- **Stable actor id = hash of issuer + subject** — `TrustedActorResolver.java:17-24`. Phase 1b. IN USE. Test: `ActorIdLibraryParityTest` (same ids as before; trimming is the one accepted difference).
- **Principal resolved once per request** — `RequestContextResolver.java:106-123,131-136`. Task 0037 step 0 (A1). IN USE. Test: `RequestContextResolverOncePerRequestTest`.
- **Machine path refuses a person's token** — `RequestContextResolver.java:231-239`, claims default from platform `PushCallerSettings.DEFAULT_USER_CLAIMS` (`SecurityProperties.java:21-23`), cannot be emptied (`:56-61`). Task 0054 (SEC-7). IN USE. Test: `RequestContextResolverSharedIssuerTest.aPersonsTokenIsNeverAMachineCaller` (lines ~300-332: a person's token is refused on the machine routes).
- **Machine entity = unique enabled PUSH_API/SCANNER connection with bearer-token auth for this client** — `PlatformIdentityReads.java:54-66,145-165`; unreadable table → null → refused (`:161-164`). Task 0075. IN USE. Test: `TenantBoundaryInterceptorTest.theMachineRoutesAskForAMachine`, `TenantDiscoveryBoundaryTest.externalIntakeUsesMachinePrincipalInsteadOfHumanPrincipal`.
- **Fixed role → capability map** — `ProductAuthorizationPolicy.java:14-76`. Processor: DASHBOARD_ACCESS, DOCUMENT_INTAKE, CASE_FIELD_SENSITIVE_VIEW, MANUAL_REVIEW, FINDING_DECISION, REDACTION_ADJUST, REVIEW_SUBMIT, EXPORT_RESEND. Supervisor: Processor's + PACKAGE_APPROVE_DELIVERY, PACKAGE_REPROCESS, PACKAGE_REMOVE_FROM_DASHBOARD. Business Admin: REPORT_EXECUTIVE_VIEW, REPORT_OPERATIONAL_VIEW, REPORT_EXPORT, COMPLIANCE_REPORT_SUMMARY, TENANT_POLICY_MANAGE, TENANT_IDENTIFIER_MANAGE. Report Viewer: REPORT_EXECUTIVE_VIEW. IT Admin: TENANT_INTEGRATION_MANAGE, TENANT_AUTH_MANAGE, TECHNICAL_EXCEPTION_VIEW, TECHNICAL_ADMIN_VIEW, TECHNICAL_RETRY, TECHNICAL_HOLD_MANAGE, AUDIT_VIEW, COMPLIANCE_REPORT_FULL. Platform Ops: TECHNICAL_EXCEPTION_VIEW, TECHNICAL_ADMIN_VIEW, AUDIT_VIEW, PLATFORM_DIAGNOSTICS, PLATFORM_OPERATIONS. Unknown names (ADMIN included) get nothing. Tasks 0017, 0028, 0061. IN USE. Test: `ProductAuthorizationPolicyTest` (each role, combinations, ADMIN and aliases give nothing). Matches `docs/product/AUTHORIZATION.md:18-42` (checked row by row).
- **Role name normalisation at the identity boundary** — `ProductRole.fromIdentityName` (`ProductRole.java:15-29`): USER/REVIEWER→Processor, APPROVER→Supervisor. IN USE (`ProductEntityRoleCatalog.java:17`, LOCAL headers `RequestContextResolver.java:360`). Test: `RequestContextResolverSecurityTest.legacyIdentityAliasesNormalizeImmediatelyToCanonicalRoles`.
- **Deny by default; every endpoint has a rule** — `CapabilityAuthorizationInterceptor.java:53-64`, `OpenEndpoint.java:9-35` (13 listed open endpoints; task 0154 added the scanner attention summary). Task 0110. IN USE. Tests: `EveryEndpointHasARuleTest` (>100 endpoints; none without a rule; open list = marks), `CapabilityAuthorizationInterceptorTest.anEndpointWithoutARuleIsRefusedEvenForTheWidestRoleAndRecordedOnce`.
- **Sign-in on every route (task 0145, REGISTER LV-012)** — the OIDC chain permits only `SecurityConfig.PUBLIC_PATHS` (`/actuator/health`, `/actuator/health/**`) and Spring's error dispatch; every other address, inside `/api/v1` or not, needs a valid token (401 otherwise). The browser app is served apart and signs in itself, so the server has no sign-in callback or page to open. IN USE. Tests: `OidcFilterChainTest.everyAddressNeedsSignInButTheHealthAddress`, `EveryEndpointHasARuleTest.everyHandlerIsUnderTheApi` (every handler mapping, not only those under `/api/v1`).
- **Capability refusals audited with route pattern only** — `CapabilityAuthorizationInterceptor.java:31-34,77-94` (route must match `[A-Za-z0-9/_\-{}.*:]{1,200}` or is `unknown`). Task 0018 A2. IN USE. Test: `CapabilityAuthorizationInterceptorTest.everyRefusalIsRecordedOnceAsDeniedWithCapabilityMethodAndRoutePatternOnly`.
- **Other 403s audited once (TENANT_BOUNDARY / SERVICE)** — `AccessDeniedAuditRecorder.java`. Task U022 step 0. IN USE. Test: `AccessDeniedAuditRecorderTest`.
- **Sign-in refusals logged with reason; audited only when entity and person are trusted** — `SecurityContextRefusalRecorder.java`, `SecurityContextException.attributedTo` (`SecurityContextException.java:41-44`). Task 0023 C5 (#239, #236). IN USE. Test: `GlobalExceptionHandlerSafeMessagesTest.anAttributedSignInRefusalIsAuditedWithItsReasonAndTheResponseStaysSafe`, `.aRefusalBeforeAnyEntityIsKnownIsLoggedOnly`, `OidcTenantDiscoveryControllerTest.anAdmittedEntityLeftOutOfTheChoicesIsAuditedWithItsReason`.
- **LexaVault's own words for every library admission reason** — `IdentityAdmissionMapping.message` (`IdentityAdmissionMapping.java:67-86`). Task 0037 step 0 (A3). IN USE. Test: `IdentityAdmissionMessagesTest`, `LvErrorCodeApiBodyTest.everyEnterpriseIdentityAdmissionReasonHasASignInCode`.
- **Every person sees the same 403 text for sign-in refusals** — body `SECURITY_CONTEXT_INVALID` + LV code title; developer message never sent (`GlobalExceptionHandler.java:71,203-216`; `SecurityContextException.java:13-14`). IN USE. Test: `GlobalExceptionHandlerSafeMessagesTest`.
- **Safe error bodies** — fixed title per LV code; `IllegalState`/`IllegalArgument`/unhandled: type and origin (class.method:line) logged, never message (`GlobalExceptionHandler.java:95-120,313-329,474-484`); header/parameter names echoed only if `[A-Za-z0-9_\-]{1,64}` (`:73,113-115`); `ApiErrorResponse.of` uses the code title as message (`api/dto/ApiErrorResponse.java:45-55`). Tasks 0023 B5/B7, 0025, 0026, 0057. IN USE. Tests: `GlobalExceptionHandlerSafeMessagesTest`, `GlobalExceptionHandlerTest`, `ClientMistakeResponsesTest`, `LvErrorCodeApiBodyTest`, `LvErrorCodeFollowupsTest`, `ReviewAlreadyDecidedHandlerTest`.
- **Validation `detail` may carry the thrower's own text for INT/SCN/CFG/LIC codes; intake case-field messages never** — `GlobalExceptionHandler.java:162-170`. Task 0026. IN USE. Test: `LvErrorCodeFollowupsTest.anIntakeCaseFieldRefusalNamesTheFieldNeverTheValueSent`, `.theThrowersOwnDetailComesFirstAndOtherAreasHaveNone`. See Suspects (relies on every thrower writing fixed text).
- **Only LexaVault-written messages pass** — `AuthoredMessages.isLexaVaultAuthored` (top stack frame in `com.securedoc.`) (`application/exception/AuthoredMessages.java:14-23`). Task 0023 B7 (#286). IN USE (`BusinessAdminConfigurationService.java:390,487`, `PlatformHealthService.java:288`). Test: `AuthoredMessagesTest`.
- **Tenant boundary: entity row exists and ACTIVE** — `TenantBoundaryGuard.java:18-24`. IN USE (interceptor, `CurrentUserController.java:35`, `ApproverOfThisRequest.java:40`). Test: `TenantBoundaryGuardTest`.
- **Only exact `GET /api/v1/me/tenants` skips the entity check** — `TenantBoundaryInterceptor.java:21-25`. IN USE. Test: `TenantDiscoveryBoundaryTest.onlyExactGetTenantDiscoveryCanBypassSelectedTenantBoundary`.
- **Last entity remembered, gives no access** — `LastEntityStore`, `EnteredEntityController`, discovery marks only an admitted one (`OidcTenantDiscoveryController.java:85-95`). Task 0058. IN USE. Test: `LastEntityPostgresTest`, `OidcTenantDiscoveryControllerTest.theEntityWorkedInLastIsMarkedAndNeverAddedWhenItIsNoLongerAllowed`, e2e `entitySwitch.spec.ts`.
- **Verified e-mail only for notifications** — `email_verified` must not be false (`RequestContextResolver.java:306-312`). Task 0059. IN USE (`OidcTenantDiscoveryController.java:108-109`). Test: `OidcTenantDiscoveryControllerTest.aSignInIsWrittenDownForNotificationsAndNeverStopsWithoutThem`.
- **Sign-in connection draft/test/switch/go back, nobody locked out** — see Flow E. Task 0058. IN USE. Test: `LoginConnectionServiceTest` (all 7 cases incl. another customer's draft and old screen out of reach, internal addresses refused, token never in answer/record), `EnterpriseIdentityAuthorizationContractTest`.
- **Read-only test of the active connection** — `SignInConnectionTest`. Task 0054. IN USE. Test: `SignInConnectionTestTest` (9 cases incl. http only locally under a development licence, internal and metadata addresses stopped, many clicks one call).
- **Platform outbound rules (installation, internal addresses, proxy, private CA)** — `OutboundRulesConfig.java:60-114`: `ON_PREMISES|HOSTED` required; hosted never allows internal addresses or sign-in-none; proxy user and password-secret go together; private CA must be an absolute path to a PEM bundle; bad setting stops start with `OUTBOUND_SETTINGS_INVALID` (no value in message). Tasks 0054, 0059, 0087. IN USE (test sign-in fetch `:55-58`; destination call engine `DestinationDeliveryConfig.java:47`; notifications). Test: `SignInConnectionTestTest.theOutboundSettingsAreCheckedAndInternalAddressesAreOffByDefault`.
- **App outbound address rule for integration connections (0110)** — https only and public addresses only, unless the host *name* is in the connection's allow-list (then any address and http too); address literals never allow-listed. `application/integration/OutboundAddressRule.java:51-144`. Checked on save (`IntegrationConnectionService.java:199-202`), in the draft test (`DraftConnectionTestService.java:116-120`), at delivery (`DestinationProfiles.java:196`, `DerivedDestinationDeliveryAdapter.java:130`) and polling (`HttpPollingSourceAdapter.java:173`). Task 0110. IN USE. Test: `OutboundAddressRuleTest`. **Changed in 0145 (REGISTER LV-004):** the allow-list no longer skips the checks. The name is always resolved; cloud metadata and link-local addresses (169.254/16, fe80::/10, fd00:ec2::254, 100.100.100.200) are refused for every host (`METADATA_ADDRESS`); other internal addresses only for listed names; https is required for listed hosts too, unless IT wrote the entry `http://host` (`OutboundAddressRule.plainHttpHosts`). The save audit says how many hosts are listed and how many allow plain http. Tests: `OutboundAddressRuleTest`, `IntegrationConnectionServiceTest`.
- **Metadata-address guard for connection tests** — `OutboundAddressGuard.java:25-82` (metadata host names, link-local, two fixed IPs, AWS IPv6). IN USE only in `DraftConnectionTestService.java:121-126` (bean `ApplicationServiceConfig.java:259`). Test: `DraftConnectionTestServiceTest`.
- **Tenant capability (feature) switch for document upload** — `CapabilityEnforcementService.require` (`CapabilityEnforcementService.java:20-27`) → 403 `CAPABILITY_DISABLED` / LV-AUT-010 (`GlobalExceptionHandler.java:279-287`). IN USE for `DOCUMENT_UPLOAD` only (`CreatePackageService.java:111`, `SubmitPackageService.java:55`, `UploadDocumentService.java:96`). Test: no direct test found (services mock it). See clean-up: the other 10 tenant capabilities do nothing.
- **Work gate: no change while the erase log is closed (503), reading goes on** — `WorkGateInterceptor.java:15-26`, `EraseLogWorkGate.java:37-77`; scheduled tasks skipped except heartbeats, IT notice and the work-folder sweep (task 0144) (`ScheduledWorkGate.java:27-51`). Task 0060. IN USE. Test: `ProtectionRulesTest` (borders the erase-log area).
- **Stored files always encrypted outside a LOCAL dev start; erase log never off; keyed outside LOCAL** — `FileProtectionConfig.java:27-51`, `LocalProtectionDefaults.java:33-48`, `EraseLogRulesConfig.java:14-27`. Task 0060. IN USE. Test: `ProtectionRulesTest`.
- **Test-role switch (LOCAL only)** — see Flow H. IN USE (dev). Test: `src/security/uiAuthorization.test.ts`, `RequestContextResolverSecurityTest.localModeRequiresExplicitAdminRoleInsteadOfDefaultingToAdmin`.
- **Retired ADMIN role refused** — gives no capability (`ProductAuthorizationPolicy.java:70-72`); `RoleAuthorizationInterceptor` would refuse it but is not registered. Test: `ProductAuthorizationPolicyTest.retiredAdminCannotGrantAnyCapabilities`, `RequestContextResolverSecurityTest.retiredAdminFailsClosedForLocalAndOidcAuthentication`.
- **Document download always refused** — `ArtifactDownloadController.downloadRedacted` throws 403 (open endpoint "always refused"). IN USE (route exists). Test: `PlatformOperationsAuthorizationContractTest.legacyRedactedDownloadIsAlwaysDenied`.
- **Secrets only as approved references** — `IntegrationSecretsConfig.java:17-20` (`AppSecretResolver::entityRef`), proxy password `AppSecretResolver.installRef` (`OutboundRulesConfig.java:77-84`). IN USE. Test: notifications/secrets area tests (border).

## Screens, API endpoints and jobs (endpoint/job/screen → class:line → what it does; who calls it; label)

Own endpoints of this area:
- `GET /api/v1/me` → `CurrentUserController.currentUser` (`api/controller/CurrentUserController.java:31-41`) → who am I, roles, capabilities, entity, zone. Called by `src/api/client.ts:161` and App start. OPEN. IN USE.
- `GET /api/v1/me/tenants` → `OidcTenantDiscoveryController.list` (`:78-102`). Called by App sign-in flow. OPEN. IN USE.
- `POST /api/v1/me/entity` → `EnteredEntityController.entered` (`api/identity/EnteredEntityController.java:37-50`). Called by `src/api/client.ts:169`. OPEN. IN USE.
- `GET|POST|PUT /api/v1/admin/enterprise-identity[/test-sign-in|/draft|/draft/discard|/draft/test-sign-in|/draft/activate|/rollback]` → `EnterpriseIdentityAdminController` (`:54-139`). Screen Admin › Sign-in (`IdentityArea.tsx`). TENANT_AUTH_MANAGE. IN USE.
- `GET /api/v1/admin/entities`, `POST …/{slotId}/activate|suspend|resume`, `PUT …/{slotId}/name|time-zone` → `EntitySlotController` (`:42-92`). Screen Admin › Entities (`src/studio/admin/EntitiesArea.tsx`, not read). TENANT_POLICY_MANAGE. IN USE.
- Command `--activate-first-entity` → `FirstEntityCommand.run` (`:177-189`). Called by install scripts (docs/install/SETUP.md). IN USE.
- Command `local-oidc-signin` → `com.securedoc.install.LocalOidcSignin.main` (`install/LocalOidcSignin.java:51-66`): writes the local OIDC sign-in file from the demo file. Called by `scripts/lib/LexaVaultTools.ps1:153`. IN USE (dev).

Every API endpoint and its rule (generated from all `@RestController` classes under `backend/*/src/main`, excluding the separate scan-bridge app; 183 handler methods; line = first annotation line of the method; "OPEN" = `@OpenEndpoint`):

(table appended below, section "Endpoint rule table")

Observations on the table:
- `ArtifactAccessRequestController.requestAccess/listRequests/getRequest` (`api/controller/ArtifactAccessRequestController.java:57,79,86`) have **no rule**. The controller exists only in LOCAL mode (`@ConditionalOnProperty(... "LOCAL")`, `:5-6`), which is why `EveryEndpointHasARuleTest` (it evaluates the condition with an empty environment) does not see it. In LOCAL mode the interceptor refuses them with NO_RULE, so a vault access request can never be made while `approve`/`deny` (`:97,117`) are reachable. SUSPECT/DOES NOTHING (vault area).
- `TENANT_INTEGRATION_MANAGE` (IT Admin) guards `PUT /api/v1/platform-admin/watched-folder/settings` and `POST /api/v1/platform-admin/watched-folder/scan` although the path says platform-admin. Test `PlatformOperationsAuthorizationContractTest.tenantItOnlyMayTriggerWatchedFolderScan` asserts this on purpose. IN USE (naming only).
- `PLATFORM_OPERATIONS` guards `GET /api/v1/support/diagnostic-bundle` (`SupportStatusController.bundle`; task 0271, owner 2026-12-07 01:11: the bundle is installation-wide, so it is our support's only; an IT admin's call is refused and audited by `CapabilityAuthorizationInterceptor`), matching AUTHORIZATION.md row "Diagnostic bundle".
- `COMPLIANCE_REPORT_FULL` guards `GET /api/v1/audit-records/count`. `COMPLIANCE_REPORT_SUMMARY` and `CASE_FIELD_SENSITIVE_VIEW` and `PLATFORM_DIAGNOSTICS` are checked inside code (`ComplianceReportController.java:94-98`, `CaseFieldCheckController.java:99,125`, `ApplicationServiceConfig.java:557`, `TechnicalExceptionController.java:55`).

Jobs: none in this area. `ScheduledWorkGate` wraps every scheduled job (`ScheduledWorkGate.java:36-89`).

Screens: sign-in / chooser / no-access (`src/App.tsx`), account menu test-role (`src/studio/AccountMenu.tsx:145-176`), Admin › Sign-in (`IdentityArea.tsx`), Admin › Entities (`EntitiesArea.tsx`). Only the auth/config/uiAuthorization files were read line by line.

## Settings and switches (name, where stored, where read, effect; label)
- `securedoc.security.mode` (`LOCAL|OIDC`, default OIDC) — `application.yml:114`, `application-local.yml:35`, `application-oidc-local.yml:6`; read `SecurityProperties.java:11-16`, `SecurityConfig.java:73,80,103`, `DevelopmentBuildOnly.java:34-37`, `LocalProtectionDefaults.java:45-48`, `ArtifactAccessRequestController` condition. IN USE.
- `securedoc.security.oidc.issuer-uri`, `.audience` — `application.yml:118-119`; read `SecurityConfig.java:111-112`, `OidcTenantMembershipResolver.java:79,88`, `LoginConnectionService.java:193-194`, `RequestContextResolver.java:210,217`. Required in OIDC. IN USE.
- `securedoc.security.oidc.provider-id` (default `customer-oidc`) — `application.yml:120`; read `SecurityConfig.java:128`, `OidcTenantMembershipResolver.java:78`, `RequestContextResolver.java:215`, `LoginConnectionService.java:192`. IN USE.
- `.username-claim`, `.email-claim`, `.display-name-claim`, `.roles-claim` (groups) — `application.yml:121-126`; read `SecurityConfig.java:129-133`; roles claim also `LoginConnectionService.java:150`. IN USE.
- `.machine-user-claims` — `application.yml:130`; read `RequestContextResolver.java:232`. Empty keeps the platform default. IN USE.
- `.persistent-connection-enabled` (default true; not in application.yml; set by `Start-LexaVault-OIDC.ps1:344`) — read `RequestContextResolver.java:151,209,245`, `OidcTenantMembershipResolver.java:87`. False refuses everyone. IN USE (as a "stop all sign-in" switch only).
- `.browser-client-id` — bound `SecurityProperties.java:27,41-42`; **getter never called** (search `git grep -n getBrowserClientId` → only its definition). DOES NOTHING. (The browser's client id comes from `VITE_OIDC_CLIENT_ID`, `auth.ts:328`; the stored connection's from the library.)
- `securedoc.security.cors.allowed-origins` — `application.yml:116`, `application-local.yml:37`, `application-oidc-local.yml:8`; read `SecurityConfig.java:139`. IN USE.
- `securedoc.demo.tenant-id`, `.actor-id` — `application.yml:109-111`; read `RequestContextResolver.java:88-97` (LOCAL fallbacks). IN USE (dev).
- `platform.outbound.installation`, `.allow-internal-addresses`, `.allow-sign-in-none`, `.private-ca-file`, `.proxy.host/.port/.bypass/.user/.password-secret` — `application.yml:84-86` (first two); read `OutboundRulesConfig.java:60-110`. IN USE.
- `securedoc.secrets.directory` — read `OutboundRulesConfig.java:46-48`. IN USE.
- `securedoc.storage.file-protection` — always decided by `LocalProtectionDefaults` (`:239-260`); a value set by hand has no effect (comment `:237`). DOES NOTHING as a user setting (by design).
- `platform.erase-log.enabled`, `.keyed`, `.location` — `EraseLogRulesConfig.java:17-25`, `LocalProtectionDefaults.java:38-41`. IN USE (erase-log area).
- Frontend: `VITE_SECURITY_MODE` (default LOCAL in dev builds, OIDC otherwise), `VITE_OIDC_ISSUER`, `VITE_OIDC_CLIENT_ID`, `VITE_OIDC_SCOPE`, `VITE_OIDC_REDIRECT_URI` — `src/api/auth.ts:2,319-337`. IN USE. Task 0277: the sign-in values are taken first from `ui/config.json`, written at install (`src/api/runtimeSignIn.ts:42-79` checks it; read before the first screen, `src/main.tsx:32`); wrong settings refuse sign-in with a plain message (`src/App.tsx:266`) and never fall back to the build's values; no file: the build's values as before.

## Database tables used (table → read/written where; columns never read or never written)
- `idn_login_connection`, `idn_login_connection` history, `idn_entity`, `idn_customer`, `idn_group_grant`, `idn_platform_grant`, `idn_grant_history` (platform-identity library tables, schema owned by the library) — read via `PostgresIdentityLookup`, `PostgresMachineEntityBindings` (`PlatformIdentityReads.java:77-80`), `PostgresLoginConnectionStore` (`LoginConnectionsConfig.java:20-22`, `PlatformIdentityAdminReads.java:43-47`), `PostgresGrantHistory` (`PlatformIdentityAdminReads.java:50-54`), `PostgresEntityStore` (`EntitySlotStore.java:53-55`), `PostgresGroupGrantStore` (`EntitySlotStore.java:84-85`); direct SQL `select tenant_id from idn_customer` (`EntitySlotStore.java:63-74`), `idn_entity` (`PlatformIdentityAdminReads.java:36-39`, `EntitySlotStore.java:138-141`). Written by the library (drafts, activation, slots) through `LoginConnections` and `SlotActivation`/`EntityTimeZones`.
- `tenants` — read `PlatformIdentityReads.java:57,173`, `EntitySlotStore.java:123,129,138`; written `EntitySlotStore.mirror` (`:105-111`).
- `tenant_capabilities` — written on first activation `EntitySlotStore.java:114-117`; read by `TenantMapper` (persistence area) into `TenantCapabilityProfile`. Only `DOCUMENT_UPLOAD` is ever checked (see clean-up).
- `integration_connections` — read for machine binding (`PlatformIdentityReads.java:54-63`): columns `tenant_id, enabled, purpose, provider_type, authentication_type, client_principal`.
- `person_last_entity` (changelog `061-person-last-entity.xml`) — read `LastEntityStore.java:27-30`, written `:33-42`. All three columns read and written.
- `tenant_redaction_policies` (through `TenantRedactionPolicyRepository`) — default row saved on first activation (`EntitySlotService.java:201-203,218`).
- `audit_records` (through `AuditService`) — written by every refusal and admin step above.
- `enterprise_identity_connections` — created 032, columns added 033/034, **dropped by 062** (`062-drop-old-identity-connections.xml:16-39`). Still read only by the one-off `IdentityMigration` (`install/IdentityMigration.java:140-142`) when it exists.
- `enterprise_identity_connection_history` — created 032 (`032-…xml`); 062 comment says "Nothing reads or writes it" (`062:13-14`). Search `git grep -n enterprise_identity_connection_history -- backend | grep /main/` → only changelogs. Never read, never written (kept as history). OUT OF DATE (retired table, cleanup candidate per the owner's retired-tables approach).
- `tenant_oidc_group_grants` — created 036; read only by `IdentityMigration` (`:121,152`); runtime reads replaced by `idn_group_grant` (`PlatformIdentityReads.java:92-97`). Never written by main code. Retired.

## Borders (what this area hands to / receives from other areas, with file:line)
- **Detection**: none.
- **Audit area**: refusals and admin steps call `AuditService.recordDenied/recordSuccess/recordFailure/recordDeniedIndependently` (`CapabilityAuthorizationInterceptor.java:57,70`, `AccessDeniedAuditRecorder.java:58`, `SecurityContextRefusalRecorder.java:58`, `EnteredEntityController.java:55`, `LoginConnectionService.java:239-241`, `EntitySlotService.java:245-255`, `EnterpriseIdentityAdminController.java:79-84`). Display name bound by `RequestActorDisplayName` (`RequestContextResolver.java:114,191,262,138`).
- **Error codes area**: `LvErrorCodes.forAdmissionReason/of/auditDetail/forPlatformFailure/forDetailOrFallback` (`application/error/LvErrorCodes.java`), `LvErrorCode` (domain/error), `PlatformRefusals.codeOf` (`api/error/PlatformRefusals`). `TechnicalDependencyException` (application/exception, read only for its message handling: messages are generic, `TechnicalDependencyException.java:10`) belongs to the failure-handling area.
- **Observability**: `RequestCorrelationFilter` (`api/observability/RequestCorrelationFilter.java:19-50`) gives the correlation id (a client-sent UUID is kept); `StructuredLogContext` MDC (`RequestContextResolver.java:120-121`).
- **Integrations / outbound (area 06)**: `OutboundAddressRule` and `OutboundAddressGuard` are called by `IntegrationConnectionService.java:199`, `DraftConnectionTestService.java:116-126`, `DestinationProfiles.java:196`, `HttpPollingSourceAdapter.java:173`, `DerivedDestinationDeliveryAdapter.java:130`. The platform `Outbound` bean (`OutboundRulesConfig.java:50-53`) is used by `DestinationDeliveryConfig.java:47` and notifications (`AppSecretResolver` users: `EntityMailServers`, `LexaVaultNotificationsConfig`, `NotificationSettingsService`).
- **Intake**: machine routes (`MachineRoutes`), `IntakeSpaceInterceptor` registered in `WebMvcConfig.java:38-39`, `SenderCertificateInterceptor` in `:41-42` (task 0309b); `IntakeBusyException` 429 (`GlobalExceptionHandler.java:181-189`).
- **Licensing**: `PlatformLicence` → `EntitySlotService.licensedSlots` (`:93-101`); `PlatformLicensingConfig.java:24-43` uses `EntitySlotStore.active` and `withStore`. `LicenceBuild` decides development build (`DevelopmentBuildOnly.java:26-31`). `LicenseEnforcementException` handler (`GlobalExceptionHandler.java:123-133`).
- **Notifications**: `NotificationPeople.signedIn` (`OidcTenantDiscoveryController.java:105-110`); `ApproverOfThisRequest.java:40` uses `TenantBoundaryGuard`.
- **Erase log / storage (task 0060)**: `api/protection/*` (EraseLogCheck, EraseLogRulesConfig, EraseLogWorkGate, FileProtectionConfig, LocalProtectionDefaults, ScheduledWorkGate, WorkGateInterceptor) — read in full here but they belong functionally to the erase-log/storage area; only the "LOCAL only in dev builds" link (`FileProtectionConfig.java:39-46` → `DevelopmentBuildOnly`) is security.
- **Install/setup**: `install/IdentityMigration.java` (254 lines; one-off copy of old tables to `idn_`) and `install/LocalOidcSignin.java` (read). `IdentityMigration` read only to line 80 — belongs to the install area.
- **Scan bridge (separate app)**: `backend/securedoc-scan-bridge/.../config/BridgeRequestSecurityFilter.java` and its own endpoints (`ScanBridgeController`) have their own guard; not mapped here.
- **Vault**: `ArtifactAccessRequestController` (LOCAL only) — see Suspects.
- **Case fields**: `CASE_FIELD_SENSITIVE_VIEW` checked in `CaseFieldCheckController.java:99,125` and `ApplicationServiceConfig.java:557`.

## Delete / clean-up candidates (NOT CALLED, DOES NOTHING, DUPLICATE, OUT OF DATE, each with evidence)
- **`RequireRole` + `RoleAuthorizationInterceptor`** (`security/RequireRole.java`, `security/RoleAuthorizationInterceptor.java`) — NOT CALLED. Interceptor not registered (`WebMvcConfig.java:29-37`); `git grep -n "RequireRole\|RoleAuthorizationInterceptor"` → only the two files and docs (`docs/work/0022-failure-inventory.md:354`, `docs/work/0110-report.md:9` already call it dead).
- **`SecurityProperties.Oidc.browserClientId`** — DOES NOTHING (getter unused; search above).
- **`OidcTenantMembershipResolver.select` / `selectOnlyIfUnambiguous`** (`:142-148`) — NOT CALLED in main (only `OidcTenantMembershipResolverTest.java:48-50,112-113`); `RequestContextResolver` uses the library `EntitySelection` directly (`:66,256-257`). DUPLICATE of that.
- **`IdentityAdmissionMapping.refusingAsSecurityContext(Runnable)`** (`:88-93`) — NOT CALLED in main (only `IdentityAdmissionMessagesTest.java:51`).
- **`SecurityContextException(String)` one-argument constructor** (`:25-27`, reason `UNSPECIFIED`) — NOT CALLED in main (only `AccessDeniedAuditRecorderTest.java:148`). Comment itself says "nothing in LexaVault should produce it any more" (`SecurityContextException.java:18`).
- **`AuthenticatedPrincipal.toTenantContext` and record `TenantContext`** (`application/context/AuthenticatedPrincipal.java`, `TenantContext.java`) — NOT CALLED (search `toTenantContext\|TenantContext\b` in main → only definitions). **Removed in 0143.**
- **`CorsConfig`** (`api/config/CorsConfig.java`, profiles local/demo) — DUPLICATE of `SecurityConfig.corsConfigurationSource` (which already allows `http://localhost:5173` via `application-local.yml:37`), and broader (`allowedHeaders("*")`). No `demo` profile file exists (`ls backend/securedoc-api/src/main/resources`). Comment says "NOT intended for production use".
- **Tenant capabilities other than `DOCUMENT_UPLOAD`** (`domain/tenant/Capability.java:13-41`) — DOES NOTHING. OCR_PROCESSING, SENSITIVE_DATA_DETECTION, REDACTION, HUMAN_REVIEW, VAULT, AUDIT are stored (`EntitySlotStore.java:40-42,114-117`, `DemoAppRecords.java:52-54`, `TenantCapabilityProfile.defaultProfile`) but never checked; AI_PROCESSING, AGENT_AUTOMATION, API_INTAKE, FOLDER_INTAKE are never used at all (count of `Capability.<NAME>` in main = 0). `CapabilityStatus.TRIAL/PENDING_CONFIGURATION` have no writer found. Only `capabilityEnforcement.require(tenant, Capability.DOCUMENT_UPLOAD)` exists (3 calls).
- **`PolicyId`, `PolicyVersionId`** (`domain/identity`) — used only by `domain/policy/Policy|PolicyVersion|PolicyDecisionRecord`, which no main class imports (`git grep -n "import com.securedoc.platform.domain.policy.Policy;"` → nothing; `PolicyVersion`/`PolicyDecisionRecord` referenced nowhere outside `domain/policy`). Probably NOT CALLED (unsure: wildcard imports were not searched exhaustively; domain area to confirm).
- **Retired tables** `enterprise_identity_connection_history` (never read/written) and `tenant_oidc_group_grants` (read only by the one-off migration) — OUT OF DATE; candidates for the retired-tables cleanup pass, after `IdentityMigration` is retired.
- **`docs/security/IDENTITY_AND_TENANCY.md`** — OUT OF DATE: says Enterprise Identity library `0.2.0` (`:13`), "explicit external group mapping" (`:27`), and "if persistent connection lookup is disabled, a configured OIDC tenant binding may supply the internal tenant … legacy tenant claim … fallback" (`:41`). Code since task 0058 has no such path: disabled lookup refuses everyone (`RequestContextResolver.java:245-247`), roles come only from `idn_` grants. Also "`ADMIN` is explicit-only" (`:68`) while code gives ADMIN nothing. Its lifecycle section (`:72-80`, "freshness window", "recovery … startup rules") describes the R1 design, not `LoginConnections` (unsure which parts the library still does). **Fixed in 0143.**
- **Audit action naming**: start, save and discard of a draft are all recorded as `ENTERPRISE_IDENTITY_DRAFT_SAVED` (`LoginConnectionService.java:106,113,131`); only the `code=` in the detail tells them apart. Minor OUT OF DATE/clarity.

## Suspect bugs, gaps and risks (with evidence)
1. **Allow-listed host bypasses every address check, cloud metadata included** (area 06 border). `OutboundAddressRule.check` returns "allowed" as soon as the host name is in the connection's allow-list (`OutboundAddressRule.java:71-72`), before any resolution. The metadata guard (`OutboundAddressGuard`) runs only in the draft connection test (`DraftConnectionTestService.java:121-126`), not at save, delivery or polling. An IT Admin (or anyone who can edit a connection) can allow-list a name that resolves to `169.254.169.254` and the real delivery/polling call will go there. The platform `Outbound` rules say "no cloud-metadata or link-local address ever" (`OutboundRulesConfig.java:24-25`), so the two guards disagree. SUSPECT. **FIXED in 0145 (LV-004).**
2. **Check-then-connect (DNS rebinding) on app-side delivery/polling** — `OutboundAddressRule` resolves the name, then the HTTP client resolves again on connect (`DerivedDestinationDeliveryAdapter.java:130-131` returns `URI.create(c.endpoint())`; `OutboundAddressGuard.java:15` says so explicitly). The platform `Outbound` pins the connection (`OutboundRulesConfig.java:25`); the app-side HTTP clients do not (unsure for `DestinationProfiles`, which feeds the platform `CallEngine`). SUSPECT. Known risk after 0145 (REGISTER LV-038, owner 14:23): the rule is checked right before each request, but the HTTP client resolves again; the fix is a client with our own resolver.
3. **LOCAL-only vault access requests can never be made** — `ArtifactAccessRequestController` request/list/get have no rule (deny by default refuses them) while approve/deny exist (`ArtifactAccessRequestController.java:5-6,57,79,86,97,117`). `EveryEndpointHasARuleTest` misses it because the class is conditional on LOCAL. Either delete the controller (owner 0117 removed old screens) or give it rules. SUSPECT / DOES NOTHING.
4. **Validation messages are sent to the caller for INT/SCN/CFG/LIC codes** — `GlobalExceptionHandler.java:153,162-170` sends `ex.getMessage()` as `detail` (and as part of `message` for LV-CFG-001, `ApiErrorResponse.java:48-50`). Safe only if every thrower writes fixed text. Example that quotes configuration words: `IntegrationConnectionService.java:201` ("endpoint: " + fixed refusal words: safe). No automated check covers all throwers. Risk of a future leak; unsure today.
5. **Grant role misconfiguration answers 409 "INVALID_STATE"** — `PlatformIdentityReads.activeGrants` throws `CodedStateException(AUT_007)` (`:403-404`), not an `IdentityAdmissionException`, so `refusingAsSecurityContext` does not catch it and `handleIllegalState` answers 409 (`GlobalExceptionHandler.java:313-319`), unaudited as a sign-in refusal. Fails closed, but a sign-in problem shows as a state conflict. Unsure whether `LvErrorCodes.of` gives AUT-007 here (likely, `CodedStateException` carries it).
6. **`TenantInactiveException` handler is mostly unreachable from requests** — the tenant boundary catches it (it is an `IllegalStateException`) and turns it into LV-AUT-003 (`TenantBoundaryGuard.java:21-23`), so a person in a suspended entity gets "No access to this entity", not the dedicated LV-AUT-005 of `GlobalExceptionHandler.java:289-297` (only reachable from services that call `resolveAndValidate` directly, `CreatePackageService.java:110` etc., after the interceptor already passed). Behaviour is closed; the code shown differs from the comment "#264: 403 with its own code".
7. **Platform Operations may name any entity id** in platform endpoints (`BrandingController.java:43-80`, `SupportIncidentController.java:123-131`, processing-storage overrides) without a check that the id is one of the customer's entities the person is admitted to. Acceptable with one customer per installation (`EntitySlotService.activateFirst` assumes one, `EntitySlotService.java:178-182`); a risk if a database ever holds several customers.
8. **The web scan covers LOCAL mode only** — `web-scan.mjs:55` starts `--spring.profiles.active=local`, so the OIDC filter chain (`oidcSecurityFilterChain`), its CORS header list and 401 path are never scanned by ZAP; the Platform Operations role is not in the scan's roles (`web-scan.mjs:28`), so platform endpoints are only scanned as refusals. Gap.
9. **No API rate limiting or lockout** — search `git grep -n -i "ratelimit\|rate-limit\|RateLimiter\|bucket4j\|TooManyRequests"` in main: only outbound AI/export 429 handling and the intake space stop (`IntakeSpaceInterceptor`, 429 when the disk is low). Repeated failing token or test-sign-in calls are not throttled (test sign-in is limited to one at a time and a 10 s cache, `SignInConnectionTest.java:35,68-71`; draft test one at a time, `LoginConnectionService.java:144`). Gap (owner decision needed; the login system itself limits passwords).
10. **Browser tokens in `sessionStorage`** (`auth.ts:2-8,213-225`) — readable by any script on the page. No Content-Security-Policy for the screens was found in the repo (`grep -i content-security frontend/securedoc-ui/index.html` → none; the API's CSP applies to API answers only). How screens are served in production: unsure (not found in `docs/install`). Gap.
11. **Correlation id chosen by the client** — any UUID in `X-Correlation-Id` is kept (`RequestCorrelationFilter.java:30-49`) and written into audit records. Not identity, but a caller can make records share another request's id. Minor.
12. **`LoginConnectionService.asThisServerSignsIn` compares the issuer text exactly** (`:193`): a trailing "/" difference between the setting and the stored connection would refuse switching with SIGN_IN_SETTINGS_DIFFER. Unsure whether the library normalises.
13. **One global lock for draft tests** (`LoginConnectionService.java:61`) and an unbounded per-connection answer map (`SignInConnectionTest.java:52`) — fine for one customer; noted only.
14. **PUBLIC REPOSITORY RULE**: no secrets found in main code (`git grep` for password/secret/key/token literals in `backend/*/src/main` and `frontend/securedoc-ui/src` → only an enum label in `destinationRules.ts:13`; no private keys). The product-name guard checks only the owner's other product names (`scripts/ci/product-names.txt` line 1); it does not check third-party product names. Third-party names seen outside docs: Keycloak in CI and dev scripts (`.github/workflows/install-proof.yml:179-219`, `Test-LexaVault-OidcSessionContinuity.ps1:7-75`) as the throwaway test login system; Liquibase `author="openai"` in 9 changelog files (e.g. `033-enterprise-identity-admin.xml:5`, `034-…:5`, `011-…:7,19,26`) — cannot be changed without Liquibase treating them as new change sets. The "OpenAI-compatible" AI adapter names a protocol (AI area). Whether these breach the rule is an owner call; flagged, not decided. Decided: every `author="openai"` becomes `nexzenai`, edited directly because nothing is in production (the local database needs one owner-run command or a rebuild); other companies' names are removed; outside tools are named only where a customer chooses them in settings (owner, 29 Nov). [TO BUILD: owner Q4]

## Tests (test classes for this area and what each proves; important behaviour with no test)
Backend, `backend/securedoc-api/src/test/java/com/securedoc/platform/api/`:
- `security/EveryEndpointHasARuleTest` — every `/api/v1` handler has `@RequireCapability` or is `@OpenEndpoint`, and the open list equals `OpenEndpoint.LISTED`. (Misses LOCAL-only controllers, Suspect 3.)
- `security/CapabilityAuthorizationInterceptorTest` — role boundaries through the interceptor; refusal recorded once with capability/method/route; no-rule endpoint refused for the widest role; open endpoint passes.
- `security/AuthorizationEndpointContractTest`, `DocumentLifecycleRoleBoundaryContractTest`, `EnterpriseIdentityAuthorizationContractTest`, `IntegrationAuthorizationContractTest`, `ManualFallbackAuthorizationContractTest`, `PlatformOperationsAuthorizationContractTest`, `ExportResendAuthorizationTest`, `controller/SupportIncidentControllerAuthorizationTest`, `operations/ReportsAuthorizationContractTest`, `platform/PlatformHealthAuthorizationContractTest` — the endpoint contract tests: each named endpoint carries the expected capability; vault controllers LOCAL only; redacted download always denied; cross-tenant support override only for Platform Ops.
- `security/ProductAuthorizationPolicyTest` — the role→capability map per role and combined; ADMIN and aliases give nothing.
- `security/RequestContextResolverSecurityTest` — default OIDC; spoofed headers ignored; stored-connection entity; ADMIN refused; aliases normalised; platform-wide grant; exact group names.
- `security/RequestContextResolverSharedIssuerTest` — one/two entities, choice, forged choice, inactive entity, discovery, platform role not via entity group.
- `security/RequestContextResolverOncePerRequestTest` — stores read once per request; refusals not cached.
- `security/oidc/OidcTenantMembershipResolverTest`, `IdentityAdmissionMessagesTest`, `ActorIdLibraryParityTest`, `SharedIssuerModeConfigurationTest` — admission rules, words, actor ids, no switch-off setting.
- `security/BearerTokenRefusalEntryPointTest`, `JwtBoundaryTest`, `SignInTokenRulesTest`, `IssuerKeyCacheTest`, `OidcFilterChainTest` — token checks, 401 categories, key cache, Spring Security 7 differences.
- `security/ResponseHeaderRulesTest` — headers in both modes, CORS rules, no cookie/session.
- `security/OidcStartupAndCorsLoggingTest` — CORS refusal and empty-list logging.
- `security/LocalModeDevelopmentBuildsOnlyTest` — LOCAL refused in production builds.
- `security/TenantBoundaryGuardTest`, `TenantBoundaryInterceptorTest`, `TenantDiscoveryBoundaryTest`, `AccessDeniedAuditRecorderTest`.
- `security/ApiDescriptionForScanTest` — writes the OpenAPI description used by the web scan; every endpoint is in it.
- `identity/LoginConnectionServiceTest`, `identity/SignInConnectionTestTest` — Admin › Sign-in rules (Flow E). `identity/StoredLicenceKeyAccess` is a test helper.
- `controller/OidcTenantDiscoveryControllerTest`, `controller/GrantHistoryAndSignInViewTest` — discovery, last entity, notifications; grant history needs AUDIT_VIEW.
- `exception/GlobalExceptionHandlerTest`, `GlobalExceptionHandlerSafeMessagesTest`, `ClientMistakeResponsesTest`, `LvErrorCodeApiBodyTest`, `LvErrorCodeFollowupsTest`, `ReviewAlreadyDecidedHandlerTest` — error statuses, codes, no leaked text.
- `protection/ProtectionRulesTest` — key service / erase log / work gate rules.
- Install (PostgreSQL, need `ThrowawayDatabase` URL): `install/EntitySeparationAppPostgresTest` (every endpoint, other entity's ids, nothing seen or changed — task 0051), `EntitySlotsPostgresTest`, `FirstEntityPostgresTest`, `LastEntityPostgresTest`, `IdentityMigrationPostgresTest`, `PlatformIdentityReadsPostgresTest`, `LocalOidcSigninTest`.
- Infrastructure: `infrastructure/identity/PlatformIdentityReadsTest`. Application: `application/exception/AuthoredMessagesTest`, `application/integration/OutboundAddressRuleTest`, `DraftConnectionTestServiceTest`.
- Frontend: `src/security/uiAuthorization.test.ts`, `policyCapabilities.test.ts`, `e2ePorts.test.ts`, `uiFrameworkContract.test.ts`; OIDC browser suites `frontend/securedoc-ui/e2e-oidc/*.spec.ts` (e.g. `signinRace`, `entitySwitch`, `adminSignIn`, `adminEntities`, `idpErrorConsole`); script `Test-LexaVault-OidcSessionContinuity.ps1` (manual, needs a local login system).
Behaviour with no test found: `CapabilityEnforcementService` (only mocked); allow-listed host resolving to a metadata address at delivery (Suspect 1); OIDC mode under the web scan (Suspect 8); `CorsConfig` interplay in local profile.

## Files read (every main file, with line count)
backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/: AccessDeniedAuditRecorder.java 73, BearerTokenRefusalEntryPoint.java 113, CapabilityAuthorizationInterceptor.java 95, DevelopmentBuildOnly.java 50, IssuerKeyCache.java 93, MachineRoutes.java 24, OneBearerTokenResolver.java 33, OpenEndpoint.java 34, ProductAuthorizationPolicy.java 87, ProductRole.java 30, RequireCapability.java 12, RequireRole.java 20, RoleAuthorizationInterceptor.java 53, SecurityConfig.java 174, SecurityContextRefusalRecorder.java 83, SecurityMode.java 6, SecurityProperties.java 76, TenantBoundaryGuard.java 25, TenantBoundaryInterceptor.java 33, UserCapability.java 36; oidc/IdentityAdmissionMapping.java 94, oidc/OidcTenantMembershipResolver.java 149, oidc/ProductEntityRoleCatalog.java 24, oidc/TrustedActorResolver.java 25.
api/context/: RequestContextResolver.java 367, SecurityContextException.java 59.
api/identity/: EnteredEntityController.java 57, EnterpriseIdentityAdminController.java 168, EntitySlotController.java 92, EntitySlotService.java 280, FirstEntityCommand.java 64, LoginConnectionService.java 248, LoginConnectionsConfig.java 28, OutboundRulesConfig.java 115, SignInConnectionTest.java 93, StoredLicenceKey.java 63.
api/protection/: EraseLogCheck.java 55, EraseLogRulesConfig.java 33, EraseLogWorkGate.java 78, FileProtectionConfig.java 52, LocalProtectionDefaults.java 60, ScheduledWorkGate.java 88, WorkGateInterceptor.java 27.
api/exception/GlobalExceptionHandler.java 519; api/dto/ApiErrorResponse.java 70; api/config/WebMvcConfig.java 38, CorsConfig.java 32, IntegrationSecretsConfig.java 26; api/controller/OidcTenantDiscoveryController.java 120, CurrentUserController.java 41.
backend/securedoc-infrastructure/.../infrastructure/identity/: EntitySlotStore.java 153, LastEntityStore.java 46, LexaVaultProduct.java 40, PlatformIdentityAdminReads.java 55, PlatformIdentityReads.java 186.
backend/securedoc-application/.../application/exception/: ApplicationException.java 49, AccessDeniedException.java 19, AuthoredMessages.java 24, CapabilityNotEnabledException.java 20, TenantBoundaryDeniedException.java 20, TenantInactiveException.java 11, NotFoundException.java 37, ValidationException.java 49, PersonFacingStateException.java 19, IntakeBusyException.java 17, IntakeConflictException.java 5, IntakeExpiredException.java 5, IntakeValidationException.java 21, ReviewAlreadyDecidedException.java 18, TechnicalDependency.java 18, TechnicalFailureCode.java 67 (TechnicalDependencyException.java 196: skimmed for message handling only, failure area).
application/context/: AuthenticatedPrincipal.java 43, TenantContext.java 24; application/service/: TenantContextService.java 42, CapabilityEnforcementService.java 28; application/integration/: OutboundAddressGuard.java 83, OutboundAddressRule.java 109.
backend/securedoc-domain/.../domain/identity/ (14 id records, 413 lines in all: 12 identical patterns of 32 lines, BusinessRecordId 14, IntegrationConnectionId 15); domain/tenant/: Capability.java 52, CapabilityStatus.java 19, TenantCapabilityProfile.java 100.
backend/securedoc-api/src/main/java/com/securedoc/install/LocalOidcSignin.java 134 (IdentityMigration.java 254: lines 1-80 only, install area).
Resources: application-oidc-local.yml 8; security, outbound and demo sections of application.yml (lines 55-127); db/changelog 032 (46), 033 (16), 034 (12), 036 (20), 061 (24), 062 (71).
CI and tools: .github/workflows/ci.yml 356 (security-scans, web-scan, product-names, ci-passed jobs read), test-tools/web-scan/web-scan.mjs 107, .gitleaksignore 10, .trivyignore 3, scripts/ci/check-product-names.sh 50.
Frontend: src/api/auth.ts 358, src/api/config.ts 48, src/security/uiAuthorization.ts 28 (App.tsx, AccountMenu.tsx: auth/role parts only).
Docs checked against code: docs/product/AUTHORIZATION.md 111 (matrix matches), docs/security/IDENTITY_AND_TENANCY.md 84 (out of date).

## Endpoint rule table
| Capability (rule) | Method and route | Controller.method : line of first annotation |
|---|---|---|
| AUDIT_VIEW | `GET /api/v1/audit-records` | AuditController.listAuditRecords :93 |
| AUDIT_VIEW | `GET /api/v1/audit-records/export` | AuditController.exportAuditRecords :115 |
| AUDIT_VIEW | `GET /api/v1/audit-records/grant-history` | GrantHistoryController.list :57 |
| COMPLIANCE_REPORT_FULL | `GET /api/v1/audit-records/count` | AuditRecordCountController.count :38 |
| DASHBOARD_ACCESS | `GET /api/v1/me/case-view` | CaseViewController.read :33 |
| DASHBOARD_ACCESS | `GET /api/v1/operations/dashboard` | OperationsController.dashboard :59 |
| DASHBOARD_ACCESS | `GET /api/v1/operations/processing-pause` | ProcessingPauseController.pause :39 |
| DASHBOARD_ACCESS | `GET /api/v1/packages` | PackageController.listPackages :275 |
| DASHBOARD_ACCESS | `GET /api/v1/packages/{packageId}` | PackageController.getPackageDetail :231 |
| DASHBOARD_ACCESS | `GET /api/v1/packages/{packageId}/batches` | CaseBatchHistoryController.history :79 |
| DASHBOARD_ACCESS | `GET /api/v1/packages/{packageId}/export-jobs` | ExportJobController.caseExport :70 |
| DASHBOARD_ACCESS | `GET /api/v1/packages/{packageId}/lifecycle` | PackageLifecycleController.getLifecycle :57 |
| DASHBOARD_ACCESS | `PUT /api/v1/me/case-view` | CaseViewController.save :41 |
| DOCUMENT_INTAKE | `GET /api/v1/intake/case-instructions` | CaseInstructionsController.setting :47 |
| DOCUMENT_INTAKE | `GET /api/v1/intake/identifier-definitions` | IntakeConfigurationController.definitions :24 |
| DOCUMENT_INTAKE | `POST /api/v1/packages` | PackageController.createPackage :99 |
| DOCUMENT_INTAKE | `POST /api/v1/packages/{packageId}/documents` | PackageController.uploadDocument :129 |
| DOCUMENT_INTAKE | `POST /api/v1/packages/{packageId}/submit` | PackageController.submitPackage :159 |
| EXPORT_RESEND | `GET /api/v1/export-jobs/waiting-for-you` | ExportJobController.waitingForYou :43 |
| EXPORT_RESEND | `POST /api/v1/export-jobs/resend` | ExportJobController.resend :51 |
| EXPORT_RESEND | `POST /api/v1/export-jobs/resend-all` | ExportJobController.resendAll :60 |
| FINDING_DECISION | `POST /api/v1/findings/{findingId}/confirm` | FindingReviewController.confirmFinding :47 |
| FINDING_DECISION | `POST /api/v1/findings/{findingId}/dismiss` | FindingReviewController.dismissFinding :68 |
| FINDING_DECISION | `POST /api/v1/packages/{packageId}/case-field-check/decision` | CaseFieldCheckController.decide :106 |
| FINDING_DECISION | `POST /api/v1/review-items/{findingId}/confirm` | FocusedReviewController.confirm :97 |
| FINDING_DECISION | `POST /api/v1/review-items/{findingId}/dismiss` | FocusedReviewController.dismiss :107 |
| FINDING_DECISION | `POST /api/v1/review-items/{findingId}/page-checked` | ReviewPageCheckController.pageChecked :43 |
| FINDING_DECISION | `POST /api/v1/review-items/finish-page` | ReviewPageCheckController.finishPage :71 (0186) |
| MANUAL_REVIEW | `GET /api/v1/case-field-checks/held` | CaseFieldCheckController.held :81 |
| MANUAL_REVIEW | `GET /api/v1/packages/{packageId}/case-field-check` | CaseFieldCheckController.check :89 |
| MANUAL_REVIEW | `GET /api/v1/packages/{packageId}/case-field-check/page` | CaseFieldCheckController.page :141 |
| MANUAL_REVIEW | `GET /api/v1/packages/{packageId}/instructions` | CaseInstructionsController.read :53 |
| MANUAL_REVIEW | `GET /api/v1/packages/{packageId}/manual-fallback` | ManualFallbackController.detail :93 |
| MANUAL_REVIEW | `GET /api/v1/packages/{packageId}/manual-fallback/documents/{documentId}/pages/{pageNumber}/preview` | ManualFallbackController.preview :102 |
| MANUAL_REVIEW | `GET /api/v1/packages/{packageId}/manual-fallback/eligibility` | ManualFallbackController.eligibility :67 |
| MANUAL_REVIEW | `GET /api/v1/review-cases` | ReviewCasesController.list :34 (0186) |
| MANUAL_REVIEW | `GET /api/v1/review-items` | FocusedReviewController.list :61 |
| MANUAL_REVIEW | `GET /api/v1/review-items/{findingId}/page-preview` | FocusedReviewController.pagePreview :78 |
| MANUAL_REVIEW | `POST /api/v1/packages/{packageId}/manual-fallback/start` | ManualFallbackController.start :82 |
| MANUAL_REVIEW | `POST /api/v1/packages/{packageId}/review/reject` | RejectCaseController.inReview :34 |
| MANUAL_REVIEW | `POST /api/v1/review-tasks` | ReviewController.createReviewTask :54 |
| MANUAL_REVIEW | `POST /api/v1/review-tasks/{taskId}/assign` | ReviewController.assignTask :72 |
| MANUAL_REVIEW | `POST /api/v1/review-tasks/{taskId}/start` | ReviewController.startTask :90 |
| MANUAL_REVIEW | `PUT /api/v1/packages/{packageId}/instructions` | CaseInstructionsController.change :62 |
| MANUAL_REVIEW | `PUT /api/v1/packages/{packageId}/priority` | CasePriorityController.change :57 |
| **none (LOCAL-only controller)** | `GET /api/v1/artifact-access-requests` | ArtifactAccessRequestController.listRequests :79 |
| **none (LOCAL-only controller)** | `GET /api/v1/artifact-access-requests/{requestId}` | ArtifactAccessRequestController.getRequest :86 |
| **none (LOCAL-only controller)** | `POST /api/v1/artifact-access-requests` | ArtifactAccessRequestController.requestAccess :57 |
| OPEN | `GET /api/v1/branding/current` | BrandingController.current :30 |
| OPEN | `GET /api/v1/documents/{documentId}/artifacts/redacted/content` | ArtifactDownloadController.downloadRedacted :17 |
| OPEN | `GET /api/v1/external-intakes/{packageId}` | ExternalIntakeController.status :73 |
| OPEN | `GET /api/v1/me` | CurrentUserController.currentUser :31 |
| OPEN | `GET /api/v1/me/tenants` | OidcTenantDiscoveryController.list :78 |
| OPEN | `GET /api/v1/scanner-intakes/{packageId}` | ScannerIntakeController.status :93 |
| OPEN | `POST /api/v1/compliance-reports` | ComplianceReportController.create :62 |
| OPEN | `POST /api/v1/compliance-reports/trial` | TrialReportController.create :59 (checks its two report capabilities itself, records its own refusal) |
| OPEN | `POST /api/v1/external-intakes` | ExternalIntakeController.create :32 |
| OPEN | `POST /api/v1/external-intakes/{packageId}/documents/{externalSourceDocumentId}` | ExternalIntakeController.uploadDocument :44 |
| OPEN | `POST /api/v1/me/entity` | EnteredEntityController.entered :37 |
| OPEN | `POST /api/v1/scanner-intakes` | ScannerIntakeController.create :61 |
| OPEN | `POST /api/v1/scanner-intakes/attention-summary` | ScannerIntakeController.attentionSummary :48 (task 0154) |
| OPEN | `POST /api/v1/scanner-intakes/{packageId}/documents/{externalSourceDocumentId}` | ScannerIntakeController.uploadDocument :72 |
| PACKAGE_APPROVE_DELIVERY | `GET /api/v1/packages/{packageId}/derived-deliveries` | DerivedDeliveryController.list :23 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/approvals/link/decide` | ApprovalLinkController.decide :53 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/approvals/link/open` | ApprovalLinkController.open :47 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/artifact-access-requests/{requestId}/approve` | ArtifactAccessRequestController.approve :97 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/artifact-access-requests/{requestId}/deny` | ArtifactAccessRequestController.deny :117 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/bulk-approval` | BulkApprovalController.approve :45 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/bulk-approval/offer` | BulkApprovalController.offer :36 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/packages/{packageId}/approval/reject` | RejectCaseController.inApproval :43 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/packages/{packageId}/approve-delivery` | PackageLifecycleController.approveDelivery :80 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/packages/{packageId}/derived-deliveries/{deliveryId}/send` | DerivedDeliveryController.send :25 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/packages/{packageId}/finalize` | PackageWorkflowController.finalizePackage :81 |
| PACKAGE_APPROVE_DELIVERY | `POST /api/v1/vault/entries` | VaultEntryController.registerVaultEntry :40 |
| PACKAGE_REMOVE_FROM_DASHBOARD | `POST /api/v1/packages/{packageId}/dashboard-hide` | PackageDashboardController.hideFromDashboard :33 |
| PACKAGE_REPROCESS | `POST /api/v1/packages/{packageId}/reprocess` | PackageLifecycleController.reprocess :65 |
| PLATFORM_OPERATIONS | `DELETE /api/v1/platform/branding/tenants/{tenantId}` | BrandingController.clearTenant :74 |
| PLATFORM_OPERATIONS | `DELETE /api/v1/platform/processing-storage/tenant-overrides/{tenantId}` | ProcessingStorageController.clearTenantOverride :100 |
| PLATFORM_OPERATIONS | `GET /api/v1/platform/branding` | BrandingController.overview :37 |
| PLATFORM_OPERATIONS | `GET /api/v1/platform/branding/tenants/{tenantId}` | BrandingController.tenantBranding :43 |
| PLATFORM_OPERATIONS | `GET /api/v1/platform/processing-storage` | ProcessingStorageController.overview :40 |
| PLATFORM_OPERATIONS | `GET /api/v1/platform/product-telemetry/status` | ProductTelemetryController.status :23 |
| PLATFORM_OPERATIONS | `POST /api/v1/lifecycle/purge-due` | PackageLifecycleController.purgeDue :105 |
| PLATFORM_OPERATIONS | `POST /api/v1/platform-admin/health-check` | PlatformAdminController.healthCheck :46 |
| PLATFORM_OPERATIONS | `POST /api/v1/platform/processing-storage/providers` | ProcessingStorageController.createProvider :46 |
| PLATFORM_OPERATIONS | `POST /api/v1/platform/processing-storage/providers/{providerId}/activate-default` | ProcessingStorageController.activateDefault :74 |
| PLATFORM_OPERATIONS | `POST /api/v1/platform/processing-storage/providers/{providerId}/activate-tenant/{tenantId}` | ProcessingStorageController.activateTenant :86 |
| PLATFORM_OPERATIONS | `POST /api/v1/platform/processing-storage/providers/{providerId}/retire` | ProcessingStorageController.retire :112 |
| PLATFORM_OPERATIONS | `POST /api/v1/platform/processing-storage/providers/{providerId}/test` | ProcessingStorageController.testProvider :61 |
| PLATFORM_OPERATIONS | `PUT /api/v1/platform-admin/capacity` | ProcessingCapacityController.change :70 |
| PLATFORM_OPERATIONS | `PUT /api/v1/platform/branding/deployment` | BrandingController.updateDeployment :51 |
| PLATFORM_OPERATIONS | `PUT /api/v1/platform/branding/tenants/{tenantId}` | BrandingController.updateTenant :62 |
| REDACTION_ADJUST | `DELETE /api/v1/packages/{packageId}/manual-fallback/regions/{findingId}` | ManualFallbackController.removeRegion :135 |
| REDACTION_ADJUST | `POST /api/v1/findings/{findingId}/bounding-box` | FindingReviewController.updateBoundingBox :89 |
| REDACTION_ADJUST | `POST /api/v1/packages/{packageId}/manual-fallback/regions` | ManualFallbackController.addRegion :120 |
| REPORT_EXECUTIVE_VIEW | `GET /api/v1/operations/reports` | OperationsController.reports :101 |
| REPORT_EXECUTIVE_VIEW | `GET /api/v1/operations/reports/automation` | AutomationReportController.automation :27 |
| REPORT_EXECUTIVE_VIEW | `GET /api/v1/operations/reports/daily` | ReportTabsController.daily :64 |
| REPORT_EXECUTIVE_VIEW | `GET /api/v1/operations/reports/sources` | ReportTabsController.sources :57 |
| REPORT_EXPORT | `GET /api/v1/operations/reports/daily/export` | ReportTabsController.exportDaily :93 |
| REPORT_EXPORT | `GET /api/v1/operations/reports/export` | OperationsController.exportReports :120 |
| REPORT_EXPORT | `GET /api/v1/operations/reports/operations/export` | ReportTabsController.exportOperations :106 |
| REPORT_EXPORT | `GET /api/v1/operations/reports/overview/export` | ReportTabsController.exportOverview :80 |
| REPORT_OPERATIONAL_VIEW | `GET /api/v1/operations/reports/queue` | ReportTabsController.queue :74 |
| REVIEW_SUBMIT | `POST /api/v1/packages/{packageId}/manual-fallback/submit` | ManualFallbackController.submit :147 |
| REVIEW_SUBMIT | `POST /api/v1/packages/{packageId}/process` | PackageWorkflowController.triggerProcessing :55 |
| REVIEW_SUBMIT | `POST /api/v1/review-tasks/{taskId}/complete` | ReviewController.completeTask :108 |
| TECHNICAL_ADMIN_VIEW | `GET /api/v1/bulk-sources` | CasePriorityController.bulkSources :97 |
| TECHNICAL_ADMIN_VIEW | `GET /api/v1/platform-admin/capacity` | ProcessingCapacityController.capacity :57 |
| TECHNICAL_ADMIN_VIEW | `GET /api/v1/platform-admin/overview` | PlatformAdminController.overview :39 |
| TECHNICAL_ADMIN_VIEW | `GET /api/v1/platform-admin/queue` | PipelineQueueController.queue :50 |
| TECHNICAL_ADMIN_VIEW | `GET /api/v1/platform-admin/watched-folder/settings` | PlatformAdminController.watchedFolderSettings :65 |
| TECHNICAL_ADMIN_VIEW | `GET /api/v1/source-priorities` | CasePriorityController.sources :66 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/derived-deliveries/attention` | DerivedDeliveryController.attention :27 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/support/export-destinations` | ExportJobController.destinations :88 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/support/export-destinations/alert` | ExportJobController.alert :95 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/support/export-jobs/needs-it` | ExportJobController.needsIt :80 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/support/incidents` | SupportIncidentController.search :52 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/support/incidents/{incidentId}` | SupportIncidentController.detail :80 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/support/status` | SupportStatusController.status :53 |
| TECHNICAL_EXCEPTION_VIEW | `GET /api/v1/technical-exceptions/{packageId}` | TechnicalExceptionController.detail :48 |
| TECHNICAL_EXCEPTION_VIEW | `POST /api/v1/support/incidents/{incidentId}/actions` | SupportIncidentController.action :91 |
| TECHNICAL_HOLD_MANAGE | `POST /api/v1/packages/{packageId}/technical-hold` | PackageLifecycleController.extendTechnicalHold :91 (always refused LV-CFG-011 since task 0115; since 0141 there is no deletion time to extend) |
| TECHNICAL_RETRY | `POST /api/v1/derived-deliveries/{deliveryId}/technical-retry` | DerivedDeliveryController.retry :29 |
| TECHNICAL_RETRY | `POST /api/v1/support/export-destinations/{destinationId}/check` | ExportJobController.checkNow :147 |
| TECHNICAL_RETRY | `POST /api/v1/support/export-destinations/{destinationId}/working` | ExportJobController.setWorking :129 |
| TECHNICAL_RETRY | `POST /api/v1/support/export-jobs/retry` | ExportJobController.itRetry :102 |
| TECHNICAL_RETRY | `POST /api/v1/support/export-jobs/retry-group` | ExportJobController.retryGroup :111 |
| TECHNICAL_RETRY | `POST /api/v1/technical-exceptions/{packageId}/retry` | TechnicalExceptionController.retry :65 |
| TENANT_AUTH_MANAGE | `GET /api/v1/admin/enterprise-identity` | EnterpriseIdentityAdminController.overview :54 |
| TENANT_AUTH_MANAGE | `GET /api/v1/support/diagnostic-bundle` | SupportStatusController.bundle :62 |
| TENANT_AUTH_MANAGE | `POST /api/v1/admin/enterprise-identity/draft` | EnterpriseIdentityAdminController.startDraft :91 |
| TENANT_AUTH_MANAGE | `POST /api/v1/admin/enterprise-identity/draft/activate` | EnterpriseIdentityAdminController.activateDraft :119 |
| TENANT_AUTH_MANAGE | `POST /api/v1/admin/enterprise-identity/draft/discard` | EnterpriseIdentityAdminController.discardDraft :105 |
| TENANT_AUTH_MANAGE | `POST /api/v1/admin/enterprise-identity/draft/test-sign-in` | EnterpriseIdentityAdminController.testDraft :112 |
| TENANT_AUTH_MANAGE | `POST /api/v1/admin/enterprise-identity/rollback` | EnterpriseIdentityAdminController.rollBack :127 |
| TENANT_AUTH_MANAGE | `POST /api/v1/admin/enterprise-identity/test-sign-in` | EnterpriseIdentityAdminController.testSignIn :67 |
| TENANT_AUTH_MANAGE | `PUT /api/v1/admin/enterprise-identity/draft` | EnterpriseIdentityAdminController.saveDraft :98 |
| TENANT_IDENTIFIER_MANAGE | `PUT /api/v1/business-admin/dashboard-columns` | BusinessAdminController.updateDashboardColumns :90 |
| TENANT_IDENTIFIER_MANAGE | `PUT /api/v1/business-admin/identifiers` | BusinessAdminController.updateIdentifiers :63 |
| TENANT_INTEGRATION_MANAGE | `DELETE /api/v1/bulk-sources/{source}` | CasePriorityController.unmarkBulk :126 |
| TENANT_INTEGRATION_MANAGE | `DELETE /api/v1/business-admin/routing-rules/{ruleId}` | RoutingRuleController.delete :33 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/admin/notifications/it` | NotificationSettingsController.it :36 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/business-admin/routing-rules` | RoutingRuleController.list :25 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/business-admin/routing-rules/destinations` | RoutingRuleController.destinations :27 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/intake/watched-folder/observations` | WatchedFolderIntakeController.observations :39 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/integrations` | IntegrationConnectionController.list :38 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/integrations/main-destination` | IntegrationConnectionController.mainDestination :54 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/integrations/destination-profiles` | IntegrationConnectionController.destinationProfiles :46 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/integrations/{connectionId}` | IntegrationConnectionController.get :52 |
| TENANT_INTEGRATION_MANAGE | `GET /api/v1/integrations/{connectionId}/polling` | PollingIntegrationController.status :21 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/admin/notifications/it/test` | NotificationSettingsController.test :49 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/business-admin/routing-rules` | RoutingRuleController.create :29 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/intake/watched-folder/scan` | WatchedFolderIntakeController.scan :32 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations` | IntegrationConnectionController.create :59 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/test-draft` | IntegrationConnectionController.testDraft :97 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/{connectionId}/derived/test-connection` | DerivedIntegrationController.test :20 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/{connectionId}/disable` | IntegrationConnectionController.disable :86 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/{connectionId}/document-store/test-connection` | DocumentStoreIntegrationController.testConnection :29 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/{connectionId}/enable` | IntegrationConnectionController.enable :80 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/{connectionId}/retire` | IntegrationConnectionController.retire :131 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/{connectionId}/polling/run-now` | PollingIntegrationController.runNow :35 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/integrations/{connectionId}/polling/test-connection` | PollingIntegrationController.testConnection :28 |
| TENANT_INTEGRATION_MANAGE | `POST /api/v1/platform-admin/watched-folder/scan` | PlatformAdminController.scanWatchedFolder :57 |
| TENANT_INTEGRATION_MANAGE | `PUT /api/v1/admin/notifications/it/events/{id}` | NotificationSettingsController.saveTechnical :56 |
| TENANT_INTEGRATION_MANAGE | `PUT /api/v1/admin/notifications/it/mail` | NotificationSettingsController.saveMail :42 |
| TENANT_INTEGRATION_MANAGE | `PUT /api/v1/bulk-sources/{source}` | CasePriorityController.markBulk :107 |
| TENANT_INTEGRATION_MANAGE | `PUT /api/v1/business-admin/routing-rules/{ruleId}` | RoutingRuleController.update :31 |
| TENANT_INTEGRATION_MANAGE | `PUT /api/v1/integrations/{connectionId}` | IntegrationConnectionController.update :69 |
| TENANT_INTEGRATION_MANAGE | `PUT /api/v1/platform-admin/watched-folder/settings` | PlatformAdminController.changeWatchedFolderSettings :76 |
| TENANT_INTEGRATION_MANAGE | `PUT /api/v1/source-priorities/{source}` | CasePriorityController.changeSource :76 |
| TENANT_POLICY_MANAGE | `GET /api/v1/admin/entities` | EntitySlotController.overview :42 |
| TENANT_POLICY_MANAGE | `GET /api/v1/admin/notifications/business` | NotificationSettingsController.business :63 |
| TENANT_POLICY_MANAGE | `GET /api/v1/business-admin/case-page-settings` | CasePageSettingsController.read :45 |
| TENANT_POLICY_MANAGE | `GET /api/v1/business-admin/export-retention` | ExportRetentionController.get :37 |
| TENANT_POLICY_MANAGE | `GET /api/v1/business-admin/sensitive-data-policy/estimate` | PolicyEstimateController.estimate :35 |
| TENANT_POLICY_MANAGE | `GET /api/v1/licensing` | LicensingController.licence :51 |
| TENANT_POLICY_MANAGE | `POST /api/v1/admin/entities/{slotId}/activate` | EntitySlotController.activate :49 |
| TENANT_POLICY_MANAGE | `POST /api/v1/admin/entities/{slotId}/resume` | EntitySlotController.resume :71 |
| TENANT_POLICY_MANAGE | `POST /api/v1/admin/entities/{slotId}/suspend` | EntitySlotController.suspend :65 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/admin/entities/{slotId}/name` | EntitySlotController.rename :57 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/admin/entities/{slotId}/time-zone` | EntitySlotController.timeZone :77 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/admin/notifications/business/events/{id}` | NotificationSettingsController.saveBusiness :69 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/business-admin/case-page-settings` | CasePageSettingsController.save :53 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/business-admin/export-retention` | ExportRetentionController.update :44 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/business-admin/lifecycle-policy` | BusinessAdminController.updateLifecyclePolicy :140 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/business-admin/reporting-configuration` | BusinessAdminController.updateReportingConfiguration :155 |
| TENANT_POLICY_MANAGE | `PUT /api/v1/business-admin/sensitive-data-policy` | BusinessAdminController.updateSensitiveDataPolicy :107 |
| TENANT_POLICY_MANAGE,TENANT_IDENTIFIER_MANAGE | `GET /api/v1/business-admin/configuration` | BusinessAdminController.getConfiguration :56 |
