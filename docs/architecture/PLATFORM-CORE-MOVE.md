# What could move from LexaVault to platform-core

Item P1-C-PLATFORM (owner decision, 2026-12-20 10:03: anything not truly LexaVault-specific moves to platform-core, existing code included). This is a **read-only inventory**. Nothing has moved. No move starts before the owner and the design chat agree the order.

Read on `next` f36583b3 against platform-core `main` d528c33 (version 1.3.0 in use). Paths are under `backend/`. Sizes are `wc -l`. "Vero" is the other product that would reuse the shared parts; it is named here only to judge reuse, never in code.

## The short answer

- About **1,300 main Java files** in LexaVault. Roughly **85 to 90% are truly LexaVault** (detection, redaction, Verify, review, case files, kinds packs, the pipeline stages and their screens).
- About **120 to 150 files (roughly 9,000 to 11,000 lines)** are generic or generic-but-tangled.
- The strongest cases are **pieces that exist twice today**: once in LexaVault and once in Vero, with no shared copy in platform-core (list in "Duplicates").
- LexaVault already uses most of platform-core: crypto, erase-log, errors, fields, identity, integration, licensing, monitoring, notifications, outbound and setup. `platform-errors` and `platform-outbound` come in through the BOM with no entry of their own in a LexaVault pom: 13 imports of `com.documentplatform.errors`, 19 of `com.documentplatform.outbound` (including `AddressGuard`).
- Several generic pieces sit in **frozen areas** (Enterprise Identity R1, OIDC session continuity). They are marked **FROZEN**. They move only with the owner's yes.

## Duplicates (the first candidates)

