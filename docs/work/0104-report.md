# Report 0104: one case per contract, document versions, never refuse a business resend

Date: 2026-11-27
Branch: `feature/0104-case-versions`, from `origin/feature/lexavault-r1b-tenant-identity` at `7c56856`
Outcome: **DONE for wave 1 (cut 2026-11-28)**: merged into `next` under the wave rule (no PR). What was not built moves to task 0124 (wave 2); see "Wave 1 cut" at the end.

## Done so far
1. **Design:** `docs/design/CASE_VERSIONS.md`.
   - Today's behaviour, measured. A second batch for the same contract becomes a *new* case on the same case-field record. It is refused only for differing case fields (LV-INT-016) or an identical whole batch (LV-INT-017). A case takes documents only while CREATED and has at most 3 export cycles. Every export cycle sends every document.
   - The model, the order of recognition, processing and delivery per batch, and the build order.
   - What DocuSign and eOriginal put in their files (section 7): no public source confirms an envelope or document id inside the PDF's properties. DocuSign's id is visible text on the page. So recognition uses the source's ids, the PDF's own `/ID` and XMP DocumentID, and incremental updates.
2. **Version recognition** (`DocumentVersionRecognition`, domain), in the design's order. It has no text reading and never refuses:
   - same SHA-256 as any file ever received: skipped;
   - the source's id or a manifest's `replaces`: next version (always after the latest version; a `replaces` naming no document of this case is ignored);
   - the PDF's `/ID` or XMP id, or an incremental update: next version;
   - same name only: a new document marked "possible version";
   - otherwise: a new document.
