# LV-TENANT-ISOLATION: tenant isolation review of LexaVault (read-only)

Owner, 2026-12-20 21:14 and 21:16 (through the design chat). **Findings only, no fixes.** Each gap becomes a DEFECTS row
through the design chat. Code at next `70f5dda3`; platform-core 1.3.0, the version in `backend/pom.xml:30`.

How it was done: the code was read layer by layer, with no build, no run and no database. Each gap's line was printed and
read again before it was written here. "Confirmed" means read in the code. "Suspected" means it depends on something not
read here (the identity provider, platform-core internals, or a caller not traced).

Paths are short:

- `API` = `backend/securedoc-api/src/main/java/com/securedoc/platform/api`
- `APP` = `backend/securedoc-application/src/main/java/com/securedoc/platform/application`
- `INF` = `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure`
- `CL` = `backend/securedoc-infrastructure/src/main/resources/db/changelog`

In the code an entity is called a "tenant" (`TenantId`, `tenant_id`). One installation serves one customer, which has
several entities. Isolation here means isolation between entities. Between customers it holds through the licence and the
key service's customer check: one database serves one customer.

## 1. The owner's five checks, in short

| Check | Answer |
|---|---|
| Enforced on the server, whatever the sign-in | **Yes, for requests.** Every controller is under `/api/v1`, and `TenantBoundaryInterceptor` binds each request to one entity (`API/config/WebMvcConfig.java:35-42`, `API/security/TenantBoundaryInterceptor.java:20-32`). In OIDC mode the identity headers are ignored (`API/context/RequestContextResolver.java:116-118`). LOCAL mode is refused in a production build (`API/security/DevelopmentBuildOnly.java:44-49`). **Below the request, isolation rests on each caller only** (G3, G6) |
| Decisions use immutable IDs | **For people, yes**: the actor is `StableIdentityId(issuer, subject)` (`API/security/oidc/TrustedActorResolver.java:17-24`), and entities and roles come from exact group grants under one connection. **Machines are admitted by the username claim**, not `sub` (G2) |
| Staff privileges only from explicitly trusted staff identities | **Yes in OIDC.** `PLATFORM_OPERATIONS_ADMIN` cannot come from an entity grant (`API/security/oidc/ProductEntityRoleCatalog.java:21-23`). It comes only from a platform-wide grant on a verified group (`API/security/oidc/OidcTenantMembershipResolver.java:44-55,121-128`). Machines carry no roles (`RequestContextResolver.java:238`). In LOCAL mode a header can claim any role (development builds only) |
| Fails closed | **Yes, for every case read** (section 3.5). Two refusals answer with an unaudited 500 or a 409 (G11) |
| Automated negative tests | **The request layer has a broad test, run in LOCAL mode only.** Storage, keys, caches, workers and several stores have none (section 4) |

## 2. Gaps, most serious first