| LexaVault | Same job elsewhere | Proposed |
|---|---|---|
| `api/upload/RequestBodyLimitFilter` (+ exception, 153 lines) | Vero `sdv-web` `RequestBodyLimitFilter` | One copy in a new `platform-web` |
| `api/observability/RequestCorrelationFilter`, `MdcTaskDecorator` (63) | Vero `CorrelationIdFilter`; platform-core `platform-monitoring-spring` `RequestReferenceFilter` (`X-Request-Id`, MDC `ref`) | Fold into `platform-monitoring-spring`; settle one header and one MDC key |
| `api/protection/ScheduledWorkGate`, `WorkGateInterceptor`, `EraseLogWorkGate`, `EraseLogCheck` + `application/port/out/WorkGate` (~275) | Vero `WorkGate`, `EraseGateFilter` | `platform-erase-log-spring` |
| `api/config/AppSchemaCompatibility`, `AppSchemaCheck` (270) | Vero `DatabaseSchemaCheck`, `SchemaStep`, `PlatformSchemaRuns` | `platform-setup` (retired-file list and setting names passed in) |
| `infrastructure/identity/PlatformIdentityReads` (186), `PlatformIdentityAdminReads` (55) | Vero's own `PlatformIdentityReads` (131) | Reads over `idn_*` into `platform-identity-jdbc` (**FROZEN**: identity) |
| `infrastructure/casefields/JoiningDataSource` (50), `api/notifications/JoiningDataSource`, `api/licensing/TransactionConnections` (109) | Vero `JoinedDataSource` (48) | One "join Spring's transaction" DataSource in platform-core (e.g. `platform-fields` jdbc, used by licensing and notifications too) |
| `infrastructure/pdf/WorkFolder`, `SealedWorkFile`, `TempFileCleanup` (~400 of 599) | Vero `EncryptedScratch` (295), `PdfWork` | New `platform-workfiles` |
| `infrastructure/storage` volumes, probe, `StoredFileRecords` | Vero `StorageVolume`, `LocalFilesystemStorageProvider`, `LocalFilesystemVolumeProbe` | New `platform-storage` (high risk, see below) |
| `infrastructure/delivery/RetryAfter` (44) | platform-core `platform-outbound` `RetryAfter` | Use the library's; carry the 1-hour cap into it |
| `infrastructure/certificates/JdbcClientCertificateStore` (248, implements `CredentialStore`) | platform-core `platform-integration` `PostgresCredentialStore` (`int_credential`) | Switch to the library store; migrate `integration_client_certificates(_changes)` |
| `infrastructure/intake/polling/HttpPollingSourceAdapter` (341), `PollingTokens` (93) | platform-core `platform-integration` `PollEngine` (API_POLL) | Retire in favour of `PollEngine` rather than move |
| `application/integration/OutboundAddressGuard` (83), `OutboundAddressRule` (149) | platform-core `platform-outbound` `AddressGuard` (already imported in 3 places) | Fold into `AddressGuard`: two copies of one security rule must not drift |
| `application/observability/SafeUrls` (34) | platform-core `platform-errors` `SafeText` | Merge into `SafeText` |
| `domain/error/LvCoded`, `CodedArgumentException`, `CodedStateException`, `application/exception/*` base classes | platform-core `platform-errors` `PlatformCode`, `HasPlatformCode`, `PlatformError`, `Catalogue` | Rebase on `platform-errors`; the 181 `LV-` codes stay LexaVault's |
| `domain/identity/TenantId` | platform-core `platform-identity-core` `EntityId`/`EntityUuid` | Replace over time (used everywhere) |
| `infrastructure/event/OutboxDomainEventPublisher` + `outbox_events` | platform-core notifications `PostgresOutboxStore`, integration `PostgresCallbackOutbox` | Nothing reads it (CL-032): **delete** rather than move (owner's yes for a delete) |

## (b) Generic, can move as is

| Classes | Size | Tests that move | Joins | Vero would use | Risk |
|---|---|---|---|---|---|
| `api/csv/CsvCells` (spreadsheet-formula guard) | 1 / 32 | `CsvFormulaCellTest` | new `platform-web` | Yes (CSV reports) | Low |
| `api/error/PlatformRefusals` (finds a `PlatformCode` in the cause chain) | 1 / 25 | none | `platform-errors` | Yes | Low |
| `api/processing/ElasticWorkers` (resizable worker pool) | 1 / 118 | `WorkersThatGrowTest` | new `platform-jobs` | Unlikely today | Low |
| `infrastructure/casefields/NoKeyService` (development key service) | 1 / 69 | none | `platform-crypto-testkit` | Yes (local runs) | Low |
| `infrastructure/storage/FileEncryption`, `DecryptingInputStream` | 2 / 265 | `FileEncryptionTest` | `platform-crypto` | Yes (files at rest) | Medium: the on-disk format must stay byte-compatible; one tie (`TechnicalFailureCode`) to swap |
| `infrastructure/checksum/Sha256ChecksumAdapter`, `domain/vo` `Checksum`, `FileName`, `MimeType` | 4 / ~180 | `ValueMessagesDoNotEchoInputTest` | `platform-errors` or a small `platform-values` | Yes | Low |
| `infrastructure/intake/trigger/XlsxSheet`, `TriggerTables` | 2 / 511 | `TriggerFileReaderFormatsTest` (part) | `platform-fields` (field import) | Possibly | Low |
| `infrastructure/ocr/PageStraightener` (deskew) | 1 / 148 | `PageStraightenerTest` | new `platform-pdf` | No OCR in Vero today | Low |
| `ai` server client: `LearnedServerLimit`, `AiServerRequestLimit`, `AiRequestLog`, `AiServerPin`, `JsonNodeValues`, `LocalModelServer` | 6 / 578 | 4 tests in `securedoc-api/src/test/.../ai/analysis` | new `platform-ai-client` (beside `platform-model-governance`) | Not today (no AI client in Vero) | Low; move only when a second product needs AI |

## (c) Generic but tied to LexaVault

| Classes | Size | What ties it, and the cut | Tests | Joins | Vero | Risk |
|---|---|---|---|---|---|---|
| `api/platform/RunOnce` (one server runs a job; PostgreSQL session lock) | 1 / 104 | Lock name `lexavault.run-once:` and `securedoc.cluster.run-once`: pass both in | `RunOnceTest`, `RunOncePostgresTest` | `platform-jobs` | Yes (its schedulers) | Medium: lock names must not change while servers run |
| `application/observability/StructuredLogContext` (+ `application/telemetry`) | 3 / ~400 | Fixed MDC key list holds `findingCount`, `pageCount`; telemetry names LexaVault: app supplies keys and product name | `StructuredLogContextTest`, `ProductTelemetryServiceTest` | `platform-monitoring` | Yes (MDC in 35 files) | Low |
| `application/resilience/SelectiveRetryExecutor`, `application/error/DatabaseFailure` | 2 / 160 | Retries one LexaVault exception; names `LV-SYS-003`: take a predicate, return a kind | none | `platform-errors` | Yes | Low |
| `api/config/NodeIdentityDefaults` | 1 / 86 | `securedoc.logging.node-id` etc. | `NodeIdentityDefaultsTest` | `platform-setup` | If several servers | Low |
| `api/notifications/AppSecretResolver` (`env:`/`file:` secrets, per entity) | 1 / 93 | `LEXAVAULT_SECRET_*` prefixes, `securedoc.secrets.directory`: pass in | `MailAndSecretsTest` (part) | `platform-notifications` `secret/` | Unclear | Medium: a security boundary |
| `infrastructure/secrets/IntegrationSecrets` | 1 / 61 | Name allow-list from `SecretReferenceRule`: a resolver decorator | `SecretReferencesApprovedNamesTest` | same | Yes | Low |
| `api/notifications/EntityMailServers`, `MailSettings`, `MailSettingsStore`, `NotificationPeople` | 4 / ~360 | Tables `notification_mail_settings`, `notification_people` (changelog 063) | `MailAndSecretsTest` | `platform-notifications` | Yes | High: the tables move to platform-core |
| Certificates: `application/integration/ClientCertificateService`, `SenderCertificateService` + ports; `infrastructure/certificates/ConnectionCertificates`, `JdbcSenderCertificateStore` | ~11 / ~1,300 | `IntegrationConnection`, audit action, tables `integration_sender_certificates(_changes)`: keep the connection mapping and audit in LexaVault | `ClientCertificateServiceTest`, `SenderCertificateServiceTest`, `SenderCertificateStorePostgresTest`, `ConnectionCertificatesTest` | `platform-integration` (credentials) | Yes (mTLS sources) | Medium: owned tables, row locks |
| Watched folders: `LocalWatchedFolderSourceAdapter` (740), `WatchedFolderPaths`, `WatchedFolderProperties`, `JdbcWatchedFolderLeaseAdapter` | 4 / ~1,000 | `securedoc.intake.watched-folder.*`, trigger files and cases: move the path guard and lease only | `Task0274WatchedFolderPathsTest`, `JdbcWatchedFolderLeaseAdapterTest` | `platform-integration` (beside `WatchSource`) | Likely | Medium: the lease table, the root allow-list |
| Delivery to a folder: `StagingFolder`, `DeliveryProgress`, `LocalFolderDeliveryAdapter` | 3 / ~510 | `securedoc.delivery.*`, case and cycle names: keep the naming | `DeliveryLeftoverPostgresTest` (part) | `platform-integration` (`FolderTarget`) | Yes | Medium: on-disk layout |
| Processing lock: `DatabaseProcessingLockAdapter` + entity | 3 / ~160 | Table `processing_locks` | none | `platform-jobs` | Yes | Low |
| **Job queue**: `JdbcPipelineJobRepository` (902), `JdbcQueueWork`, `PriorityTurns`, `JdbcFinishedJobCleanupRepository`, `JdbcCapacityRepository`, `domain/pipeline` | ~13 / ~1,700 | The `PipelineStage` enum, package joins, tables `pipeline_jobs`, `capacity_maximums`, `source_priorities`: a claim/lease/retry queue keyed by a string stage | 6 PostgreSQL tests + `StagedPipelinePostgresTest` | `platform-jobs` | Maybe | **High**: the hot path |
| **Storage**: `LocalFileStorageAdapter`, `StoredFileRecords`, `ProcessingStorageFilesystemProbe`, `JdbcProcessingStorageConfigurationRepository`, `UnrecordedFileSweepAdapter`; `StoredFileErasure` | ~7 / ~1,300 | `PackageId`, cycle pins, tables `stored_files`, `processing_storage_*`: keep case and cycle pinning | `StoredFilesPostgresTest`, `ProcessingStorageNodesPostgresTest`, `UnrecordedFileSweepPostgresTest`, `EraseReplayDrillPostgresTest` (part) | new `platform-storage` | Yes (duplicate) | **High**: encryption at rest, file layout, irreversible deletes |
| **Audit**: `JpaAuditPortAdapter`, `JpaAuditQueryPortAdapter`, `AuditService`, `domain/audit` (194 actions) | ~12 / ~1,100 | The action catalogue and case ids stay: an append-only store with a string action | `AuditRecordsAppendOnlyPostgresTest`, `RefusalAuditTransactionTest` and more | new `platform-audit` | Has its own audit module | **High**: legal record; low gain for Vero |
| `domain/integration` `IntegrationConnection` (13 files, 871) | 13 / 871 | Overlaps `IntegrationConfig`: shrink to a LexaVault binding | `IntegrationConnectionTest` | `platform-integration` | Yes | High |
| **FROZEN** `api/security` `IssuerKeyCache`, `OneBearerTokenResolver` | 2 / 126 | No LexaVault imports | `IssuerKeyCacheTest`, `OidcFilterChainTest` (part) | `platform-identity-spring` | Yes | High: OIDC session continuity |
| **FROZEN** `api/security` `RequireRole`, `RequireCapability`, interceptors, refusal recorders | ~10 / ~490 | `ProductRole`/`UserCapability`, request context, audit: generic annotations over a role interface | many API tests | `platform-identity-spring` | Partly (has its own) | High: every controller |
| **FROZEN** `api/identity` `LoginConnectionsConfig`, `OutboundRulesConfig`, `SignInConnectionTest`, `LoginConnectionService`, `StoredLicenceKey`; `infrastructure/identity` `LastEntityStore`, `EntitySlotStore` | ~7 / ~770 | `AppSecretResolver`, audit, `tenants` and `person_last_entity` writes | `LoginConnectionServiceTest`, `PlatformIdentityReadsPostgresTest`, `EntitySlotsPostgresTest` | `platform-identity-*`, slots to `platform-licensing` | Yes | High: Enterprise Identity R1 |
| `securedoc-scan-bridge` (standalone app) | 36 / 3,968 | 14 files name LexaVault; `LexaVaultScannerDeliveryClient`: delivery becomes a plug-in target | 21 tests in the module | new `platform-scan-bridge` | Possibly | Medium: Windows WIA, loopback filter |

Not worth moving on their own: the small generic-shaped ports (`TransactionPort`, `ProcessingLockPort`, `ReplayableContent`, `ChecksumPort`, `DomainEventPublisher`), branding, support and `StartupFailureLogger` (each platform-core module has its own failure analyzer).

## Orphans found on the way

- Tables `tenant_license_records` and `tenant_license_assignments` (changelog 029): no Java reads or writes them (0 references), next to platform-licensing's own tables. Candidates for retirement (a schema change: owner's yes).
- `outbox_events`: written, never read (above).