3. **PDF identity reader** (`PdfFileIdentityPort`, adapter `PdfBoxFileIdentityAdapter`): the first part of the trailer `/ID` (kept by a re-save) and the XMP `DocumentID`, both as SHA-256 hashes.
4. **Migration 088** (data plus new tables and columns, within the task's 08x approval):
   - `case_batches`;
   - `case_batch_files`: every received file's fingerprint, kept for the life of the case; a name hash only, never a name;
   - version columns on `documents`;
   - every existing case becomes batch 1, and each document version 1 of its own lineage.
   It is included after 087, not at the end, so the roll-back tests' counts stay.
5. **Batch service and store** (`CaseBatchService`, `CaseBatchStore`, `JdbcCaseBatchStore`):
   - classifies a batch against every version the case ever received, and against the files before it in the same batch;
   - gives each new document its id up front;
   - keeps fingerprints after a purged original.

## Proof so far
| Run | Result |
|---|---|
| `mvn -o -pl securedoc-domain test -Dtest=DocumentVersionRecognitionTest` | 11 of 11 |
| `PdfBoxFileIdentityAdapterTest` | 3 of 3 |
| `CaseBatchServiceTest` | 3 of 3 |
| All `*MigrationPostgresTest` (throwaway PostgreSQL `qc-0104-pg`, port 55404), the new `CaseBatchesMigrationPostgresTest` among them | all pass |
| `JdbcCaseBatchStorePostgresTest` (numbering, versions, fingerprint after the document row is gone) | 1 of 1 |
| `FreshDatabaseStartPostgresTest` (API module, fresh install with 088) | 6 of 6 |

Reactor builds only, no `mvn install` (rule 11).

6. **The case side** (`DocumentPackage`):
   - a delivered case takes its next batch and goes back to SUBMITTED;
   - a case that is processing or in Review makes the batch wait, never refusing it;
   - a rejected or cancelled case takes none;
   - a batch of skipped copies only is not submitted.
   **The open case of a contract** (`CaseBatchStore.openCaseFor`): the newest case on the record that is not rejected, cancelled or erased, never another contract's or entity's. Tests: `DocumentPackageBatchTest` 4 of 4 (domain module 106 of 106), `JdbcCaseBatchStorePostgresTest` 2 of 2.

## Question before the next step (frozen area)
**Step 3 changes V1 document processing**, which is frozen (CLAUDE.md: ask first):
- the staged pipeline and the inline path would process only a batch's new documents;
- the export would send only them;
- the export-cycle limit would no longer apply to batches.
The task asks for exactly this (rules 1, 5 and 7), so I read it as approval. I have **not** changed the pipeline until that is confirmed. Recommended: confirm. Nothing already processed is reprocessed, and the final check (0099) still runs on every new document and version in full.

**Answer (design chat, 2026-11-27 19:00): confirmed as recommended.** The 3-run limit does not apply to batches; it still applies to "Process again" on the same documents.

## Step 3, session 2026-11-27 evening (built)
- **Processing:** no change needed. The staged pipeline, the inline path and `PackageProcessingService` already process only UPLOADED documents. A batch's new documents arrive UPLOADED; the documents of earlier batches stay PROCESSED and are not read, found, redacted or checked again.
- **Export of the batch only:** `PackageDocumentExportService` (direct export, staged export job and the rebuild of a submission) delivers only the current batch's documents when the case has more than one batch. A case of one batch, or one from before batches, delivers every document, as before.
- **Export-cycle limit per batch:** `PackageLifecycle.nextExportCycle(cyclesBeforeBatch)` and `recordSuccessfulExport(..., cyclesBeforeBatch)`. Only the current batch's cycles count against the limit of 3, so a new batch is never refused for the cycles of the batches before it. Re-exports of one batch stay limited. The old methods stay and mean "one batch".
- **Port `CaseBatchScope`** (implemented by `JdbcCaseBatchStore`; `singleBatch()` keeps the old rules): the cycles before the current batch, the current batch's documents, and "current batch delivered" (sets `case_batches.export_cycle` and `state = DELIVERED`). `PackageLifecycleService` takes it (new constructor; the older constructors use `singleBatch()`), wired in `ApplicationServiceConfig`.
- No schema change: the existing columns of migration 088 are used.

**Proof (reactor builds, `mvn -o -pl securedoc-api -am test -Dtest=...`, no `mvn install`; throwaway PostgreSQL `qc-0104-pg` on port 55404, removed afterwards):**

| Run | Result |
|---|---|
| `BatchExportCycleLimitTest` (new: one batch as before; batch 2 after the limit; its own re-exports limited; bad input refused) | 3 of 3 |
| `PackageDocumentExportServiceTest` (new test: a later batch delivers only its own documents) | 3 of 3 |
| `PackageDocumentExportSensitivityTest`, `ExportAuditNoFileNameTest`, `RetentionTimersTest` | 2, 2, 1, all pass |
| `JdbcCaseBatchStorePostgresTest` (new test: the batch scope: no batches, batch 1, batch 2, cycles before, delivered) | 3 of 3 |
| `FreshDatabaseStartPostgresTest` (the Spring context with the new bean, fresh install) | 6 of 6 |
| `ExportJobServiceTest`, `ExportJobSettingsTest`, `PackageLifecycleDashboardRetentionTest`, `ReprocessPackageServiceTest`, `DocumentLifecycleRoleBoundaryContractTest` | all pass (47 tests in that run, 0 failures) |
| `ExportRetentionTest`, `StagedPipelinePostgresTest`, `TriggerProcessingExportModeTest`, `RejectCaseServiceTest`, `CaseBatchServiceTest`, `DocumentPackageBatchTest`, `DocumentVersionRecognitionTest` | 8, 21, 5, 6, 3, 4, 11, all pass |

Left for the milestone: the full suite and the two-server proof. No frontend change.


## Intake building block (same session)
- **Upload into the next batch:** `UploadDocumentCommand.forNextBatch(..., documentId)` stores a file of a delivered case's next batch under the id its batch classification gave it (`Document.createWithId`), and adds it with `DocumentPackage.addBatchDocument`. While the case is processing, in Review or still being filled, nothing is stored (LV-INT-026). An ordinary upload to a delivered case is still refused, as before.
- Proof: `UploadDocumentPdfCheckTest` 10 of 10 (3 new), `IntakeStoppedByLicenceTest` 5 of 5, `UploadCaseLockPostgresTest` 7 of 7, the domain's `Document*` tests all pass.
- **Not wired yet:** no intake calls it. The watched folder, the API and polling, and scan still make a new case for each arrival, so today's behaviour is unchanged on this branch.
- **For the design chat:** the 50-files-per-case limit (task 0038) counts every document of the case, all batches together. A long-lived contract would reach it and its next batch would be refused, against "never refuse a business resend". Recommended: count the limit per batch. I have not changed it.
## Watched folder joins the open case (session 2026-11-28, night)
Merged the newest integration branch first (13 commits, among them 0118's data dictionary: migration 088 now has comments on every new table and column, change set `088-05-comments`).

- **`CaseBatchIntake`** (new, application): the one join every intake calls.
  - It finds the contract's open case (the newest case on its case-field record that is not rejected, cancelled or erased).
  - A case that is delivered (COMPLETED) takes the arrival as its next batch: each file is an exact copy (recorded, not stored), a new document or a new version. The new ones are stored under the ids their classification gave them, their versions set, every file recorded, then the batch is submitted (`SubmitPackageCommand.nextBatch`). Only those documents are processed.
  - A case of exact copies only gets a `NOTHING_NEW` batch: kept in the history, never processed or delivered, and never the "current batch" for export.
  - A case still being filled, processing or in Review is BUSY: nothing changes.
  - **Interrupted join:** the same arrival resumes the open batch (case COMPLETED with stored but unsubmitted documents), and files already recorded in it are not stored again.
- **Watched folder:** with batches on (wired in `ApplicationServiceConfig`), a drop whose contract has an open case joins it instead of making a new case. This also applies to a resend of the same files in a new folder: accepted, recorded, nothing processed, where it used to be LV-INT-017. A busy case makes the drop **wait**: it is given back to the incoming folder untouched and unrecorded (`WatchedFolderSourcePort.release`, fenced like a disposition), and a later scan takes it once the running batch is delivered. The drop's own crash recovery (same drop, same case) is unchanged. A contract with no open case makes a new case as before.
- **Found and fixed on the way:**
  1. A case made after migration 088 by today's intakes had no batch rows. Its next batch would have been compared against nothing, numbered 1 and delivered with every document. `openBatch` now adopts such a case's documents as batch 1 (once, with the cycles that delivered it).
  2. Migration 088 gave existing delivered cases no export cycle, so a next batch would have counted the case's earlier cycles against its own limit. Corrected in `088-04` (not merged anywhere yet).
  3. **Retention during a batch:** a batch joining on day 5 of a 7-day keep period would have been purged on day 7 while in Review. `PackageLifecycle.startNextBatch` stops the delete times when a batch joins; the batch's own delivery sets them again (the owner's "retention runs from the last delivery").
- **50-file limit (my question of 2026-11-27, not answered yet):** taken as recommended. A later batch counts only its own files (documents not yet processed). An ordinary upload counts the whole case, as before.

Proof (reactor builds, `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=...`, no `mvn install`):

| Run | Result |
|---|---|
| `CaseBatchIntakeTest` (new: the rest of a contract later; same package resent; re-signed = incremental update; e-signing re-save = PDF id; rescan with same name = possible version, not refused; busy in 6 states; interrupted join resumed) | 7 of 7 |
| `WatchedFolderBatchTest` (new: a drop joins a delivered case and only its new file is stored; a drop for a case in Review waits, released, not refused; a resent package accepted, nothing processed) | 3 of 3 |
| `BatchExportCycleLimitTest` (2 new: the keep period stops for a next batch and runs from the last delivery; a purged case takes no batch) | 5 of 5 |
| `WatchedFolderAllOrNothingTest`, `WatchedFolderIntakeServiceRecoveryTest`, `WatchedFolderSchedulerFailureTest`, `CaseBatchServiceTest`, `DocumentPackageBatchTest`, `DocumentVersionRecognitionTest`, `UploadDocumentPdfCheckTest` | 7, 19, 4, 3, 4, 11, 10: all pass |
| On a throwaway PostgreSQL (`qc-0104-pg`, port 55404): `JdbcCaseBatchStorePostgresTest` (new test: a case made without batches adopts its documents as batch 1 once, with its cycles; a batch of copies is never the current batch), every `*MigrationPostgresTest`, `LocalWatchedFolderSourceAdapterTest`, `FreshDatabaseStartPostgresTest`, `IdentityMigrationPostgresTest` | 4, 20, 14, 6, 5: all pass |
| `DataDictionaryPostgresTest` after `scripts\Update-LexaVault-DataDictionary.ps1` (117 tables, 1,124 columns, every one commented) | 3 of 3 (a first run without `-am` read the old infrastructure jar from the shared Maven repository: re-run in the reactor) |

## Left (next session, in this order; design section 8)
1. Watched folder done (above). Left: the manifest's per-file `documentId` / `replaces`; the API and polling (a reused revision or document id becomes a batch or version), then scan (operator's pick). Until an intake opens batches, every new case is a case of one batch and behaves as before.
2. `versions.json` in the cycle folder and the version fields in the destination profile.
3. Split destinations (`DerivedRoutingService`) still route every document of the case; limit them to the batch.
4. "Process again" (`ReprocessPackageService`) on a case of several batches resets every document; limit it to the current batch.
5. Case history, "New version" badge, Reports, user guide, the intake-paths test, the no-redacted-value check, and the owner's four examples as tests.
6. Page-decision reuse.

