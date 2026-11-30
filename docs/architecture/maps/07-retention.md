# Map: Retention, deletion and storage
_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

All paths are relative to `/tmp/sdp`. Short prefixes used below:
- `app/` = `backend/securedoc-application/src/main/java/com/securedoc/platform/application/`
- `dom/` = `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/`
- `inf/` = `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/`
- `api/` = `backend/securedoc-api/src/main/java/com/securedoc/platform/api/`
- `chg/` = `backend/securedoc-infrastructure/src/main/resources/db/changelog/`
- `ui/` = `frontend/securedoc-ui/src/`

## What this area does (plain English, 5-15 lines)
LexaVault keeps a customer's files (originals, redacted copies, split copies, working files) only for a short time. The customer's own copy lives at their export destination; LexaVault's copies are temporary.
- After a case is delivered, its redacted copies are kept for 1-72 hours (default 24) and its originals for 1-168 hours (default 24), counted from the last delivery. Then a background job (every 15 minutes) deletes them.
  - TO BUILD: once a case is exported, the original and the redacted copy are both kept for the Business Admin's keep time (default 24 h), never more than 7 days for either (owner Q2, Q17)
- A case that is not delivered because of a failure is "held" from that failure for the "keep stopped cases" period (3-7 days, default 7). When the hold ends, its export jobs are stopped, the case is marked failed, and its files are deleted. Nobody can extend a hold (task 0115).
  - TO BUILD: an undelivered case is never deleted automatically; it waits for the IT Admin and the IT e-mails stay as reminders; task 0115's 7-day stop is removed (owner Q2)
- IT is e-mailed when such a case has waited a day, and again when its files will be deleted within 24 hours.
  - TO BUILD: undelivered alerts grouped per problem (one immediate alert per problem plus one daily summary while anything is stuck; counts and a link only; no "resolved" e-mails) (owner Q12)
- After deletion the case record and the full audit trail stay. The case shows "Exported, files deleted" or "Not exported, files deleted" with a reason.
- Every deletion goes through the "erase log" (a log outside the database, from platform-core). It is written before anything is deleted, so a deletion is done again if a backup is restored. If the log can't be written, nothing is deleted and nothing else works either (no work is taken).
- Every stored file is encrypted with the customer's keys (key service); only a local development start may write plain files. Each file has a protection record (`stored_files`) with its wrapped key and SHA-256; a file that differs from its record is refused.
- Files live on a "processing storage provider" (a local or shared folder) set by Platform Operations; each case cycle is pinned to one provider.
- Side jobs in the same sweep: old finished pipeline jobs are removed (90 days), files with no record are swept (after 24 h), leftovers of a killed folder delivery are removed, and case-field values no case needs any more are erased.
- An old "vault" feature (vault entries, access requests for originals) still exists but is only wired in LOCAL mode and its download is not reachable.

## Main flows

### Flow A: Delivery sets the keep times
1. Export succeeds → `PackageLifecycleService.recordSuccessfulExport` `app/lifecycle/service/PackageLifecycleService.java:221` (called from `app/export/service/PackageDocumentExportService.java:222`).
2. Master copy hours = master destination's own period, else the tenant's redacted-copy hours: `ExportRetentionService.masterCopyHours` `app/lifecycle/service/ExportRetentionService.java:162` (Task 0028).
3. `PackageLifecycle.recordSuccessfulExport` sets `originalDeleteAt = exportedAt + originalRetentionHours`, `redactedDeleteAt = exportedAt + masterCopyHours`, clears `technicalHoldUntil`, `redactedPurgedAt`, final approval `dom/lifecycle/PackageLifecycle.java:79-97`.
4. Export record saved, lifecycle saved, batch marked delivered `PackageLifecycleService.java:238-242`; audits `PACKAGE_EXPORT_RECORDED` and `RETENTION_SCHEDULED` `:244-253`.

### Flow B: A failure starts a hold (case not delivered)
1. Processing failure / recovery exhausted → `PackageLifecycleService.recordTechnicalFailure` `PackageLifecycleService.java:257`. Callers: `app/processing/service/PackageProcessingRecoveryService.java:87,115,194`, `app/processing/service/TriggerPackageProcessingService.java:294`, `app/review/service/RejectCaseService.java:73` (a rejected case is held like a stopped one).
2. `PackageLifecycle.ensureNeverExportedTechnicalHold`: only if current batch not delivered, not purged, and no hold yet → `technicalHoldUntil = now + neverExportedHoldHours` `dom/lifecycle/PackageLifecycle.java:103-112`.
3. Export failures (Task 0115): every purge sweep first runs `stopUndeliveredAtKeepLimit` `PackageLifecycleService.java:504-544`:
   a. `JdbcUndeliveredExports.failing` lists cases with an open EXPORT/SPLIT_EXPORT job that failed at least once, current batch not delivered, not purged, oldest first `inf/pipeline/JdbcUndeliveredExports.java:59-71`.
   b. `PackageLifecycle.holdFromFailure` sets hold = first failure + keep period, never later than an existing hold `dom/lifecycle/PackageLifecycle.java:120-130`; audit `RETENTION_SCHEDULED` `PackageLifecycleService.java:521-524`.
   c. When the hold has passed: stop open export jobs that are not RUNNING (`STOP_SQL`, marker `STOPPED_AT_KEEP_LIMIT`) `JdbcUndeliveredExports.java:73-79,114-119`; mark case FAILED unless FAILED/CANCELLED/VAULTED `PackageLifecycleService.java:529-533`; audit `UNDELIVERED_CASE_STOPPED` `:534-537`. The final purge in the same sweep then deletes the files.
4. Support "Release hold" / "Resolve" / "Superseded" / "Duplicate" and a technical retry call `restartTechnicalAttentionRetention` `PackageLifecycleService.java:567-579` → `PackageLifecycle.restartTechnicalHold`: fresh window from now but never later than the running hold `PackageLifecycle.java:149-161`. Callers: `app/support/service/SupportIncidentActionService.java:76,81,87`, `app/technical/service/RetryTechnicalFailureService.java:154`.
5. Extending a hold is refused: API `POST /packages/{id}/technical-hold` → `PackageLifecycleService.execute(ExtendTechnicalHoldCommand)` throws LV-CFG-011 `PackageLifecycleService.java:286-291`; Support "PRESERVE_FOR_INVESTIGATION" throws LV-CFG-011 `SupportIncidentActionService.java:73-74`; domain `extendTechnicalHold` throws `PackageLifecycle.java:141-143`.

