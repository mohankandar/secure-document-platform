# P1-C: enterprise sweep of support and monitoring (read-only)

Phase 1, session C, C's last sweep area (after intake, delivery and access). Read-only: nothing was changed, built or
run. Base: next `f36583b3`. Second look: A or B. Fixes come in rounds, only after the design chat's yes.

**Checklist** (BUILD-PLAN "Enterprise sweep"): crash, retry, timeout, full disk, wrong setting, malicious input, two at
once, expired credential; fails closed; IT can see why. Added for this area: no customer value in any support output
(logs, notices, mail, incidents, the bundle, health).

**Method.** Two reviewers read the code side by side: one health and readiness, Support › Status, the diagnostic
bundle, logs and telemetry; the other the notices to IT (stored and mailed) and IT's actions on problems (retries,
holds, incidents). C checked each must, and the shoulds marked (checked), at the lines named, and read platform-core
1.3.0's monitoring jar where a claim depended on it. A **must** leaks a customer value or secret, or leaves IT blind to
a stop; a **should** is a gap to close in Phase 1; a **note** is a fact with no action yet.

Paths: `api/`, `app/`, `inf/` are the API, application and infrastructure source roots
(`backend/securedoc-*/src/main/java/com/securedoc/platform/<module>/`).

This report changes no code, so there is no other product's name or behaviour in code.

## Summary

| Area | State | Musts |
|---|---|---|
| Logs: values and messages | built, one gap | 1 |
| Notices: the mail channel itself | gap | 1 |
| Notices with several servers and entities | partly | 0 |
| Health and readiness | built (readiness from platform-core, unproven here) | 0 |
| Support › Status, dependency checks | built, with gaps | 0 |
| Diagnostic bundle | built (support only, value-free) | 0 |
| IT actions on problems | built, one race | 0 |
| Telemetry | built (opt-in, allow-list) | 0 |

## Musts