## Decisions taken (design section 9, as recommended)
1. Mixed key fields go to a person. Until that screen exists they stay refused (LV-INT-016).
2. A batch for a busy case waits for the running batch to be delivered.
3. No file names are kept in the history, only hashes.
4. No export-cycle limit for batches.
5. E-signing files: standard PDF identity only. The owner is asked for one real DocuSign file and one eOriginal file.
6. A reused API revision or document id with other bytes is a new batch or version, not LV-INT-018/019.

No other product's name or behaviour in code (DocuSign and eOriginal are named only in the design document, as sources of files).

## Owner's answers of 2026-11-28 09:45 and 09:55 (session 2026-11-28, day)
Merged the newest integration branch first. **Migration renumbered: 088 became 093** (0110 took 088 for the audit table; 092 is used by 0108 on its branch). Its change sets are now `093-01` to `093-06`; nothing outside throwaway databases ever ran the 088 names.

1. **All files identical: refused, on the existing LV-INT-017 path** (CASE_VERSIONS.md section 3, rule 4 changed).
   - `CaseBatchIntake.join` compares the files first. When every one is an exact copy it answers `ALL_COPIES` and writes nothing: no batch, no file record, also for a busy case (refused at once, not kept waiting).
   - The watched folder sends that to its existing duplicate path: DUPLICATE record with `DUPLICATE_INTAKE` (LV-INT-017) and the case it was received for, the duplicates count, the "already received" place, the `INTAKE_DUPLICATE` audit line. Reports > Daily counts it under "Duplicates" of the watched folder.
   - Some identical and some changed: as designed (copies skipped and recorded, changed ones processed). The earlier "accepted with nothing processed" test is replaced (`WatchedFolderBatchTest`, `CaseBatchIntakeTest`); I changed those two tests on purpose, because the owner changed the rule.
   - No new alert or e-mail.