| # | Layer | Gap | Where | Why it matters | Sure |
|---|---|---|---|---|---|
| G1 | Storage, delivery | **A split-copy file-share destination's root folder is not checked.** The path rule (allowed bases, no links, no other entity's folder) runs only for `WATCHED_FOLDER` connections. A `FILE_SHARE` destination is only normalised, and its files are written into the root as given, with no entity subfolder | `APP/integration/IntegrationConnectionService.java:451-458`; `INF/routing/DerivedDestinationDeliveryAdapter.java:163,221` | An entity's IT admin (`TENANT_INTEGRATION_MANAGE`, `API/integration/IntegrationConnectionController.java:60,70`) can point it at another entity's watched folder or export folder, or at the processing storage root. That entity's documents then reach the other entity's intake or folders | Confirmed that the rule is missing; not tried in a running app |
| G2 | Request (machines) | **Machine admission is by the username claim.** `identity.username()` (default `preferred_username`, `API/security/SecurityProperties.java:30`) is matched against the connection's `client_principal`, not `sub` or `azp` | `API/context/RequestContextResolver.java:233-235`; `INF/identity/PlatformIdentityReads.java:62` | A person who can get a token with that username and no person claims, from the same issuer and audience, is admitted as the machine of that entity. Only `requireMachine` stands in the way (`RequestContextResolver.java:246-254`) | Suspected: it depends on the identity provider |
| G3 | Storage | **Opening a stored file does not check its entity.** `StoragePort.retrieve(reference)` takes the reference alone. The `stored_files` record is found by (provider, key), and its `tenant_id` is not compared with anything | `APP/port/out/StoragePort.java:52`; `INF/storage/LocalFileStorageAdapter.java:109-121` | There is no backstop: separation rests on every caller loading the artifact by entity first. Every caller read does (`findByIdAndTenantId`), and no controller takes a storage key | Confirmed that the check is missing; no caller found that misuses it |
| G4 | Keys | **Data keys belong to the customer, not the entity.** One `CustomerId` covers all entities, and no entity id goes to the cipher | `API/protection/FileProtectionConfig.java:31-34`; `INF/storage/FileEncryption.java:339,366` | Entity B's file opened in entity A's context decrypts. Combined with G3, a record mix-up is not caught by the cryptography | Confirmed in LexaVault; platform-core's `StreamCipher` not read |
| G5 | Storage | **Split copies' storage keys carry no entity**: `derived/<package>/…`, unlike every other key (`<tenant>/<case>/…`) | `APP/routing/service/DerivedRoutingService.java:202` | All entities share one `derived` folder, so listing or erasing by entity prefix can't work. The missing-file check sees `derived` as one top folder (`LocalFileStorageAdapter.java:276-279`) | Confirmed |
| G6 | Database | **No row-level security and no composite (tenant_id, id) foreign keys.** One missed `tenant_id` condition is a leak, and the database accepts a child row whose parent is another entity's | No `ROW LEVEL SECURITY` or `CREATE POLICY` in any changelog; for example `CL/001-initial-schema.xml:147-148`, `CL/018-derived-routing.xml:52-56` | Defence in depth only: no code path was found that writes such a row | Confirmed |
| G7 | Database | **Five save methods load by id alone and re-stamp the tenant** (`findById(id)`, then `setTenantId`) | `INF/persistence/adapter/JpaRoutingRuleRepositoryAdapter.java:19`; `JpaDerivedDeliveryRepositoryAdapter.java:19`, `JpaDeliverySubmissionRepositoryAdapter.java:31`, `JpaExternalIntakeRepositoryAdapter.java:61`, `JpaIntegrationConnectionRepositoryAdapter.java:89` (same folder) | A future caller that passes another entity's id would silently move that row into its own entity. Today the callers load by (tenant, id) first (the routing rule path was traced: `RoutingRuleService.java:40,43`) | Pattern confirmed; not exploitable today as far as traced |
| G8 | Request (Platform Operations) | **A `{tenantId}` or `?tenantId=` on a Platform Operations endpoint is not checked to be an entity of this customer, or active** (branding, processing storage, support incidents, delivery holds; only the entity delivery hold checks that it exists) | for example `API/controller/BrandingController.java:37-80` | Platform Ops can read a suspended entity's support incidents. Acceptable only while one database serves one customer | Confirmed (branding read) |
| G9 | Request (other slots) | **Managing other slots matches issuer and group only.** `slotsAdministeredBy` does not use the audience or the provider id, unlike sign-in admission | `INF/identity/EntitySlotStore.java:81-92` | A grant under another connection of the same issuer, with the same group name, would give `BUSINESS_ADMIN` over that slot. Whether platform-core's `grantsOfCustomer` returns only active grants was not read | Suspected |
| G10 | Request | **The capability check lets through any handler that is not a controller method** | `API/security/CapabilityAuthorizationInterceptor.java:50` | Harmless today, since nothing else is mapped and the entity boundary still runs. A future resource or functional handler under `/api/v1` would skip the capability check | Confirmed |
| G11 | Request, fail closed | **Two refusals are not shaped as sign-in refusals.** A database error in `activeTenants` becomes an unaudited 500. A grant with an unknown role becomes 409 `INVALID_STATE` (map 10, Suspect 5) | `INF/identity/PlatformIdentityReads.java:98,108-110`; `API/exception/GlobalExceptionHandler.java:474` | Both still refuse, but neither is recorded as a sign-in refusal for IT | Confirmed |
| G12 | Caches | **Two page caches carry no entity in their key and are not cleared when a document is erased**: OCR page texts (64) and the two readers' answers | `APP/casefields/check/CaseFieldPageReadings.java:35-50`; `CaseFieldReadersAgree.java:43-63` (only the oldest entry is dropped when full, `:37` and `:45`) | Mixing entities is unlikely (document ids are random UUIDs, and the `Document` was loaded by entity). An erased document's page text can stay in memory until it is pushed out | Confirmed that nothing clears them; cross-entity risk low |
| G13 | Database | **`JdbcCaseBatchStore.openBatch` does not check that the package is the tenant's**, and counts batch numbers by package without a tenant condition | `INF/intake/JdbcCaseBatchStore.java:250-258` | It trusts its caller, which loads the case by entity (`CaseBatchIntake.java:215-222`) | Suspected, low |
| G14 | Request (staff) | **No audit record says that staff entered an entity.** A Platform Ops admin may choose any active entity; only the ordinary `ENTITY_SWITCHED` is written | `API/security/oidc/OidcTenantMembershipResolver.java:99-113`  | The entity's own auditors can't tell a staff visit from their own people's | Suspected (by design today) |