1. **The database driver's own error line can write customer values into the log.** LexaVault's failure line carries
   only type, SQLSTATE, table and correlation id, and points IT to the driver's own line for the rest
   (`app/technical/service/ProcessingIncidentService.java:86-91`, logger `org.hibernate.orm.jdbc.error`). That logger
   is on (root INFO, `backend/securedoc-api/src/main/resources/application.yml:401-406`), no JDBC URL or setting has
   `logServerErrorDetail=false` (no match in `backend/`), and the JSON log masks nothing. PostgreSQL's driver puts the
   server's detail into the message by default (inferred from the driver): `Key (col)=(value) already exists` for a
   unique key, `Failing row contains (…)` for a check, the whole row. A row of `documents` or
   `external_intake_documents` holds the plain file name; a source's own document id can be a contract number. *Values
   in support output.* Fix: `logServerErrorDetail=false` on the connection, the Hibernate JDBC error logger at WARN with
   the message dropped (or OFF), and a Postgres test that forces 23505 and 23514 and checks the log. A's look (20 Dec
   03:36): that also removes the detail task 0150 gave IT (`docs/operations/PROCESSING_LOGS.md:34` sends IT to the
   driver's line), so LexaVault's own failure line keeps the SQLSTATE and adds the constraint name, never the value. The
   database server's own log holds the same detail (`log_error_verbosity`); it is IT's log, so the install guide says to
   keep it at TERSE or treat it as sensitive.
2. **IT is never told when its own alarm channel breaks.** Every stop notice goes by the entity's mail server
   (`api/notifications/EntityMailServers.java`), but no event covers that server itself: a password that expired, a
   Microsoft 365 secret or certificate that ended, a relay that is down (the catalogue, `api/notifications/LexaVaultEvents.java:30-60`;
   `CERTIFICATE_EXPIRING` is for integration client certificates only). The only sign is "Last messages" on the
   entity's Notifications screen. platform-core's built-in mail check reads the platform's own mail settings
   (`BuiltInChecks$Mail`, from the 1.3.0 jar), not LexaVault's per-entity servers (inferred). So when the channel
   fails, IT hears of nothing, including the outages it exists for. *Expired credential; IT can see why.* Fix: a
   per-entity "mail not sending" check on Support › Status and health, a banner for IT admins, and an expiry warning
   for the mail credential.

## Shoulds

**Health and Status**
- (checked) **`/actuator/health` stays UP while cases wait for the reading service or a stage takes no work.** Both
  checks are not required at start (`api/monitoring/ReadingServiceCheck.java:78-80`, `StageWorkCheck.java:267-269`),
  and health counts only required checks (`docs/install/MONITORING.md:36`). IT gets the Status entry and the notice;
  outside monitoring sees UP. Fix: count a DOWN reading service (when the reading engine is the service) and SYS-018
  against health.
- **Support › Status tells the wrong story when the reading service is down:** "Documents kept being processed …
  nothing is waiting" (`api/monitoring/SupportStatusController.java:108-111`), while the check and its setup say cases
  wait (`ReadingServiceCheck.java:23`, `api/config/ReadersConfig.java:77`). Fix: say the cases wait and resume.
- **The AI and reading checks read the whole answer with no size cap** (`ModelServerCheck.java:229-233`,
  `ReadingServiceCheck.java:96-97`; also Admin › Health, `PlatformHealthService.java:246`); the request timeout stops
  at the headers (JDK, inferred). Fix: a bounded body and an overall deadline.
- **The storage check has no timeout of its own** (`ProcessingStorageCheck.java:37-69`): a hung network share blocks
  it. Fix: a deadline, DOWN on timeout.

**Logs**
- **Nothing catches unexpected failures outside requests.** No error handler for scheduled or async work, so Spring
  writes the full message and stack, which can carry PDFBox or JDBC text; two LexaVault lines attach the whole
  throwable (`ProcessingStorageLocalBootstrap.java:48`, `ProcessingStorageNodeMonitor.java:48`). Fix: a scheduler and
  async error handler that logs type and origin, as `GlobalExceptionHandler` does.
- **Telemetry lands in the main log under the install logging profile:** `logback-json-rolling.xml` has no
  `PRODUCT_TELEMETRY` logger, and INSTALL.md makes that profile the default (`docs/install/INSTALL.md:87`). Fix: copy
  the appender and logger.

**Notices with several servers and entities**
- **A storage stop seen by one server raises and clears the same notice back and forth.** `STORAGE_STOPPED` includes
  "this server's work waits" with no server id (`api/notifications/OperationalNotices.java:81-85,170-172,180-183`),
  and any server may clear it (`StoredNotices.java:218-224`), which sends "Recovered". Fix: the server-local part under
  the server's id, like the AI, disk and key-service checks.
- **A dead or renamed server's notices never end:** only the server that raised a per-server condition may clear it
  (`StoredNotices.java:218-224`). Fix: clear it once that server has had no heartbeat for N minutes.
- **One installation-wide outage sends one alert per entity and per server** (`StoredNotices.java:185-215`, called per
  entity at `OperationalNotices.java:129-131`): 10 entities on 4 servers make 40 mails for one key-service stop. Fix:
  raise installation-wide conditions once, to the installation's IT.
- **One-shot notices can be lost:** only audit rows of the last hour newer than the mail settings' save are sent
  (`StoredNotices.java:235-242`), so a certificate warning is lost after an hour with every server down, or when IT
  saves the mail settings in that hour. Fix: rely on the "published" mark, not the window.
- **No notice for a delivery hold or for holds that can't be read** (fail closed: everything held;
  `app/lifecycle/hold/DeliveryHoldService.java:84-90,119-139`), and no notice for database space. Fix: a
  `delivery.held` condition per covered entity; a database size check.

**IT actions**
- **Two IT retries of one failed case can both reset it.** `RetryTechnicalFailureService.java:105-168` checks FAILED,
  then erases artifacts and deletes findings, then saves; only the package's `@Version` stops the second save, after
  its deletes. The support override also force-releases document locks (:127) while another server may hold them. The
  same check-then-act gap is between REPROCESS and RESOLVE_NO_REPROCESS (`SupportIncidentActionService.java:61-85`).
  *Two at once.* Fix: claim first (`update … set status = … where id = ? and status = 'FAILED'`), then delete.
- **The retry message counts refused jobs as retried** (`frontend/securedoc-ui/src/studio/support/SupportExport.tsx:115-119`),
  and a failed group retry is swallowed. Fix: count accepted results, show the error.

**Docs**
- MONITORING.md:32 says the IT admin downloads the bundle; the code allows platform operations only
  (`SupportStatusController.java:173`, task 0271). When the app does not start there is no bundle at all, only
  `LV_STARTUP_FAILED`: an offline collector script is the install sweep's should too.