2. **Decision (a): a case whose files were deleted takes the contract's next batch** (design section 2a).
   - `openCaseFor` no longer leaves out purged cases.
   - `PackageLifecycle.startNextBatch` no longer refuses a purged case: it clears the purge marks (the new batch gets its own keep period from its own delivery) and says whether files had been deleted. The test "a purged case takes no batch" is replaced by its opposite, as decided.
   - The batch is marked `earlier_files_deleted` (new column, commented), and the case shows on the dashboard again (`PackageDashboardVisibilityPort.show`).
   - **Keyed contract fingerprint** (`case_contract_keys`, new table in 093, commented, on delete cascade with the case): `CaseFieldService.contractKeys` makes it from the primary and required fields, each normalised by its rule, with the entity's fingerprint key (platform-core `Fingerprinter`, context per entity, every usable key version). Without a key service: none, never a plain hash. Written by `CreatePackageService` for every new case and by every join.
   - When the arrival's values made a new record (the old ones were erased), the case is found by the fingerprint and pointed at the new record (`DocumentPackage.relinkBusinessRecord`), so it shows and delivers this batch's values.
   - SHA-256 fingerprints already stayed after the files were deleted (`case_batch_files`, `documents.checksum_value`). The month-later tests below prove it.
3. Data dictionary regenerated (`scripts\Update-LexaVault-DataDictionary.ps1 -JarPath ...`, 118 tables, every column commented).

**Proof** (reactor builds, `mvn -o -Pdev-build -pl <module> -am test -Dtest=...`, no `mvn install`; jar for the dictionary from `mvn -Pdev-build -DskipTests package`; throwaway PostgreSQL `qc-0104-pg` on port 55404):

| Run | Result |
|---|---|
| `WatchedFolderBatchTest` (new: resend refused as already received; resend for a case in Review refused at once; **a resend a month after the files and values were deleted is refused and counted as a duplicate**; a changed document a month later joins the same case, takes the new record, keeps its fingerprint, new keep period, back on the dashboard, history says files deleted) | 6 of 6 |
| `CaseBatchIntakeTest` (all copies: nothing written; one copy and one changed file: only the changed one processed) | 8 of 8 |
| `CaseFieldServiceTest` (new: contract key normalised, per entity, holds no value, none without a key service or with a key field missing) | 13 of 13 |
| `BatchExportCycleLimitTest` (replaced: a case whose files were deleted takes its next batch with its own keep period) | 5 of 5 |
| Postgres: `JdbcCaseBatchStorePostgresTest` (new: found by keyed fingerprint, any key version, never another entity's, once per case, gone with the case, earlier-files-deleted flag; changed: a purged case stays open), `JdbcDailyReportPostgresTest` (new: **the month-later resend counted under the watched folder's Duplicates, not refused**), every `*MigrationPostgresTest` | 26 of 26 in that run |
| API module: `FreshDatabaseStartPostgresTest`, `DataDictionaryPostgresTest`, `CaseFieldsAppPostgresTest`, `UploadCaseLockPostgresTest`, `CreatePackage*Test`, `WatchedFolder*Test`, `PackageLifecycle*Test`, `RetentionTimersTest`, `ExportRetentionTest`, `StagedPipelinePostgresTest` | 74 of 74 |