Known and not counted as new: the work folder and its short-lived plain copies are per server and shared by all entities
(map 16, X-1; `API/config/WorkFolderConfig.java:76`).

Within one entity only: the support incident search does not escape `%` and `_` (`INF/support/JdbcSupportIncidentSearchRepository.java:91-92`).

## 3. Each layer: how entities are kept apart

### 3.1 APIs

- **Order of checks.** The filter chain opens only health in OIDC mode (`API/security/SecurityConfig.java:36,92-95`). Then the
  interceptors run in order: work gate, entity boundary, capability, intake space, sender certificate
  (`WebMvcConfig.java:35-42`).
- **Entity boundary.**
  - Only the exact `GET /api/v1/me/tenants` skips it.
  - Machine routes resolve a machine principal.
  - Every other route resolves a person, and the entity must exist and be ACTIVE (`TenantBoundaryGuard.java:18-24`).
- **Entity choice.** The `X-Selected-Tenant-Id` header is checked against the entities the person is admitted to, and the
  roles are that entity's only (`RequestContextResolver.java:271-273`).
- **Ids from the client.** The person endpoints pass `principal.tenantId()` into the service, and the lookups checked are
  scoped by entity (for example `ExternalIntakeService.java:635,653,700`, `DeliveryHoldService.java:153`,
  `EntitySlotService.requireManaged`).
- **Platform Operations endpoints that take an entity id on purpose** need `PLATFORM_OPERATIONS` (G8).

### 3.2 Database queries

- There is no shared helper. Each repository method takes `TenantId` and adds `tenant_id = ?`, either through JPA's
  `…AndTenantId` names or in hand-written SQL. There is no row-level security (G6).
- **Reads by id alone that a request can reach:** delivery holds, client and sender certificates, and the child tables.
  Each one first loads its parent by (tenant, id) (G7 and G13 are the trusting ones).
- **System-wide queries:** retention, expiry, polling, pipeline jobs, migration lists, held batches, the unrecorded-file
  sweep and the rewrap. Each handles its rows with the row's own `tenant_id`.
- **Queue counts across all entities** are shown only to `PLATFORM_OPERATIONS`.
- **Unique constraints** are per entity where they should be. The global ones are technical (`tenants.slug`, lock keys,
  queue sequence). No constraint tells one entity whether a row exists in another.
- **No SQL is built from a request value.** Only constant column lists and clauses are concatenated.

### 3.3 Search indexes

- **Case-field search** is scoped by entity. In platform-core's SQL it is `customer_id` and `entity_uuid`. The fingerprint
  context includes the entity (`"fld:" + entity + …`), so one value gives different fingerprints in two entities.
- **Contract keys and finding value fingerprints** use per-entity contexts (`"lexavault-contract:" + tenant`,
  `CaseFieldService.java:465`; `"lexavault-finding-ssn:" + tenant`, `CaseMemoryConfig.java:25`).
- **Case list and support incident searches** are scoped by entity.
- There is no full-text index (no tsvector, no pg_trgm).
- **A search in entity A cannot match entity B's rows.**

### 3.4 Document storage, keys, caches, background jobs, AI

