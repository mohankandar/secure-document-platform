# Map: Entities, licensing, platform admin, setup and install

_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

## What this area does (plain English, 5-15 lines)

- **Install and upgrade.** A new or upgraded installation is brought up by separate commands, never by the app at start:
  the *schema step* (makes and upgrades every table, gives the everyday database account its rights), the platform's
  *setup* command (stores the customer, the licence, the entity slots, the login system and group grants; it lives in its
  own jar, `securedoc-setup`), the *first-entity* command (activates and names the customer's first entity), and for a
  developer machine the *demo step* (makes the demo entity and its demo records). Two one-off carry-over tools move data of
  old releases (login connection and grants; case fields).
- **Entities.** A customer has numbered "entity slots" in its licence. A Business Admin activates, names, suspends,
  resumes and sets the time zone of slots in Admin > Entities. LexaVault keeps its own row per active entity (`tenants`)
  that follows the slot.
- **Licensing.** The stored, signed licence decides whether new work may be taken in (fail closed), whether outputs are
  marked as a test licence, and how many pages each entity used this month (each document's pages counted once).
  Admin > Licensing shows it, read only.
- **Platform admin.** Admin > Health (service checks, failed cases), the stage queue, worker maximums, product telemetry
  status, and the watched folder's settings and manual scan.
- **Configuration.** One big wiring class (`ApplicationServiceConfig`) builds the application services; small config
  classes wire case fields, delivery, secrets, the web interceptors. `application*.yml` holds every setting and each
  Spring profile. A development build (`-Pdev-build`) is the only one that trusts the demo licence key; a CI guard keeps
  other product names out of the public repository.

## Main flows

### F1. Fresh installation (production)
1. Build: the parent pom picks `licence.build` = `production` unless `-Pdev-build` (`backend/pom.xml:34`, `:78-80`). The
   api and setup jars copy `backend/licence-build/<licence.build>/META-INF/platform/*` into the jar
   (`backend/securedoc-api/pom.xml:209-217`, `backend/securedoc-setup/pom.xml` resources block). Production ships no
   key file (`backend/licence-build/production/META-INF/platform/licence-build.properties:1-3`).
2. Schema step, as the schema owner: `SchemaStep.main` (`backend/securedoc-api/src/main/java/com/securedoc/install/SchemaStep.java:106`)
   → `run` (`:111`) reads `LEXAVAULT_SCHEMA_DB_*` from the environment only (`InstallDb.fromEnvironment`, `install/InstallDb.java:26-49`)
   → `apply` (`SchemaStep.java:137`): fields Flyway run first (`:139`), `CaseFieldCarryOver.run` (`:140`), Liquibase app
   changelog (`:140`, `liquibaseUpdate` `:239`), the other four Flyway runs (`:142-144`, list `:62-70`), platform table
   comments (`:145`, `:156`), and with `--runtime-user NAME` the runtime rights (`:146`, `grantRuntimeUser` `:257`;
   task 0276: read on four columns of `databasechangelog`, `:299`).
   Launched by `scripts/Invoke-LexaVault-SchemaStep.sh:19`, `.ps1:38`, `docs/install/INSTALL.md:40`, CI `.github/workflows/ci.yml:132`.
3. Setup (platform-core, not LexaVault code): `com.documentplatform.setup.SetupCommand` from `securedoc-setup` jar
   (`backend/securedoc-setup/pom.xml` mainClass; `scripts/Setup-LexaVault.sh:25`), with `install/product-roles.json`.
   It writes `platform-tenant.properties`, which the app imports (`application.yml:14-15`; **0139:** the AI settings file `lexavault-ai.properties` is imported the same way, `:16`).
4. First entity: `scripts/Invoke-LexaVault-FirstEntity.sh:16` / `.ps1:25` start the normal app jar with
   `--activate-first-entity --entity-slot=... --entity-name=... --server.port=0 --server.address=127.0.0.1`
   → `FirstEntityCommand.run` (`api/identity/FirstEntityCommand.java:29`) → `EntitySlotService.activateFirst`
   (`api/identity/EntitySlotService.java:177`) → exit 0/2/1 via `System.exit` (`FirstEntityCommand.java:40`).
   While this option is present the work gate takes no work (`api/protection/EraseLogWorkGate.java:32-35`).
5. App start: `SecureDocumentPlatformApplication.main` (`api/SecureDocumentPlatformApplication.java:18-25`; its
   `application()` `:27-38`) adds `StartupFailureLogger`, `DeliveryTypeCheck`, `DatabaseTlsCheck` and `DatabaseTimeLimitsCheck` (map 12). Task 0278: as a Windows service (procrun,
   jvm mode) `--lexavault.service=start` starts the app and waits (`api/WindowsService.java`, `start` and
   `runUntilStopped`), `--lexavault.service=stop` only signals it (a latch in the system properties, shared across the
   launcher's class loaders); without either argument nothing changes. An app that ends by itself ends the wait, even when it is already mid-close (closed, its ContextClosedEvent sent, still "active"): `runUntilStopped` checks `isClosed()` and doesn't close it again (fix 0275 close race; test `WindowsServiceTest.aContextAlreadyClosingByItselfEndsTheWaitAtOnce`). Scripts: `install/windows-service/`; Liquibase/Flyway are off (`application.yml:20-21`, `:49-50`);
   platform-licensing-spring refuses a start without a valid licence (comment `api/licensing/PlatformLicensingConfig.java:15-16`;
   test `FreshDatabaseStartPostgresTest.theAppRefusesToStartWithoutAValidLicence`).

### F2. Local developer start (development build only)
`scripts/Initialize-LexaVault-LocalDatabase.ps1` (called by the start scripts) runs `Initialize-LexaVaultDatabase`
(`scripts/lib/LexaVaultTools.ps1:111`): schema step (`:134`), `DemoStep installed` (`:138`; exit 4 = not yet), setup with
`install/demo/*` (`:163-172`, development roles file and `--no-customer-keys` unless `PLATFORM_SETUP_VAULT_ADDR`), then
`DemoStep apply` (`:185`). The OIDC start also writes a sign-in file with the
local Keycloak via `LocalOidcSignin` (`scripts/lib/LexaVaultTools.ps1:151`). The app then runs with profile `local`
(`Start-LexaVault-Local.ps1:393`), which turns Liquibase on at start (`application-local.yml:15-17`) and LOCAL security mode (`:35`).

`DemoStep.apply` (`install/DemoStep.java:178`): loads `LicenceBuild` (refuses `LICENCE_BUILD_INVALID`, `:180-185`) →
one customer (`:248-267`) → `DemoNaming.choose` (`install/DemoNaming.java:38`) → activates slot via platform
`SlotActivation` under the stored licence (`DemoStep.java:197-208`) → `DemoAppRecords.ensure` in a small Spring context
(`DemoStep.java:211-222`, context `:275-307`, `install/DemoStepContext.java:1-24`).

### F3. Business Admin changes an entity (Admin > Entities)
Screen `frontend/securedoc-ui/src/studio/admin/EntitiesArea.tsx` → `src/api/client.ts:599-619` →
`EntitySlotController` (`api/identity/EntitySlotController.java:42-83`, all `TENANT_POLICY_MANAGE`) →
`EntitySlotService.activate/rename/suspend/resume/setTimeZone` (`EntitySlotService.java:121-167`):
1. `requireManaged` (`:265-280`): finds the person's customer, the slots they manage (`managed` `:282-289`: by verified
   sign-in groups with BUSINESS_ADMIN grants, `EntitySlotStore.slotsAdministeredBy` `infrastructure/identity/EntitySlotStore.java:81-92`;
   without a verified sign-in = every slot), locks the customer row (`EntitySlotStore.lockCustomer` `:72-74`). Else
   audited refusal `AUT_006` (`EntitySlotService.java:268-272`).
2. Platform `SlotActivation` decides (`withActivation` `:209-211`) using `licensedSlots(licence)` (`:93-101`).
3. `finish` (`:214-222`): `EntitySlotStore.mirror` (`EntitySlotStore.java:100-119`) makes/updates the `tenants` row (first
   activation also 7 `tenant_capabilities` rows, `:114-117`), and a default sensitive-data policy when missing.
4. Audit in the person's entity log and the slot's own log (`write` `:253-262`). Suspend of your own entity is refused
   `ENTITY_IN_USE_HERE` (`:140-143`).
5. The answer (`answer` `:230-244`): a refusal carries the code's own message and fix; a success says what happened (the outcome's own text, e.g. "Entity slot ENT-… activated.", or the time zone's, `timeZoneDone`), because platform-core's catalogue message for these code families is the refusal text. Test: EntitySlotsPostgresTest (`said`).

### F4. Intake asks the licence
`IntakeLicence.requireIntake` (`application/licensing/IntakeLicence.java:23`) is called by `CreatePackageService:103`,
`UploadDocumentService:97`, `SubmitPackageService:56`, `ReprocessPackageService:73`, `PollingIntakeService:156`,
`WatchedFolderIntakeService:164`; `refusal()` by `PollingIntakeService:138`, `WatchedFolderIntakeService:159`,
`LicensingController:55`. Implementation `PlatformLicence.refusal` (`api/licensing/PlatformLicence.java:164-200`):
no reading or reading older than 2 minutes → `LICENSE_CONFIGURATION_ERROR`; refused licence → `LICENSE_REQUIRED` /
`LICENSE_TENANT_MISMATCH` / `LICENSE_INVALID_SIGNATURE`; state not allowing intake → `LICENSE_NOT_YET_VALID`/`LICENSE_EXPIRED`;
product not listed → `LICENSE_NOT_PERMITTED`; entity not a slot → `LICENSE_TENANT_MISMATCH`; entity not active
(`EntitySlotStore.active`, `EntitySlotStore.java:137-142`) → `ENTITY_NOT_ACTIVE`. `requireIntake` audits in its own
transaction then throws (`:208-219`).
Readings: one daemon thread "licence-reader" every 10 s (`:42`, `start` `:92-101`), started by
`PlatformLicensingConfig.platformLicenceReadings` (`api/licensing/PlatformLicensingConfig.java:36-38`); after each
reading `PlatformUsageMeter.recordWaiting` runs.

### F5. Page metering
`DocumentRedactionService` calls `usageMeter.documentProcessed` before saving the document as processed
(`application/redaction/service/DocumentRedactionService.java:605-608`) → `PlatformUsageMeter.documentProcessed`
(`api/licensing/PlatformUsageMeter.java:66-74`): `insert ... on conflict (document_id) do nothing` into
`licence_metered_documents`; when the row is new, `record` (`:96-114`) appends a `UsageEntry` to the platform ledger on the
same transaction (`TransactionConnections`, `api/licensing/TransactionConnections.java:32-48`) and sets `recorded_at`.
If the licence can't be read / entity not in licence / product not listed, the row waits (`:100-105`) and
`recordWaiting` (`:80-94`) retries every reading.

### F6. Admin > Licensing (read)
`LicensingArea.tsx` → `client.ts:652` → `GET /api/v1/licensing` `LicensingController.licence`
(`api/controller/LicensingController.java:51-63`): intake allowed + stop code, licence view (`:65-72`), this month's
use per allowance from the ledger (`:74-93`).

### F7. Admin > Health / queue / capacity / telemetry
`HealthArea.tsx` → `GET /api/v1/platform-admin/overview` and `POST .../health-check` (`api/platform/PlatformAdminController.java:39-55`)
→ `PlatformHealthService.overview` (`api/platform/PlatformHealthService.java:107-172`): database, AI (**0139:** NOT_CONFIGURED with no link or model; a probe asks each text server or pool node `GET /v1/models` for the model, `:212-260`), OCR, storage,
delivery checks (probe only on the POST), resilience/integration summary, failed cases from incidents, FAILED packages
and manual-fallback audit records (`:131-167`), watched-folder status (`WatchedFolderScheduler.status`).
`QueueSection.tsx` → `PipelineQueueController.queue` (`api/platform/PipelineQueueController.java:50-56`); also used by
`api/reports/ReportTabsController.java:76`. `CapacitySection.tsx` → `ProcessingCapacityController`
(`api/platform/ProcessingCapacityController.java:59-96`). `TelemetrySection.tsx` → `ProductTelemetryController.status`
(`api/platform/ProductTelemetryController.java:23-46`).

### F8. Upgrade of an old database
- Identity carry-over (run on the old release, after setup, before the schema step drops the table in 062):
  `IdentityMigration` (`install/IdentityMigration.java:1-254`), via `scripts/Invoke-LexaVault-IdentityMigration.sh:14`.
- Case fields carry-over runs inside the schema step (`SchemaStep.java:140`) → `CaseFieldCarryOver.run`
  (`install/CaseFieldCarryOver.java:59-76`); 066 drops the old tables only after the table comment it writes (`:126`).

## Features and rules

- **Schema only by the schema step** — no table is changed at start; Liquibase and Flyway are off in the app. `application.yml:17-22`, `:47-50`; `SchemaStep.java:22`. Task 0037, 0114. IN USE (install scripts, CI). Test: SchemaAtStartTest (installed app runs no schema change; local start still runs it), SchemaStepTest.startupNeverRunsFlyway.
- **Database settings from the environment only** — `<PREFIX>_DB_URL/_USER/_PASSWORD`, URL must be `jdbc:postgresql:`, password in URL refused, a database on another machine without `sslmode=verify-full` refused (`DatabaseTlsCheck.problem`, `:45-47`), errors give SQL state only. `install/InstallDb.java:26-58`. Task 0037. IN USE. Test: SchemaStepTest (missing settings named, password in URL refused, unreachable gives SQL state).
- **Five platform Flyway runs, each with its own history table, baseline 0** — `SchemaStep.java:62-70`, `flyway` `:262-273`. Task 0037/0059/0060/0061. IN USE. Test: SchemaStepPostgresTest.aFreshDatabaseGetsEveryRun…, SchemaStepTest.thePlatformRunsHaveTheirOwnHistoryTables.
- **Fields run before Liquibase, then case-field carry-over** — `SchemaStep.java:73`, `:139-141`. Task 0061. IN USE. Test: CaseFieldCarryOverPostgresTest.
- **Platform table comments** — every apply runs `db/comments/platform-tables.sql`, one `COMMENT ON` per line, else fails. `SchemaStep.java:157-181`. Task 0118. IN USE. Test: DataDictionaryPostgresTest.aRerunOfTheSchemaStepChangesNoComment.
- **Runtime user rights** — revoke all then grant exactly: platform tables narrower rights map (`SchemaStep.java:82-94`) else DML, none on Flyway histories (`:310`); LexaVault tables DML except `audit_records` select+insert (`:347`), none on Liquibase tables (`:344`, `:328`); sequences usage+select (`:335`); refuses a user that owns a table (`:303-307`, `:322-326`); role name must match `[a-z_][a-z0-9_]{0,62}` (`:96`, `:118`). Task 0054, 0114, 0051. IN USE. Test: SchemaStepPostgresTest (DML only, exact platform-core rights, never changes audit trail, licence work possible, owner refused).
- **`customer-installed` check** — exit 0 when `idn_customer` has a row, 4 when none, 2 when tables missing. `SchemaStep.java:210-260`. Task 0037. IN USE (`scripts/Invoke-LexaVault-SchemaStep.*`). Test: SchemaStepPostgresTest.
- **Case-field carry-over mapping** — old identifier definitions → platform-fields specs (`CaseFieldCarryOver.spec` `:196-224`), values of business records that a case points to only (`:138-152`), a value that no longer validates is left out and counted (`:150`), conflict on main ID case-insensitivity keeps other values (`:162-169`), record id change rewrites `document_packages.business_record_id` after dropping the FK (`:170-174`; 066 re-adds it, `066-case-fields.xml:22-25`), reporting dimensions re-pointed (`:115-116`), final switched-off / required state (`:117-124`), marks table comment "moved to fld_ (066)" (`:126`). Needs exactly one customer (`:180-189`). Task 0061. IN USE. Test: CaseFieldCarryOverPostgresTest.
- **Identity migration** — copies ACTIVE old connection (only if all matched entities agree, else conflict, exit 3) and old group grants of entities whose UUID is a slot's; aliases stored as their role, unknown roles not copied; `plan` changes nothing. `install/IdentityMigration.java:111-230`, alias `:213`, exit `:77-79`. Task 0037 step 4, 0041, 0058. IN USE (scripts). Test: IdentityMigrationPostgresTest (plan/apply/rerun, alias, conflict, kept stored connection, needs setup).
- **Data dictionary generation and check** — reads the live schema (comments, types, defaults, PK/FK, indexes), writes `docs/data/DATA-DICTIONARY.md` and `RELATIONSHIPS.md`; `check` fails on a missing comment, a retired table without note, a note naming a non-retired table, a logical link to a missing column, a missing main table, or stale files. `install/DataDictionary.java:93-130`, `problems` `:222-249`, `stale` `:251-260`, `retiredTables` `:288-297`. Task 0118. IN USE (`.github/workflows/ci.yml:124-136`, `scripts/Update-LexaVault-DataDictionary.*`). Test: DataDictionaryPostgresTest.
- **Demo step activates the demo slot like a Business Admin** — under the stored licence and this build's keys only. `DemoStep.java:197-208`. Task 0037, 0054. IN USE (local start). Test: FreshDatabaseStartPostgresTest, LicenceBuildTest.theDemoStepRefusesABuildWithoutLicenceKeys…
- **Demo step finishes a half-done earlier run** — renames an activation made by `lexavault-demo-step` when no entity row yet. `DemoStep.java:238-252`. Task 0037 fix 1. IN USE. Test: ExistingDatabaseStartPostgresTest.afterTheOwnersHalfFailedRunTheNextStartFinishes.
- **Demo naming avoids the old fixed demo tenant** — slug/name taken → `<slug>-<slot>` / `<name> (<slot>)`, both taken → refused. `install/DemoNaming.java:38-73`. Task 0037 fix 1. IN USE. Test: ExistingDatabaseStartPostgresTest.
- **Demo records** — entity row + 7 capabilities, 3 reference fields (Contract Number primary 12 digits, Member Number 11, Service Entity 000-005), default policy, "Local Scanner Bridge" source; only when missing; never rebinds a principal bound elsewhere. `install/DemoAppRecords.java:77-153`. Task 0037. IN USE. Test: FreshDatabaseStartPostgresTest.setupThenTheDemoStep…
- **Demo step sets the kinds-list switch before it writes** — reads `securedoc.detection.kinds-list.enabled` (default on) from its own context and sets `RedactionCatalog.useKindsList`, as the app does at start, so the demo entity starts from the suggested settings (off: today's defaults). `DemoStep.java:212-215`. D-049. IN USE. Test: DemoStepKindsListPostgresTest.
- **`demo-step installed`** — exit 0 when the demo entity's `tenants` row exists, else 4. `DemoStep.java:141-160`. Task 0037 fix 1. IN USE (`scripts/lib/LexaVaultTools.ps1:138`). Test: ExistingDatabaseStartPostgresTest.theOldDemoTenantDoesNotCount…
- **Local OIDC sign-in file** — copies the demo sign-in file, puts in issuer, provider id, browser client id, audience, copies the role-mapping file beside it. `install/LocalOidcSignin.java:55-128`. Task 0041. IN USE (`scripts/lib/LexaVaultTools.ps1:151`, `test-tools/install-proof/install-proof.mjs:375`). Test: LocalOidcSigninTest.
- **Install command output never holds secrets** — exit codes 1 failed / 2 refused, code first. `install/InstallException.java:1-25`; `QuietLibraries.apply` (`install/QuietLibraries.java:14-20`) silences libraries. IN USE. Test: SchemaStepTest.
- **First entity at installation** — only when exactly one customer, the slot exists, and no slot was ever activated; same slot + name again = `UNCHANGED`; else `NOT_THE_FIRST`. Actor fixed `…0075`, audit `source=INSTALL`. `EntitySlotService.java:170-207`; command `FirstEntityCommand.java:43-58`. Task 0075. IN USE (scripts). Test: FirstEntityPostgresTest.theFirstEntityOnlyAndAgainChangesNothing.
- **Business Admin manages own entity and slots granted to their groups; refusal doesn't reveal existence** — `EntitySlotService.java:251-275`. Task 0058. IN USE. Test: EntitySlotsPostgresTest.aSlotTheyDontManage…
- **Cannot suspend the entity you are in** — `EntitySlotService.java:140-143`. Task 0058. IN USE. Test: EntitySlotsPostgresTest.theEntityAPersonIsInIsNotSuspendedByThem.
- **LexaVault entity row follows the slot** — `EntitySlotStore.mirror` (`EntitySlotStore.java:100-119`): ACTIVE or SUSPENDED, name follows, slug = slot id lower-case or the UUID when taken (`:121-125`). Task 0058. IN USE. Test: EntitySlotsPostgresTest.aSlotIsActivatedNamedSuspendedAndResumed…
- **Entity active = own row ACTIVE and slot ACTIVE (missing slot = own row decides)** — `EntitySlotStore.java:137-142`. Task 0058. IN USE (PlatformLicence). Test: EntitySlotsPostgresTest.anEntityIsActiveOnlyWhen…
- **Entity time zone** — own zone or the customer's; blank clears. `EntitySlotService.java:157-167`, `EntitySlotStore.zones/effective` `:145-152` (also the `EntityTimeZonePort` used by many services). Task 0058. IN USE. Test: EntitySlotsPostgresTest.theEntitysTimeZoneIsItsOwnElseTheCustomers.
- **Intake on the licence's word, fail closed** — see F4. `PlatformLicence.java:119-200`. Task 0057, 0058. IN USE. Test: PlatformLicenceTest (grace end, suspended entity, refused licence code, other product / entity not in licence, 2-minute stale reading, refusal audited once), IntakeStoppedByLicenceTest (no case, document, submit, reprocess, poll).
- **Work already taken in is always finished** — the licence is asked only where new work starts. `IntakeLicence.java:10-13`. Task 0057. IN USE.
- **Test licence marks outputs** — `PlatformLicence.testEnvironment` (`:148-155`), wired `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:346`. Kind `NON_PRODUCTION` comes from the licence (`install/demo/licence-demo.json:30`). Task 0057. IN USE. Test: PlatformLicenceTest.onlyATestLicenceMarksOutputs. (Checked against "no test mode in the product": this is the licence's kind, not a product switch.)
- **Licence state logged once per change** — `PlatformLicence.noteState` `:227-238`. Task 0057. IN USE.
- **Customer name for the compliance report from the licence** — `PlatformLicence.customerName` `:221-224`, wired `ApplicationServiceConfig.java:612`. Task 0057. IN USE. Test: PlatformLicenceTest.theCustomerIsTheLicences.
- **Pages counted once per document, same transaction as the caller** — `PlatformUsageMeter.java:66-114`, `TransactionConnections.java`, table `060-licence-usage.xml`. Task 0057. IN USE. Test: UsageMeterPostgresTest (repeats count once, test licence never bills, many servers, rolled-back result not counted, entity not in licence waits).
- **Development licence trusted only by a development build** — `StoredLicenceKey.signedByDevelopmentKey` (`api/identity/StoredLicenceKey.java:42-53`) lets the test sign-in call an `http` login system only then; `DevelopmentBuildOnly.isDevelopmentBuild` (`api/security/DevelopmentBuildOnly.java:26-31`) refuses LOCAL mode / plain files in a production build (`:44-49`). Task 0054, 0113. IN USE. Test: LicenceBuildTest, LocalModeDevelopmentBuildsOnlyTest, FreshDatabaseStartPostgresTest.aProductionBuildRefuses…
- **Delivery type must be `document-store` or `local`** — stops the start before any bean. `api/config/DeliveryTypeCheck.java:17-32`. Task 0045. IN USE. Test: DeliveryTypeCheckTest.
- **A database on another machine only over verified TLS** — the start stops before any bean when `spring.datasource.url` names a host that is not loopback (`localhost`, `127.x`, `::1`; names are never looked up) and its last `sslmode` is not `verify-full` (the mode is read as the driver reads it: only under the exact name `sslmode`, the value URL-decoded and not trimmed; any other spelling of the name, such as `SSLMODE` or ` sslmode`, is refused on every address, since the driver ignores it; found by C, 20 Dec); a non-PostgreSQL address is refused too, and so are `sslfactory`/`sslhostnameverifier`/`socketFactory` in the address or in `spring.datasource.hikari.data-source-properties.*` (they replace the driver's own server check), and so are the address parameters that name the server, `host`, `port`, `service`, `servicefile` and their `PG` forms, case ignored, in the address and as pool properties (D-044; the pool's keys are read case-ignored through Spring's `Binder`; the driver takes them over the address's own host, so `localhost?PGHOST=remote` would reach another machine without TLS; found by C against PostgreSQL JDBC 42.7.14, 20 Dec); the message names what to add, never the address. No setting allows less. The install commands apply the same rule (`InstallDb`). `api/config/DatabaseTlsCheck.java:30-181`. IN USE. Test: DatabaseTlsCheckTest (13, every accepted remote spelling checked through the driver's own `Driver.parseURL` and `SslMode.of`), InstallDbServerParameterTest (2), SchemaStepTest.aDatabaseElsewhereWithoutVerifiedTlsIsRefusedBeforeAnyConnection.
- **Start failure logs one line with an LV code** — LIC_001/LIC_003 for licence refusals, SYS_003 database, AI_007 AI warm-up (`AiModelWarmup`, task 0139), else SYS_005; platform codes beside it. `api/config/StartupFailureLogger.java:28-73`. Task 0026, 0057. IN USE. Test: FinishedJobCleanupStartupTest, LvErrorCodeFollowupsTest, MonitoringChecksTest.
- **AI servers local and offering the named model (install option, off by default)** — **0139:** `AiPinStartCheck` runs only with `securedoc.ai.pin-enabled=true` (`application.yml:149-151`; `api/config/AiPinStartCheck.java:38-60`). It checks the text server (or every pool node) and the vision server: not local → start refused (AI_006); model not listed by `GET /v1/models` → start refused (AI_008); unreachable only logged. Off, or no AI set up, nothing is checked. The model-digest pin of task 0110 is gone. IN USE when switched on. Test: AiPinStartCheckTest.
  - **0139:** done: the "local and pinned" AI check is an installation option, off by default (owner Q15)
- **AI warm-up at start (optional)** — **0139:** `AiModelWarmup` (was `OllamaModelPreloader`) sends one one-word chat request per server when `securedoc.ai.warmup-enabled` is on (`api/config/AiModelWarmup.java:29`, `:44-87`); skipped when the AI is not configured; at least one pool node must answer when fail-on-error. On in the `local` profile only (`application-local.yml:64-67`); off in `application.yml:191-194`. Test: AiModelWarmupTest.
- **AI pool node parsing** — up to 32 nodes, unique ids/URLs/loopback identity, errors never echo the raw entry. `api/config/AiServerPoolConfiguration.java:23-82`. Task 0023 B8. IN USE. Test: AiServerPoolConfigurationTest, AiPoolLoggingTest, AiServerPoolTest. (**0139:** renamed from `OllamaInferencePoolConfiguration`.)
- **AI provider wiring, tenant profiles** — default profile + per-tenant UUID profiles, heuristic only as default (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:84-316`). **0139:** one connector (`openai-compatible`) or `heuristic`; no link or no model builds the "not configured" AI, and the app still starts. IN USE. Test: AiServerPoolTest (pool adapter), AiNotConfiguredWiringTest (new, not yet committed).
  - **0139:** done: the AI is the customer's choice: one OpenAI-compatible connector, one AI link plus a text model name and a vision model name (separate vision link optional), no model-specific code, no model named in the product (owner Q1, Q15, Q18). The settings are an install file, `lexavault-ai.properties`, beside the app (or named by `SECUREDOC_AI_SETTINGS`), imported at `application.yml:13-16`; IT edits it and restarts (no screen yet: LV-234). Local development keeps its own copy at the repository root, not committed (README "AI settings").
- **Staged pipeline only** — `pipeline-mode` / `export-mode` must be empty or staged/job, inline refused. `ApplicationServiceConfig.java:885-899`, `:946-974`; `application.yml:262-266`. Task 0048, 0121 (owner 2026-11-28). IN USE.
- **Web interceptors order** — work gate on `/**`, tenant boundary then capability on `/api/v1/**`, intake space on its paths. `api/config/WebMvcConfig.java:30-37`. Task 0060. IN USE.
- **Secret references limited to approved names** — `IntegrationSecretsConfig` (`api/config/IntegrationSecretsConfig.java:17-25`) → `IntegrationSecrets.read` (`infrastructure/secrets/IntegrationSecrets.java:48-60`): missing/refused/no value, messages name the field only. IN USE (`HttpPollingSourceAdapter`, `DerivedDestinationDeliveryAdapter`). Test: SecretReferencesApprovedNamesTest, DerivedDestinationDeliveryAdapterTest.
- **Case fields wiring** — `FieldSchema.verify` at start, keys only when files are encrypted, else `NoKeyService` and a development customer id. `api/config/CaseFieldConfig.java:42-56`. Task 0061. IN USE. Test: CaseFieldsAppPostgresTest.aLocalStartWithoutAKeyService…
- **Destination delivery via published profiles** — beans only with `securedoc.delivery.type=document-store`. `api/config/DestinationDeliveryConfig.java:29-50`. Task 0087. IN USE.
- **Case-field check before export wiring** — `api/config/CaseFieldCheckConfig.java:31-53`. Task 0107; task 0264 adds both readers for scan values (`CaseFieldReadersAgree`, built from the one `TextExtractionPort`); task 0269a shares one `CaseFieldPageReadings` between them and the either-reader rule, switched by `securedoc.casefields.either-reader` (default true, logged as `CASE_FIELD_CHECK_EITHER_READER_SETTING enabled=`). Task 0268 part 6: the owner's name rules behind `securedoc.casefields.name-comparison` (default false). IN USE.
- **Cases-page settings / View menu wiring** — `api/config/CaseViewConfig.java:17-29`. Task 0108. IN USE.
- **Product-name guard** — fails CI when another product's name appears in tracked code/config/scripts (not `docs/`, CLAUDE.md, changelog 017/046 and its test, the owner's container names). `scripts/ci/check-product-names.sh:17-51`, pattern `scripts/ci/product-names.txt:1`. Task 0042, 0045. IN USE (`.github/workflows/ci.yml`). Test: frontend `exportRules.test.ts`, `dailyRules.test.ts` read the same pattern file.
- **Capability check at intake** — only `DOCUMENT_UPLOAD` is ever required (`CreatePackageService:111`, `SubmitPackageService:55`, `UploadDocumentService:96`) via `CapabilityEnforcementService.require` (wired `ApplicationServiceConfig.java:359-362`). IN USE (see clean-up for the other capabilities).
- **Inactive tenant refused** — `TenantContextService.resolveAndValidate` (`application/service/TenantContextService.java`) refuses a non-ACTIVE `tenants` row before the licence is asked. IN USE. See DUPLICATE below.

## Screens, API endpoints and jobs

| Endpoint / job / command | Class:line | What it does | Called by | Label |
|---|---|---|---|---|
| `GET /api/v1/admin/entities` | `EntitySlotController.java:42` | slots the person may see (no-store) | `EntitiesArea.tsx` (`client.ts:599`) | IN USE |
| `POST /api/v1/admin/entities/{slot}/activate` | `:49` | activate + name | `client.ts:603` | IN USE |
| `PUT /api/v1/admin/entities/{slot}/name` | `:57` | rename | `client.ts:607` | IN USE |
| `POST .../{slot}/suspend` | `:65` | suspend | `client.ts:611` | IN USE |
| `POST .../{slot}/resume` | `:71` | resume | `client.ts:615` | IN USE |
| `PUT .../{slot}/time-zone` | `:77` | own time zone / clear | `client.ts:619` | IN USE |
| `GET /api/v1/licensing` | `LicensingController.java:51` (`TENANT_POLICY_MANAGE`) | licence, stop reason, month's use | `LicensingArea.tsx` (`client.ts:652`) | IN USE, no backend test found |
| `GET /api/v1/platform-admin/overview` | `PlatformAdminController.java:39` (`TECHNICAL_ADMIN_VIEW`) | config state, no probes | `HealthArea.tsx`, `IntegrationsArea.tsx` | IN USE |
| `POST /api/v1/platform-admin/health-check` | `:46` (`PLATFORM_OPERATIONS`) | probes + audit `PLATFORM_HEALTH_CHECKED` | `HealthArea.tsx` | IN USE |
| `POST /api/v1/platform-admin/watched-folder/scan` | `:57` (`TENANT_INTEGRATION_MANAGE`) | manual scan, only for the configured folder tenant | `IntegrationsArea.tsx` (`scanPlatformWatchedFolder`) | IN USE |
| `GET/PUT /api/v1/platform-admin/watched-folder/settings` | `:65`, `:76` | folder sensitivity level, exact names only | `IntegrationsArea.tsx` | IN USE |
| `GET /api/v1/platform-admin/watched-folders`, `POST …/{id}/scan`, `GET/PUT …/{id}/settings` | `EntityWatchedFolderController.java:48`, `:54`, `:62`, `:71` (`TECHNICAL_ADMIN_VIEW` / `TENANT_INTEGRATION_MANAGE`) | an entity's own watched folders (task 0274) | `IntegrationsArea.tsx` | BUILT (switch off) |
| `GET /api/v1/platform-admin/queue` | `PipelineQueueController.java:50` | stage queue + ETA (own entity, or all for Platform Ops) | `QueueSection.tsx`; `ReportTabsController.java:76` via `of(tenant)` `:59` | IN USE |
| `GET/PUT /api/v1/platform-admin/capacity` | `ProcessingCapacityController.java:59`, `:73` | workers, AI servers, IT maximums (PUT `PLATFORM_OPERATIONS`, audited `PROCESSING_MAXIMUMS_CHANGED`) | `CapacitySection.tsx` | IN USE, no test found |
| `GET /api/v1/platform/product-telemetry/status` | `ProductTelemetryController.java:23` | telemetry mode and allow-list | `TelemetrySection.tsx` | IN USE, no test found |
| Scheduled watched-folder scan | `WatchedFolderScheduler.scheduledScan` `:64` (`fixedDelayString` `securedoc.platform-admin.watched-folder-scan-interval-ms`) | leases, safety stop, licence stop, slowdown, scan | Spring scheduler | IN USE when enabled (see intake map) |
| Scheduled scan of each entity's own folder | `EntityWatchedFolderScheduler.scheduledScan` `:94` (same interval) | per-folder lease, path rule, safety stop, licence stop, scan | Spring scheduler | only with `securedoc.intake.watched-folder.per-entity=true` (task 0274) |
| Licence reader thread | `PlatformLicence.start` `:92` | read licence every 10 s, then `recordWaiting` | `PlatformLicensingConfig.java:36-38` | IN USE |
| `--activate-first-entity` | `FirstEntityCommand.java:29` | first entity | `scripts/Invoke-LexaVault-FirstEntity.*` | IN USE |
| `SchemaStep apply/status/customer-installed` | `SchemaStep.java:117` | schema | scripts, CI, INSTALL.md | IN USE |
| `SchemaStep check-db` (P1-B install must 2) | `SchemaStep.java:136`, `:225-254` | reaches the database with the account given (DB_UNREACHABLE, exit 1) and refuses any PostgreSQL but 16 (DB_VERSION_NOT_SUPPORTED, exit 2); reads `server_version_num`, changes nothing; prints `SCHEMA_DB_CHECK reached=yes postgresql=<n> needed=16` | the one-machine kit's pre-flight, before any file is written | IN USE. Test: `SchemaStepCheckDbTest` |
| `SchemaStep apply --expand-only` / `check-app` (task 0284) | `SchemaStep.java:135`, `:154`; `backend/securedoc-api/src/main/java/com/securedoc/install/RollingSchema.java:41` (expand only: refused when a pending app changeset is neither `expand` nor `contract` or a platform run has a pending migration; then Liquibase with label filter `expand`), `:80` (check-app: `AppSchemaCheck.verdict`, exit 0 / 3 `WOULD_NOT_START` `:31`) | schema | `install/cluster/Invoke-LexaVaultRollingPatch.ps1`, `docs/install/SCHEMA_STEP.md`, `CLUSTER.md` section 5 | IN USE (test: RollingSchemaPostgresTest) |
| `DemoStep apply/installed` | `DemoStep.java:116` | demo entity | `scripts/lib/LexaVaultTools.ps1:138,185` | IN USE (dev only) |
| `IdentityMigration plan/apply` | `IdentityMigration.java:82` | old identity rows → idn_ | `scripts/Invoke-LexaVault-IdentityMigration.*` | IN USE (upgrade only) |
| `DataDictionary write/check` | `DataDictionary.java:93` | dictionary docs | CI, `scripts/Update-LexaVault-DataDictionary.*` | IN USE |
| `LocalOidcSignin` | `LocalOidcSignin.java:55` | local sign-in file | `LexaVaultTools.ps1:151`, test-tools | IN USE (dev only) |
| Setup (`securedoc-setup` jar) | platform-core `SetupCommand` | customer, licence, slots, grants | scripts | IN USE (not LexaVault code) |

## Settings and switches

| Setting | Where set | Where read | Effect | Label |
|---|---|---|---|---|
| `spring.config.import` / `PLATFORM_TENANT_CONFIG`, `SECUREDOC_AI_SETTINGS` | `application.yml:12-16` | Spring | imports setup's `platform-tenant.properties` (licence customer id) and, since 0139, the AI settings file `lexavault-ai.properties` (AI link, model names, key; IT edits it and restarts) | IN USE |
| `spring.liquibase.enabled` | `application.yml:21` (false), `application-local.yml:17` (true) | Spring | schema at start only locally | IN USE |
| `spring.flyway.enabled` | `application.yml:50` | Spring | false | IN USE |
| `platform.licensing.product-code` / `tenant-id` | `application.yml:74`, `application-local.yml:22` | platform-licensing-spring; `CaseFieldConfig.java:52` | licence check, dev customer id | IN USE |
| `platform.licensing.notifications.link` | `application.yml:76` | platform library | link in licence messages | unsure (library) |
| `platform.outbound.*` | `application.yml:87-89` | `api/identity/OutboundRulesConfig.java` | outbound rules | IN USE (identity area) |
| `securedoc.demo.tenant-id/actor-id` | `application.yml:112-114` and again `application-local.yml:38-42` | `RequestContextResolver.java:88-89` | LOCAL default entity/actor | IN USE; DUPLICATE (same values twice) |
| `securedoc.security.mode` | `application.yml:117`, local `:38`, oidc-local `:139` | SecurityProperties; `PlatformHealthService.java:126`; `DevelopmentBuildOnly.java:34-37` | OIDC / LOCAL | IN USE |
| `securedoc.delivery.type` | `application.yml:226`, local `:73`, local-document-store `:6` | `DeliveryTypeCheck`, `DestinationDeliveryConfig`, `ApplicationServiceConfig.java:263`, `PlatformHealthService.java:125,346` | one delivery provider | IN USE |
| `securedoc.delivery.profile-folder` | `application.yml:228` | `DestinationDeliveryConfig.java:30` | destination profiles | IN USE |
| `securedoc.ai.*` | `application.yml:138-205`, local `:47-70`; the install file `lexavault-ai.properties` (`application.yml:13-16`) | `AiRuntimeProperties` (`ApplicationServiceConfig.java:693-697`) | AI link/model/key, pin option, pool/secondary/tenant profiles (**0139:** no model named; `ollama-*`, `model-digest` removed) | IN USE |
| `securedoc.ai.vision.*` | `application.yml:154-157` | `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:222-261`, `:259-261`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java:889-890` | vision model; its link defaults to the AI link (`visionLink`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:228-231`) | IN USE |
| `securedoc.ai.outage.probe-seconds` | not in yml (default 60) | `ApplicationServiceConfig.java:942` | AI outage probe | IN USE |
| `securedoc.ai.warmup-*` (was `ollama-preload-*`) | `application.yml:191-194`, local `:67-70` | `AiModelWarmup` | warm-up | IN USE (local profile) |
| `securedoc.product-telemetry.mode/installation-id/application-version` | `application.yml:234-236` | `ApplicationServiceConfig.java:195-201` | telemetry | IN USE |
| `securedoc.product-telemetry.output-path` | `application.yml:237` | `logback-json.xml` | telemetry file | IN USE |
| `securedoc.build.version` | not in any yml | `ApplicationServiceConfig.java:186` (default `0.1.0-SNAPSHOT`) | processing fingerprint | IN USE; never set, so always the default |
| `securedoc.processing.pipeline-mode / export-mode` | `application.yml:265-266` | `ApplicationServiceConfig.java:887-888`, `:949`, `DestinationDeliveryConfig.java:47` | staged only | IN USE |
| `securedoc.processing.stage-jobs.*` | `application.yml:267-278` | `ApplicationServiceConfig.java:889-891`; workers by `ProcessingCapacity` | stage jobs | IN USE |
| `securedoc.processing.export-jobs.retry-delay-ms`, `pause-after-failures` | `application.yml:286`, `:283` | `ApplicationServiceConfig.java:1001,1563` | read and range-checked, not used | DOES NOTHING (own comments `ApplicationServiceConfig.java:1014`, `application.yml:284-285`) |
| other `securedoc.processing.export-jobs.*` | `application.yml:288-310` | `ApplicationServiceConfig.java:998-1029`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/ManagerConfig.java:61-66` | export jobs, finished-job cleanup (7-3650 days) | IN USE |
| `securedoc.processing.enabled` | `application.yml:250` (false) | nothing (search `processing.enabled` in `backend/*/src/main`: no hit) | none | DOES NOTHING |
| `securedoc.processing.coordination.max-processing-attempts` | `application.yml:259` | `PlatformHealthService.java:117-118` (display), processing area | | IN USE |
| `securedoc.worker.enabled/poll-interval-seconds/batch-size` | `application.yml:328-331` | `ProcessingWorkerConfig` (`ApplicationServiceConfig.java:1274-1278`), `@ConditionalOnProperty` `:1242` | legacy worker bean | DOES NOTHING (false; and `ProcessingWorker.pollAndProcess` has no caller, search `pollAndProcess`: none outside its class) |
| `securedoc.lifecycle.unrecorded-files-keep-hours` | `application.yml:243` | `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/ManagerConfig.java:128` | orphan files kept 1..8760 h | IN USE; see OUT OF DATE |
| `securedoc.cases.empty-case-expiry-days` | `application.yml:95` | `CaseViewConfig.java:19` | default 7 days | IN USE |
| `platform.erase-log.backup-retention-days` | not in yml (default 35) | `ApplicationServiceConfig.java:608` | compliance report text | IN USE |
| `securedoc.platform-admin.*` (watched folder) | `application.yml:321-327`, local `:90-102` | `PlatformAdminProperties` (`api/platform/PlatformAdminProperties.java:8-18`); `DailyReportService` wiring `ApplicationServiceConfig.java:589-591` | scheduled folder scan identity, lease | IN USE |
| `securedoc.monitoring.storage-required / model-server-required` | `application.yml:136-137`, local `:30` | `MonitoringConfig` | start checks | IN USE (monitoring area) |
| `server.shutdown` (`SECUREDOC_SERVER_SHUTDOWN`, graceful) and `spring.lifecycle.timeout-per-shutdown-phase` (`SECUREDOC_SERVER_SHUTDOWN_TIMEOUT`, 30s) | `application.yml:5-9`, `:14-16` | Spring | task 0275: a stop waits for requests in progress up to the timeout; `immediate` cuts them (task 0056's choice, the other position); another value: no start. Named on `STARTUP_SETTINGS` as `stop=` (`API/observability/OperationsLogLines.java:80-82`). Test: Task0275GracefulStopTest (both positions on an embedded Tomcat) | IN USE |
| `securedoc.logging.environment/node-id` | `application.yml:113-114`, local `:25-27` | `logback-*.xml`, work folder, leases, per-server notices | log fields; task 0273: empty or `unknown` → host-port (`api/config/NodeIdentityDefaults.java:47-56`, registered in `META-INF/spring.factories`) | IN USE |
| `securedoc.cluster.run-once` (true) | `application.yml:352` | `api/platform/RunOnce.java:32` | task 0273: purge and expiry jobs on one server at a time | IN USE |
| `securedoc.schema.app-check` (`SECUREDOC_SCHEMA_APP_CHECK`, true) | `application.yml:354` | `api/config/AppSchemaCheck.java:73-83`, rule `api/config/AppSchemaCompatibility.java`, STARTUP_SETTINGS `api/observability/OperationsLogLines.java:80` | task 0276: at start, refuse a database whose app changelog is older (`APP_SCHEMA_OLDER`), newer by a step not labelled `expand` (`APP_SCHEMA_NEWER`) or unreadable (`APP_SCHEMA_UNREADABLE`); the expand/contract rule is in `docs/install/SCHEMA_STEP.md`. Tests `AppSchemaCompatibilityTest`, `AppSchemaCheckTest`, `AppSchemaCheckPostgresTest` | IN USE |
| `securedoc.schema.contract-pending` (`SECUREDOC_SCHEMA_CONTRACT_PENDING`, true) | `application.yml:357` | `api/config/AppSchemaCheck.java:91` (switch), `:96` (`verdict`: off turns `OLDER_CONTRACT_PENDING` into `OLDER`), `:112` (WARN `state=contract-pending`); rule `AppSchemaCompatibility.java:97` (every missing changeset labelled `contract`, label `:48`); STARTUP_SETTINGS `OperationsLogLines.java:96` `contractPending=on|off` | task 0284 (rolling patch): a release starts before its contract step; off = task 0276 exactly. Tests `AppSchemaCompatibilityTest` (contract cases), `AppSchemaCheckTest.contractPendingStartsWithTheSwitchOnAndRefusesWithItOff`, `OperationsLogLinesTest.theSettingsLineNamesTheContractPendingSwitch` | IN USE (switch) |
| `securedoc.secrets.directory` | `application.yml:331` | AppSecretResolver (notifications area) | file secrets | IN USE |
| Profile `local` | `application-local.yml` | start scripts (`Start-LexaVault-Local.ps1:393`, perf scripts, test-tools) | dev DB, LOCAL mode, Liquibase on, watched folder on, local delivery, AI warm-up | IN USE |
| Profile `oidc-local` | `application-oidc-local.yml` | `Start-LexaVault-OIDC.ps1:351` | OIDC with local Keycloak | IN USE |
| Profile `local-document-store` | `application-local-document-store.yml` | no script or test names it (search `local-document-store` outside the file: none) | delivery = document-store | NOT CALLED |
| Profile `local-qwen` | removed in 0139 (owner, 30 Nov) | none | the file named a model; deleted with the owner's word |
| Profile `local-demo` | `backend/securedoc-infrastructure/src/main/resources/application-local-demo.yml` | none (search `profiles.active=.*local-demo`: none) | dev DB + Liquibase | NOT CALLED |
| Profile `demo` | `CorsConfig.java:15` `@Profile({"local","demo"})` | no `application-demo.yml`, no script activates `demo` | | DOES NOTHING for `demo` |
| Health probes | `application.yml:66-67` (and the Kubernetes block) | Spring | task 0273: `/actuator/health/readiness` and `/liveness` on every install, status only, open (`SecurityConfig.PUBLIC_PATHS`); for a load balancer (`docs/install/CLUSTER.md`) | IN USE |
| `-Pdev-build` / `licence.build` | `backend/pom.xml:34`, `:78-80` | api and setup poms | which licence keys the jar trusts | IN USE |

## Database tables used

- `tenants` — written by `EntitySlotStore.mirror` (`EntitySlotStore.java:105-112`) and `DemoAppRecords.ensure` (`:81-90`); read by `EntitySlotStore.hasEntityRow/active/freeSlug` (`:121-142`), `DemoNaming` (`:75-93`), `DemoStep.installed` (`:145`), `TenantContextService` via `TenantRepository`. `slug` is never changed after creation (rename updates `name` and `status` only, `EntitySlotStore.java:108-111`).
- `tenant_capabilities` — written on first activation (`EntitySlotStore.java:114-117`) and by the demo step (`DemoAppRecords.java:91-100`), always `ENABLED`; read by `TenantMapper`. Values `TRIAL`/`PENDING_CONFIGURATION` are never written (search: only the column remark `090-schema-comments.xml:882`).
- `licence_metered_documents` — written/updated by `PlatformUsageMeter` (`:69-71`, `:112-113`), read by `recordWaiting` (`:82-91`). `slot_id` written, never read in main code (search `slot_id from licence_metered`: none). `package_id` written, never read.
- `idn_customer`, `idn_entity`, idn grants/connections — platform-identity's; read by `EntitySlotStore.customers/lockCustomer` (`:63-74`), `active` (`:138-139`), `IdentityMigration` (`:126-137`), `DemoStep.customer` (`:248-267`), `SchemaStep.customerInstalled` (`:208-219`), `CaseFieldCarryOver.customer` (`:180-189`); written by platform `SlotActivation`/`PostgresEntityStore`, `PostgresLoginConnectionStore.insert` (`IdentityMigration.java:192-195`), `PostgresGroupGrantStore.add` (`:223`).
- `lic_*` — platform-licensing (licence store, ledger, last seen); app reads via `LicenceService`, `StoredLicenceKey` (`PostgresLicenceStore`), writes the ledger via `PostgresUsageLedger`.
- Old tables read by carry-overs: `business_identifier_definitions`, `business_record_identifiers`, `business_records`, `reporting_dimension_definitions` (updated), `document_packages` (updated) in `CaseFieldCarryOver`; `enterprise_identity_connections`, `tenant_oidc_group_grants` in `IdentityMigration`.
- Schema step touches every table's grants (`SchemaStep.java:297-340`); `DataDictionary` reads pg catalogs only.
- `tenant_redaction_policies` (via `TenantRedactionPolicyRepository`) — default policy saved on first activation (`EntitySlotService.java:201-203`, `:216-219`) and by the demo step (`DemoAppRecords.java:117-121`).
- `integration_connections` — demo scanner source (`DemoAppRecords.java:124-139`); read by `PlatformHealthService.java:127,348`.

## Borders

- **Identity/security area:** `RequestContextResolver.verifiedSignIn` feeds `EntitySlotService` (`EntitySlotController.java:46`); `TenantBoundaryInterceptor`, `CapabilityAuthorizationInterceptor` registered here (`WebMvcConfig.java:33-34`) but belong to security; `OutboundRulesConfig` and `SecureDocumentPlatformApplication` exclusions (`SecureDocumentPlatformApplication.java:10-13`); `LexaVaultProduct.grantRole/CODE` used by `EntitySlotStore.java:86`, `IdentityMigration.java:213`. `RoleAuthorizationInterceptor`/`@RequireRole` are not registered in `WebMvcConfig` (search `RoleAuthorizationInterceptor|RequireRole` in main: only their own files) — for the security map.
- **Intake area:** licence asked by intake services (F4); `WatchedFolderScheduler` and settings endpoints live in `api/platform` but the scan logic is `WatchedFolderIntakeService` (`WatchedFolderScheduler.java:160-175`); `IntakeGate` used by `ProcessingCapacityController.java:67`.
- **Redaction area:** meter call and test mark (`DocumentRedactionService.java:613-616`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:346`).
- **Protection/erase log:** `EraseLogWorkGate` stops work for the first-entity command (`EraseLogWorkGate.java:32-35`); work gate interceptor (`WebMvcConfig.java:32`).
- **Processing/pipeline:** `ProcessingCapacity`, `QueueView`, `StageJobWorkers` (wired, owned elsewhere); dispatcher wiring `ApplicationServiceConfig.java:1135-1154`.
- **Compliance/reports:** `IntakeLicence.customerName` (`ApplicationServiceConfig.java:612`), `PipelineQueueController.of` for reports (`ReportTabsController.java:76`).
- **Errors:** `LvErrorCodes.of(LicenseEnforcementException)` maps statuses to LIC codes (`application/error/LvErrorCodes.java:313-320`, `:384-385`); `GlobalExceptionHandler.java:129` answers licence refusals.
- **Detection:** not touched here (AI/vision adapters only wired; see detection map).
- **Platform-core libraries:** setup, licensing rules, `SlotActivation`, `EntityTimeZones`, ledger, field store are platform-core's; this area only asks them.

## Delete / clean-up candidates

- **`Tenant` lifecycle and capability editing** — `Tenant.create/activate/suspend/deactivate/updateCapabilityProfile` (`domain/tenant/Tenant.java:33-88`), `TenantCapabilityProfile.empty/defaultProfile/withCapability/enabledCapabilities/statusOf` (`TenantCapabilityProfile.java:25-77`), `TenantRepository.findBySlug` (only the adapter, `JpaTenantRepositoryAdapter.java:36`). NOT CALLED in main code (search `Tenant\.create|\.activate\(\)|\.suspend\(\)|\.deactivate\(\)|updateCapabilityProfile|withCapability|enabledCapabilities|statusOf\(` in `backend/*/src/main`: only definitions and `Tenant.java:48`). Entity status changes go through `EntitySlotStore.mirror` SQL instead.
- **Capabilities other than DOCUMENT_UPLOAD** — `AI_PROCESSING, AGENT_AUTOMATION, API_INTAKE, FOLDER_INTAKE` never referenced; `OCR_PROCESSING … AUDIT` stored but never checked (only `Capability.DOCUMENT_UPLOAD` in `CapabilityEnforcementService` callers). `CapabilityStatus.TRIAL`, `PENDING_CONFIGURATION` never written. DOES NOTHING.
- **`LicenseValidationStatus.NOT_ENFORCED, UNSUPPORTED_SCHEMA, MALFORMED`** (`domain/licensing/LicenseValidationStatus.java:5,12,13`) and the codes `LICENSE_UNSUPPORTED_SCHEMA`, `LICENSE_MALFORMED` (`LvErrorCodes.java:384-385`) — never produced (`PlatformLicence.java:151-196` produces the others only). DOES NOTHING.
- **DUPLICATE capability list** — `EntitySlotStore.java:40-42`, `DemoAppRecords.java:52-54`, `TenantCapabilityProfile.defaultProfile` `:40-49` (the last NOT CALLED).
- **DUPLICATE entity-row creation** — `DemoAppRecords.ensure` (`:81-101`, JPA, requested slug) and `EntitySlotStore.mirror` (`:100-119`, SQL, slot slug). The demo step could use `mirror`.
- **DUPLICATE "one customer" lookups** — `EntitySlotStore.customers` `:63-65`, `DemoStep.customer` `:248-267`, `IdentityMigration` `:126-131`, `CaseFieldCarryOver.customer` `:180-189`, `SchemaStep.customerInstalled` `:208-219`.
- **DUPLICATE "product licensed" rule** — `PlatformLicence` uses `LicenceService::productLicensed` (`PlatformLicensingConfig.java:25`); `PlatformUsageMeter.record` checks `licence().products().contains(LexaVaultProduct.CODE)` itself (`PlatformUsageMeter.java:99`).
- **DUPLICATE inactive-entity refusal** — `TenantContextService.resolveAndValidate` (TenantInactiveException, AUT_005) and `PlatformLicence.refusal` `ENTITY_NOT_ACTIVE` (`:195-197`) both refuse a suspended entity at create/upload/submit; which one answers depends on call order (`CreatePackageService.java:111-112`).
- **DUPLICATE telemetry event list** — `ProductTelemetryController.java:31-38` hard-codes the names that `ProductTelemetryService.java:52-118` emits.
- **DUPLICATE demo ids** — `application.yml:112-114` and `application-local.yml:38-42` (same values).
- **Legacy worker** — `ProcessingWorkCoordinator` bean (`ApplicationServiceConfig.java:1280-1290`) and `ProcessingWorker` bean (`:1241-1248`); `pollAndProcess` has no caller anywhere. NOT CALLED; OUT OF DATE against "staged pipeline only" (0121). Settings `securedoc.worker.*` DOES NOTHING.
- **`securedoc.processing.enabled`** (`application.yml:250`) — DOES NOTHING.
- **`export-jobs.retry-delay-ms`, `pause-after-failures`** — DOES NOTHING (own comments).
- **Unused profiles** — `local-document-store` (`local-qwen` removed in 0139), infrastructure `local-demo`, and `demo` in `CorsConfig`. NOT CALLED.
- **`pollingTaskExecutor` comment** — the Javadoc says "post-review continuation" (`ApplicationServiceConfig.java:1104-1107`) but the bean is the polling scheduler's executor (`PollingScheduler.java:18`); the review one is `reviewResumeTaskExecutor`. OUT OF DATE comment. **Fixed in 0143.**
- **OUT OF DATE comments/defaults:**
  - `SchemaStep.java:30-31` says LexaVault's own use of licensing "comes with task 0038"; it is in use since 0057. Fixed in 0143.
  - `SchemaStep.java:43-45` (usage) says `--runtime-user` sets rights on platform tables only; since 0114 it also sets LexaVault tables (`:319-335`). Fixed in 0143.
  - `SchemaStep.java:22` "it never runs at startup … the only place the database is changed" while the `local` profile runs Liquibase at start (`application-local.yml:15-17`, deliberate per `application.yml:17-19`). Fixed in 0143.
  - Before 0139 `AiRuntimeProperties` defaulted to one model and `application.yml` shipped another. **0139:** no model default anywhere (`AiRuntimeProperties.java:23-25`, `application.yml:144-147`); `application-local-qwen.yml` (whose comment spoke of a "Gemma local profile") removed (owner, 30 Nov). The Gemma comments in `application-local.yml` were fixed in 0143.
    - **0139:** done (owner Q1, Q15, Q18).
  - `securedoc.lifecycle.unrecorded-files-keep-hours` accepts up to 8760 h (`UnrecordedFileSweepService.java:32-33`, `application.yml:242`) — files without a record could be kept up to a year; the owner decision (29 Nov) caps copies after export at 7 days and keeps undelivered cases until the IT Admin deals with them (owner, 29 Nov). (These are orphan files, so unsure whether the decision covers them.)
  - `install/demo/signin-demo.json:5` and `install/demo/README.md:38` use provider id `demo-okta`, another company's product name, in a tracked JSON file (PUBLIC REPOSITORY RULE). Unsure: it is a placeholder id of a login system, and the guard pattern does not cover it (`scripts/ci/product-names.txt:1`). Decided: remove it from the repo; only local testing brings it in (owner, 29 Nov).
    - TO BUILD: demo names (Northwind, demo-okta) and other companies' names removed from the repo; local testing alone brings them in (owner Q4)

## Suspect bugs, gaps and risks

1. **Waiting usage can starve (SUSPECT).** `recordWaiting` takes the 200 oldest unrecorded rows (`PlatformUsageMeter.java:82-85`) and skips rows whose entity is not in the licence (`:87`). If 200 or more old rows belong to an entity that will never be in the licence (for example the old fixed demo tenant `0000…0001`, or a slot removed from a renewed licence), the same 200 rows come back every round and newer waiting rows of licensed entities are never put into the ledger: usage is under-counted. No test covers more than 200 waiting rows (UsageMeterPostgresTest.pagesOfAnEntityNotInTheLicenceWait… uses a handful).
2. **`pages > 0` constraint could roll back a redaction (unsure).** `060-licence-usage.xml:24` checks `pages > 0`; `documentProcessed` runs inside the caller's transaction (`PlatformUsageMeter.java:67`). A document whose `expectedSourcePageCount` were 0 would make the insert fail and undo the caller's work. Whether 0 can reach here is not proven (the redaction step is for PDFs with pages).
3. **First-entity refusals are not audited (gap).** `activateFirst` returns `NOT_ONE_CUSTOMER`, `NO_SUCH_SLOT`, `NOT_THE_FIRST` or a platform refusal without an audit record (`EntitySlotService.java:179-199`); only success is audited (`:204-205`). The console line is the only trace.
4. **Delivery-type default differs inside one class.** `PlatformHealthService` uses default `local` for the summary (`:125`) and `document-store` for the delivery check (`:346`). With the setting unset the start is refused anyway (`DeliveryTypeCheck`), so impact is display only.
5. **Pin check covers the default servers only.** `AiPinStartCheck.textServers` (`api/config/AiPinStartCheck.java:62-66`) checks the default link or pool nodes, and the vision server; per-tenant profiles (`ApplicationServiceConfig.java:728-771`) and the secondary model are not checked. [MOOT: owner Q15 — the check is an install option, off by default (**0139:** built); this matters only when it is on.]
6. **Health overview loads up to 250 cases and their incidents per call** (`PlatformHealthService.java:146-152`, one incident query per FAILED case) — a performance risk on a large entity, not a correctness bug.
7. **CaseFieldCarryOver is not one transaction.** Fields are created, values claimed and links updated through separate connections (`CaseFieldCarryOver.java:99-124`). A failure half-way leaves fld_ rows; a rerun is designed to change nothing more and the old tables are kept until the comment is written (`:126`), so data is not lost; noted for operators.
8. **`StoredLicenceKey` reads the stored licence on each call** with a new `LicenceVerifier` (`StoredLicenceKey.java:46-48`); only used by the test sign-in, so low risk.
9. **First-entity command starts the whole app.** It is safe because the work gate refuses work for that option (`EraseLogWorkGate.java:32-35`), but scheduled jobs that don't ask the work gate still run until exit (unsure which; for the protection/processing maps).

## Tests

| Test class | What it proves |
|---|---|
| SchemaStepTest | refusals without DB; platform runs have own histories; startup never runs Flyway |
| SchemaStepPostgresTest | fresh DB + rerun; runtime user rights exact; audit trail insert-only; owner refused; upgrades from identity v1/v2/v3, licensing v1 |
| RollingSchemaPostgresTest | task 0284: check-app match / newer expand starts / newer contract would not start; expand-only with nothing pending grants; an unlabelled pending changeset or a pending platform migration refuses expand-only |
| SchemaAtStartTest | installed app runs no schema change; local start does |
| CaseFieldCarryOverPostgresTest | fields, values, links moved, old tables gone |
| CaseFieldsAppPostgresTest | case fields in the running app (sensitive values, search, locks, local start without key service) |
| DataDictionaryPostgresTest | every table/column commented, committed docs current, rerun keeps comments, check fails on a missing comment |
| DropOldConnectionsPostgresTest | migration 062 drops the old connection table only when carried over |
| IdentityMigrationPostgresTest | plan/apply/rerun; alias as role + history; conflict; kept stored connection; needs setup |
| DemoStepTest | options checked before reading; defaults = demo files; demo licence verifies only with dev key; product roles; platform role only platform-wide |
| LicenceBuildTest | production build refuses dev licence; dev build ships the key; setup and demo step take no keys |
| LocalOidcSigninTest | sign-in file written as setup reads it; every option required |
| FreshDatabaseStartPostgresTest | install steps in order, app starts inserting nothing, refuses without licence, production build refuses dev licence |
| ExistingDatabaseStartPostgresTest | old demo tenant kept; half-done run finishes; rerun changes nothing; OIDC issuer used |
| FirstEntityPostgresTest | first entity only; again changes nothing |
| EntitySlotsPostgresTest | activate/rename/suspend/resume, own row follows; unmanaged slot hidden; licence decides; can't suspend own; rollback; active rule; time zone |
| LastEntityPostgresTest | entity switch recorded in both logs (identity area) |
| PlatformIdentityReadsPostgresTest | sign-in reads through idn_ with LexaVault rules (identity area) |
| EntitySeparationAppPostgresTest | no endpoint gives or changes another entity's cases |
| UsageMeterPostgresTest | count once, test licence never bills, concurrency, rollback, waiting |
| PlatformLicenceTest | intake rules, suspended entity, stale reading, audit once, test mark, customer name |
| IntakeStoppedByLicenceTest | every intake entry stops cleanly |
| LocalModeDevelopmentBuildsOnlyTest | LOCAL mode / plain files only in a dev build |
| DeliveryTypeCheckTest, DatabaseTlsCheckTest, FinishedJobCleanupStartupTest, AiPinStartCheckTest, AiModelWarmupTest, AiServerPoolConfigurationTest, AiPoolLoggingTest, AiServerPoolTest, AiNotConfiguredWiringTest (new), JsonSettingsContractTest (0139 renames) | start checks and AI/JSON config |
| PipelineQueueControllerTest | own entity vs all entities; nothing when not staged |
| PlatformHealthAuthorizationContractTest, PlatformOperationsAuthorizationContractTest | overview readable, probe only for Platform Ops |
| PlatformHealthFailureLoggingTest | failed probe logged by code and type |
| WatchedFolderSchedulerFailureTest | failures recorded with code not path; licence stop logged; bad identity logged once; no-lease manual scan explained |
| Frontend `exportRules.test.ts`, `dailyRules.test.ts` | no other product name on a screen (same pattern file) |

**No test found:** `LicensingController` (response shape, allowance without PAGES_PER_MONTH shown as 0 limit), `ProcessingCapacityController` (name/range validation, audit), `ProductTelemetryController`, `EntitySlotController` beyond the separation test, `FirstEntityCommand` exit codes and option parsing, `DemoNaming` on its own, `PlatformUsageMeter.recordWaiting` with more than 200 rows, `scripts/ci/check-product-names.sh` itself, `ApplicationServiceConfig` wiring as a whole (covered indirectly by app-start tests).

## Files read (every main file, with line count)

install (`backend/securedoc-api/src/main/java/com/securedoc/install/`): CaseFieldCarryOver 225, DataDictionary 510, DemoAppRecords 158, DemoNaming 94, DemoStep 311, DemoStepContext 24, IdentityMigration 254, InstallDb 68, InstallException 25, LocalOidcSignin 134, QuietLibraries 21, SchemaStep 378.
api/config: AiRuntimeProperties 229, ApplicationServiceConfig 1773, CaseFieldCheckConfig 57, CaseFieldConfig 85, CaseViewConfig 30, CorsConfig 32, DatabaseTlsCheck 181, DeliveryTypeCheck 33, DestinationDeliveryConfig 51, IntegrationSecretsConfig 26, OllamaInferencePoolConfiguration 128 (0139: `AiServerPoolConfiguration`), OllamaModelPreloader 189 (0139: `AiModelWarmup`, 145), StartupFailureLogger 106, TextModelStartCheck 67 (0139: `AiPinStartCheck`, 67), WebMvcConfig 38.
api/licensing: PlatformLicence 239, PlatformLicensingConfig 45, PlatformUsageMeter 115, TransactionConnections 54.
api/platform: PipelineQueueController 77, PlatformAdminController 91, PlatformAdminOverviewResponse 22, PlatformAdminProperties 38, PlatformHealthItem 16, PlatformHealthService 428, ProcessingCapacityController 96, ProductTelemetryController 54, TechnicalExceptionItem 12, WatchedFolderAdminStatus 30, WatchedFolderScheduler 331, WatchedFolderSettingsRequest 5, WatchedFolderSettingsResponse 5.
api/identity: FirstEntityCommand 64, EntitySlotController 92, EntitySlotService 280, StoredLicenceKey 63. api/controller/LicensingController 117. api/security/DevelopmentBuildOnly 50. api/SecureDocumentPlatformApplication 26.
application/licensing: IntakeLicence 27, LicenseEnforcementException 38, UsageMeter 18.
domain/licensing/LicenseValidationStatus 15; domain/tenant: Capability 52, CapabilityStatus 19, Tenant 127, TenantCapabilityProfile 100, TenantStatus 19.
infrastructure: config/InfrastructureConfig 15, secrets/IntegrationSecrets 61, identity/EntitySlotStore 153.
Resources: securedoc-api application.yml 343, application-local.yml 116, application-local-document-store.yml 8, application-oidc-local.yml 8; securedoc-infrastructure application-local-demo.yml 24; db/changelog/060-licence-usage.xml 32.
Modules: backend/securedoc-setup/pom.xml 81 (the module has no source of its own); backend/licence-build dev licence-build.properties 3, dev licence-keys.json 11, production licence-build.properties 3.
Install inputs and scripts: install/demo/README.md 62, development-trusted-keys.json 11, licence-demo.json 46, product-roles-development.json 18, role-mapping-lexavault-demo.csv 14, signin-demo.json 13; install/product-roles.json 18; scripts/ci/check-product-names.sh 50, scripts/ci/product-names.txt 1; scripts/Invoke-LexaVault-FirstEntity.sh 17, .ps1 26
Read in part, as borders: TenantRepository, TenantContextService, CapabilityEnforcementService, RoleAuthorizationInterceptor (head), EraseLogWorkGate (constructor), UnrecordedFileSweepService (range), RequestContextResolver (demo ids), ProcessingWorker (head), DocumentRedactionService (meter call), backend/pom.xml and securedoc-api/pom.xml (licence build).