**Not covered yet:** the API and polling refusal of an all-copies batch goes through `JdbcIntakeRefusals` once those intakes are wired (next item); the watched folder is the only intake that joins today.

## API, polling and scanner intakes join the open case (session 2026-11-28, day, part 2)
These three intakes share one create step and one "all documents received" step (`ExternalIntakeService`), so they are wired together.

- **At create**, a new source package or revision whose case fields lead to the contract's open case (by record, or by the keyed contract fingerprint):
  - every declared SHA-256 is of a file the case received before: **refused as "already received" (LV-INT-017)** on the existing path (`IntakeValidationException` DUPLICATE_INTAKE, recorded by the API's refusal handler). Nothing is made. A polled source is told "received" so it stops listing the package, and the duplicate is counted once (`PollingIntakeService`).
  - otherwise the documents are received into a **holding case** (new table `case_batch_holds`, migration 093, commented), hidden from the dashboard and never processed. This way an attempt that expires only cancels the holding case, never the contract's case.
- **When the last document has arrived** (`HeldBatchJoiner`): the held files join the contract's case through the same `CaseBatchIntake.join` as the watched folder. Copies are skipped, new documents and versions are processed (the API's `externalSourceDocumentId` is passed for version recognition), and the holding case is cancelled and its stored files erased.
  - contract's case busy: the documents wait; the expiry scheduler's maintenance pass (`ExternalIntakeMaintenanceService.joinWaiting`) joins them once the case is free;
  - all files received before (SHA-256s not declared): counted as a duplicate (LV-INT-017) and an `INTAKE_DUPLICATE` audit line;
  - contract's case rejected or cancelled meanwhile: the holding case becomes the contract's new case (rule 6) and is submitted as before.
- Earlier API cases: the API's document ids of a case's first batch are filled into `documents.source_document_id_hash` (hash only) the first time an arrival is compared with them, so "the same document id with other bytes" is that document's next version (design 9.6). This is done at run time, not in migration 093, because 093 runs before the intake tables exist on a fresh install (the first try of that failed `CaseBatchesMigrationPostgresTest`; fixed).
- `CaseFieldErasure`: a holding case whose documents joined no longer keeps a case-field record alive.
- **Scanner:** a scan for a contract with an open case joins it by case fields like the API. The operator's "new document / replaces ..." pick at the scan (rule 3a) is not built yet.

**Proof:**