- **Storage keys** start with the entity (`<tenant>/<case>/<doc>/…`), except for split copies (G5). Path traversal is
  refused, and the path is kept inside the root, on store, read and delete (`LocalFileStorageAdapter.java:111-112,252-268`).
- **A file is opened** through its artifact, loaded by entity (G3).
- **Export to a folder** writes into `<root>/<tenant>/…`.
- **Watched folders** have the full path rule (`INF/intake/WatchedFolderPaths.java:67-80`). Split file-share destinations
  do not (G1).
- **Keys:** per customer (G4). Fingerprint keys are separated by an entity context.
- **Caches:** there is no `@Cacheable` and no Caffeine. The in-memory maps are keyed by entity, connection or case,
  except the two page caches (G12). Static values are installation settings.
- **Workers:** each job takes its entity from its `pipeline_jobs` row. It reads the case and document again for that entity
  at every step, and the log context is put back when the scope closes (`StagedProcessingService.java:627-629,799-808`).
  Every thread-local read is reset in `finally`, and workers use no Spring security context.
- **Scheduled work** uses each entity's own settings. Notification recipients are resolved within the case's entity only
  (`API/notifications/NotificationPeople.java:84-88`).
- **AI and reading services:** the prompts are static files. Nothing is kept across requests (no few-shot examples, learned
  corrections or prompt cache) apart from the two page caches.
- **Support:** incident search and the Status screen are scoped by entity. The support bundle needs Platform Operations.

### 3.5 Fails closed

| When | Then |
|---|---|
| Several entities, no choice header | Refused |
| A header naming an entity not admitted, or forged | Refused |
| No membership | `NO_VERIFIED_MEMBERSHIP` |
| Suspended entity | Left out of admission, then refused (LV-AUT-003) |
| Missing or bad claims | `SecurityContextException` |
| Identity store can't be read | Refused (G11 for how) |
| Job whose case or document is not this entity's | STOPPED `CASE_NOT_OPEN` / `DOCUMENT_NOT_FOUND` |
| Stored file with no record, missing, or with an unknown provider; encrypted with no key service | Refused (LV-SYS-012) |

No catch block was found that falls through to allow.

## 4. Automated negative tests today

| Layer | Tests | What is not covered |
|---|---|---|
| APIs | `EntitySeparationAppPostgresTest`: a person of entity A calls every `/api` mapping with B's ids in the path. Also `RequestContextResolverSharedIssuerTest`, `RequestContextResolverSecurityTest`, `TenantBoundaryInterceptorTest`, `TenantDiscoveryBoundaryTest`, `TenantBoundaryGuardTest`, `CapabilityAuthorizationInterceptorTest`, `EveryEndpointHasARuleTest`, `SupportIncidentControllerAuthorizationTest`, `LocalModeDevelopmentBuildsOnlyTest` | The separation test runs in **LOCAL mode** (`EntitySeparationAppPostgresTest.java:94`): no full-stack test with an OIDC token and the choice header. Its request bodies are `{}` (`:164`), so ids carried in a body are never B's. Query-parameter ids are not filled. B has only a case and a document, so connection, rule, destination, hold, list and certificate ids are never B's real rows. Its leak markers are case data only. `EntitySlotController` is skipped (`:155`). `PLATFORM_OPERATIONS_ADMIN` is not among its roles. Machine routes are tried only with LOCAL headers |
| Database | `ConnectionHealthSavePostgresTest`, `ReviewQueueAllCasesPostgresTest`, `RedactionRecordPostgresTest`, `CapsHideWorkPostgresTest`, `NotificationsAppPostgresTest`, `JdbcCaseBatchStorePostgresTest`, `MigrationListsPostgresTest` | The separation test's snapshot covers only tables with a uuid `tenant_id` (`:230`): not the child tables without one, and not platform-core's `fld_*` rows. No test of another entity for the artifact, vault-entry, access-request, finding or document stores, the case list search, `findSensitive` on PostgreSQL, or the five save methods of G7 |
| Search | `CaseFieldServiceTest` (contract key per entity, a unit test) | No PostgreSQL test of a search in A for a value that is only in B |
| Storage, keys | `FileEncryptionTest.anotherCustomersFileIsNeverOpened` (another customer only); the watched-folder path tests | Opening another entity's file; split file-share roots (G1) |
| Caches, workers, AI | `ScannerAttentionReportsTest`, `EntityFailuresTest` | The page caches; one thread running entity A's job and then B's; AI requests |