## Notes

- **Readiness.** `application.yml:62-70` sets no readiness group, and nothing in this repo publishes a readiness
  state. platform-core 1.3.0's monitoring replaces Spring's `readinessStateHealthIndicator` with
  `DependencyHealth.readiness` (read from the jar's class and bean names, not its logic), so readiness probably follows
  the required checks. No test here proves that readiness goes DOWN when the database or key service is down, while
  `docs/install/CLUSTER.md:62-68` tells load balancers to use it: worth one test.
- The bundle is built in memory with no size limit (`SupportStatusController.java:176-184`); small today.
- `ManualFallbackController`'s "not eligible" answer carries no LV code or next step.
- An incident's `resolutionCode` is free text limited to `[A-Z0-9_]`, 64 characters (`SupportIncidentActionService.java:100-104`);
  a fixed list would keep values out.
- Incident summaries are only trimmed and metadata filtered by key, not value (`ProcessingIncidentService.java:427-455`);
  every caller read passes fixed text and ids, so it is safe by convention only.
- The reading service's full address is logged (`ReadersConfig.java:64,157`); a setting, not a customer value.
- The telemetry pseudonym is salted with the installation id, which every telemetry line carries.
- "What to do" texts exist for LV codes (`frontend/securedoc-ui/src/studio/lvCodes.ts:70`) but only some screens show
  them (Status, Licensing, Identity, Entities), not the export or incident lists.

## Built and proven (kept as is)

- **Health address shows status only** (`show-details: never`), and only the health paths are open. Tests:
  `FreshDatabaseStartPostgresTest`, `Task0273ReadinessAddressTest`.
- **Diagnostic bundle:** our support only, refusals and downloads audited, `no-store`; settings only from three
  allow-listed prefixes, none a secret. Test: `FreshDatabaseStartPostgresTest` (no password, datasource, names or
  values).
- **Status per entity:** each IT admin sees only their entity's failures; causes are code, type, SQLSTATE, table and
  correlation id. Check details show scheme, host and port only, never the AI key.
- **Error answers and handler logs** carry code and type, never the message. Tests:
  `GlobalExceptionHandlerSafeMessagesTest`, `LvErrorCodeFollowupsTest`, `AuthoredMessagesTest`.
- **Log context and addresses:** an allow-list of keys, cut to 200 characters; addresses filtered; the rolling log
  capped (50 MB a file, 7 days, 1 GB). Tests: `StructuredLogContextTest`, `JsonLoggingConfigurationContractTest`,
  `SafeUrlsTest`, `OperationsLogLinesTest`.
- **Mail and notice content carries no customer values:** event names, counts, times, ids and server ids; secrets by
  reference within the entity's own prefix. Tests: `MailAndSecretsTest`, `NotificationsAppPostgresTest`.
- **One-time events sent once across servers** (insert on conflict in one transaction); the daily stuck summary keyed
  per local day. Tests: `StuckSummaryTimeTest`, `OwnCheckNoticesTest`.
- **IT export retry** by compare-and-set, audited per job, refusing splits that may have arrived; the send checks the
  hold and the case again just before it goes. Tests: `ExportJobServiceTest`, `SplitNeverTwiceJobTest`,
  `ExportFollowupsTest`.
- **Delivery holds** fail closed; lifting needs a reason and the setting role; both audited. Tests:
  `DeliveryHoldServiceTest`, `DeliveryHoldLiftPostgresTest`, `DeliveryHoldExportTest`.
- **Telemetry** off unless both mode and installation id are set; an allow-list of fields; a local file only. Test:
  `ProductTelemetryServiceTest`.

## Proposed fix order (for the design chat's yes)

1. Musts 1-2: the driver detail off and its test; a mail-channel check with a banner and a credential expiry warning.
2. Notices with several servers: storage stop per server, clear a gone server's notices, one alert per installation
   for installation-wide outages, one-shot notices by the published mark.
3. The IT retry claim, and health for the reading service and stage checks, with the Status text corrected.
4. The rest as small items: bounded check bodies and deadlines, the scheduled-work error handler, telemetry in the
   rolling profile, hold and database-space notices, the docs, and a readiness test.