| Run | Result |
|---|---|
| `HeldBatchJoinerTest` (new: joined, only the new file stored, holding case cancelled and its files erased, source id kept; busy: waits untouched; all copies: refused, nothing recorded; contract's case rejected: becomes the new case; not held: left to the intake) | 5 of 5 |
| `ExternalIntakeServiceTest` (new test: all declared files received before: LV-INT-017, nothing made; something new: held for the contract's case and hidden) | 21 of 21 |
| `ExternalIntakeMaintenanceServiceTest` | 2 of 2 |
| Postgres: `JdbcCaseBatchStorePostgresTest` (new: a holding case is never the open case, waits only once all its documents arrived, done after joining, never across entities), `CaseBatchesMigrationPostgresTest`, `DeliveryLeftoverPostgresTest`, `UnrecordedFileSweepPostgresTest`, erasure tests, every `*MigrationPostgresTest` | 35 of 35 |
| API module: `FreshDatabaseStartPostgresTest` (Spring context with the new beans), `DataDictionaryPostgresTest` (after regenerating: 119 tables), every `*Polling*`, `*ExternalIntake*`, `*PushIntake*`, `*Scanner*` test, `WatchedFolder*Test`, `CaseBatchIntakeTest` | 52 run, 1 error: `CaseFieldsAppPostgresTest.aListOpensNoSensitiveValue...` hit `NoSuchFileException` on a storage health-probe temp file while walking the storage folder (a race in the test, not in this change); re-run alone: 9 of 9 |

**Found on the way:** VS Code's Java extension is running on this checkout and writes its own class files into `target\`; Maven then ran tests from those ("Unresolved compilation problems"). Deleting the stale classes and recompiling fixed it. This is the 0120 problem from the other side.

## Per-batch "Process again", split destinations and `versions.json` (same session)
- **"Process again"** (`ReprocessPackageService.withBatches`): on a case of several batches only the current batch's documents are reset and processed again. A document of an earlier batch (its files may be deleted already) is never reset and its delivered output never removed. A case of one batch: as before.
- **Split destinations** (`DerivedRoutingService.withBatches`): a case of several batches routes its current batch only. Before, every earlier document whose redacted copy was already deleted would have raised a "master unavailable" attention item at each new batch.
- **`versions.json`** (`LocalFolderDeliveryAdapter`): the cycle folder of a later batch holds, per delivered document, its lineage, version number and the document it follows. Ids only, never a name. A case of one batch: the folder is exactly as before. A repeat of the same delivery is still recognised as already published (the file is compared too). The versions come from `CaseBatchScope.currentBatchVersions` through a new `DeliveryContext.versions` field (the old constructor stays).
- **Not done here:** the version fields in an HTTP destination's profile (profile data, task 0087's engine). The context now carries them; mapping them is a profile change for a destination that wants them.

| Run | Result |
|---|---|
| `ReprocessPackageServiceTest` (new: several batches, only the current batch reset) | 2 of 2 |
| `DerivedRoutingFailureRecordingTest` (new: only the current batch routed, no attention item for an earlier document) | 10 of 10 |
| `LocalFolderDeliveryAdapterTest` (new: `versions.json` for a later batch, none for one batch, repeat recognised) | 2 of 2 |
| `LocalFolderDeliveryRepeatTest`, `ExportJobServiceTest`, `ExportJobSettingsTest`, `PackageDocumentExportServiceTest`, `PackageDocumentExportSensitivityTest`, `ExportAuditNoFileNameTest`, `DeliveryLeftoverDrillPostgresTest` | 13 (1 skipped, as before), 24, 2, 3, 2, 2, 1: all pass |
| Postgres: `JdbcCaseBatchStorePostgresTest`, `DeliveryLeftoverPostgresTest` | 6, 6 |
| `FreshDatabaseStartPostgresTest` (wiring) | 6 of 6 |

## Left (updated)
1. Watched folder: the manifest's per-file `documentId` / `replaces`. Scanner: the operator's "new document / replaces ..." pick.
2. Version fields in a destination profile (profile data).
3. Case history, "New version" badge, Reports (batches, versions, skipped files), user guide, the intake-paths test, the owner's four examples end to end, the no-redacted-value check.
4. Page-decision reuse.

## Folder manifest: `documentId` and `replaces` per file (same session)
- A manifest `files` entry may be `{"name", "documentId", "replaces"}` (design 3.2); plain names work as before; an entry without `name` is a malformed trigger (LV code of MALFORMED_TRIGGER, as for any bad trigger).
- `replaces` now also matches the sender's own earlier `documentId` and an earlier file name of the case (compared as hashes, as the intake hashes them), not only LexaVault's document ids. Naming nothing of the case: not trusted, as before.
- A first drop's `documentId`s are kept as hashes (`CaseBatchStore.rememberSourceDocumentId`), so the next drop can name them.

| Run | Result |
|---|---|
| `DocumentVersionRecognitionTest` (new: replaces by the sender's id and by an earlier file name; unknown: new document) | 12 of 12 |
| `LocalWatchedFolderSourceAdapterTest` (new: object entries read, plain names still work, nameless entry malformed) | 15 of 15 |
| `WatchedFolderBatchTest`, `WatchedFolderAllOrNothingTest`, `WatchedFolderIntakeServiceRecoveryTest`, `WatchedFolderSchedulerFailureTest`, `CaseBatchIntakeTest`, `CaseBatchServiceTest` | 6, 7, 19, 4, 8, 3: all pass |
| Postgres `JdbcCaseBatchStorePostgresTest` (new: the sender's id kept as a hash once, never on another entity's document) | 7 of 7 |

## Case history, user guide, intake-paths test, and two flush bugs (same session)
- **History endpoint** `GET /api/v1/packages/{id}/batches` (`CaseBatchHistoryController`): every batch with its date, source, state, "files of earlier batches deleted", and per file the outcome, version and the version it follows. Ids and outcomes only; only for whoever may open the case (same check as the case).
- **Case panel** (Case File design, `CaseDrawer`): a "History" section from the second batch on, each batch in plain words ("Batch 2 · from the API · 1 new version (v2), 1 exact copy not processed"), and a **New version** mark when the latest batch brought one (`batchRules.ts`, tested in `test:vocabulary`).
- **User guide:** business guide section 10 "More documents for the same contract"; training change log entry.
- **Intake-paths test** (`test-tools/intake-paths`): new "One case per contract" checks: a later folder drop joins as batch 2 (copy skipped, new file processed); a drop of copies only is DUPLICATE with LV-INT-017 and no case; an API revision joins the same case (3 batches). The harness also failed to start on the integration branch: the text-model digest check (LV-AI-008) asked its stand-in AI for a digest it didn't give; the stand-in now states the default one. `INTAKE_PATHS_KEEP_DB=1` keeps its throwaway database for a diagnosis.
- **Found by the intake-paths test, fixed:** within one request (API) the holding case and the uploaded documents were still held back by JPA when the batch tables' plain SQL referred to them. The hold was silently not written (the revision became a case of its own), then the version could not be set (LV-SYS-003). New port `PendingWrites` (JPA flush inside a running transaction) before those statements; `hold` now fails closed when nothing is written. Log line `EXTERNAL_INTAKE_CONTRACT_CASE channel=... openCase=<id or none>` (no values).

| Run | Result |
|---|---|
| `node test-tools/intake-paths/intake-paths.mjs` | **ALL PASS**, 116 PASS lines (the three new checks among them; the no-redacted-value check passes) |
| `CaseBatchHistoryControllerTest` (new) | 2 of 2 |
| Postgres `JdbcCaseBatchStorePostgresTest` (new: history; changed: a hold across entities is refused, not skipped) | 8 of 8 |
| `HeldBatchJoinerTest`, `ExternalIntakeServiceTest`, `CaseBatchIntakeTest`, `WatchedFolderBatchTest`, `FreshDatabaseStartPostgresTest` | 5, 21, 8, 6, 6 |
| Frontend `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`) | auth 10, vocabulary 259 (new `batchRules.test.ts`), ui-framework 19, oidc-signin 237, tablet 110, a11y 386: all pass |

## Left
1. Scanner: the operator's "new document / replaces ..." pick at the scan.
2. Version fields in a destination profile (profile data).
3. "New version" on the dashboard rows and the Reports counts (batches, versions, skipped files); "Link as new version" for a possible version in Review.
4. Page-decision reuse.
5. A PR: after 1-3, or earlier if the owner wants what is built so far to be testable (the branch behaves as designed for every intake today).

## Wave 1 cut (2026-11-28, design chat 13:05 / 14:21)
- Merged the newest `origin/next` (`69ab4a8`: 0114, 0120) into `feature/0104-case-versions`: no conflicts.
- **Migration renumbered: 093 became 094** (0108 keeps 093, `093-user-case-view`; 094 is free on `next` and on every remote branch). File `094-case-batches-versions.xml`, change sets `094-01` to `094-07`, changelog master updated. Its place in the master is unchanged, so nothing runs in another order. Nothing outside throwaway databases ever ran the 093 names.
- Data dictionary regenerated with `scripts\Update-LexaVault-DataDictionary.ps1` (its own throwaway container, removed by the script): every table and column has a comment; the only change is "migration 094" in one remark.
- STOP-rule check: nothing shown today goes away, and each 0104 screen item (case panel History, New version mark) is complete. Nothing is half-shown, so nothing was switched off.
- `next` moved during the cut (0108, 0121, 0122 went in), so the newest `origin/next` was merged once more. Three conflicts, both sides kept: changelog master (0108's 093 and 092, then 0104's 094), `types/index.ts` (both new interfaces), `DATA-DICTIONARY.md` (`next`'s copy, then regenerated: 121 tables, every one commented). Proof again on that result: infrastructure `-am` 235 (2 skipped), the API set below plus `*CaseView*`, `*CasePage*` 88, `npm run build`, `npm run test:vocabulary` 259: 0 failed.
- Then merged into `next` with `--no-ff` and pushed. The "Left" list above is now task 0124 (wave 2).

| Run | Result |
|---|---|
| `mvn -Pdev-build clean package -DskipTests` (jar for the dictionary) | BUILD SUCCESS |
| `scripts\Update-LexaVault-DataDictionary.ps1` | 119 tables, every one commented |
| `mvn -o -Pdev-build -pl securedoc-infrastructure -am test` on a throwaway PostgreSQL (`qc-0104-pg`, port 55404, removed afterwards), every `*PostgresTest` among them | domain 112, application 439, infrastructure 231 (2 skipped): 0 failed |
| `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=*Batch*,*Version*,*Intake*,*WatchedFolder*,*Polling*,*CaseHistory*,FreshDatabaseStartPostgresTest` | 86 in the API module, 0 failed |
| `npm run build` (frontend) | built |

**Moved to 0124 (wave 2):** the scanner operator's "new document / replaces ..." pick; version fields in a destination profile; the "New version" mark on dashboard rows and the Reports counts (batches, versions, skipped files); "Link as new version" in Review; page-decision reuse for unchanged pages.

No other product's name or behaviour in code.

## 0124 (session 2026-11-28 evening, branch `feature/0124-case-versions-rest`, round 3)
From `next` `ce869ee`; latest `origin/next` merged in (round 3). Outcome: **DONE** (parts 2, 3, 4; part 1 moved to a later task, part 5 dropped, owner 2026-11-29), into `next` for round 3.

| Part | State |
|---|---|
| 1. Version fields in a destination profile | **Moved to a later task** (owner 2026-11-29: a destination keeps its own versions; Vero does). It needs a platform-core change and a dependency upgrade. The local folder's `versions.json` stays. |
| 2. "New version" on dashboard rows, Reports counts | **Done.** `PackageSummaryResponse.newVersion` (the case's latest batch brought a NEW_VERSION, the same rule as the case panel), tag "New version" after the name. Reports > Daily: later batches, new versions, copies skipped (Received tile and CSV), with the report's filters. |
| 3. "Link as new version" | **Done.** The case panel's History names the document a possible version may follow and offers the link with a confirm (MANUAL_REVIEW shows it; the endpoint needs FINDING_DECISION). `POST /api/v1/packages/{id}/documents/{doc}/link-as-version`: the document becomes the next version (rule `PERSON`), once only, only the case's own documents, never when other documents already follow it, not on a rejected or cancelled case. Audit `DOCUMENT_LINKED_AS_VERSION` (ids only). |
| 4. Scanner | **Done as the owner decided (2026-11-29): no operator pick, no schema change.** Every scan joins the contract's open case as its next batch (built in 0104 through the holding case) and is processed in full; a person can link a possible version afterwards (part 3). New intake-paths check: a second scan for the same contract joins the first scan's case as batch 2. |
| 5. Page-decision reuse | **Dropped** (owner 2026-11-29): every page of every version is reviewed. CASE_VERSIONS.md says so. |

Decisions taken: the link is in the case panel's History (Review is a findings queue, and a possible version never holds a case in Review, so it would rarely be seen there). Linking after delivery changes the case's records only; what was delivered stays as delivered. A refusal uses LV-REV-001 ("decided meanwhile") or LV-REV-002 (closed case); no new code.

| Run | Result |
|---|---|
| `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=JdbcCaseBatchStorePostgresTest,JdbcDailyReportPostgresTest,ReportTabsControllerTest,PackageController*Test,DocumentVersionRecognitionTest,AuthorizationEndpointContractTest,AuditController*Test,CaseBatchHistory*Test` (throwaway `qc-0124-pg`) | batch store 9, daily report 3, controller and contract tests: all pass |
| `-Dtest=CaseVersionLinksTest` (application) | 3 of 3 |
| `node --test` `dailyRules.test.ts`, `batchRules.test.ts`; `npm run build` | 8 of 8, 4 of 4; built |
| `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`) | all suites pass except 1 of 416 a11y tests: `cases0108.spec.ts:48` (sort kept on the server, light theme; the last saved view was the one before). Not 0124 (no sort change); the spec alone `--repeat-each=3`: 18 of 18. A timing fault of 0108's test, told in QUEUE-C. |
| Round 3, after merging `origin/next` `2a8b537` (with 0115; conflicts in DailyReport, DailyReportService, types kept both sides): `mvn -o -Pdev-build test -Dtest=<18 classes>` (batch store, daily report, undelivered exports, report tabs, package controller, version recognition, endpoint contract, audit, history, version links, appendix list, data dictionary, lifecycle, held-batch joiner, continuity), throwaway `qc-r3-pg` | 98 tests, 0 failed |
| `npm run build`, `test:auth` 10, `test:vocabulary` 269, `test:ui-framework` 8 | all pass |
| `node test-tools/intake-paths/intake-paths.mjs` (jars from `mvn -o -Pdev-build package -DskipTests`, no install) | **ALL PASS**, with the new check "a second scan for the contract joins its case as the next batch" (2 batches, 2 documents) and the 0107 check (held 12, kept 12) |

No other product's name or behaviour in code.