### Flow C: The retention sweep (every 15 minutes)
1. `RetentionPurgeScheduler.purgeDueArtifacts` `api/lifecycle/RetentionPurgeScheduler.java:43-77` (`@Scheduled fixedDelay ${securedoc.lifecycle.purge-interval-ms:900000}`, on unless `securedoc.lifecycle.purge-scheduler-enabled=false` `:25`). Skipped entirely while the work gate is closed (erase log down / restore) via `api/protection/ScheduledWorkGate.java:41-51`.
2. Four steps, each in its own try/catch (one failing never stops the next): purge `:47-55`, finished-job clean-up `:56-64`, unrecorded-file sweep `:65-70`, delivery leftovers `:71-76`.
3. Purge = `PackageLifecycleService.execute(PurgeDueRetentionCommand)` `PackageLifecycleService.java:293-354`, limit 100 purged per step, system actor `0000…`. Task 0137 (LV-003): each step pages through the due rows (`sweep` `:445-495`) until 100 are purged or none are left (at most `SWEEP_PAGES` = 20 pages, logged `RETENTION_PURGE_PAGES_REACHED`); skips are counted and logged (`RETENTION_PURGE_SKIPPED`); a row that fails backs off in memory (15 min, doubling, at most 24 h, per server; `:430-433`, `:470-480`), so it neither blocks the rest nor writes a failure row every sweep (X-15):
   a. `stopUndeliveredAtKeepLimit` (Flow B3).
   b. Redacted purge: `findDueRedactedAfter` (`redactedDeleteAt <= now`, not purged, **case status in `PURGE_STATUSES` chosen in SQL**, keyset `(redacted_delete_at, package_id)`) `inf/persistence/repository/SpringDataPackageLifecycleRepository.java:23-42`, statuses `app/port/out/PackageLifecycleRepository.java:17-18` (`COMPLETED, FAILED, REJECTED, CANCELLED, VAULTED, APPROVED`), checked again `PackageLifecycleService.java:581-583`; skip while master export job open `:299-302`; erase every REDACTED artifact, and DERIVED_REDACTED except split copies still inside their own period (`purgeRedactedCopies` `:357-375`); `markRedactedPurged`; audit `REDACTED_ARTIFACT_PURGED`.
   c. Final purge: `findDueFinalAfter` (delivered and `originalDeleteAt <= now`, or not delivered and `technicalHoldUntil <= now`; case status in SQL; keyset `(updated_at, package_id)`) `SpringDataPackageLifecycleRepository.java:44-61`; skip if any export job open `PackageLifecycleService.java:303-306`; `purgeCaseFiles` `:378-421`: `erasure.eraseCaseFiles` (whole case, one erase-log entry) then each remaining artifact `PackageLifecycleService.java:599-609`; hide from Cases list `PackageLifecycleService.java:555-565`; `markFinalPurged` `PackageLifecycle.java:227-233`; telemetry; for a never-delivered FAILED case: incident auto-closed + audit `TECHNICAL_ATTENTION_AUTO_CLOSED` `PackageLifecycleService.java:400-407`; audits `ORIGINAL_ARTIFACT_PURGED`, `PACKAGE_PURGED`.
   d. Split copies past their own period: `ExportRetentionService.purgeDueSplitCopies` `ExportRetentionService.java:193-221` over `JdbcExportRetentionRepository.DUE_SPLIT_COPIES_SQL` `inf/pipeline/JdbcExportRetentionRepository.java:42-61`; audit `SPLIT_COPY_PURGED` each.
   e. Case-field values no case needs: `erasure.eraseUnusedCaseFields` `PackageLifecycleService.java:319-325` (Task 0061).
   f. Reconcile Cases-list visibility for cases purged before visibility followed retention `:387-412`.