## 5. Also noticed

- Map 10's endpoint table (`docs/architecture/maps/10-security.md:292-481`) lacks nine controllers: `DeliveryHold`,
  `RedactionRecord`, `MigrationList`, `ClientCertificate`, `SenderCertificate`, `EntityWatchedFolder`, `ReadingBusyRetry`,
  `KindsList` and `IntakeType`.
- Several of map 10's line references have drifted (`RequestContextResolver`). `check-refs.py` checks only that the lines
  exist.
- Map fixes are not part of this review.

## 6. Two customers' ACTIVE connections on one login key (design chat 22:01)

**Not through LexaVault's own paths on 1.3.0.** A LexaVault database holds one customer:

- Setup refuses a second customer's licence or records (platform-core 1.3.0
  `platform-setup/src/main/java/com/documentplatform/setup/SetupRun.java:189-201`, `SETUP_OTHER_CUSTOMER_INSTALLED`).
- The first-entity command needs exactly one customer (`API/identity/EntitySlotService.java:178-182`, `NOT_ONE_CUSTOMER`).
- The IT Admin screen saves, tests and activates a connection only for the customer of the entity the person is in
  (`API/identity/LoginConnectionService.java:73-74,157-162`, through `INF/identity/PlatformIdentityAdminReads.java:36-40`).
  There is no hosted, several-customer path in LexaVault.

**The gap behind it (G15, defence in depth).** Admission does not limit itself to the licence's customer.
`findCandidates` and `activeGrants` take every entity behind the key, whatever its customer
(`INF/identity/PlatformIdentityReads.java:84-89,92-98`). If a second customer were written into the `idn_` tables in
another way (by hand, or by a later hosted mode), sign-in would cross between them, as in D-046. Sure: confirmed by
reading; not reachable through LexaVault's screens or commands today.

## 7. Ids in request bodies and query parameters

`EntitySeparationAppPostgresTest` sends `{}` bodies and fills no query parameters (section 4), so these were traced by
reading. Every entity-owned id that a person's or a machine's request can send in a body or a query parameter is looked
up by the principal's entity, either directly or through a parent loaded by (tenant, id). Some examples:

- Bulk approval `packageIds[]`: `APP/lifecycle/service/FinalDeliveryApprovalService.java:38`.
- Export resend `jobIds[]` and resend-all `destinationId`: `INF/pipeline/JdbcPipelineJobRepository.java:201,702`.
- Routing rules `destinationConnectionId`: `APP/routing/service/RoutingRuleService.java:48`.
- Review finish-page `documentId` and `findingIds[]`: `FocusedReviewService.java:393-406`.
- Approval link tokens: `API/notifications/DeliveryApprovals.java:331-333`.
- Machine intake `externalSourcePackageId`: `ExternalIntakeService.java:319`.
- The audit filter: `API/controller/AuditController.java:186`.
- A delivery hold's `entityId`: other entities are refused for IT (`DeliveryHoldService.java:123-128`); only Platform
  Operations may name another entity.

The LOCAL-only vault controllers were not traced.

Two more small gaps:

| # | Gap | Where | Why it matters | Sure |
|---|---|---|---|---|
| G16 | **Resend-all with another entity's destination id writes a success audit record naming that id**, although nothing changes (the SQL is scoped) | `APP/…/ExportJobService.java:404-410` | Another entity's connection id appears in this entity's audit. The audit is noisy, but nothing leaks | Confirmed |
| G17 | **`export_destination_states` is keyed by `connection_id` alone.** Its inserts write `(connection_id, tenant_id)` without checking that the connection is that entity's | `INF/…/JdbcExportDestinationStateRepository.java:34-40` (and the other inserts in that file); key in `CL/043-pipeline-jobs.xml:120` | Only the export worker inserts, with the job's own destination. A job created with a wrong destination would put a state row under another entity's connection. A request reaches only the pause transition, which does not insert | Suspected, low |

No other product's name or behaviour in code: this review changes no code.