## A proposed order (for the owner and the design chat)

1. **Duplicates with low risk:** `CsvCells`, `PlatformRefusals`, `SafeUrls` into `SafeText`, `RetryAfter`, `OutboundAddressGuard`/`Rule` into `AddressGuard`, `RequestBodyLimitFilter`, the joining DataSource, `NoKeyService`. Small, tests move with them, both products gain.
2. **Shared runtime helpers:** `RunOnce`, `ElasticWorkers`, the processing lock (a new `platform-jobs`); `StructuredLogContext` and the correlation filter (one header, one MDC key); the work gate; the schema check; `NodeIdentityDefaults`.
3. **Errors:** LexaVault's exception bases onto `platform-errors`; the codes stay.
4. **With tables (each needs a migration plan and the owner's yes):** client certificates to `PostgresCredentialStore`, sender certificates, mail settings, watched-folder lease, then storage and erasure, then the job queue. Audit last, or not at all.
5. **FROZEN items:** only on the owner's word, one at a time, with the sign-in tests run before and after.

Each move would be one platform-core release (version bump in `backend/pom.xml`, which is a dependency upgrade: owner's yes) and one LexaVault change that deletes the local copy, with the same tests passing on both sides.

## How this was made

Three read-only passes (api; application with ai and worker; infrastructure, domain, scan-bridge and the changelogs). I then checked these by hand: the pom and import counts above, the Vero duplicates of the request-size filter, correlation filter, work gate, erase gate and schema check, `RunOnce`'s ties, `AddressGuard` in platform-outbound, `SafeUrls` having no LexaVault imports, and the 0 references to the two license tables. Sizes are approximate where a row groups several files.
