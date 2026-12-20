# Integration matrix

Kept by C. Read from `next` at `f36583b3` (20 Dec 2026), code only, nothing changed. Rows follow the build plan's
"Enterprise grade around the core" list and the rows Phase 1 adds (files, email and shares, sign-in extras, keys and
secrets, audit out, scale, resilience, network, hosts, time zones and languages). The owner picks the version 1 cells.
The enterprise sweeps (`docs/work/P1-*.md`) give the detail behind a cell; this page gives the state. Sweeps so far: P1-A storage, P1-B install, audit, scale
and security scans, P1-C delivery, access, support (each on its own `p1/` branch until merged).

**Marks**
- **tested**: run end to end against a real throwaway server or folder (the test is named).
- **built**: the code is there, with unit tests or a test against a throwaway database or folder at adapter level, but
  no end-to-end run against a real server.
- **partly**: some of it is there; the gap is named.
- **missing**: no code.
- **branch**: built on a branch that is not in `next` yet (named).

Paths: `api/`, `app/`, `inf/` are the `securedoc-api`, `securedoc-application`, `securedoc-infrastructure` source roots
under `backend/` (`.../com/securedoc/platform/<module>/`).

**What "tested" stands on today.** Nothing in the repo uses Testcontainers. The end-to-end proofs are scripts:
- `install-proof.mjs` (CI, throwaway Keycloak, sign-in and one document end to end).
- `first-entity.mjs` (by hand, Keycloak container, person and machine tokens).
- `intake-paths.mjs` (by hand, not in CI, throwaway Postgres, real jars, LOCAL header sign-in).

The JUnit tests use loopback `HttpServer`/`HttpsServer`, temp folders, and a throwaway Postgres when its URL is set.

## Missing today: the version 1 questions