4. Finished jobs: `FinishedJobCleanupService.run` `app/pipeline/FinishedJobCleanupService.java:48-74` → `JdbcFinishedJobCleanupRepository` `inf/pipeline/JdbcFinishedJobCleanupRepository.java:22-93` (DONE/STOPPED older than 90 days, only after the case's final purge, no stored redacted/split copy, no open job; audit `PIPELINE_JOBS_CLEANED`). Task 0034.
5. Unrecorded files: `UnrecordedFileSweepService.run` at most once an hour, files older than 24 h `app/lifecycle/service/UnrecordedFileSweepService.java:39-52` → `UnrecordedFileSweepAdapter.removeUnrecorded` `inf/storage/UnrecordedFileSweepAdapter.java:81-157` (text and REDACTED kinds and `derived/…` split copies; never originals; each through the erase log). Task 0049.
6. Delivery leftovers (folder delivery only): `DeliveryLeftoverService.run` `app/lifecycle/service/DeliveryLeftoverService.java:38-48` → `inf/delivery/DeliveryLeftoverAdapter.java:63-101` → `LexaVaultErasures.eraseDeliveryLeftover`. Task 0097.

### Flow D: One erasure through the erase log (Task 0060)
1. Caller → `ErasurePort` (`app/port/out/ErasurePort.java:17-48`) implemented by `LexaVaultErasures` `inf/erasure/LexaVaultErasures.java:33-124`.
2. `erase(...)` builds an `EraseRequest` (product `LEXAVAULT`, record type/id = ids only, kind, time, by rule or person, new audit id) and calls platform-core `Eraser.erase` `:96-107`. A refused log → `TechnicalDependencyException` ERASE_REPLAY_REQUIRED / STORAGE_IO / ERASE_LOG_UNAVAILABLE, retryable `:109-123`.
3. Platform-core calls the handler for the kind (`LexaVaultEraseHandlers` `inf/erasure/LexaVaultEraseHandlers.java:12-127`): `check` before logging (folder reachable, path inside root), then `apply`, later `verify`.
4. `StoredFileErasure.eraseFile`/`eraseCase` `inf/erasure/StoredFileErasure.java:86-99`: deletes the file(s) found by record and in LexaVault's own folders, marks `artifacts.status='DELETED'`, deletes `stored_files` rows (wrapped keys), for a case also the case instructions, and inserts one `FILES_ERASED` audit row under the entry's audit id, all on the log position's connection/transaction `:101-136,180-206,369-391`. Links never followed `:313-319,350-364`.
5. `verify` finishes an erasure a restore undid (a file back with an older storage backup is deleted again) `:208-236`.

### Flow E: Storing and reading a file
1. `LocalFileStorageAdapter.storeForPackage` → processing cycle = successful export cycles + 1 `inf/storage/JdbcProcessingStorageConfigurationRepository.java:98-104` → pinned provider (or infer/choose and pin) `inf/storage/LocalFileStorageAdapter.java:72-88`.
2. `storeOn`: refuse LOCAL_FILESYSTEM with >1 active node (or "settling" for 10 s after a node stops, Task 0125) `:172-186`; root must exist and be writable `:192-202`; path sanitised `:213-220`; `FileEncryption.write` encrypts while writing `inf/storage/FileEncryption.java:52-70`; `StoredFileRecords.save` protection record; on record failure the file is deleted `LocalFileStorageAdapter.java:130-141`; reference registered with `StagedStepScope` `:118-121`.
3. `retrieve`: resolve provider (legacy `local` → `securedoc.storage.local.root-path`), record required else refused `:91-102`; encrypted → size+SHA-256 checked before first byte, then streamed decryption on a virtual thread `FileEncryption.java:76-93`, `inf/storage/DecryptingInputStream.java:18-137`.

### Flow F: IT e-mails for undelivered cases (Task 0115)
1. `OperationalNotices.check` (every minute, never gated) `api/notifications/OperationalNotices.java:108-132` → per mail-connected entity `stored.goingOn(entity)` `:166`.
2. `StoredNotices.goingOn` counts `JdbcUndeliveredExports.A_DAY_SQL` and `DELETION_SOON_SQL` `api/notifications/StoredNotices.java:71-76`, SQL at `inf/pipeline/JdbcUndeliveredExports.java:47-58`.
3. Event types `retention.undelivered-a-day` (critical, told at once then once a day) and `retention.undelivered-deletion-soon` (critical, then every 12 hours) `api/notifications/LexaVaultEvents.java:57-59,121-125`.
TO BUILD: undelivered alerts grouped per problem (one immediate alert per problem plus one daily summary while anything is stuck; counts and a link only; no "resolved" e-mails) (owner Q12)

## Features and rules
- **Working copies (task 0144, REGISTER LV-002)** — every working copy of customer content is in the work folder (`securedoc.work-folder.path`, inside the protected storage area, owner-only), never the OS temp folder. Each server empties its subfolder at start; every 15 min anything older than 12 h is deleted (`API/config/WorkFolderConfig.java`, `INF/pdf/WorkFolder.java`). Upload and polling copies are encrypted with a key held only in memory (`INF/pdf/SealedWorkFile.java`). These copies are outside the erase log: they are never the stored file. IN USE.
- **Keep originals (1-168 h, default 24)** — after the last delivery the originals are deleted after this many hours. `dom/lifecycle/TenantLifecyclePolicy.java:20,25,33-35`; DB check `chg/097-keep-at-most-7-days.xml:31-34`. Task 0115. IN USE (Flow A). Test: KeepAtMostSevenDaysTest.aSettingAboveSevenDaysIsRefused.
- **Keep redacted copies (1-72 h, default 24)** — `TenantLifecyclePolicy.java:21,26,36-38`. IN USE. Test: ExportRetentionTest.withNoExportJobsAndNoPeriodsSetTheMasterCopyFollowsTheRedactedRetentionAsBefore.
  - TO BUILD: once a case is exported, the original and the redacted copy are both kept for the Business Admin's keep time (default 24 h), never more than 7 days for either (owner Q2, Q17)
- **Keep stopped cases (72-168 h, default 168)** — hold length for a case not delivered after a failure. `TenantLifecyclePolicy.java:22-23,27,39-43`. Task 0115. IN USE. Test: KeepAtMostSevenDaysTest.aStoppedCaseIsNeverKeptLongerThanItsHold.
  - TO BUILD: an undelivered case is never deleted automatically; it waits for the IT Admin and the IT e-mails stay as reminders; task 0115's 7-day stop is removed (owner Q2)
- **Stored values capped when read** — a stored value above a maximum counts as the maximum, below a minimum as the minimum. `TenantLifecyclePolicy.fromStored` `:51-57`, used by `inf/persistence/adapter/JpaTenantLifecyclePolicyRepositoryAdapter.java:38-42`. Task 0115 (owner 2026-11-28). IN USE. Test: KeepAtMostSevenDaysTest.aStoredValueAboveSevenDaysCountsAsSevenDays.
- **Migration to 7 days** — rewrites stored periods, adds DB checks, pulls far-away delete times / holds in to 7 days. `chg/097-keep-at-most-7-days.xml:17-57`. Task 0115. IN USE (Liquibase). Test: no direct test found (unsure).
- **Hold from first failure, never later** — `PackageLifecycle.holdFromFailure` `dom/lifecycle/PackageLifecycle.java:120-130`. Task 0115. IN USE. Test: KeepAtMostSevenDaysTest.aCaseWaitingToDeliverIsHeldFromItsFirstFailureNeverLater; PackageLifecycleDashboardRetentionTest.aCaseWaitingToDeliverAfterAFailureIsStoppedAndItsFilesDeletedSevenDaysAfterTheFailure.
- **No hold extension / no investigation hold** — `PackageLifecycleService.java:286-291`, `PackageLifecycle.java:141-143`, `app/support/service/SupportIncidentActionService.java:72-74`. Task 0115 (owner 2026-11-28; replaced: an undelivered case has no hold, it waits for the IT Admin (owner, 29 Nov)). IN USE (refusal). Test: OperationalContinuityPostgresTest.noInvestigationHoldAndReleaseNeverKeepsTheFilesLongerThanTheRunningHold.
- **Release never moves the hold later** — `PackageLifecycle.restartTechnicalHold` `:149-161`. Task 0115. IN USE. Test: same as above.
- **Undelivered case stopped at keep limit** — `PackageLifecycleService.stopUndeliveredAtKeepLimit` `:504-544`; running job left to finish, stopped next sweep `JdbcUndeliveredExports.java:73-79`. Task 0115. IN USE. Test: JdbcUndeliveredExportsPostgresTest.failingExportsAreListedFromTheirFirstFailureAndStoppedOnlyWhenNotRunning.
  - TO BUILD: an undelivered case is never deleted automatically; it waits for the IT Admin and the IT e-mails stay as reminders; task 0115's 7-day stop is removed (owner Q2)
- **A delivered case's next batch that fails is deleted 7 days after that failure** — `PackageLifecycle.startNextBatch` clears delete times and hold `:194-206`; `isFinalPurgeDue` uses the hold `:213-220`. Tasks 0104, 0115. IN USE (`app/intake/batch/CaseBatchIntake.java:252`). Test: KeepAtMostSevenDaysTest.aDeliveredCaseWhoseNextBatchFailsIsDeletedSevenDaysAfterThatFailure, anEarlierBatchsHoldDoesNotCarryOverToTheNextBatch; BatchExportCycleLimitTest.
  - TO BUILD: no batches, every arrival is its own case (owner Q3); an undelivered case is never deleted automatically (owner Q2)
- **Next batch stops the last delivery's keep period** — the delivered batch's files are kept until the new batch is delivered. `PackageLifecycle.java:183-206`. Task 0104, owner 2026-11-28; replaced: no batches (owner, 29 Nov). IN USE. Test: BatchExportCycleLimitTest.aNextBatchStopsTheLastDeliverysKeepPeriodUntilItIsDeliveredItself, aCaseWhoseFilesWereDeletedTakesItsNextBatchWithItsOwnKeepPeriod.
- **Retention per export destination (master + each split destination, 1-72 h)** — `ExportRetentionService` `app/lifecycle/service/ExportRetentionService.java:49-230`, rules in `ExportCopyRetention` `app/lifecycle/service/ExportCopyRetention.java:23-58`, table `chg/044-export-followups.xml:111-143`. Task 0028/0029. IN USE. Test: ExportRetentionTest (8 tests, see Tests).
  - TO BUILD: once a case is exported, the original and the redacted copy are both kept for the Business Admin's keep time (default 24 h), never more than 7 days for either (owner Q2, Q17)
- **Never delete while an export job is open** — master copy kept while master export open `PackageLifecycleService.java:302`; original kept while any export job open `:306` (since 0137 the sweep pages past them); split copy kept while its job open `ExportRetentionService.java:199-202`, SQL `JdbcExportRetentionRepository.java:55-58`. Task 0028. IN USE. Test: ExportRetentionTest.theOriginalIsKeptWhileAnyExportJobOfTheCaseIsOpen, theMasterCopyIsKeptWhileTheMasterExportJobIsOpen, aSplitCopyIsNotDeletedWhileItsExportJobIsOpenEvenPastItsPeriod.
- **"Files deleted" status and reason** — after deletion the lifecycle summary says `DELIVERED`/`NOT_DELIVERED` and `KEEP_PERIOD_ENDED`/`NOT_DELIVERED_IN_TIME`/`REJECTED`/`CANCELLED` `PackageLifecycleService.java:621-643`; UI words "Exported, files deleted" / "Not exported, files deleted" `ui/studio/caseRules.ts:153-168`, shown in `ui/studio/CaseDrawer.tsx:392,634,651-652`. Task 0115. IN USE. Test: PackageLifecycleDashboardRetentionTest.aDeliveredCaseSaysDeliveredFilesDeletedAfterItsKeepPeriod; caseRules.test.ts.
- **Deleted case leaves the Cases list** — completed+delivered, never-delivered FAILED, or REJECTED (Task 0071) `PackageLifecycleService.java:555-565`. IN USE. Test: PackageLifecycleDashboardRetentionTest (first six tests).
- **What is deleted vs kept** — deleted: original, redacted, split copies, working files (text, findings/page batches, vision pages, summary), case instructions, `stored_files` rows with wrapped keys, case-field values (when no case needs them). Kept: case record (`document_packages`), `package_lifecycles`, `package_export_records`, `document_export_records` (file name, size, checksum, destination location), `artifacts` rows marked DELETED, `vault_entries`, incidents, audit trail (append-only, `chg/088-audit-records-append-only.xml`). Evidence: `StoredFileErasure.java:119-131,139-161`; `PackageLifecycleService.java:411-413` ("customer delivery remains at destination"). IN USE.
- **Erase log is mandatory and keyed** — app refuses to start with `platform.erase-log.enabled=false`, or `keyed=false` outside LOCAL `api/protection/EraseLogRulesConfig.java:17-25`. Task 0060. IN USE. Test: ProtectionRulesTest.theEraseLogCanNotBeSwitchedOffOrLeftUnkeyed.
- **No work while the erase log is down or a restore awaits replay** — `EraseLogWorkGate` `api/protection/EraseLogWorkGate.java:20-77`; writes refused with 503 `api/protection/WorkGateInterceptor.java:22-26`; scheduled tasks skipped except heartbeat, dispatch lease, OperationalNotices `api/protection/ScheduledWorkGate.java:27-31`. Task 0060/0075. IN USE. Test: ProtectionRulesTest.aNewKeyedLogIsSealedOnItsOwnAndARestoreOrALostLogStopsWork, aLogWithEntriesIsNeverSealedByTheApp, everyScheduledTaskIsGatedButTheSignsOfLife.
- **New empty log sealed automatically** — `EraseLogWorkGate.sealNewLog` `:138-151`. IN USE. Test: ProtectionRulesTest (same).
- **Erase log on Support status page** — `EraseLogCheck` `api/protection/EraseLogCheck.java:15-55` (LV-SYS-013 restore / LV-SYS-014 down); IT event `system.erase-log-stop` `StoredNotices.java:116-118`. IN USE.
- **Every stored file encrypted** — `FileProtectionConfig` `api/protection/FileProtectionConfig.java:27-47`; plain only for LOCAL start without key service in a development build `api/protection/LocalProtectionDefaults.java:35-37`. Task 0060. IN USE. Test: ProtectionRulesTest.onlyALocalStartWithoutAKeyServiceIsPlainAndNoSettingMakesAnotherOnePlain, withoutAUsableKeyServiceTheAppDoesNotStartOutsideALocalDevelopmentBuild; FileEncryptionTest; StoredFilesPostgresTest.
- **File integrity before reading** — size and ciphertext SHA-256 compared with `stored_files` before any byte `FileEncryption.java:81-83`; a file with no record is not opened `LocalFileStorageAdapter.java:95-96`. IN USE. Test: FileEncryptionTest.aChangedCutOrExchangedFileIsRefusedAsAWhole, anotherCustomersFileIsNeverOpened.
- **Artifact checksum (SHA-256 of content)** — `Sha256ChecksumAdapter` `inf/checksum/Sha256ChecksumAdapter.java:24-40`; stored on `artifacts.checksum_*`; checked on read in `app/detection/service/DocumentContext.java:210`. IN USE. Test: no dedicated test found.
- **One storage provider pinned per case cycle** — `LocalFileStorageAdapter.java:72-88`, pins table `processing_storage_cycle_pins`. IN USE. Test: ProcessingStorageConfigurationServiceTest; LocalFileStorageAdapterTopologyTest.
- **LOCAL_FILESYSTEM only with one server** — `LocalFileStorageAdapter.java:172-186`, `app/storage/ProcessingStorageConfigurationService.java:154-169`. Task 0125. IN USE. Test: LocalFileStorageAdapterTopologyTest (3 tests).
- **Unrecorded file sweep** — see Flow C5. Task 0049. IN USE. Test: UnrecordedFileSweepPostgresTest.removesOnlyWhatNoRecordPointsTo, anImpossibleDelayIsRefused.
- **Finished-job clean-up (90 days)** — Flow C4. Task 0034. IN USE. Test: FinishedJobCleanupServiceTest, JdbcFinishedJobCleanupPostgresTest, FinishedJobCleanupStartupTest.
- **Delivery leftover clean-up** — Flow C6. Task 0097. IN USE (only when `securedoc.delivery.type=local`, `inf/delivery/DeliveryLeftoverAdapter.java:39`). Test: DeliveryLeftoverPostgresTest, DeliveryLeftoverDrillPostgresTest.
- **Case-field values erased when unused** — `inf/erasure/CaseFieldErasure.java:19-108` (+ platform-core handler, wired `api/config/CaseFieldConfig.java:73-84`). Task 0061/0104. IN USE. Test: no dedicated test found in this area (used as fixture in DeliveryLeftoverPostgresTest/UnrecordedFileSweepPostgresTest).
- **IT told at day 1 and 24 h before deletion** — Flow F. Task 0115. IN USE. Test: JdbcUndeliveredExportsPostgresTest (counts of `A_DAY_SQL` and `DELETION_SOON_SQL` at `:79-81`). No test of the catalogue timing found.
  - TO BUILD: undelivered alerts grouped per problem (one immediate alert per problem plus one daily summary while anything is stuck; counts and a link only; no "resolved" e-mails) (owner Q12)
- **Max 3 successful export cycles per batch** — `TenantLifecyclePolicy.MAX_SUCCESSFUL_EXPORT_CYCLES` `:282`, `PackageLifecycle.nextExportCycle` `:64-72`. Task 0104. IN USE. Test: BatchExportCycleLimitTest.
- **Reprocess only while originals are kept** — `PackageLifecycle.canReprocess` `:174-181`. IN USE (`app/lifecycle/service/ReprocessPackageService.java:79`). Test: ReprocessPackageServiceTest.
- **Legacy vault: register an artifact in the vault** — `app/vault/service/VaultService.java:72-149`, `RetentionPolicy.indefinite()` `:130`. LOCAL-only controller `api/controller/VaultEntryController.java:27`. See Delete candidates.
- **Legacy vault: download with approved access request** — `VaultService.java:151-248`. NOT CALLED (no controller implements `DownloadArtifactUseCase`; search `git grep -n "DownloadArtifactUseCase" -- backend/*/src/main` finds only the port and VaultService). Test: ArtifactDownloadDisabledTest (legacy route always denies).
- **Legacy vault: access requests** — `app/vault/service/ArtifactAccessService.java:37-159`; LOCAL-only `api/controller/ArtifactAccessRequestController.java:35-36`. UI says not part of V1 `ui/api/client.ts:1002`. Test: DocumentLifecycleRoleBoundaryContractTest.legacyVaultAccessControllersAreLocalOnly.

## Screens, API endpoints and jobs
| What | Where | Does | Called by | Label |
|---|---|---|---|---|
| Job: retention sweep | `api/lifecycle/RetentionPurgeScheduler.java:43` | Flow C | Spring scheduler, every 15 min | IN USE |
| `POST /api/v1/lifecycle/purge-due?limit=` (PLATFORM_OPERATIONS) | `api/controller/PackageLifecycleController.java:105-115` | runs the purge by hand | `test-tools/export-e2e` scenario (`test-tools/export-e2e/application-export-e2e.yml:25`); no UI | IN USE (ops/test) |
| `GET /api/v1/packages/{id}/lifecycle` (DASHBOARD_ACCESS) | `PackageLifecycleController.java:57-63` | lifecycle summary incl. delete times, hold, filesDeleted | UI case panel (`ui/studio/CaseDrawer.tsx`) | IN USE |
| `POST /api/v1/packages/{id}/technical-hold` (TECHNICAL_HOLD_MANAGE) | `PackageLifecycleController.java:91-103` | always refused LV-CFG-011 | `ui/api/client.ts:822` `extendTechnicalHold`, which nothing calls (`docs/work/0117-report.md:45`) | OUT OF DATE / delete candidate |
| `PUT /api/v1/business-admin/lifecycle-policy` (TENANT_POLICY_MANAGE) | `api/controller/BusinessAdminController.java:140-150` → `app/business/admin/BusinessAdminConfigurationService.java:364-387` | saves keep periods + final approval; audit `LIFECYCLE_POLICY_CHANGED`; no-change saves nothing (Task 0017) | Admin "Keeping and deleting" card `ui/studio/admin/PolicyArea.tsx:356-396` | IN USE |
| `GET/PUT /api/v1/business-admin/export-retention` (TENANT_POLICY_MANAGE) | `api/pipeline/ExportRetentionController.java:37-67` | per-destination periods | Admin "Keeping exported copies" `ui/studio/admin/PolicyArea.tsx:399-430,583` | IN USE |
| `/api/v1/platform/processing-storage` (+ `/providers`, `/test`, `/activate-default`, `/activate-tenant/{t}`, `DELETE /tenant-overrides/{t}`, `/retire`) (PLATFORM_OPERATIONS) | `api/controller/ProcessingStorageController.java:23-122` | manage storage providers; each audited (`PROCESSING_STORAGE_*`) | Platform console (other area) | IN USE |
| Job: storage heartbeat + probe (5 s) | `api/storage/ProcessingStorageNodeMonitor.java:35-50`; probe `inf/storage/ProcessingStorageFilesystemProbe.java:18-53` | node row + per-provider HEALTHY/UNHEALTHY | Spring scheduler (never gated) | IN USE |
| Startup: LOCAL storage bootstrap | `api/storage/ProcessingStorageLocalBootstrap.java:38-50` | seeds a local provider in `local` profile | ApplicationReadyEvent | IN USE (LOCAL) |
| Readiness per tenant | `api/storage/ProcessingStorageNodeReadiness.java:30-42` | this server may process for tenant | `api/config/ApplicationServiceConfig.java:1588` | IN USE |
| `POST /api/v1/vault/entries` | `api/controller/VaultEntryController.java:40-67` | register vault entry | nothing in UI; LOCAL only | delete candidate |
| `/api/v1/artifact-access-requests` (POST, GET, GET/{id}, /approve, /deny) | `api/controller/ArtifactAccessRequestController.java` | legacy access requests | nothing in UI; LOCAL only | delete candidate |
| Command-line: `--erase-replay`, `--erase-log-seal` | `EraseLogWorkGate.java:32-34`; scripts `scripts/Invoke-LexaVault-EraseReplay.{ps1,sh}` | replay/seal; such a process takes no work | IT | IN USE (border: install) |
| IT e-mails `retention.undelivered-a-day`, `retention.undelivered-deletion-soon` | `LexaVaultEvents.java:57-59,121-125`; `StoredNotices.java:71-76` | Flow F | OperationalNotices | IN USE |

## Settings and switches
| Name | Stored | Read | Effect | Label |
|---|---|---|---|---|
| `originalRetentionHours` | `tenant_lifecycle_policies.original_retention_hours` | `PackageLifecycle.recordSuccessfulExport` `:91` | originals' delete time after delivery | IN USE |
| `redactedCacheHours` | `tenant_lifecycle_policies.redacted_cache_hours` | `ExportRetentionService.masterCopyHours` `:84-86`; split SQL `JdbcExportRetentionRepository.java:53` | redacted copies' delete time; default for master/split periods | IN USE |
| `neverExportedHoldHours` ("Keep stopped cases") | `tenant_lifecycle_policies.never_exported_hold_hours` | `PackageLifecycle.java:109,125,158`; `JdbcUndeliveredExports.KEEP_HOURS` `:91` | hold length | IN USE |
| `finalApprovalRequired` | `tenant_lifecycle_policies.final_approval_required` | `PackageLifecycleService.requiresFinalApproval` `:203-207` | supervisor approval before delivery (border: approval area) | IN USE |
| master / split export retention hours | `export_retention_periods` | `ExportRetentionService.java:162-170`, `DUE_SPLIT_COPIES_SQL` | Task 0028 | IN USE |
| `securedoc.lifecycle.purge-scheduler-enabled` (default true) | `application.yml:233` | `RetentionPurgeScheduler.java:25` | false = nothing is ever deleted automatically | IN USE (see Suspect) |
| `securedoc.lifecycle.purge-interval-ms` (900000) | `application.yml:234` | `RetentionPurgeScheduler.java:43` | sweep interval | IN USE |
| `securedoc.lifecycle.unrecorded-files-keep-hours` (24, 1-8760) | `application.yml:236` | `ApplicationServiceConfig.java:1261`, `UnrecordedFileSweepService.java:29-36` | sweep delay | IN USE |
| `securedoc.processing.export-jobs.keep-finished-days` (90) / `cleanup-batch-size` (1000) | `application.yml:302` | `ApplicationServiceConfig.java:1250-1254` | finished-job clean-up | IN USE |
| `securedoc.storage.local.root-path` (`./securedoc-storage`) | `inf/storage/LocalStorageProperties.java:5-8` | legacy `local` references `LocalFileStorageAdapter.java:157-160`, `StoredFileErasure.java:305-307`, LOCAL bootstrap | pre-028 files + local dev root | IN USE (legacy) |
| `securedoc.storage.file-protection` | decided in `LocalProtectionDefaults.java:36` (setting it has no effect, `:19`) | `FileProtectionConfig.java:49-51` | plain vs encrypted | IN USE (internal) |
| `platform.erase-log.enabled` / `.keyed` / `.location` / `.backup-retention-days` (35) | platform-core | `EraseLogRulesConfig.java:17-25`, `LocalProtectionDefaults.java:38-41`, `ApplicationServiceConfig.java:623` | erase log rules | IN USE |
| `securedoc.storage.managed.validation-interval-ms` (5000) | — | `ProcessingStorageNodeMonitor.java:35` | probe interval | IN USE |
| `securedoc.delivery.type=local` | `application.yml:216-223` | `DeliveryLeftoverAdapter.java:39`, `DeliveryLeftoverErasure.java:30` | leftover clean-up on/off | IN USE |
| `vault_entries.legal_hold`, `retention_min_days`, `retention_max_days`, `sealed` | `vault_entries` | written by `inf/persistence/mapper/VaultEntryMapper.java:52-57`; never read for a decision (search `git grep -n "legalHold\|isIndefinite\|maximumRetentionOpt\|\.seal()"`: only the mapper and the platform erase-log seal) | none | DOES NOTHING |

## Database tables used
- `package_lifecycles` — written by `JpaPackageLifecycleRepositoryAdapter.save` `inf/persistence/adapter/JpaPackageLifecycleRepositoryAdapter.java:30-46`; read by the due queries `SpringDataPackageLifecycleRepository.java:17-69`, `JdbcUndeliveredExports.java:20-58`, `JdbcFinishedJobCleanupRepository.java:40-44`, `CaseFieldErasure.java:31-33`, `JdbcProcessingStorageConfigurationRepository.java:98-104`; changed by migration 097-03. All columns read. `version` used for optimistic locking.
- `tenant_lifecycle_policies` — written `JpaTenantLifecyclePolicyRepositoryAdapter.java:26-36`; read same file and raw SQL in `JdbcUndeliveredExports.java:48,52`, `JdbcExportRetentionRepository.java:50`. Note: DB default `never_exported_hold_hours = 72` (`chg/010-delivery-lifecycle.xml:11`) while the code default is 168 (`TenantLifecyclePolicy.java:23`); rows are always written by the app with explicit values, so the DB default is not used in practice (unsure).
- `export_retention_periods` — written/read `JdbcExportRetentionRepository.java:69-117`. `updated_by`, `updated_at`, `id`: written, never read (audit trail carries the change).
- `artifacts` — status set to DELETED by `StoredFileErasure.java:119-125`; read by purge/erasure/sweep. `storage_bucket` holds the provider type name (`LocalFileStorageAdapter.java:142`) and for legacy rows the old root (used by `claimLegacyLocalArtifacts` `JdbcProcessingStorageConfigurationRepository.java:192-207`); not used to resolve new files.
- `stored_files` — written `inf/storage/StoredFileRecords.java:49-67`; read `:35-46`; removed by `StoredFileRecords.remove` `:70-72` and by erasure (`delete … where storage_key = ?`, no provider) `StoredFileErasure.java:121,148`.
- `case_instructions` — files and rows erased with the case `StoredFileErasure.java:139-161` (Task 0065).
- `audit_records` — `FILES_ERASED` rows inserted by `StoredFileErasure.audit` `:180-206`, `CASE_FIELDS_ERASED` by `CaseFieldErasure.audit` `:93-107`; append-only.
- `pipeline_jobs` — STOP by `JdbcUndeliveredExports.STOP_SQL`; DELETE by `JdbcFinishedJobCleanupRepository`. `export_reachability_alerts` — DELETE cleared ones.
- `derived_deliveries` — read for split copies `JdbcExportRetentionRepository.java:42-61`, `ExportRetentionService.java:180`.
- `processing_storage_providers`, `processing_storage_assignments`, `processing_storage_cycle_pins`, `processing_storage_nodes`, `processing_storage_node_validations` (`chg/028-processing-storage-management.xml`) — `JdbcProcessingStorageConfigurationRepository.java` (skimmed by its SQL).
- `vault_entries`, `access_requests` (`chg/006-vault-access-tables.xml`) — LOCAL-only legacy; columns `legal_hold`, `retention_*`, `sealed*` never read for a decision.
- `fld_record` and platform-core field tables — read by `CaseFieldErasure.UNUSED` `:25-45`.
- Erase log tables `erl_*` (platform-core Flyway run, `backend/securedoc-api/src/main/java/com/securedoc/install/SchemaStep.java:70`) — border.

## Borders
- Export area hands successful delivery to `recordSuccessfulExport` (`app/export/service/PackageDocumentExportService.java:222`) and asks `nextExportCycle` (`:88,255`, `app/pipeline/ExportJobService.java:687`, `app/processing/service/StagedProcessingService.java:284,298,387,878,915`).
- Processing/recovery hands failures to `recordTechnicalFailure` (Flow B1). Review hands rejection (`RejectCaseService.java:73`).
- Support area: `SupportIncidentActionService.java:55-100` calls `restartTechnicalAttentionRetention`; this area auto-closes incidents (`ProcessingIncidentService.markTechnicalAttentionAutoClosed`, called `PackageLifecycleService.java:401,341`).
- Batches (Task 0104): `CaseBatchIntake.java:252` calls `startNextBatch`; `CaseBatchScope` gives cycles/documents `PackageLifecycleService.java:183-200,236-242`.
- Other erasure callers (through `ErasurePort`): `app/casefields/check/CaseFieldCheckDecisions.java:265` ("moved-to-contract-case"), `app/intake/batch/HeldBatchJoiner.java:160` ("joined-contract-case"), `app/intake/external/ExternalIntakeMaintenanceService.java:174` ("intake-expired"), `ReprocessPackageService.java:95-96`, `TriggerPackageProcessingService.java:134-135`, `RetryTechnicalFailureService.java:137-138`.
- Direct `StoragePort.delete` (no erase log): `app/intake/CaseInstructionsService.java:160`, `app/processing/service/StagedProcessingService.java:799` (files of a step whose result was not saved, and page batches discarded via `StagedStepScope.deleteWhenSaved` from `app/pipeline/PageBatchFiles.java:117-124`, `app/detection/service/DocumentContext.java:141-149`).
- Notifications area owns `OperationalNotices`/catalogue mechanics; this area owns the two undelivered SQLs.
- Delivery area owns `StagingFolder` (`inf/delivery/StagingFolder.java`) used by `DeliveryLeftoverErasure`.
- Lifecycle package files belonging to other areas (not mapped here): `BulkApprovalService`, `FinalDeliveryApprovalService`, `ReprocessPackageService` (approval/reprocess), `EmptyCaseExpiryService` + `api/lifecycle/EmptyCaseExpiryScheduler.java`, `api/lifecycle/ExternalIntakeExpiryScheduler.java` (intake).
- Key service / crypto envelope and erase log implementation are platform-core libraries (`com.documentplatform.crypto`, `com.documentplatform.eraselog`).
- Reports "Keeping and deleting" card (`ui/studio/reports/Reports.tsx:197`), Daily report "Not exported, files deleted" (`ui/studio/reports/DailyTab.tsx:54`, `inf/operations/JdbcDailyReport.java`), compliance report retention section (`ComplianceReportService`) — reports area.

## Delete / clean-up candidates
- **`POST /packages/{id}/technical-hold`, `ExtendTechnicalHoldUseCase`, `ExtendTechnicalHoldCommand`, `PackageLifecycle.extendTechnicalHold`, `apiClient.extendTechnicalHold`** — only refuse; UI never calls (`docs/work/0117-report.md:45`; `git grep -n extendTechnicalHold -- frontend/securedoc-ui/src` finds only `client.ts:822`). Kept on purpose "so a caller gets a clear refusal" (`PackageLifecycle.java:137-140`). OUT OF DATE vs 0115.
- **`PRESERVE_FOR_INVESTIGATION` leftovers** — telemetry branch `SupportIncidentActionService.java:100` can never run (the case throws at `:73`); `holdDays` request field `api/controller/SupportIncidentController.java:116`, MDC key `app/observability/StructuredLogContext.java:35,123`, `ProductTelemetryService.java:112-117`; `ProcessingIncidentService.markInvestigationHold` `ProcessingIncidentService.java:191` NOT CALLED (search `git grep -n "markInvestigationHold("`: only its declaration); `ProcessingIncidentEventType.INVESTIGATION_HOLD_APPLIED`; `AuditAction.RETENTION_HOLD_EXTENDED` never written (search: only enum, allow-list, sentences, UI words). DOES NOTHING.
- **Out-of-date wording**: audit detail "any investigation extension is released" `PackageLifecycleService.java:578`; comment "operators receive the full tenant-configured investigation period rather than inheriting an almost-expired hold" `RetryTechnicalFailureService.java:151-153` contradicts `restartTechnicalHold` (never later). OUT OF DATE. **Fixed in 0143.**
- **Legacy vault** (`app/vault/**`, `dom/vault/**`, `VaultEntryController`, `ArtifactAccessRequestController`, vault/access persistence, `DocumentPackage.vault()` `dom/document/DocumentPackage.java:332-338` NOT CALLED, status `VAULTED` never set (search `git grep -n "\bvault()"` finds only the declaration), `RetentionPolicy` with `legalHold`, `indefinite()` = 100 years `dom/vault/RetentionPolicy.java:31-33`). LOCAL-only, download NOT CALLED, `RetentionPolicy.indefinite()` OUT OF DATE vs 7-day rule (records only; files still purged). Delete candidate.
- **Unused artifact types** `OCR_TEXT, THUMBNAIL, EXTRACTED_DATA, ANNOTATED` `dom/artifact/ArtifactType.java:27-42` — never created (search `git grep -n "ArtifactType\.<name>"` in main: none). DOES NOTHING.
- **`Artifact.markFailed`** `dom/artifact/Artifact.java:81-87` — NOT CALLED in main (search `git grep -n "\.markFailed()" -- backend/*/src/main`: none).
- **`ArtifactStorageReference.local(...)`** `dom/artifact/ArtifactStorageReference.java:27-29` — tests only.
- **`Checksum.md5`** `dom/vo/Checksum.java` — NOT CALLED (search: none). **Removed in 0143.**
- **`ProcessingStorageConfigurationRepository.providerHasArtifactReferences`** `inf/storage/JdbcProcessingStorageConfigurationRepository.java:183-190` — NOT CALLED (search: only port + impl).
- **`PackageLifecycle.isRedactedPurgeDue` / `isFinalPurgeDue`** `:208-220` — main code uses the SQL instead (`SpringDataPackageLifecycleRepository.java:17-21`); tests only. DUPLICATE of the SQL rules (must be kept in step by hand).
- **`PackageLifecycleRepository.findPurgedCompletedExportsNeedingDashboardHide`** `app/port/out/PackageLifecycleRepository.java:44-48` — @Deprecated compatibility hook for fakes.
- **`PackageLifecycleService` constructors** — five overloaded constructors `:73-161` exist for older tests; production uses the 13-argument one (`ApplicationServiceConfig.java:1220-1224`).
- **`FileEncryption` comment** names `StorageEncryptionConfig` `inf/storage/FileEncryption.java:42`; no such class (it is `FileProtectionConfig`). OUT OF DATE comment. **Fixed in 0143.**
- **`UpdateLifecyclePolicyRequest`** fine; **`ExportRetentionRepository.none()` / `SplitCopyRetentionPort.none()` / `UndeliveredExports.none()` / `ExportCopyRetention.none()`** — test/unit-fake defaults only.

## Suspect bugs, gaps and risks
1. **Files of a case waiting in Review/Approval have no deletion time at all.** A hold is only set on a failure or rejection (Flow B); delivery sets the delete times. A case that sits in PENDING_REVIEW / IN_REVIEW / PENDING_FINAL_APPROVAL (or a delivered case whose next batch sits there, since `startNextBatch` clears the delete times `PackageLifecycle.java:194-206`) keeps every file indefinitely. Tests confirm this is deliberate ("batch 2 is never purged while it is processing or in Review", `BatchExportCycleLimitTest.java:64`; 400 days `:85`). Contradicts the owner rule "files kept at most 7 days … delivered or not" as written in `TenantLifecyclePolicy.java:24`. Unsure whether the owner accepted this exception; needs an owner answer. Answered: the 7-day cap is for copies after export; a case not exported stays until the IT Admin deals with it (owner, 29 Nov). [MOOT: owner Q2 — a case that is not exported is not under the cap]
2. **A delivered case with a split export that never finishes keeps its originals past 7 days.** Final purge skips any case with an open export job (`PackageLifecycleService.java:306`); `NEEDS_IT`/`WAITING_FOR_YOU` are open (`dom/pipeline/PipelineJobStatus.java:15-18`); the undelivered sweep excludes delivered cases (`JdbcUndeliveredExports.java:66-67`). So nothing ever stops such a job by the 7-day rule. Same for the master copy with an open master export job after a successful export cycle (`PackageLifecycleService.java:302`). SUSPECT vs owner rule.
3. **Turning off the purge scheduler, or a long erase-log outage, means nothing is deleted.** `securedoc.lifecycle.purge-scheduler-enabled=false` (`RetentionPurgeScheduler.java:25`) or a closed work gate (`ScheduledWorkGate.java:44-49`) silently suspends the 7-day rule; there is no alert for "deletions overdue". Erase-log down does raise `system.erase-log-stop`. Risk.
4. **Changing a keep period does not move existing delete times.** Times are computed once at delivery/failure (`PackageLifecycle.java:91-92,109,125`); a shorter setting applies only to later deliveries (migration 097 did a one-off fix). By design (unsure), but the admin hint does not say so.
5. **IT e-mails repeat beyond "day 1 and 24 h before".** `UNDELIVERED_A_DAY` repeats once a day while any case qualifies, and `DELETION_SOON` every 12 h (`LexaVaultEvents.java:121-125`); in the last day both are active. They are per entity counts, not per case (a second case later raises no new mail until the next repeat). The OPERATIONAL list also sends a "Recovered" message when the condition ends (`LexaVaultEvents.java:65-69` comment "each a condition with one Recovered message"), i.e. when the files were deleted. Possibly more mail than the owner decision describes; unsure. Owner, 29 Nov: alerts grouped per problem plus one daily summary, no "resolved" e-mails. Mail only goes to entities with mail connected (`OperationalNotices.java:113`). [TO BUILD: owner Q12]
6. **"Day 1" is derived, not stored.** `A_DAY_SQL` computes the failure time as `hold_until − keep_hours` (`JdbcUndeliveredExports.java:55-56`). For holds set by `restartTechnicalHold` (fresh from "now") or by migration 097-03 (`now()+7 days`), this is not the real failure time, so the day-1 mail can come late or early. It also counts never-exported FAILED cases (our defect) and REJECTED is excluded, which matches the intent (unsure for FAILED). [MOOT: owner Q2, Q12 — no hold and no per-case day-1 mail any more]
7. **Stopped case marked FAILED while an export attempt still runs.** `stopOpenExports` skips RUNNING jobs, but the case is failed in the same step (`PackageLifecycleService.java:528-533`). If that running attempt then succeeds, `recordSuccessfulExport` runs on a FAILED case (unsure what the export code does with a FAILED case; not traced here). [MOOT: owner Q2 — the keep-limit stop is removed]
8. **Not every deletion goes through the erase log**, although `ErasurePort` says it is "the only way stored files are erased" (`app/port/out/ErasurePort.java:11`). `StoragePort.delete` is used directly for replaced case instructions (`CaseInstructionsService.java:160`) and for files of unsaved steps and discarded page batches (`StagedProcessingService.java:799`, `PageBatchFiles.java:117-124`, `DocumentContext.java:141-149`). After a restore these could come back; the unrecorded-file sweep would remove text/redacted kinds after 24 h, but it does not look at `CASE_INSTRUCTIONS` folders (`UnrecordedFileSweepAdapter.java:46-48,100`) nor at the legacy `local` root (`:84`). Minor leak risk.
9. **Reprocess / technical retry / interrupted processing erase split copies inside their own retention.** They erase every non-ORIGINAL artifact (`ReprocessPackageService.java:93-97`, `RetryTechnicalFailureService.java:135-139`, `TriggerPackageProcessingService.java:131-136`), including DERIVED_REDACTED copies that Task 0028 keeps for their destination. Probably harmless (re-export makes new ones) but contradicts `ExportCopyRetention` doc `:29-31`. Unsure.
10. **Erasure deletes `stored_files` by key only** (`StoredFileErasure.java:121,148`), ignoring `storage_provider` (PK is provider+key, `chg/065-stored-files.xml:25`). Keys carry tenant/case/document/uuid so a clash is near impossible; harmless today.
11. **Files are deleted on disk before the database update commits** (`StoredFileErasure.java:105-131`). If the commit fails, files are gone but records stay AVAILABLE until the log's verify/replay finishes the entry. Designed for (log replays), noted for readers.
12. **`stopUndeliveredAtKeepLimit` can turn a REJECTED case into FAILED** if it still had a failing open export job: the check excludes FAILED/CANCELLED/VAULTED only (`PackageLifecycleService.java:529-530`). Rejection removes stage jobs (`RejectCaseService.java:69`), so unlikely (unsure whether export jobs are among them). [MOOT: owner Q2 — the keep-limit stop is removed]
13. **Retiring a storage provider that still holds files is allowed** (`ProcessingStorageConfigurationService.java:103-112`; the reference check `providerHasArtifactReferences` is NOT CALLED). Files stay readable/erasable because resolution ignores RETIRED (`LocalFileStorageAdapter.java:167-169`, `StoredFileErasure.java:289`), but the provider is no longer probed (`ProcessingStorageNodeMonitor.java:41`). Risk if IT unmounts a retired root: erasure then fails with STORAGE_UNAVAILABLE and blocks the erase log (LV-SYS-014) until it is back.
14. **Vault download path would read originals without the 7-day logic** — not reachable (NOT CALLED), listed for completeness.

## Tests
- `KeepAtMostSevenDaysTest` (domain) — out-of-range settings refused; stored >7 days read as 7; extension refused and release never later; held from first failure never later; delivered case's failing next batch deleted 7 days after; earlier hold does not carry over.
- `BatchExportCycleLimitTest` (domain) — 3-cycle limit per batch; next batch stops the last delivery's keep period (never purged while in Review); deleted case takes a next batch with its own period.
- `RetentionTimersTest` (domain) — hours are elapsed hours across time zones/DST.
- `CapsHideWorkPostgresTest` (api, PostgreSQL, task 0137) — 150 skipped-but-due cases ahead of a purgeable one, for the final and the redacted purge; empty-case expiry past 150 cases with files and past another entity's cases not yet due; 600 export jobs counted and retried as one group.
- `PackageLifecycleDashboardRetentionTest` (application) — Cases-list hide after final purge; reconciliation of already-purged cases; visibility failure retried; final purge erases extracted/OCR text with original; undelivered case stopped and deleted 7 days after failure; "delivered, files deleted" summary.
- `ExportRetentionTest` (api) — split copy own clock; shorter master period; never-received split follows master; open jobs keep copies/original; defaults; admin limits/defaults.
- `JdbcUndeliveredExportsPostgresTest` — failing listing from first failure, stop only non-running; day-1 and deletion-soon counts; reports count deleted-before-delivery cases.
- `OperationalContinuityPostgresTest` (retention parts) — no investigation hold, release never later, roles; hold runs out → off dashboard, incident auto-closed, `eraseCaseFiles` called, history kept.
- `SupportIncidentControllerAuthorizationTest` — hold/retry actions per role.
- `DocumentLifecycleRoleBoundaryContractTest` — capabilities of lifecycle endpoints; legacy vault controllers LOCAL only.
- `ProtectionRulesTest` — plain only in LOCAL dev; local erase log per database; no start without key service; erase log can't be off/unkeyed; new log sealed, restore/lost log stops work; log with entries never sealed by app; every scheduled task gated except signs of life.
- `EraseReplayDrillPostgresTest` — full restore + replay drill (`eraseCaseFiles` re-applied).
- `StoredFilesPostgresTest` — stored encrypted, only its record opens it; record follows file and transaction; legacy files get a record once.
- `FileEncryptionTest` — round-trip all sizes, nothing plain on disk; tamper/cut/swap refused; other customer refused; key service down retryable, no file left; older key version opens; dev mode plain and never opens encrypted; failing source leaves no file; late failure is a read failure.
- `UnrecordedFileSweepPostgresTest` — removes only unrecorded old files; bad delay refused.
- `DeliveryLeftoverPostgresTest`, `DeliveryLeftoverDrillPostgresTest` — only old idle own leftovers removed; links; erase log down → nothing erased; half-done finished by replay; missing location.
- `FinishedJobCleanupServiceTest`, `JdbcFinishedJobCleanupPostgresTest`, `FinishedJobCleanupStartupTest` — batches, keep rules, audit counts, index use.
- `RetentionPurgeSchedulerCleanupTest` — clean-up runs after purge with same time/correlation; failures contained.
- `ProcessingStorageConfigurationServiceTest`, `LocalFileStorageAdapterTopologyTest`, `ProcessingStorageNodesPostgresTest`, `ProcessingStorageNodeMonitorLeaveTest` — activation needs all nodes healthy; LOCAL with many nodes refused; settling wait; overrides; clean stop removes node row.
- `ArtifactDownloadDisabledTest` — legacy redacted download route always denies.
- `ReprocessPackageServiceTest`, `RejectCaseServiceTest` — border behaviour (reprocess within keep; rejection holds case).
- Frontend: `ui/studio/admin/adminRules.test.ts` (`keepPeriodError` limits `:67-71`), `ui/studio/caseRules.test.ts` (`filesDeletedLine`).
- **No test found for**: migration 097 data rewrite; `CaseFieldErasure.UNUSED` rules directly; `StoredFileErasure` path-refusal and case-instructions erasure as a unit (covered only inside drills); notification timing of the two undelivered events; `ExportRetentionController` request parsing; the gap cases in Suspect 1-2; `Sha256ChecksumAdapter`; `EraseLogCheck` verdicts.

## Files read (main code, with line count)
Read fully:
- `api/lifecycle/RetentionPurgeScheduler.java` 78
- `api/controller/PackageLifecycleController.java` 120
- `api/dto/PackageLifecycleResponse.java` 45
- `api/dto/UpdateLifecyclePolicyRequest.java` 9
- `api/pipeline/ExportRetentionController.java` 72
- `api/protection/EraseLogCheck.java` 55
- `api/protection/EraseLogRulesConfig.java` 33
- `api/protection/EraseLogWorkGate.java` 78
- `api/protection/FileProtectionConfig.java` 52
- `api/protection/LocalProtectionDefaults.java` 60
- `api/protection/ScheduledWorkGate.java` 88
- `api/protection/WorkGateInterceptor.java` 27
- `api/storage/ProcessingStorageLocalBootstrap.java` 51
- `api/storage/ProcessingStorageNodeMonitor.java` 67
- `api/storage/ProcessingStorageNodeReadiness.java` 43
- `api/controller/VaultEntryController.java` 68
- `api/notifications/StoredNotices.java` 175
- `app/lifecycle/service/PackageLifecycleService.java` 571
- `app/lifecycle/service/ExportRetentionService.java` 230
- `app/lifecycle/service/ExportCopyRetention.java` 59
- `app/lifecycle/service/UnrecordedFileSweepService.java` 53
- `app/lifecycle/service/DeliveryLeftoverService.java` 49
- `app/lifecycle/command/PurgeDueRetentionCommand.java` 14
- `app/lifecycle/command/ExtendTechnicalHoldCommand.java` 15
- `app/lifecycle/result/RetentionPurgeResult.java` 4
- `app/lifecycle/result/PackageLifecycleSummary.java` 27
- `app/pipeline/FinishedJobCleanupService.java` 75
- `app/port/in/PurgeDueRetentionUseCase.java` 7, `app/port/in/GetPackageLifecycleQuery.java` 9, `app/port/in/ExtendTechnicalHoldUseCase.java` 8
- `app/port/out/ErasurePort.java` 48, `ExportRetentionRepository.java` 40, `SplitCopyRetentionPort.java` 28, `UndeliveredExports.java` 39, `PackageLifecycleRepository.java` 27, `TenantLifecyclePolicyRepository.java` 11, `FinishedJobCleanupPort.java` 38, `DeliveryLeftoverPort.java` 18, `UnrecordedFileSweepPort.java` 23, `StoragePort.java` 58, `ChecksumPort.java` 17, `ArtifactRepository.java` 21, `WorkGate.java` 25
- `app/storage/ProcessingStorageConfigurationService.java` 185, `ProcessingStorageOverview.java` 17, `ProcessingStorageTenantSummary.java` 11
- `app/vault/service/VaultService.java` 249, `app/vault/service/ArtifactAccessService.java` 159
- `dom/lifecycle/PackageLifecycle.java` 254, `dom/lifecycle/TenantLifecyclePolicy.java` 72
- `dom/artifact/Artifact.java` 146, `ArtifactStatus.java` 19, `ArtifactType.java` 43, `ArtifactStorageReference.java` 35
- `dom/storage/ProcessingStorageAssignment.java` 23, `ProcessingStorageNodeValidation.java` 21, `ProcessingStorageProvider.java` 60, `ProcessingStorageProviderStatus.java` 8, `ProcessingStorageProviderType.java` 7, `ProcessingStorageValidationStatus.java` 6
- `dom/vault/RetentionPolicy.java` 46, `dom/vault/AccessRequestStatus.java` 22
- `dom/vo/Checksum.java` 43
- `inf/erasure/LexaVaultErasures.java` 124, `LexaVaultEraseHandlers.java` 127, `EraseRecord.java` 94, `StoredFileErasure.java` 423, `CaseFieldErasure.java` 108, `DeliveryLeftoverErasure.java` 75
- `inf/storage/LocalFileStorageAdapter.java` 223, `FileEncryption.java` 127, `DecryptingInputStream.java` 137, `StoredFileRecords.java` 73, `LocalStorageProperties.java` 17, `UnrecordedFileSweepAdapter.java` 190, `ProcessingStorageFilesystemProbe.java` 56
- `inf/checksum/Sha256ChecksumAdapter.java` 41
- `inf/pipeline/JdbcExportRetentionRepository.java` 132, `JdbcUndeliveredExports.java` 81, `JdbcFinishedJobCleanupRepository.java` 93
- `inf/delivery/DeliveryLeftoverAdapter.java` 150
- `inf/persistence/adapter/JpaPackageLifecycleRepositoryAdapter.java` 72, `JpaTenantLifecyclePolicyRepositoryAdapter.java` 43, `JpaArtifactRepositoryAdapter.java` 50
- `inf/persistence/entity/PackageLifecycleEntity.java` 70, `TenantLifecyclePolicyEntity.java` 40
- `inf/persistence/repository/SpringDataPackageLifecycleRepository.java` 30, `SpringDataTenantLifecyclePolicyRepository.java` 9, `SpringDataArtifactRepository.java` 15
- `inf/persistence/mapper/VaultEntryMapper.java` 66
- `chg/097-keep-at-most-7-days.xml` 58, `chg/010-delivery-lifecycle.xml` 101
- `ui/studio/admin/adminRules.ts` (lines 120-142), `ui/studio/caseRules.ts` (lines 150-167), `ui/studio/admin/PolicyArea.tsx` (lines 340-430)

Read in part / by their SQL or signatures (named sections only):
- `inf/storage/JdbcProcessingStorageConfigurationRepository.java` 251 (all SQL statements and lines 95-122, 180-212)
- `api/controller/ProcessingStorageController.java` 171 (mappings, capabilities, audits)
- `api/controller/ArtifactAccessRequestController.java` 152 (mappings, LOCAL condition)
- `api/notifications/LexaVaultEvents.java` 153 (lines 40-140); `api/notifications/OperationalNotices.java` (lines 105-175)
- `dom/vault/VaultEntry.java` 141, `dom/vault/AccessRequest.java` 192 (public methods), `inf/persistence/entity/VaultEntryEntity.java` 110 (columns), `inf/persistence/entity/ArtifactEntity.java` 110 (columns), `inf/persistence/mapper/ArtifactMapper.java` 83 (setters/getters)
- `chg/044-export-followups.xml` 144 (export_retention_periods part), `chg/065-stored-files.xml` 58 (keys)
- `app/business/admin/BusinessAdminConfigurationService.java` (lines 355-420), `api/controller/BusinessAdminController.java` (lines 135-205)
- `app/support/service/SupportIncidentActionService.java` (lines 55-100), `app/technical/service/RetryTechnicalFailureService.java` (125-165), `app/lifecycle/service/ReprocessPackageService.java` (84-110), `app/processing/service/TriggerPackageProcessingService.java` (125-140), `app/review/service/RejectCaseService.java` (55-80), `app/intake/batch/CaseBatchIntake.java` (240-262), `app/intake/CaseInstructionsService.java` (145-165), `app/processing/service/StagedProcessingService.java` (785-815), `app/pipeline/PageBatchFiles.java` (105-125), `app/detection/service/DocumentContext.java` (135-150), `api/config/ApplicationServiceConfig.java` (wiring at 290-340, 610-640, 1160-1285), `api/config/CaseFieldConfig.java` (60-85), `dom/document/DocumentPackage.java` (330-355), `backend/securedoc-api/src/main/resources/application.yml` (lifecycle settings)