| Area | Missing |
|---|---|
| Intake | SFTP pull |
| Sign-in | LDAP / Active Directory, SAML, local accounts; Okta and Entra work as generic OIDC, with no guide or test |
| Destinations | SFTP (password, key); cloud storage (S3, Azure Blob, GCS); SharePoint / OneDrive |
| Splits | split by document type (only marker rules: barcode, QR code, text pattern) |
| Notifications | webhook; Teams / Slack (the shared library has the channels, LexaVault doesn't use them); hold set/lifted and support windows notify nobody |
| Operations | metrics (Prometheus / OpenTelemetry); SIEM / syslog; support access windows, break-glass |
| Files | TIFF and other images, Word / Office, zip (only PDF is taken) |
| Email and shares | mailbox or forwarding intake; SMB / NFS tested as a watched share |
| Sign-in extras | SCIM provisioning; MFA checked by LexaVault (today left to the sign-in provider); idle timeout in the screens |
| Keys and secrets | cloud KMS / HSM; a key per entity; rewrap; a secret store other than `env:` / `file:` |
| Scale | any measured throughput, entity, user or queue figure (no load test) |
| Resilience | database failover; online backup; a disaster recovery runbook |
| Network and hosts | air-gapped install and offline updates; TLS to the database; Linux service; container images |
| Languages | the screens in any language but English |

Antivirus for every source is built on `r28/R28-C2-work-copy` (round 27/28, not in `next`).

## Intake

| Interface | Variant | Mark | Code place or gap | Tests |
|---|---|---|---|---|
| Watched folder | LexaVault JSON trigger (`manifest.json`), installed folder | tested | `api/platform/WatchedFolderScheduler.java:65`, `app/intake/watched/WatchedFolderIntakeService.java`, `inf/intake/LocalWatchedFolderSourceAdapter.java:202` | intake-paths "Watched folder, with trigger"; WatchedFolderBatchTest, WatchedFolderAllOrNothingTest (unit); LocalWatchedFolderSourceAdapterTest (temp folder) |
| Watched folder | JSON mapped (JSON Pointer) | built | `inf/intake/trigger/TriggerFileReader.java:51` | TriggerFileReaderTest; TriggerMappingFolderTest (temp folder) |
| Watched folder | XML (XPath, DOCTYPE refused) | built | `TriggerFileReader.java:52` | TriggerMappingFolderTest, TriggerReadinessFolderTest (temp folder) |
| Watched folder | CSV (delimited, one row per document) | built | `TriggerFileReader.java:55`, `inf/intake/trigger/TriggerTables.java` | TriggerFileReaderFormatsTest; TriggerReadinessFolderTest (temp folder) |
| Watched folder | No trigger file (files only) | partly | Entity folders only (MARKER format, lock while writing: `TriggerFileReader.java:54`, `LocalWatchedFolderSourceAdapter.java:317`). The installed folder always waits for a trigger; an entity with a required case field refuses every such drop | TriggerReadinessFolderTest, TriggerMappingFolderTest (temp folder) |
| Watched folder | Key-value, fixed width, XLSX; format found from a sample file | built | `app/intake/watched/trigger/TriggerFileRule.java:47`, `inf/intake/trigger/XlsxSheet.java`, `TriggerFileDiscoverer.java` | TriggerFileReaderFormatsTest, TriggerFileDiscovererTest; TriggerMappingPostgresTest |
| Watched folder | One folder per entity | built, off by default | `api/platform/EntityWatchedFolderScheduler.java:110`, `inf/intake/WatchedFolderPaths.java:67` (`securedoc.intake.watched-folder.per-entity`) | Task0274EntityWatchedFolderTest, Task0274WatchedFolderPathsTest (temp folder) |
| SFTP pull | password / key | **missing** | No SFTP client or library | none |
| HTTP push API | announce, then each PDF (multipart, optional PDF password) | tested (LOCAL sign-in) | `api/intake/external/ExternalIntakeController.java:33,45,74`, `app/intake/external/ExternalIntakeService.java` | intake-paths "API"; ExternalIntakeServiceTest, PdfPasswordUploadTest |
| HTTP push API | sign-in: machine OIDC token; optional sender certificate on top | built | `api/context/RequestContextResolver.java:145-239`; `api/intake/sender/SenderCertificateInterceptor.java:57` (certificate from a trusted proxy's header, never instead of the token) | first-entity.mjs (machine tokens, by hand); SenderCertificate*Test; SenderCertificateStorePostgresTest |
| HTTP push API | API key | **missing** | `API_KEY` exists as a value, machine admission does not accept it | none |
| Polling | pickups, fetch, acknowledge | tested (sign-in NONE) | `api/integration/PollingScheduler.java:21`, `app/intake/polling/PollingIntakeService.java:193`, `inf/intake/polling/HttpPollingSourceAdapter.java` | intake-paths "File polling"; PollingIntakeServiceBehaviorTest, PollingAnswerSizeLimitTest |
| Polling | sign-in NONE, basic, API key, JWT, OAuth2 client credentials, mTLS alone or with | built; OAuth2 at adapter level | `HttpPollingSourceAdapter.java:217-225`, `inf/intake/polling/PollingTokens.java` | PollingOAuth2Test (loopback server); no polling mTLS test |
| Scanner | Scan Bridge (WIA or simulator) pushing to LexaVault | tested (simulator) | `backend/securedoc-scan-bridge/.../ScannerSubmissionWorker.java`; `api/intake/external/ScannerIntakeController.java:62,73` | intake-paths "Scanner bridge"; bridge client tests (loopback server); a physical scanner is not tested |
| Browser upload | new case, each PDF, submit | tested | `api/controller/PackageController.java:99,129,159`; `frontend/securedoc-ui/src/studio/UploadCapture.tsx:107` | intake-paths "Manual upload"; UploadDocumentPdfCheckTest; UploadCaseLockPostgresTest |
| Migration list | IT uploads a contract list (CSV, fixed width, XLSX, JSON, XML); each contract fetched from a polling source | built | `app/intake/migration/MigrationListService.java`, `api/integration/MigrationListController.java` | intake-paths migration part; MigrationListServiceTest; MigrationListsPostgresTest |
| Every source | one intake gate (type, size, PDF check, pages, antivirus), refuse already delivered, risky content noted | **branch** `r28/R28-C2-work-copy` `a06b3b45` | On `next`: limits and checks per source, no antivirus | branch: IntakeAcceptGateTest and others (CI green) |

## Sign-in

| Interface | Variant | Mark | Code place or gap | Tests |
|---|---|---|---|---|
| OIDC (generic) | browser code flow + PKCE; API checks signature, issuer, audience, time | tested | `api/security/SecurityConfig.java:84-121`, `frontend/securedoc-ui/src/api/auth.ts:281-297` | install-proof.mjs step 4 (Keycloak, CI); SignInTokenRulesTest, JwtBoundaryTest, OidcFilterChainTest (unit); e2e-oidc specs (browser, mocked) |
| Okta | | partly | Works as generic OIDC; no Okta-specific code, no setup guide (planned "Okta first" in `docs/design/LOGIN_CUSTOMER_ENTITY_DESIGN.md:365`) | none against Okta |
| Microsoft Entra ID | | partly | Generic OIDC only; no guide | none against Entra |
| LDAP / Active Directory | | **missing** | Only a value `LDAP_AD` (changelog 032, `types/index.ts:1432`); the design sends it through a sign-in hub that is not built | none |
| SAML | | **missing** | Only a value `SAML`; no handler | none |
| Local accounts | user name + password kept by the product | **missing** | No password store or form sign-in; the design gives these to the hub | none |
| Machine | OAuth2 client credentials / JWT (push, scanner) | tested (by hand) | `api/security/MachineRoutes.java`, `RequestContextResolver.java:219-246` (a token with person claims is refused); another entity can claim the same client name (P1-C access, must 1) | first-entity.mjs; RequestContextResolverSharedIssuerTest (unit) |
| Machine | sender client certificate, in addition to the token | built, off by default | `api/intake/sender/SenderCertificateInterceptor.java:57`, `app/integration/SenderCertificateService.java` | SenderCertificate*Test; SenderCertificateStorePostgresTest |
| Several entities | one person in several entities, entity choice, last entity remembered | built | `OidcTenantMembershipResolver.java:92`, `api/controller/OidcTenantDiscoveryController.java:79`, `api/identity/EnteredEntityController.java` | OidcTenantDiscoveryControllerTest; LastEntityPostgresTest; entitySwitch.spec (mocked) |
| Group to role | mapping loaded by setup, exact group names, aliases | tested | `docs/install/SETUP.md`; `inf/identity/LexaVaultProduct.java:25-26` | install-proof.mjs (groups); PlatformIdentityReadsPostgresTest |
| Admin › Sign-in | IT drafts, tests, activates and rolls back the connection; refuses a switch that locks everyone out | built | `api/identity/EnterpriseIdentityAdminController.java:54-139`, `studio/admin/IdentityArea.tsx` | LoginConnectionServiceTest, SignInConnectionTestTest; adminSignIn.spec (mocked) |

## Roles

The server enforces every role (deny by default, `@RequireCapability`). The screens only hide what a person can't
use. The role list is in `api/security/ProductRole.java:7-13`, the capabilities in
`api/security/ProductAuthorizationPolicy.java:14-76`, and the screens in `docs/product/AUTHORIZATION.md:18-42`.

| Role | In code | Mark | What it gets | Tests |
|---|---|---|---|---|
| Business admin | `BUSINESS_ADMIN` | built | reports, CSV export, compliance summary, redaction records, business policy, entities, licensing, case fields (`:46-53`) | ProductAuthorizationPolicyTest, ReportsAuthorizationContractTest |
| Customer IT admin | `TENANT_IT_ADMIN` | built | integrations, sign-in, retries and holds, audit, full compliance report, redaction records (`:55-64`) | IntegrationAuthorizationContractTest, EnterpriseIdentityAuthorizationContractTest |
| Reviewer | `DOCUMENT_PROCESSOR` (aliases `REVIEWER`, `USER`) | built | cases, intake, review, decisions, resend (`:15-23`) | DocumentLifecycleRoleBoundaryContractTest |
| Platform operations (our support) | `PLATFORM_OPERATIONS_ADMIN` | built | technical views, audit, diagnostics, storage, workers, health, diagnostic bundle (`:65-71`); only from a platform-wide grant, valid in every entity | PlatformOperationsAuthorizationContractTest |
| Not in the list: supervisor | `DOCUMENT_SUPERVISOR` (alias `APPROVER`) | built | reviewer's rights plus approve delivery, reprocess, remove from dashboard | as above |
| Not in the list: report viewer | `REPORT_VIEWER` | built | executive reports only | ProductAuthorizationPolicyTest |
| Support access window | time-boxed vendor access | **missing** | Platform operations access has no time limit or customer approval (BUILD-PLAN R28-C3) | none |

## Destinations

| Interface | Variant | Mark | Code place or gap | Tests |
|---|---|---|---|---|
| Folder | main export folder (staged, one rename) | tested | `inf/delivery/LocalFolderDeliveryAdapter.java:97` | LocalFolderDeliveryAdapterTest, LocalFolderDeliveryRepeatTest (temp folder) |
| Folder | split file share (temp file, fsync, atomic move, under its root) | tested | `inf/routing/DerivedDestinationDeliveryAdapter.java:144,203`; any server folder accepted as the root (P1-C delivery) | DerivedDestinationDeliveryAdapterTest, DerivedDeliveryReceivedOrNotTest (temp folder) |
| Network share | UNC path | partly | No UNC handling or test; the path is taken as typed | none |
| SFTP | password / key | **missing** | No SFTP code or library | none |
| HTTPS, main store | none, basic, API key, bearer, OAuth2 client credentials (profile-driven) | built; OAuth2 tested | `inf/delivery/DestinationProfiles.java:307-315`, `inf/delivery/ProfileDestinationDeliveryAdapter.java:122` | ProfileDestinationDeliveryTest (32, loopback server; OAuth2 only for sign-in) |
| HTTPS, split | none, basic, API key, bearer (OAuth2 refused) | built; none tested | `DerivedDestinationDeliveryAdapter.java:50,204`; a non-Latin-1 file name is never sent (P1-C delivery, must 2) | DerivedDeliveryReceivedOrNotTest (loopback, no sign-in); other cases mocked |
| HTTPS | client certificate alone, or with a token | built | `DestinationProfiles.java:298-301`, `inf/certificates/ConnectionCertificates.java` | ConnectionCertificatesTest (real HTTPS with client auth: handshake only, no delivery); ClientCertificateStorePostgresTest |
| Cloud storage | S3, Azure Blob, GCS | **missing** | No SDK or code | none |
| SharePoint / OneDrive | | **missing** | No Graph code | none |
| Destination profiles | a destination's answers as data | tested | `DestinationProfiles.java:189`, `securedoc-domain/.../integration/DestinationSettings.java:30-117` | ProfileDestinationDeliveryTest (loopback) |
| Delivery key, resend | same ids on every try, saved progress, Send again / Resend all, split never twice | tested | `securedoc-domain/.../delivery/DeliverySubmission.java:79-87`, `app/pipeline/ExportJobService.java:377,404` | ProfileDestinationDeliveryTest `aLostAnswerIsRepeatedWithTheSameIdsAndStoredOnce` (loopback) |
| Delivery key, ask before resending after an unclear answer; folder read back by SHA-256 | | **branch** `r26/R26-C3-delivery-key` `0890847a` (with round 27) | | branch tests |
| Hold gate | one gate right before every send | built | `app/lifecycle/hold/HeldSendGate.java:43`, `ExportJobService.java:817` | EverySendPassesTheHoldGateTest, HeldSendGateTest; DeliveryHoldsPostgresTest |
| Hold gate | a send keeps its own refusal when the adapter drops the cause | **branch** `r26/R26-C2b-held-remembered` `952ccb1a` | | branch tests |
| Destination per entity | one enabled main destination per entity | built | `app/integration/IntegrationConnectionService.java:324` | no service test for the rule |
| Destination per entity | its own document store or its own folder, fail closed, retire | **branch** `r27/R27-C2-main-destination-per-entity` `dfff569f` | | branch tests |

## Splits and routing

| Interface | Variant | Mark | Code place or gap | Tests |
|---|---|---|---|---|
| Split | by document type | **missing** | Rules match a marker only (barcode, QR code, text pattern in a page corner: `securedoc-domain/.../routing/RoutingRule.java`); the document type is recorded, never routed on | none |
| Split | by rule (marker → pages → new PDF) | built | `app/routing/service/DerivedRoutingService.java:68,177-215` | DerivedRoutingFailureRecordingTest, DerivedRoutingIntakeTypeTest |
| Split | per destination: one job per split, optional copy to the main store | built | `DerivedRoutingService.java:111,203`, `ExportJobService.java:879`, `app/export/service/SplitStoreExportService.java` | DerivedDeliveryReceivedOrNotTest (loopback, temp folder); SplitsToDocumentStorePostgresTest |
| Each on its own | one document fails, the others route | built | `DerivedRoutingService.java:126-132,182,210-214` | DerivedRoutingFailureRecordingTest (unit) |
| Each on its own | routing failure never undoes the main delivery | built | `app/pipeline/MasterExportCompletion.java:45-59` | DerivedRoutingPostExportFailureTest (unit) |
| Each on its own | one destination down pauses only its own jobs | built | `ExportJobService` classify/apply, pause per destination | ExportFollowupsTest; JdbcExportFollowupsPostgresTest; no end-to-end split run |

## Notifications

| Interface | Variant | Mark | Code place or gap | Tests |
|---|---|---|---|---|
| Email | entity's own SMTP server, or Microsoft 365 | tested | `api/notifications/EntityMailServers.java:76-153`, `NotificationSettingsController.java:36-74`; no notice when the mail server itself fails (P1-C support, must 2) | NotificationsAppPostgresTest (real fake SMTP on 127.0.0.1) |
| Email | approval by one-click link (a supervisor still signs in) | built | `api/notifications/ApprovalLinkController.java:48-57`, `DeliveryApprovals.java:150-326` | — |
| Webhook | outbound HTTP | **missing** | No code | none |
| Teams / Slack | | **missing** | The shared library has the channels (`db/comments/platform-tables.sql:378-381`); LexaVault does not use them | none |

Email goes out for:
- Destination problems: paused, needs IT, busy more than 30 minutes, all unreachable.
- Outages: storage, intake, source, repeated failures, AI model, reading service, disk almost full, key service, erase log, a stage not taking work.
- A daily stuck-cases summary.
- Certificates expiring at 30, 7 and 1 days.
- Files rejected, and policy changed.
- Approvals.

Nothing goes out for a delivery hold being set or lifted (audit only), or for a support window (not built).

## Operations and other interfaces (not in the list)

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Health, readiness, liveness (details hidden) | built | `api/security/SecurityConfig.java:36`, `application.yml:62-70` | Task0273ReadinessAddressTest |
| Support › Status, dependency checks, diagnostic bundle | built | `api/monitoring/SupportStatusController.java:59-85` | MonitoringChecksTest (loopback) |
| Metrics (Prometheus / OpenTelemetry) | **missing** | No library or code (BUILD-PLAN R28-C3) | none |
| Audit export (CSV / JSON, up to 5,000 rows) | built | `api/controller/AuditController.java:115-157` | CsvFormulaCellTest |
| SIEM / syslog | **missing** | JSON log files only | JsonLoggingConfigurationContractTest |
| AI link (OpenAI-compatible, server pool) | built | `securedoc-ai/.../OpenAiCompatibleSensitiveContentAnalysisAdapter.java`, `AiServerPoolSensitiveContentAnalysisAdapter.java:117` | VisionModelAdapterTest (loopback) |
| Reading service (OCR) | built | `api/monitoring/ReadingServiceCheck.java`, `reading-service/` | Task0263ReadingServiceCheckTest |
| Storage | built, encrypted; local file system on one server, `SHARED_FILESYSTEM` with several (local is refused then) | `inf/storage/LocalFileStorageAdapter.java:185-198`, `FileEncryption.java` | LocalFileStorageAdapterTopologyTest; StoredFilesPostgresTest |
| Keys and secrets | built | See "Keys and secrets" below | — |
| Database (PostgreSQL, Liquibase, audit append-only) | built | `inf/.../db/changelog/` | *PostgresTest |
| Outbound address rule (https, public addresses, cloud-metadata guard) | built | `app/integration/OutboundAddressRule.java`, `OutboundAddressGuard.java` | — |
| Certificate rotation job (client and sender) | built | `api/lifecycle/ClientCertificateScheduler.java` | — |
| Product telemetry (opt-in, pseudonymous, own log file) | built | `app/telemetry/ProductTelemetryService.java` | — |
| Reports and records as downloads (compliance, trial, redaction record PDFs; report CSV) | built | `api/controller/ComplianceReportController.java`, `RedactionRecordController.java`, `api/reports/ReportTabsController.java:80-141` | — |
| Antivirus for every source | **branch** `r28/R28-C2-work-copy` | platform-core file scan, one gate for every source | branch tests |

## Files

| Variant | Mark | Code place or gap | Tests |
|---|---|---|---|
| PDF with text | tested | Every source takes PDF only | intake-paths (all five paths) |
| Scanned PDF | built | OCR by Tesseract or the reading service: `inf/ocr/TesseractOcrAdapter.java`, `api/monitoring/ReadingServiceCheck.java` | TesseractOcrAdapterCleanupTest, TesseractOcrAdapterSpatialReadingOrderTest; the M1 rounds (GPU, by hand) |
| Mixed (text and scanned pages) | built | Each page takes its own route (`app/detection/service/SensitiveDataDetectionService.java:932`) | the M1 rounds (by hand) |
| Password PDF | built | Upload and push API take a password once, held in memory and wiped (`inf/intake/PdfBoxDecryptionAdapter.java`); folder and polling refuse it | PdfPasswordUploadTest |
| Damaged | built | Refused at intake by the PDF check; on the branch, one gate for every source | UploadDocumentPdfCheckTest; branch IntakeAcceptGateTest |
| Huge, many pages | built | 500 pages per file, 50 files per case, page side at most 50 inches (`securedoc-domain/.../document/CaseLimits.java:9-16`); byte limits per source | WatchedFolderIntakeService and ExternalIntakeService page checks (unit) |
| TIFF, multi-page images, JPEG, PNG | **missing** | Refused as not a PDF (`studio/intakeRules.test.ts:35`); `DocumentType` has an image value, nothing converts an image | none |
| Word / Office | **missing** | No code (owner decides) | none |
| Zip of files | **missing** | No code | none |

## Email intake and shares

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Mailbox (IMAP, Microsoft 365) | **missing** | No mail reading code; mail is outbound only | none |
| Forwarding to an address | **missing** | No receiving mail server | none |
| Watched share on SMB / NFS | partly | The watched folder reads any path the server has mounted, with a lock while writing; no SMB or NFS code, no UNC handling, never run on a share. Several servers on one folder: `docs/architecture/MULTI_NODE_WATCHED_FOLDER_COORDINATION.md` | temp folders only |

## Sign-in extras

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| MFA | partly | Left to the sign-in provider; the API does not check `amr` or `acr` | none |
| SCIM user provisioning | **missing** | Persons and groups come from the token at sign-in | none |
| Group-to-role mapping | tested | See "Sign-in" above | install-proof.mjs |
| Session timeout | partly | The access token's expiry and its refresh decide (`frontend/securedoc-ui/src/api/auth.ts:163-196`); the screens have no idle timeout | e2e-oidc specs (browser, mocked) |

## Keys and secrets

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Stored-file keys | built | AES-256-GCM per file, the data key wrapped by the customer's Vault Transit key, reached by AppRole (platform-core); plain http to Vault refused except to localhost | platform-core crypto tests; StoredFilesPostgresTest |
| Customer-held key, KMS / HSM | partly | The key already sits in the customer's own Vault; no cloud KMS or HSM option | none |
| Key per entity | **missing** | One wrapping key per installation (P1-A S4) | none |
| Rewrap after a compromise | **missing** | platform-core offers it, LexaVault never calls it (P1-A S5) | none |
| Certificate rotation (client and sender) | built | `api/lifecycle/ClientCertificateScheduler.java`; notices at 30, 7 and 1 days | ClientCertificateStorePostgresTest |
| Secret store | partly | Secrets by `env:` / `file:` reference (`api/notifications/AppSecretResolver.java:34-92`); the database password sits plain in a settings file with narrowed rights (P1-A S20); no Vault KV or cloud secret manager | MailAndSecretsTest, SecretReferencesApprovedNamesTest |

## Audit out

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Auditor export (CSV / JSON) | partly | `api/controller/AuditController.java:115-157`; stops at 5,000 rows with no mark in the file (P1-B audit, must 5) | CsvFormulaCellTest |
| Redaction records, compliance report (PDF) | built | `api/controller/RedactionRecordController.java`, `ComplianceReportController.java` | — |
| SIEM: syslog, Splunk, Elastic, webhook | **missing** | JSON log files only, which a log shipper can read | JsonLoggingConfigurationContractTest |

## Scale

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Several servers | built | Cluster kit and rolling patch (`install/cluster/`); run-once jobs by advisory lock; claim tokens on every stage | `scripts/testing/Test-LexaVault-RollingPatch.ps1` (dry run and refusals); no real two-server run |
| Throughput | **missing** | Worker counts per stage within the connection pool (`application.yml:31-34`); nothing measured. A hung step keeps its job for ever; no statement timeout (P1-B scale, musts 1 and 3) | none |
| Many entities, many users | built, not measured | Entities as tenants; one folder per entity off by default. Each open Cases page reloads every case every 4 s with queries per case (P1-B scale, must 4) | none at volume |
| Queues under load | built, not measured | Pipeline jobs with claims, fencing and at most 3 attempts | none at volume |

## Resilience

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Backup and restore | built (offline) | `docs/install/backup-and-restore.md`; erase replay after a restore | restore rehearsal by hand (`test-tools/restore-rehearsal/`), not in CI |
| Database failover | **missing** | One JDBC address; no guide for a standby (P1-A S25) | none |
| Crash recovery | built | Claim tokens, orphaned work sent again, partial files deleted; a record whose file is missing waits for ever (P1-A S3) | PackageProcessingRecoveryServiceTest |
| Disaster recovery runbook | **missing** | The backup guide covers one server's restore only (P1-A S26) | none |

## Network and hosts

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Outbound proxy | partly | Destinations and polling use it; the AI link, the reading service, the OIDC key fetch and mail do not (P1-B) | no test of the proxy itself |
| Air-gapped install, offline updates | **missing** | No offline bundle; the reading service needs a package download (P1-B) | none |
| TLS to the key service, destinations, sources | built | https required (Vault: except localhost); outbound https rule | loopback HTTPS tests |
| TLS to the database | **missing** | No `sslmode` anywhere; the kit refuses one in the URL (P1-A S2, P1-B) | none |
| Windows server | built | One-machine, service and cluster kits (PowerShell) | install proof on Windows (CI) |
| Linux server | partly | By hand from INSTALL.md; no systemd unit | install proof on ubuntu-24.04 (CI) |
| Docker, Kubernetes | **missing** | The product ships no image | none |
| Database versions | built for 16 only | INSTALL.md requires PostgreSQL 16; CI runs 16 | CI |

## Time zones, languages, accessibility

| Interface | Mark | Code place or gap | Tests |
|---|---|---|---|
| Time zones | built | The entity's zone, else the browser's (`studio/entityZone.ts:10-21`); reports and notices use the entity's zone (`api/controller/CurrentUserController.java:39`) | screen tests |
| Languages of the found labels | built | en, es, pt, de, nl (`app/detection/ownlabel/LanguagePack.java:27`) | Task0313LanguagePackDateRoleTest |
| Languages of the screens and reports | **missing** | English only | none |
| Accessibility of the screens | tested | axe checks on the Case File screens (`frontend/securedoc-ui/e2e-a11y/`), in CI | test:a11y (2 shards) |

## Testing each cell for real (the BUILD-PLAN rule)

The rule is one real throwaway local server per cell, never the protected containers. Today that exists for:
- Keycloak (OIDC).
- Loopback HTTP(S) (destinations, polling, AI, mail token).
- A fake SMTP server.
- Temp folders.
- Throwaway Postgres.

Not yet:
- An SFTP server.
- An LDAP server.
- A SAML IdP.
- An HTTPS server that takes a delivery with a client certificate (today only the handshake is tested).
- A real network share.
- `intake-paths.mjs` in CI, with a real machine token instead of the LOCAL header.
