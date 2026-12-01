# Map: Pipeline and jobs
_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

Paths are relative to `/tmp/sdp`. Short prefixes used below:
`APP` = `backend/securedoc-application/src/main/java/com/securedoc/platform/application`,
`INF` = `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure`,
`API` = `backend/securedoc-api/src/main/java/com/securedoc/platform/api`,
`DOM` = `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain`,
`CL` = `backend/securedoc-infrastructure/src/main/resources/db/changelog`,
`CFG` = `API/config/ApplicationServiceConfig.java`.

## What this area does (plain English, 5-15 lines)

- A case (package) is not worked on in one go. It is cut into small **jobs** kept in one database table, `pipeline_jobs`.
- Each document gets a **TEXT** job (read the text, OCR if needed), then a **FIND** job (find sensitive data), sometimes
  **VISION** jobs (one per page the vision model must read), then a **REDACT** job (black out and check).
- When every document of a case is redacted, the case gets one **EXPORT** job (send the case to its master
  destination). Split documents get **SPLIT_EXPORT** jobs (one per split delivery).
- Workers on each server take ("claim") the next job, work on it, and save the result. A claim has a number (the
  claim token): only the worker holding the current number may save. A server that dies loses its claims after 2
  minutes and the job goes back in the queue; after 3 lost claims the case stops (LV-PRC-008).
- After each job, the case's **gate** looks at all its documents and decides: wait, fail the case, send it to Review
  (one review stop per case), hold it for final approval, hold it for the contract-number check, or queue its export.
- Urgent cases go first, but Normal and Low are never starved; entities take turns, and cases take turns inside an
  entity (not for exports). Bulk sources only run in their night window.
- If the AI servers are down, AI jobs wait without using a try and resume by themselves (task 0116).
- If an export destination is down it is paused and probed; a single failing case gets a long retry schedule; a
  destination refusing a file waits for a person; sign-in problems go to IT.
- Old leftovers: a "legacy worker" module that is never run, an empty "agent" module, a generic workflow state
  machine nobody uses, and an outbox table that is written to and never read.

## Main flows (numbered steps per flow: what calls what, in order, file:line)

### Flow A: a submitted case starts
1. Something dispatches the case: manual submit `API/controller/PackageController.java:177`, external intake
   `APP/intake/external/ExternalIntakeService.java:596`, watched folder `APP/intake/watched/WatchedFolderIntakeService.java:608`,
   held batch `APP/intake/batch/HeldBatchJoiner.java:141`, recovery scan `API/processing/PackageProcessingRecoveryScheduler.java:111`.
2. `InProcessPackageProcessingDispatcher.dispatch` `API/processing/InProcessPackageProcessingDispatcher.java:96`: inside a
   transaction it waits until commit (`:99-118`), then `schedule` (`:123`).
3. `schedule` skips when no work may be taken or processing storage is not ready (`:124`, predicate built at `CFG:1598`),
   takes the case lease `DatabasePackageProcessingDispatchLease.tryClaim` `API/processing/DatabasePackageProcessingDispatchLease.java:53`
   (SQL `INF/processing/JdbcPackageProcessingLeaseAdapter.java:53-82`), and runs on the `reviewResumeTaskExecutor`
   (`CFG:1570-1582`, 2-4 threads, queue 100).
4. The task re-checks the lease (`InProcessPackageProcessingDispatcher.java:149`), then calls
   `TriggerPackageProcessingUseCase.execute` = `StagedProcessingService.execute` `APP/processing/service/StagedProcessingService.java:238` → `plan` `:246`.
5. `plan`, status SUBMITTED (`:253`): in one new transaction `start` `:281`:
   `PackageProcessingService.execute` `APP/processing/service/PackageProcessingService.java:69` (SUBMITTED→PROCESSING, event
   `PackageProcessingStarted`, audit), then removes old stage jobs of this run `:287`, then `queueText` per UPLOADED document `:288-290`.
6. `queueText` `:318`: asks the page count (`CFG:1405-1423`); a document over the entity's batch size gets one TEXT job per
   page batch (`PageBatchPlan.text` `APP/pipeline/PageBatchPlan.java:21`), otherwise one TEXT job. Insert:
   `JdbcPipelineJobRepository.enqueue` `INF/pipeline/JdbcPipelineJobRepository.java:302` (priority copied from `case_priorities`, `:54`; `ON CONFLICT DO NOTHING` `:56`).
7. The lease is released after the task (`InProcessPackageProcessingDispatcher.java:179`). Failures are counted; after 3
   (at once for a licence refusal) `PackageProcessingRecoveryService.stopAfterDispatchFailure`
   `APP/processing/service/PackageProcessingRecoveryService.java:143` stops the case (FAILED, incident, audit).

### Flow B: a stage worker runs one job
1. `StageJobWorkers.start` `API/processing/StageJobWorkers.java:68` starts TEXT, FIND, VISION, REDACT worker pools (`:82-85`), a claim sweep every poll (`:87`) and a missed-gate sweep every 10 polls (`:88-89`).
2. Each worker turn `StageJobWorkers.turn` `:113`: no work while the WorkGate is shut (`:114`); claims via
   `StagedProcessingService.claimNext` `APP/.../StagedProcessingService.java:474/461` (refused for AI stages during an AI outage `:476`).
3. Claim SQL: `JdbcPipelineJobRepository.claimNext` `INF/pipeline/JdbcPipelineJobRepository.java:396` → `claimInTurn` `:422`
   → `claimOnce` `:449`: candidate query `CANDIDATE_SQL` `:115-132` (due, Bulk window, destination open, under its
   limit, fair order), then `FIRST_WITHOUT_DESTINATION_SQL` `:155-165` (`FOR UPDATE SKIP LOCKED`), then `TAKE_SQL` `:180-189`
   (status RUNNING, `claim_token + 1`, `claim_until = now + lease`).
4. `runWithRenewal` `API/processing/StageJobWorkers.java:143` renews the claim every third of the lease (`RENEW_SQL` `INF/pipeline/JdbcPipelineJobRepository.java:205`).
5. `StagedProcessingService.run` `APP/.../StagedProcessingService.java:496`:
   - FIND page batch: `prepareFind` outside a transaction `:520` (detection map).
   - VISION: `readVisionPage` outside a transaction `:540` (detection map). An outage-kind failure that the AI check confirms → `waitForAiServers` `:479`, `:1017`.
   - One new transaction with `StagedStepScope.tracking` `:481-484` → `runStep` `:562`.
6. `runStep` `:562`: refuses if the claim is not current `:563`; a case not open → job STOPPED `CASE_NOT_OPEN` `:565-568`;
   then by stage: `text` `:610`, `find` `:700`, `vision` `:716`, `redact` `:736`. Failures: `recordStepFailure` `:771`
   (incident + document FAILED); AI outage → `WaitForAiServers` `:596`, `:601`. Last write: fenced `finishOrThrow` `:788` (`FINISH_SQL` `INF/...:218-234`).
7. Calls into other areas (see detection map / extraction / redaction maps):
   - TEXT → `StartDocumentProcessingUseCase` (`DocumentProcessingService.execute` `APP/processing/service/DocumentProcessingService.java:69`, takes the `doc-processing:<id>` lock) then
     `ExtractDocumentTextUseCase.execute` / `extractBatch` / `completeFromBatches` (`StagedProcessingService.java:670`, `:732-733`), then `queueFind` `:330`.
   - FIND → `DetectSensitiveDataUseCase.pagesForVision` `:334`, `execute` `:704`, `detectBatch` `:706`, `completeFromBatches` `:731`.
   - VISION → `DetectSensitiveDataUseCase.readVisionPage` `:547`, `saveVisionPage` `:719`.
   - REDACT → `RedactDocumentUseCase.checkBeforeReview` `:740` (task 0119) or `execute` `:745`.
8. On a lost claim the files the step stored are deleted (`deleteStored` `:796`), nothing counts (`ClaimLost` `:1038`).
9. After a saved step: `gateSafely` → `gate` `:808`, `:822` (Flow C).

### Flow C: the case gate (Review / approval / export)
1. `gate` `APP/.../StagedProcessingService.java:862`: new transaction, `lockCaseGate` (`pg_advisory_xact_lock` `INF/pipeline/JdbcPipelineJobRepository.java:546-551`), `decide` `StagedProcessingService.java:884`.
2. `decide` reads jobs first, then case, then documents (task 0119 ordering, `:845-852`).
3. Any document UPLOADED/EXTRACTING/DETECTING → nothing yet (`:854-858`).
4. Findings for a person, case PROCESSING, nothing failed → `checkEveryDocumentBeforeReview` `:909`: every REDACTING document gets
   its REDACT run in this cycle before Review (task 0119, "one review stop per case"); returns while one is open.
5. Failed document or findings for a person → `TriggerPackageProcessingService.completeStagedPackageIfReady`
   `APP/processing/service/TriggerPackageProcessingService.java:175` (failed → `failPackage` `:284`; findings → PENDING_REVIEW `:203-213`).
6. REDACTING documents: queue REDACT (`:882-883`), or re-run one held for a person (task 0112, `:884-886`), or nothing
   planned → `stopNothingPlanned` → `PackageProcessingRecoveryService.stopNothingPlanned` (case FAILED, LV-PRC-011) `StagedProcessingService.java:973`.
7. All redacted → `completeStagedPackageIfReady` `:896` → all PROCESSED → **contract-number / case-field gate** `caseFieldGate.mayGoOn`
   `TriggerPackageProcessingService.java:230` (task 0107; real implementation `CaseFieldCheckService`, wired `CFG:1326-1339`) →
   final approval if the entity asks (`:244-254`) → `ExportJobScheduler.queueCaseExport` `:260`.
8. Missed gates (server died after a save): `StagedProcessingService.runMissedGates` `:1012` with `WAITING_FOR_GATE_SQL` `INF/pipeline/JdbcPipelineJobRepository.java:553-568`.

### Flow D: continuation after Review / final approval
1. Review decisions dispatch again: `APP/review/service/FocusedReviewService.java:307`, `APP/casefields/check/CaseFieldCheckDecisions.java:290`
   (moves the case back to PROCESSING first `:284`), final approval `APP/lifecycle/service/FinalDeliveryApprovalService.java:53`, manual fallback `APP/manual/service/ManualFallbackService.java:285`.
2. `plan` status PENDING_REVIEW/IN_REVIEW → `continueAfterReview` `StagedProcessingService.java:373`: refuses while a finding still waits (LV-REV-003, `:378-386`); queues REDACT with `again=true` (`:388-391`, `queue` `:398`).
3. `plan` status PROCESSING → (rewinds a case left half-done by an old inline run if it has no stage jobs `:263`,
   `TriggerPackageProcessingService.rewindInterruptedDocuments` `:111`) → `queueMissingJobs` `:293` → `gate` `:267`.
4. Other statuses → LV-PRC-009 (`:275-276`).
5. Fresh cycles: reprocess `APP/lifecycle/service/ReprocessPackageService.java:121`, technical retry `APP/technical/service/RetryTechnicalFailureService.java:167` (`TriggerPackageProcessingCommand.freshCycle`, resets the lease attempt budget).

### Flow E: an export job
1. Queued: `ExportJobQueue.queueCaseExport` `APP/pipeline/ExportJobQueue.java:49` (master destination: connection id, or the local folder's derived id `:87-96`, `DOM/pipeline/ExportDestinations.java:19`); split: `queueSplitExport` `ExportJobQueue.java:56`, called by `APP/routing/service/DerivedRoutingService.java:164`.
2. `ExportJobWorkers.turn` `API/processing/ExportJobWorkers.java:94` → `ExportJobService.claimNext` `APP/pipeline/ExportJobService.java:156/165` (per-destination worker limit, destination lock `DESTINATION_LOCK_SQL` `INF/...:172-174`, `FIRST_AT_DESTINATION_SQL` `:140-153`).
3. `ExportJobService.run` `:176`: discard if the claim is stale `:178`; rebuild once before the 3rd retry (`rebuildDue` `:655`, `rebuild` `:661`); `attempt` `:638` inside `ExportJobAttempt.run` (one try per adapter call, `APP/pipeline/ExportJobAttempt.java:19`).
4. EXPORT → `exportCase` `:667`: already exported run → complete without resending (`:671-679`); case not waiting → STOPPED LV-CFG-011 (`:683-685`);
   else `ExportPackageDocumentsUseCase.execute` `:686` (export area) then `MasterExportCompletion.complete`
   `APP/pipeline/MasterExportCompletion.java:40` (derived routing, then case COMPLETED, audit `PACKAGE_PROCESSING_COMPLETED`).
5. SPLIT_EXPORT → `exportSplit` `:702` → `DerivedDeliveryService.autoSend` (routing area).
6. Failure → `classify` `:727` (by LV code) → `apply` `:748` (Flow F).
7. Maintenance every poll `ExportJobWorkers.maintenance` `:143`: release expired claims `ExportJobService.releaseExpiredClaims` `:194`, probe paused destinations `:212`, re-check the network alert `:232`, give back 429 workers `:256`.

### Flow F: retries and waiting states of an export job (`ExportJobService.apply` `:770-846`)
- **DONE**: success, or LV-DLV-009 already received (`:760-765`).
- **STOPPED**: case gone (LV-INT-025) or no longer waiting (LV-CFG-011) (`:766`, `:669`, `:684`).
- **429**: WAITING_RETRY for Retry-After (60 s default), no attempt used, one worker less on that destination (`:767-775`, `slowDown` `:979`).
- **LV-DLV-001/002** (connect/timeout/5xx): destination check at once (`evidence` `:856`): passes → the case's own schedule
  (5 m, 15 m, 1 h, 4 h, 12 h then NEEDS_IT, `scheduled` `:827`); fails → destination PAUSED and the job WAITING_RETRY
  `DESTINATION_PAUSED` with no attempt used; every destination failing → network alert, `DESTINATIONS_UNREACHABLE`.
- **LV-DLV-007/008**: case schedule (`:792-796`).
- **LV-DLV-003/004**: WAITING_FOR_YOU, no retry (`:797`).
- **LV-DLV-005**: destination NEEDS_IT + job NEEDS_IT (`:798-801`).
- **Anything else**: NEEDS_IT (`:802`).
- A **resend** that fails → NEEDS_IT with LV-DLV-015, the real code kept as detail (`:805-812`).
- **Backup rule**: 3 different failing cases in 10 minutes pause the destination though its check passes (`answeringButFailing` `:955`).
- NEEDS_IT jobs of one destination and code are one group: one incident, one notification (`toItQueue` `:1028`).
- Resume: `resume` `:999` → `makeDueNow` (`MAKE_DUE_SQL` `INF/...:269-274`) and clears the network alert `:1013`.

### Flow G: restart / lost server
1. Stage claims that ran out: `StageJobWorkers.sweep` `API/processing/StageJobWorkers.java:163` → `StagedProcessingService.releaseExpiredClaims` `StagedProcessingService.java:986` → `RELEASE_EXPIRED_OF_STAGES_SQL` `INF/...:528-534` (READY again, `attempts+1`, `claim_expiries+1`; at max → NEEDS_IT LV-PRC-008) → `PackageProcessingRecoveryService.exhaustStagedCase` `APP/processing/service/PackageProcessingRecoveryService.java:65` (case FAILED).
2. Export claims: `ExportJobService.releaseExpiredClaims` `APP/pipeline/ExportJobService.java:189`.
3. Case leases: `PackageProcessingRecoveryScheduler.recoverOrphanedWork` every 5 s `API/processing/PackageProcessingRecoveryScheduler.java:73`: SUBMITTED cases without a live lease `:91`; PROCESSING cases without a lease `:123`; expired leases `:154` (budget 3, exhaustion fenced `:173`). Cases with stage jobs or an open EXPORT job are excluded (`WAITING_FOR_EXPORT_JOB_EXCLUSION` `INF/processing/JdbcPackageProcessingLeaseAdapter.java:112-124`).
4. Task 0125 (storage area, touches us): after a hard stop the old server's storage row still counts up to 30 s; local-folder storage then refuses stores with `STORAGE_NODES_SETTLING` = LV-SYS-016 (`INF/storage/LocalFileStorageAdapter.java:185-198`). Dispatch waits for storage readiness (`CFG:1598`), but stage workers do not (see Suspect S2).

## Features and rules (one entry each)

- **Staged pipeline only** — the inline pipeline and inline export are gone; any other value of the switches stops start-up. `APP/pipeline/PipelineMode.java:13-22`, `APP/pipeline/ExportMode.java:13-22`, parsed `CFG:1353-1354`, `CFG:1474`. Task 0121. IN USE. Test: no unit test of the parsers found (search `PipelineMode.parse` in tests: none).
- **One job per stage, case run, document, page range, destination and item** — queuing twice adds nothing. Unique index `CL/080-vision-routing.xml:55-62` (first `CL/043-pipeline-jobs.xml:91-94`, `CL/049-pipeline-stage-jobs.xml:33-40`); `ON CONFLICT DO NOTHING` `INF/pipeline/JdbcPipelineJobRepository.java:56`. Tasks 0027/0048/0064. IN USE. Test: JdbcPipelineJobRepositoryPostgresTest.queuingTheSameCaseRunTwiceAddsNothing; ExportJobServiceTest.queuingTheSameCaseRunTwiceAddsNothing.
- **Fenced save (claim token)** — every claim raises `claim_token`; a result is saved only with the current token and a live claim; else the step's transaction rolls back and its stored files are deleted. `INF/pipeline/JdbcPipelineJobRepository.java:184`, `:218-234`; `APP/.../StagedProcessingService.java:828-834`, `:520-524`; `APP/pipeline/StagedStepScope.java:20-57`; files recorded by `INF/storage/LocalFileStorageAdapter.java:119`. Task 0048 (#342). IN USE. Test: StagedPipelinePostgresTest.aLateSaveFromAWorkerThatLostItsClaimIsRefusedAndNothingOfTheStepCounts; ExportJobServiceTest.aWorkerWhoseClaimRanOutCanNotSaveItsResult.
- **Claim lease and renewal** — stage claim 120 s (`securedoc.processing.stage-jobs.claim-lease-ms`, `CFG:1350`), export claim 120 s (`CFG:1462`); renewed every third (`API/processing/StageJobWorkers.java:144`, `API/processing/ExportJobWorkers.java:125`). Task 0048/0027. IN USE. Test: ExportJobServiceTest.aRenewedClaimDoesNotRunOut.
- **Lost claims → back to queue, LV-PRC-008 after 3** — `INF/pipeline/JdbcPipelineJobRepository.java:236-253`; stage follow-up `APP/.../StagedProcessingService.java:986-1006`; export follow-up `APP/pipeline/ExportJobService.java:189-204`. Owner rule "our defect → Stopped". IN USE. Test: StagedPipelinePostgresTest.claimsThatRunOutRequeueTheJobAndAfterThreeTheCaseStopsWithPrc008; ExportJobServiceTest.aJobWhoseClaimRunsOutOnItsLastAttemptGoesToItWithPrc008.
- **READY is always due** — the database clock can step back; only WAITING_RETRY waits for `next_attempt_at`. `INF/pipeline/JdbcPipelineJobRepository.java:59-65`. Task 0038. IN USE. Test: JdbcClaimLockAndQueueOrderPostgresTest.aReadyJobIsTakenEvenWhenTheDatabaseClockIsBehindItsTime.
- **Queue order by `queue_seq`, never by clock** — `CL/045-pipeline-job-queue-seq.xml:13-33`; order clauses `INF/...:97-107`. Task 0036. IN USE. Test: JdbcClaimLockAndQueueOrderPostgresTest.pickUpFollowsTheQueueNumberEvenWhenCreatedAtIsOutOfOrder.
- **Priorities URGENT/NORMAL/LOW/BULK** — `DOM/pipeline/PipelinePriority.java:4-15`; job priority copied from `case_priorities` at insert `INF/...:54`; a change moves waiting jobs at once `INF/pipeline/JdbcCasePriorityRepository.java:52-69`. Task 0073. IN USE. Test: JdbcCasePriorityPostgresTest (aCasesJobsHaveItsPriority..., aRunningJobFinishesAndItsNextJobsHaveTheNewPriority, aJobQueuedWhileThePriorityChangesIsNotLeftBehind, aChangeDoesNotWaitForAJobBeingSaved).
- **No starvation (1 in 5)** — after 4 Urgent a Normal turn, after 4 Normal a Low turn; per server, per stage set. `INF/pipeline/PriorityTurns.java:11-42`, used `INF/pipeline/JdbcPipelineJobRepository.java:407-419`. Task 0073. IN USE. Test: JdbcCasePriorityPostgresTest.oneInFiveGoesToNormalWhileUrgentWaitsAndToLowWhileNormalWaits.
- **Entities take turns; cases take turns inside an entity** — `FAIR_ORDER` `INF/pipeline/JdbcPipelineJobRepository.java:87-102`, served-last maps `:281-283`, `:424-438`; off for export stages (`caseTurns` false when the stage set contains EXPORT, `:432`). Tasks 0049, 0121 (owner 2026-11-28). IN USE. Test: JdbcCasePriorityPostgresTest.entitiesTakeTurnsWithinAPriority, casesTakeTurnsInsideAnEntityAndUrgentAndOtherEntitiesStillComeFirst, theClaimWithCaseTurnsStaysQuickOnATenThousandJobQueue.
- **Bulk sources only in their window** — `DOM/pipeline/BulkWindow.java:14-53` (default weeknights 19:00-06:00 + weekends `:16`); claim filter `BULK_ALLOWED` `INF/pipeline/JdbcPipelineJobRepository.java:72-75`; at most half a stage's workers `API/processing/ProcessingCapacity.java:198-217`; unmark sets BULK→LOW `INF/pipeline/JdbcBulkSourceRepository.java:61-71`. Tasks 0079, 0122. IN USE. Test: BulkWindowTest; BulkNightPostgresTest; JdbcQueueWorkPostgresTest.aBulkJobIsHeldUntilItsWindowOpens.
- **Page batches** — a document over its batch size gets TEXT and FIND batch jobs; Find batches overlap only when one AI request may cover several pages; the last batch gathers under the gate lock; results are checksummed files that refuse a missing/changed batch. `APP/pipeline/PageBatchPlan.java:21-38`, `APP/.../StagedProcessingService.java:150-165`, `:668-705`, `APP/pipeline/PageBatchFiles.java:63-125`. Tasks 0049, 0052. IN USE. Test: StagedPipelinePostgresTest.aLargeDocumentIsSplitIntoBatches..., twoLastBatchesFinishingAtTheSameMomentGatherOnce, withOnePagePerAiRequestNoPageIsInTwoFindBatches; PageBatchesEqualWholeDocumentTest.
- **Vision jobs** — one per routed page, gathered with the FIND batches; page read outside the transaction. `APP/.../StagedProcessingService.java:334-345`, `:570-589`, `:707-710`, `:756-773`. Task 0064. IN USE. Test: StagedPipelinePostgresTest.routedPagesAreTheirOwnJobs..., aLostVisionClaimSavesNothingAndDeletesItsFile.
- **AI outage → wait and resume (kind A)** — an AI-type failure (AI_UNAVAILABLE/TIMEOUT/RATE_LIMITED, or vision LV-AI-001..003) asks the servers' own check; down → outage starts, the job goes WAITING_RETRY with `WAITING_FOR_AI_SERVER`, no try used, no FIND/VISION/REDACT job taken until a probe finds the servers back. `APP/processing/service/AiServerOutage.java:32-115`; `APP/.../StagedProcessingService.java:422-466`, `:504`, `:629`, `:638`, `:1088-1106`; probe per sweep `API/processing/StageJobWorkers.java:168`; wiring `CFG:1436-1452`; banner `API/controller/ProcessingPauseController.java:39-57`. Task 0116 (owner 2026-11-27). IN USE. Test: AiServerOutageTest (4); StagedPipelinePostgresTest.anAiServerOutageMakesTheWorkWaitAndItGoesOnByItselfWhenTheServerIsBack. **0139:** no AI set up is never an outage (`CFG:1438-1440`): those pages go to a person instead of waiting (detection map, 02 AI reader step 3); an AI answer of the wrong shape is not an outage either. The servers' check asks `GET /v1/models` of the text server(s) and, when a vision model is named, of the vision server (`CFG:1442-1448`). Test: AiNotConfiguredWiringTest.noAiSetUpIsNeverAnOutage (new, not yet committed).
- **Storage outage → wait and resume** — a staged step (TEXT, FIND, VISION, REDACT) that the storage refuses in a way that passes (`STORAGE_IO` retryable: folder missing or not writable; or `STORAGE_NODES_SETTLING`, LV-SYS-016, the 30 s after a restart) is never the document's: the outage starts, the step's work is not kept, the job goes WAITING_RETRY with `WAITING_FOR_STORAGE` and LV-SYS-002 (or LV-SYS-016), no try used, and no staged job of any stage is taken until a probe finds the storage usable (`StoragePort.ready`, the write's own checks, nothing written, `INF/storage/LocalFileStorageAdapter.java:172-184`). A refusal that can't pass (not retryable: a wrong setting) still fails as before. `APP/.../StagedProcessingService.java:433-456`, `:459-460`, `:529-532`, `:630-641`, `:1046-1075`; probe per sweep `API/processing/StageJobWorkers.java:170`; wiring `CFG` `withStorageOutage` (same probe interval as the AI outage); banner `API/controller/ProcessingPauseController.java:43-52` (reason STORAGE_UNAVAILABLE or STORAGE_NODES_SETTLING, cases waiting); the critical "Processing stopped, storage not usable" alert also while this server waits (`API/notifications/OperationalNotices.java:85`, `:112-116`). Per server, in memory, like the AI outage (S8). Task 0142 (owner Q6). IN USE. Test: StorageOutageTest (3); StagedPipelinePostgresTest.aStorageOutageMakesTheWorkWaitAndItGoesOnByItselfWhenTheStorageIsBack, theSecondsAfterARestartAreAStorageWaitToo, aStorageRefusalThatCannotPassStillFailsTheDocument.
- **One review stop per case** — before Review, every REDACTING document gets its REDACT run (final check on a trial file for documents with findings). `APP/.../StagedProcessingService.java:902-905`, `:943-967`, `:778-783`. Task 0119. IN USE. Test: StagedPipelinePostgresTest.aSecondCheckThatFindsSomething..., twoDocumentsOfACaseFinishingAtOnceNeverStopTheCase, fiftyRuns....
- **Held for a person, then re-run once** — `APP/.../StagedProcessingService.java:792-808`, `:924-926`. Task 0112. IN USE. Test: StagedPipelinePostgresTest.aPageTheFinalCheckHeld..., heldAgainAfterThePersonsCheckTheCaseGoesBackToReview.
- **Nothing planned → Stopped LV-PRC-011** — `APP/.../StagedProcessingService.java:973-978`, `APP/processing/service/PackageProcessingRecoveryService.java:104`. Task 0112. IN USE. Test: StagedPipelinePostgresTest.aCaseWithNothingPlannedStopsWithPrc011.
- **Contract-number / case-field gate before export** — `APP/processing/service/CaseFieldGate.java:10-17`, used `TriggerPackageProcessingService.java:228-240`. Task 0107. IN USE (implementation in case-fields area). Test: not in this area's tests (see case-fields map).
- **Final approval hold** — `TriggerPackageProcessingService.java:242-254`. IN USE. Test: covered outside (lifecycle); none here.
- **A failed document fails the case** — `TriggerPackageProcessingService.java:196-201`, `:284-294`. V1 rule. IN USE. Test: StagedPipelinePostgresTest.aFailingStepFailsItsDocumentAndTheGateFailsTheCaseAsInline.
- **Export by evidence (destination check)** — see Flow F. `APP/pipeline/ExportJobService.java:64-91`, `:869-933`. Task 0028/0036. IN USE. Test: ExportFollowupsTest (21 tests); ExportJobServiceTest.p1ProofDestinationDownMidRun....
- **Case retry schedule 5m,15m,1h,4h,12h; rebuild once before 3rd retry** — `APP/pipeline/ExportJobSettings.java:43-44`, `:95-98`; `ExportJobService.java:649-682`, `:843-850`. Task 0028. IN USE. Test: ExportFollowupsTest.aSingleFailingCaseWithAPassingCheckFollowsItsSchedule...; ExportJobSettingsTest.
- **429 slow-down** — `ExportJobService.java:784-792`, `INF/pipeline/JdbcExportDestinationStateRepository.java:44-71`. Task 0028. IN USE. Test: ExportFollowupsTest.a429...; JdbcExportFollowupsPostgresTest.a429HoldsTheDestinationsJobs....
- **Network alert ("can't reach its destinations")** — `ExportJobService.java:223-248`, `:950-969`, `:1029-1038`; `INF/pipeline/JdbcExportReachabilityAlertRepository.java`. Tasks 0028, 0036. IN USE. Test: ExportFollowupsTest.everyDestinationFailingItsCheckRaisesOneAlert..., theOnlyDestinationDownIsPausedAndRaisesTheAlert....
  - TO BUILD: when a destination pauses, IT gets a notification as well as the audit row (owner Q11)
- **Grouped IT queue** — `ExportJobService.java:294-325`, `:1040-1072`. Task 0028/0036; task 0137: counts and first failed at from SQL (`JdbcPipelineJobRepository.java:348-376`), each group lists at most 500 jobs. IN USE. Test: ExportFollowupsTest.needsItJobsOfOneDestinationAndCodeFormOneGroup...; ExportScreensSupportTest.itGroupsListTheirCasesByCaseNumber.
- **Resend / resend all / IT retry / set working / check now** — `ExportJobService.java:331-489`. Tasks 0027-0029. IN USE (UI `frontend/securedoc-ui/src/studio/CaseDrawer.tsx:327`, `studio/WaitingForYou.tsx`, `studio/support/SupportExport.tsx`). Test: ExportJobServiceTest.resendOfSeveralJobs..., anItRetryPutsTheJobBackToReady...; ExportFollowupsTest.resendAll...; ExportScreensSupportTest.checkNow...; ExportResendAuthorizationTest.
- **Destination code in detail** — `ExportJobService.java:727-742`. Task 0030. IN USE. Test: ExportDestinationCodeTest.
- **Cases list export state / reason / destination name** — `ExportJobService.java:523-629`. Tasks 0029, 0038. IN USE (`API/controller/PackageController.java:292-293`, `API/controller/OperationsController.java:81`). Test: ExportFollowupsTest.theCasesListGets...; PackageListExportStateTest.
- **Undelivered after a failure: no stop, it waits for IT** — task 0115's stop at the keep limit (`JdbcUndeliveredExports`, `PackageLifecycleService.stopUndeliveredAtKeepLimit`) was removed in 0141. An export job that ends NEEDS_IT stays until IT acts; IT gets one `stuck.problem` alert per destination and code and one daily `stuck.cases` summary (`API/notifications/StoredNotices.java:96-149`). Task 0141 (owner Q2, Q12). IN USE. Test: NotificationsAppPostgresTest `stuckCasesAreToldPerProblemWithOneSummaryAndNoRecovered`.
- **Finished jobs cleaned after 90 days** — `APP/pipeline/FinishedJobCleanupService.java:48-74`, `INF/pipeline/JdbcFinishedJobCleanupRepository.java:34-57`; run by `API/lifecycle/RetentionPurgeScheduler.java:57`. Task 0034. IN USE. Test: FinishedJobCleanupServiceTest (6); JdbcFinishedJobCleanupPostgresTest (9); FinishedJobCleanupStartupTest; RetentionPurgeSchedulerCleanupTest.
- **Elastic worker counts** — workers per stage follow the due queue between 1 and a measured/IT maximum; up at once, down by half. `API/processing/ProcessingCapacity.java:160-187`, `API/processing/WorkerLimits.java:32-79`, `API/processing/ElasticWorkers.java:41-92`. Task 0067. IN USE. Test: WorkersThatGrowTest (7).
- **Queue view and ETA** — `APP/pipeline/QueueView.java:22-79`, `INF/pipeline/JdbcQueueWork.java:20-148`, `API/platform/PipelineQueueController.java:50-76`. Task 0078. IN USE. Test: QueueViewTest; JdbcQueueWorkPostgresTest; PipelineQueueControllerTest.
- **Case processing lease (HA)** — one owner per case while it is planned; DB-time expiry; attempt budget 3; fresh cycle resets. `INF/processing/JdbcPackageProcessingLeaseAdapter.java:25-97`, `API/processing/DatabasePackageProcessingDispatchLease.java:52-142`. Tasks 0023, 0051. IN USE. Test: JdbcPackageProcessingLeaseAdapterAttemptBudgetTest; InProcessPackageProcessingDispatcherTest; OperationalContinuityPostgresTest.
- **Dispatch cap (3 failed dispatches stop the case; licence denial at once)** — `API/processing/InProcessPackageProcessingDispatcher.java:199-225`, `APP/processing/service/PackageProcessingRecoveryService.java:143`. Task 0023 C1, 0025. IN USE. Test: InProcessPackageProcessingDispatcherAttemptCapTest (5); PackageProcessingRecoveryServiceTest.
- **Document processing lock `doc-processing:<id>`** — 10 min TTL, released by text extraction (`APP/extraction/service/TextExtractionService.java:492`); force-released on a retry `StagedProcessingService.java:720-724`. `APP/processing/service/DocumentProcessingService.java:44-131`, `INF/lock/DatabaseProcessingLockAdapter.java:28-77`. IN USE. Test: no direct test of `DatabaseProcessingLockAdapter` found (search: none).
- **Work gate (after restore)** — no claim while the WorkGate is shut. `API/processing/StageJobWorkers.java:114`, `:164`, `:178`; `API/processing/ExportJobWorkers.java:95`, `:144`. Task 0060. IN USE. Test: unsure (not found in this area's tests).
- **Outbox events** — every domain event is written as a PENDING row. `INF/event/OutboxDomainEventPublisher.java:52-68`. IN USE as a write; nothing reads it (see Delete candidates).
- **Generic workflow state machine / timeline** — `DOM/workflow/*`. NOT CALLED (search below).

## Screens, API endpoints and jobs (endpoint/job/screen → class:line → what it does; who calls it; label)

| Endpoint / job | Class:line | What it does | Who calls | Label |
|---|---|---|---|---|
| `POST /api/v1/packages/{id}/process` (REVIEW_SUBMIT) | `API/controller/PackageWorkflowController.java:55` | Checks the case is the caller's entity, dispatches it | UI client method `triggerProcessing` `frontend/securedoc-ui/src/api/client.ts` but no screen calls it (search `\.triggerProcessing(` in src: none); docs `docs/local-demo-end-to-end.md:194` | IN USE (API only). The client method `triggerProcessing` was removed in 0143. |
| `POST /api/v1/packages/{id}/finalize` (PACKAGE_APPROVE_DELIVERY) | `API/controller/PackageWorkflowController.java:81` → `APP/processing/service/PackageFinalizationService.java:54` | PENDING_REVIEW/IN_REVIEW → APPROVED when all documents PROCESSED and findings settled | No screen (client method `client.ts:868` unused); test tools `test-tools/install-proof/install-proof.mjs:515`, `test-tools/owner-run/owner-run.mjs:896` call it for PENDING_FINAL_APPROVAL | OUT OF DATE / SUSPECT (S5) |
| `GET /api/v1/export-jobs/waiting-for-you` | `API/pipeline/ExportJobController.java:43` | Waiting-for-you groups | `studio/data.ts:300` | IN USE |
| `POST /api/v1/export-jobs/resend` | `:51` | One attempt per job | `studio/CaseDrawer.tsx:327` | IN USE |
| `POST /api/v1/export-jobs/resend-all` | `:60` | All waiting jobs of a destination | `studio/WaitingForYou.tsx` | IN USE |
| `GET /api/v1/packages/{id}/export-jobs` | `:70` | Case export state, jobs, timings | `studio/data.ts:306` | IN USE |
| `GET /api/v1/support/export-jobs/needs-it` | `:80` | Grouped IT queue | `studio/data.ts:313-314` | IN USE (S4) |
| `GET /api/v1/support/export-destinations` | `:88` | Destination states | `studio/data.ts:319-320` | IN USE |
| `GET /api/v1/support/export-destinations/alert` | `:95` | Network alert | `studio/data.ts:329` | IN USE |
| `POST /api/v1/support/export-jobs/retry` | `:102` | IT retry of jobs | client has no method for it (search `export-jobs/retry'` in `src`: only `retry-group`); e2e only | IN USE (API only) |
| `POST /api/v1/support/export-jobs/retry-group` | `:111` | IT retry of one group | `studio/support/SupportExport.tsx` (`retryExportGroup`) | IN USE |
| `POST /api/v1/support/export-destinations/{id}/working` | `:129` | IT sets destination working | `SupportExport.tsx` | IN USE |
| `POST /api/v1/support/export-destinations/{id}/check` | `:147` | Check now | `SupportExport.tsx` | IN USE |
| `GET/PUT /api/v1/business-admin/export-retention` | `API/pipeline/ExportRetentionController.java:37/44` | Retention per export destination (1-168 h since 0141; DB check widened by migration 099) | `studio/admin/PolicyArea.tsx:401` | IN USE (retention area owns the rule) |
| `GET /api/v1/platform-admin/queue` | `API/platform/PipelineQueueController.java:50` | Stage queues and ETA | `studio/admin/QueueSection.tsx` | IN USE |
| `GET/PUT /api/v1/platform-admin/capacity` | `API/platform/ProcessingCapacityController.java:57/70` | Workers and IT maximums | admin screen (`client.ts:529-533`) | IN USE |
| `GET /api/v1/operations/processing-pause` | `API/controller/ProcessingPauseController.java:39` | AI or storage outage banner (task 0142: reason and code) | `studio/data.ts:336` | IN USE |
| Stage workers (threads `stage-<stage>-N`) | `API/processing/StageJobWorkers.java:68-186` | Run TEXT/FIND/VISION/REDACT jobs, sweep claims, probe AI, missed gates | Spring `@PostConstruct` | IN USE |
| Export workers (threads `export-worker-N`) | `API/processing/ExportJobWorkers.java:65-170` | Run export jobs and maintenance | Spring `@PostConstruct` | IN USE |
| Capacity tick (every 5 s) | `API/processing/ProcessingCapacity.java:135-187` | Resize worker pools | Spring | IN USE |
| Recovery scan (every 5 s) | `API/processing/PackageProcessingRecoveryScheduler.java:73` | Re-dispatch orphaned cases | `@Scheduled` | IN USE |
| Lease heartbeat (every 10 s) | `API/processing/DatabasePackageProcessingDispatchLease.java:86` | Renew case leases | `@Scheduled` | IN USE |
| Finished-job cleanup | `APP/pipeline/FinishedJobCleanupService.java:48` | Delete old DONE/STOPPED jobs | `API/lifecycle/RetentionPurgeScheduler.java:57` (every 15 min) | IN USE |
| Legacy worker poll | `backend/securedoc-worker/src/main/java/com/securedoc/platform/worker/processing/ProcessingWorker.java:51` | Old SUBMITTED poll loop | nothing (search `pollAndProcess`: only its own file) | NOT CALLED |

## Settings and switches (name, where stored, where read, effect; label)

| Setting | Read at | Effect | Label |
|---|---|---|---|
| `securedoc.processing.pipeline-mode` (empty/staged) | `CFG:1348`, `APP/pipeline/PipelineMode.java:13` | Anything else stops start-up | IN USE (guard only) |
| `securedoc.processing.export-mode` (empty/job) | `CFG:1349`, `CFG:1458`, `APP/pipeline/ExportMode.java:13` | Anything else stops start-up | IN USE (guard only) |
| `stage-jobs.claim-lease-ms` (120000) | `CFG:1350` | Stage claim length | IN USE |
| `stage-jobs.max-attempts` (3) | `CFG:1351` | Lost claims before LV-PRC-008 | IN USE |
| `stage-jobs.poll-interval-ms` (1000) | `CFG:1352` | Idle wait, sweep period | IN USE |
| `stage-jobs.text/find/vision/redact-workers` | `API/processing/ProcessingCapacity.java:97-100` | This server's maximum for the stage (1-64) | IN USE |
| `StagedProcessingSettings.textWorkers/findWorkers/redactWorkers/visionWorkers` | `APP/pipeline/StagedProcessingSettings.java:18-20`; read only when `capacity == null` `API/processing/StageJobWorkers.java:98` | Always defaults in production (`CFG:1356-1359`) | DOES NOTHING in production (test-only path) |
| `export-jobs.retry-delay-ms`, `export-jobs.pause-after-failures` | `CFG:1459-1461` | Validated, never used (own comment `CFG:1472`, `APP/pipeline/ExportJobSettings.java:23`) | DOES NOTHING |
| `export-jobs.max-attempts` (3) | `CFG:1460` | Lost export claims before LV-PRC-008 | IN USE |
| `export-jobs.probe-interval-ms` (300000) | `CFG:1462` | Paused destination / alert check period; network waiter delay | IN USE |
| `export-jobs.claim-lease-ms` (120000) | `CFG:1463` | Export claim length | IN USE |
| `export-jobs.workers-per-destination` (4) | `CFG:1464`, `ProcessingCapacity.java:111` | Per-destination limit; export maximum = ×4 | IN USE |
| `export-jobs.workers-total` | `ProcessingCapacity.java:101`; `ExportJobSettings.workersTotal` only when `capacity == null` (`ExportJobWorkers.java:79`) | Export maximum | IN USE (setting) / settings field test-only |
| `export-jobs.retry-schedule`, `rebuild-before-retry`, `failing-cases-to-pause`, `failing-cases-window-ms`, `rate-limit-default-wait-ms`, `rate-limit-recovery-ms`, `all-unreachable-window-ms` | `CFG:1465-1471` | See Flow F | IN USE |
| `export-jobs.poll-interval-ms` (2000) | `API/processing/ExportJobWorkers.java:56` | Export idle wait, maintenance period | IN USE |
| `export-jobs.keep-finished-days` (90, 7-3650), `cleanup-batch-size` (1000) | `CFG:1259-1260`, `APP/pipeline/FinishedJobCleanupSettings.java:13-31` | Job-row cleanup | IN USE |
| `securedoc.processing.coordination.*` (`enabled`, `lease-duration-ms` 30000, `max-processing-attempts` 3, `heartbeat-interval-ms`, `recovery-scan-interval-ms`, `recovery-batch-size`, `orphan-without-lease-grace-ms`) | `API/processing/DatabasePackageProcessingDispatchLease.java:40-43`, `:86`; `API/processing/PackageProcessingRecoveryScheduler.java:54-59`, `:73` | Case leases and recovery | IN USE |
| `securedoc.ai.outage.probe-seconds` (60, min 5) | `CFG:1404`, `CFG:1451` | AI outage probe / wait | IN USE |
| `securedoc.processing.capacity.scale-every-ms`, `memory-per-worker-mb`; `securedoc.ai.requests-at-once`; `securedoc.ai.learn.*` | `API/processing/ProcessingCapacity.java:88-102` | Worker sizing | IN USE |
| `capacity_maximums` table (Admin) | `ProcessingCapacity.java:162`, `:277-280` | IT maximum per stage / AI | IN USE |
| `securedoc.worker.enabled`, `.batch-size`, `.poll-interval-seconds` | `CFG:1762-1786`, `backend/securedoc-worker/.../ProcessingWorkerConfig.java` | Creates the legacy worker bean; nothing calls it; `pollIntervalSeconds` never read (search `getPollIntervalSeconds`: only its definition) | DOES NOTHING |
| `ProcessingCapacity.staged` (always true) | `API/processing/ProcessingCapacity.java:94`; branches `:112-132`, `:289`; controllers `PipelineQueueController.java:65`, `ProcessingCapacityController.java:61` | Fixed true since 0121; the false branches are dead | DOES NOTHING (dead branches) |

## Database tables used (table → read/written where; columns never read or never written)

- **pipeline_jobs** (`CL/043`, `CL/044`, `CL/045`, `CL/049`, `CL/080`, priority `CL/083`): written `INF/pipeline/JdbcPipelineJobRepository.java` (enqueue `:48-57`, claim `:180-203`, finish `:218-234`, release `:236-253`, change `:255-267`, due `:269-274`, `:623-634`, remove stage jobs `:586-591`), `INF/pipeline/JdbcCasePriorityRepository.java:60-67`, `INF/pipeline/JdbcBulkSourceRepository.java:67-70`, `INF/pipeline/JdbcFinishedJobCleanupRepository.java:34-57` (delete). Read also by `JdbcQueueWork`, `JdbcCapacityRepository`, `JdbcPackageProcessingLeaseAdapter` (exclusion), `JdbcExportRetentionRepository:383-386`.
  - `claim_owner`: written, mapped into `PipelineJob.claimOwner`, never used in a decision (search `claimOwner()` in main: none). DOES NOTHING (diagnostic only).
  - `status = 'PAUSED'`: allowed by the check constraint and the enum `DOM/pipeline/PipelineJobStatus.java:8-9` ("Reserved: not set"); never written (search `'PAUSED'` in `INF/pipeline/JdbcPipelineJobRepository.java`: none). DOES NOTHING.
  - `priority` default NORMAL; `next_attempt_at` written on insert but ignored for READY (task 0038).
- **package_processing_leases** (`CL/027`, `attempt_count` `CL/031-operational-continuity.xml:8-18`): `INF/processing/JdbcPackageProcessingLeaseAdapter.java` only. `heartbeat_at`, `acquired_at` are written and returned in the snapshot; no decision reads them (search `heartbeatAt()`/`acquiredAt()` in main: none). DOES NOTHING (diagnostic).
- **export_destination_states** (`CL/043`, `CL/044`): `INF/pipeline/JdbcExportDestinationStateRepository.java`. `consecutive_failures` is only increased by `recordTransientFailure` (NOT CALLED) and reset by `transition`; shown in Support (`ExportJobService.java:511`). Comment admits it (`DOM/pipeline/ExportDestinationStatus.java:13-14`). DOES NOTHING for behaviour.
- **export_reachability_alerts** (`CL/044`): `INF/pipeline/JdbcExportReachabilityAlertRepository.java`; cleaned `JdbcFinishedJobCleanupRepository.java:59-65`.
- **processing_locks** (`CL/001-initial-schema.xml:307-327`): `INF/lock/DatabaseProcessingLockAdapter.java`. `tenant_id` never written (adapter never sets it `:44-50`). DOES NOTHING. `owner_id` = token copy, never read.
- **outbox_events** (`CL/001-initial-schema.xml:260-303`): written only `INF/event/OutboxDomainEventPublisher.java:67`. `published_at`, `retry_count` (always 0), `last_error`, `status` beyond PENDING: never written/changed; no reader at all (search `outbox_events|OutboxEventEntity|SpringDataOutboxEventRepository`: only the publisher, entity, repo, changelogs, docs). DOES NOTHING. Same conclusion recorded in `CL/090-schema-comments.xml:174-179` and `docs/work/0118-report.md:41-44`.
- **case_priorities**, **source_priorities** (migration 082), **bulk_sources** (`CL/083`): `JdbcCasePriorityRepository`, `JdbcBulkSourceRepository` (priorities area shares them).
- **ai_server_limits**, **capacity_maximums** (`CL/081`): `INF/pipeline/JdbcCapacityRepository.java:41-75`.
- **export_retention_periods** (`CL/044` `:110-143`; check 1-168 h since 0141, `CL/099-destination-keep-at-most-7-days.xml:12-26`): `INF/pipeline/JdbcExportRetentionRepository.java` (retention area).
- Read only here: `document_packages`, `documents`, `artifacts`, `package_lifecycles`, `tenants`, `tenant_lifecycle_policies`, `derived_deliveries`.
- **case_instructions**: `INF/pipeline/JdbcCaseInstructionsRepository.java` lives in this package but belongs to case instructions (Borders).

## Borders (what this area hands to / receives from other areas, with file:line)

- **Detection** (see detection map): `DetectSensitiveDataUseCase.pagesForVision/execute/prepareBatch/detectBatch/readVisionPage/saveVisionPage/completeFromBatches` called at `APP/.../StagedProcessingService.java:334`, `:560`, `:580`, `:744`, `:746`, `:759-760`, `:771`. Batch result format writer used by detection `APP/detection/service/PageBatchFindings.java:62-87` (`PageBatchFiles.writeText`).
- **Text extraction**: `ExtractDocumentTextUseCase.execute/extractBatch/completeFromBatches` `StagedProcessingService.java:670`, `:732-733`; releases the doc lock `APP/extraction/service/TextExtractionService.java:492`.
- **Redaction**: `RedactDocumentUseCase.checkBeforeReview/execute` `StagedProcessingService.java:780`, `:785`.
- **Case fields (0107)**: `CaseFieldGate` implemented by `CaseFieldCheckService` (`CFG:1331-1338`); continuation `APP/casefields/check/CaseFieldCheckDecisions.java:274`, `:290`.
- **Export / delivery**: `ExportPackageDocumentsUseCase` (`CFG:1606-1620`), `RebuildPackageExportUseCase`, `ExportDestinationProbePort` (`CFG:1501-1524`), `DeliveryPort.describe` (`ExportJobQueue.java:89`); adapters honour `ExportJobAttempt.running()` (`INF/delivery/ProfileDestinationDeliveryAdapter.java:126`, `INF/routing/DerivedDestinationDeliveryAdapter.java:128`).
- **Derived routing**: `ProcessDerivedRoutingUseCase.processPackage/recordRoutingFailure` `APP/pipeline/MasterExportCompletion.java:46`, `:53`; `DerivedDeliveryService.get/autoSend/verifyStoredCopy` `ExportJobService.java:661`, `:720-722`; routing queues split jobs `APP/routing/service/DerivedRoutingService.java:164`.
- **Lifecycle / retention**: `PackageLifecycleService.nextExportCycle`, `requiresFinalApproval`, `deleteArtifact` (`recordTechnicalFailure` and the undelivered stop were removed in 0141: a failure sets no deletion time); export retention `APP/lifecycle/service/ExportRetentionService.java` (MAX = `TenantLifecyclePolicy.MAX_REDACTED_CACHE_HOURS`, 168 h since 0141, `:52`).
- **Incidents / Support**: `ProcessingIncidentService.recordFailure/recordRecoveryExhausted/recordNothingPlanned/markProcessingCompleted` (`StagedProcessingService.java:813`, `ExportJobService.java:960`, `:1060`, `MasterExportCompletion.java:63`). Domain `DOM/processing/ProcessingIncident*.java` and `INF/persistence/.../JpaProcessingIncidentRepositoryAdapter.java` belong to the incidents area (read, not mapped here).
- **Storage**: `StoragePort.storeForPackage/retrieve/delete` (`PageBatchFiles.java:82`, `StagedProcessingService.java:839`); `ProcessingStorageNodeReadiness` gates dispatch (`CFG:1598`); task 0125 settling `INF/storage/LocalFileStorageAdapter.java:185-198`. `API/storage/*`, `ProcessingStorage*` classes belong to the storage area.
- **Priorities / Bulk / intake**: `BulkSourceService.openWindows/openSources` (`ProcessingCapacity.java:165-167`, `PipelineQueueController.java:66`); `RejectCaseService` removes stage jobs `APP/review/service/RejectCaseService.java:70`.
- **Review**: `APP/review/service/ReviewWorkflowService.java` (found by the "workflow" keyword) belongs to the review area; review continuations dispatch at `APP/review/service/FocusedReviewService.java:307`.
- **Notifications**: destination states shown `API/notifications/OperationalNotices.java:159`.
- **Domain events** are published by many services (list in Delete candidates) into the outbox only.

## Delete / clean-up candidates (NOT CALLED, DOES NOTHING, DUPLICATE, OUT OF DATE, each with evidence)

1. **`securedoc-agent` module** (`backend/securedoc-agent/pom.xml`, `AgentModule.java`) — empty marker. NOT CALLED. Search `AgentModule|securedoc-agent`: only `backend/pom.xml` and docs. **Removed in 0143.**
2. **Legacy worker** `ProcessingWorker`, `ProcessingWorkCoordinator`, `ProcessingWorkerConfig` (`backend/securedoc-worker/...`) — runs extract/detect/redact in one go, bypassing jobs, gates, review and export. NOT CALLED (bean only when `securedoc.worker.enabled=true`, `CFG:1780`; `pollAndProcess` never scheduled; search `pollAndProcess`: none). OUT OF DATE vs "staged pipeline only" (0121). Already noted dead in `docs/work/0022-failure-inventory.md:500-501`, `:589`. `WorkerModule.java` is a marker. The `securedoc-api` dependency on it is `backend/securedoc-api/pom.xml:55`.
3. **`DOM/workflow/WorkflowStateMachine`, `WorkflowTimeline`, `TimelineEntry`** — NOT CALLED. Search `WorkflowStateMachine|WorkflowTimeline|TimelineEntry` over the whole repo outside that folder: no hit (no tests either). **Removed in 0143.**
4. **Outbox** (`OutboxDomainEventPublisher`, `outbox_events`) — written, never read, never deleted (see Tables). DOES NOTHING; also a retention gap (S6).
5. **`PackageVaultedEvent`** `DOM/event/PackageVaultedEvent.java` — never created (search outside its file and the publisher: 0 main hits). NOT CALLED.
6. **`FailDocumentProcessingUseCase` / `DocumentProcessingService.execute(FailDocumentProcessingCommand)`** `APP/processing/service/DocumentProcessingService.java:134-220`, `FailDocumentProcessingCommand` — bean `CFG:680` only; no caller (search `FailDocumentProcessingUseCase` / `failDocumentProcessingUseCase` injection: none). NOT CALLED. Duplicate of `TriggerPackageProcessingService.markDocumentFailedIfNeeded` `TriggerPackageProcessingService.java:271`.
7. **`ExportDestinationStateRepository.recordTransientFailure` / `resetFailures`** (`INF/pipeline/JdbcExportDestinationStateRepository.java:137-161`, SQL `:73-91`) — NOT CALLED (search: interface + impl only). Port says so (`APP/port/out/ExportDestinationStateRepository.java` javadoc).
8. **`PipelineJobRepository.countOpenByDestination`** `INF/pipeline/JdbcPipelineJobRepository.java:698-707` — NOT CALLED (replaced by `countOpenByDestinationAndStatus`, task 0036).
9. **`ExportJobService.hasOpenJobs` `:156`, `StagedProcessingService.hasOpenJobs` `:495`, repo `hasOpenStageJobs`/`hasOpenExportJobs`** — NOT CALLED (search `hasOpenJobs()`: only definitions). Leftover of the inline switch-back (comments `:155`, `:468`). **Removed in 0143.**
10. **`ExportJobSettings.retryDelay`, `pauseAfterFailures`** and their settings — DOES NOTHING (own comment `APP/pipeline/ExportJobSettings.java:23`, `CFG:1472`).
11. **`PipelineJobStatus.PAUSED`** — DOES NOTHING (never set); still listed in `OPEN_JOB` `StagedProcessingService.java:940-941` and queue counts `INF/pipeline/JdbcQueueWork.java:82`.
12. **`ProcessingCapacity.staged` and the `!staged` branches**, `Queue.staged`/`Capacity.staged` response fields — always true since 0121 (`ProcessingCapacity.java:94`). DOES NOTHING. Frontend still renders a "not in steps" state (`frontend/securedoc-ui/e2e-a11y/states0089.ts:284`).
13. **`StageJobWorkers.running`, `.stopped`; `ExportJobWorkers.running`, `.stopped`** — written, never read (`StageJobWorkers.java:41-43`, `:80`, `:107-108`; `ExportJobWorkers.java:37-38`, `:76`, `:88-89`). DOES NOTHING. The comment at `StageJobWorkers.java:42` describes behaviour that no code does. (Their comments were corrected in 0143; the fields stay, CL-012.)
14. **`PackageFinalizationService.eventPublisher`** — injected, never used (`APP/processing/service/PackageFinalizationService.java:38`, no `publish` call). DOES NOTHING. The whole `/finalize` path is OUT OF DATE (S5).
15. **`StagedProcessingSettings` worker counts** — test-only (see Settings).
16. **`TriggerPackageProcessingCommand.recovery`** — only logged and used for the lease attempt budget (`DatabasePackageProcessingDispatchLease.java:63-65`); the staged `plan` never reads it (search `recovery()` in `StagedProcessingService`: none). The command's javadoc (`APP/processing/command/TriggerPackageProcessingCommand.java:10-14`) says it "authorizes cleanup/replay" — OUT OF DATE: the rewind now depends on "no stage jobs" (`StagedProcessingService.java:263`). **Fixed in 0143.**
17. **Stale comments (OUT OF DATE vs 0121 "staged only")**: `ExportJobService.java:68`, `:1220` ("inline mode"; the one above `hasOpenJobs` went with it, removed in 0143); `StagedProcessingService.java:421` (wrong comment sitting above the `aiOutage` field); `MasterExportCompletion.java:19-20`; `INF/processing/JdbcPackageProcessingLeaseAdapter.java:106-111` ("export-mode inline"); `CL/043-pipeline-jobs.xml:11` ("inline (the default)"); `API/dto/DashboardItemResponse.java:21` ("NONE in inline export mode"); `PipelineJobRepository.java:156` comment omits VISION (code at `INF/...:571-577` includes it); `DOM/pipeline/PipelineStage.java:4-6` ("Task 0027 (P1) uses only EXPORT and SPLIT_EXPORT"); `PipelineJobStatus.java:8` ("not set by task 0027"). **Fixed in 0143.**
18. **`JdbcPackageProcessingLeaseAdapter.WAITING_FOR_EXPORT_JOB_EXCLUSION` stage list `('TEXT','FIND','REDACT')`** `:122-123` — omits VISION; harmless today because a VISION job always comes with a FIND job (`StagedProcessingService.java:336-345`). DUPLICATE of the stage list in `JdbcPipelineJobRepository.java:594-600` with a different content.

## Suspect bugs, gaps and risks (with evidence)

- **S1. Stage jobs appear in the export IT queue and can be "retried" from it.** `ExportJobService.needsIt` `APP/pipeline/ExportJobService.java:285-287` and `retryGroup` `:416-434` read NEEDS_IT jobs with no stage filter (`findByTenantIdAndStatus` `INF/pipeline/JdbcPipelineJobRepository.java:340-346`; task 0137: `findByStatusAndDestination` `:362-376`). A TEXT/FIND/VISION/REDACT job that hit LV-PRC-008 (`:238-241`) shows in Support's export "Needs IT" with destination "none", and an IT retry sets it READY (`ExportJobService.java:396`); the stage worker then finds the case FAILED and stops it (`StagedProcessingService.java:598-601`). Misleading IT card; no data loss. `waitingForYou` has the same unfiltered read (`:263-264`) but stage jobs are never WAITING_FOR_YOU.
- **S2. A storage refusal during a restart fails documents instead of waiting.** **FIXED in 0142** (Storage outage → wait and resume, above). Before: After a hard stop of a single server, local-folder storage refuses stores for up to 30 s (`INF/storage/LocalFileStorageAdapter.java:38-40`, `:185-198`; retryable LV-SYS-016). Dispatch waits for storage readiness (`CFG:1598`), but stage workers claim at once (`API/processing/StageJobWorkers.java:113-127`; only the WorkGate is checked). A TEXT/REDACT step that stores a file then fails with a non-AI exception → `recordStepFailure` → document FAILED → case FAILED (`StagedProcessingService.java:637-644`, `TriggerPackageProcessingService.java:196-201`). Contradicts owner rule "an outage → wait and resume" (storage outages included (owner, 29 Nov)). Only AI failures are treated as an outage (`AiServerOutage.java:37-38`, `:79-86`). Unsure how often it happens: it needs READY jobs at the moment of the restart. [TO BUILD: owner Q6]
- **S3. The 7-day undelivered rule misses exports that never "failed".** `first_failed_at` is set only when `Finish.failed` is true (`INF/pipeline/JdbcPipelineJobRepository.java:229-231`); `ExportJobService.apply` sets `failed` only for TRANSIENT-with-passing-check and ANSWER_UNCLEAR with a destination (`APP/pipeline/ExportJobService.java:794-813`). REFUSED (WAITING_FOR_YOU), CREDENTIAL and OTHER (NEEDS_IT), a destination that could not be resolved, a failed resend and LV-PRC-008 all leave it null, and the stop's `FAILING_SQL` (in `JdbcUndeliveredExports`, removed in 0141) required it. [MOOT: owner Q2 — undelivered cases are no longer stopped or deleted at 7 days; the stop was removed in 0141. The stuck alert uses `coalesce(first_failed_at, updated_at)` (`API/notifications/StoredNotices.java:131`), as the IT card does (`JdbcPipelineJobRepository.java:354`).]
- **S4. A RUNNING export was not stopped by the keep-limit rule.** `STOP_SQL` in `JdbcUndeliveredExports` skipped RUNNING jobs while the case was failed in the same sweep. [MOOT: owner Q2 — the keep-limit stop is removed in 0141]
- **S5. `/finalize` is a legacy approval path that skips export and the 0107 check.** `PackageFinalizationService` moves PENDING_REVIEW/IN_REVIEW → APPROVED (`:283-332`) without the case-field gate, final approval or export job. No screen calls it (client method unused). The test tools call it for PENDING_FINAL_APPROVAL (`test-tools/install-proof/install-proof.mjs:514-515`, `test-tools/owner-run/owner-run.mjs:895-897`), which this service refuses with LV-REV-002 (`:342-345`); the real final approval is `FinalDeliveryApprovalService` (`APP/lifecycle/service/FinalDeliveryApprovalService.java:36-56`). Also `UUID.fromString` on the path variable is unchecked (`PackageWorkflowController.java:63`, `:90`).
- **S6. Outbox rows are kept forever.** No delete of `outbox_events` anywhere (search above), no tenant FK (`CL/001-initial-schema.xml:260-296`). Rows hold document/case ids and failure reasons (`DocumentProcessingFailedEvent.failureReason`, sanitized by `FailureReasonSanitizer`), outliving the 7-day file rule. Ids only, so low risk, but it is unbounded growth.
- **S7. Renewal timers share a 2-thread pool with the sweeps.** `StageJobWorkers.start` makes a 2-thread scheduler (`:69-73`) used by the claim sweep, the missed-gate sweep (up to 100 gates in a row, `StagedProcessingService.java:1012-1017`) and every running job's renewal (`:145`). A slow sweep can delay renewals past the lease (120 s) so claims run out and good work is discarded. Same pattern in `ExportJobWorkers.java:67-71`, `:126`. Risk, not seen in a test.
- **S8. AI outage state is per server memory.** `AiServerOutage.java:30`, `:50`. With several servers, the banner (`ProcessingPauseController.java:53`) depends on which server answers; other servers keep taking AI jobs until they see a failure. Documented as phase 1. The storage outage (task 0142) is per server in the same way.
- **S9. Processing lock uses the server clock.** `DatabaseProcessingLockAdapter.java:31`, `:48`, `:76` use `Instant.now()`, unlike every other lease (database time). Clock skew between servers can shorten/extend the 10-minute document lock. Low risk (stage claims already serialise a document).
- **S10. `retryGroup` and IT lists see at most 500 jobs** (`LIST_LIMIT` `ExportJobService.java:101`, `:419`); a bigger group is retried only partly per click. **FIXED in 0137 (LV-024):** counts from SQL, Retry group reads every job of the group, lists say "Showing 500 of N".
- **S11. Vision fallback holds a DB connection during a model call.** If the outside-transaction read returned null for a non-outage reason, `vision` reads the page again inside the step transaction (`StagedProcessingService.java:759-760`), against the intent at `:90-92`.
- **Owner-rule check (unsure):** an export refused for a file (LV-DLV-003/004) goes to "Waiting for you" on the export screen (`ExportJobService.java:814`), not to Review. Owner rule "a document problem → page to Review" may or may not cover this; to confirm. Confirmed: refused documents stay in "Waiting for you" (owner, 29 Nov). [MOOT: owner Q11 — this behaviour is confirmed]
- **Owner-rule check:** undelivered cases have no keep limit since 0141 (owner Q2; the configurable 3-7 day keep in `JdbcUndeliveredExports` was removed). The Business Admin may choose up to 7 days for both the original and the redacted copy since 0141 (owner Q17, `TenantLifecyclePolicy.MAX_REDACTED_CACHE_HOURS`); the per-destination table check is 1-168 h too (`CL/099-destination-keep-at-most-7-days.xml:12-26`).

## Tests (test classes for this area and what each proves; important behaviour with no test)

- `backend/securedoc-api/src/test/.../application/processing/service/StagedPipelinePostgresTest` (25): every document runs Text/Find/Redact with gates; Review and continuation; second check; one review stop; held-for-person re-run; LV-PRC-011; AI outage wait/resume; failing step fails case; fenced late save; lost claims → LV-PRC-008; stopped case stops jobs; old inline case rewound; 50 concurrent-finish runs; page batches (split, gather once, lost claim, failing batch, technical retry, one page per request); vision jobs; server stop between result and gate.
- `.../application/pipeline/ExportJobServiceTest` (24): export then complete; idempotent queue; split jobs; pause/probe/in-order resume; codes DLV-009/003/004/005/007/008/other; resend = one attempt, DLV-015; IT retry; claim fencing and renewal; server stop mid-export; last-attempt PRC-008; already recorded run; case finished by review; case no longer processing stopped.
- `.../application/pipeline/ExportFollowupsTest` (21): evidence pause; local folder; schedule + rebuild; checksum mismatch → IT; backup rule; 429; network alert cases; grouping; resend all; resend meeting a paused destination; Cases list states and reason codes.
- `ExportScreensSupportTest` (8): check now; destination views; waiting counts; timings; IT groups with case numbers. `ExportDestinationCodeTest` (5): destination code in detail. `ExportJobSettingsTest` (2). `ExportRetentionTest` (retention area). `FinishedJobCleanupServiceTest` (6). `PageBatchesEqualWholeDocumentTest` (5). `VisionDetectionTest` (detection). `ExportResendAuthorizationTest` (roles). `PackageListExportStateTest` (2).
- `backend/securedoc-infrastructure/src/test/.../pipeline/JdbcPipelineJobRepositoryPostgresTest` (9): idempotent queue, no double claim, due/limit order, paused destination, fencing, last-attempt IT, resend/IT claim from status, resume makes waiters due, recovery skips cases with open export.
- `JdbcClaimLockAndQueueOrderPostgresTest` (12): per-destination limit under concurrency, queue order, READY always due, queue_seq, migration 045.
- `JdbcCasePriorityPostgresTest` (9): priorities, 1-in-5 turns, entity turns, case turns, speed on 10,000 jobs.
- `JdbcExportFollowupsPostgresTest` (11), `JdbcFinishedJobCleanupPostgresTest` (9), `JdbcQueueWorkPostgresTest` (3), `JdbcCapacityRepositoryPostgresTest` (3), `StageJobsMigrationPostgresTest` (6), `VisionMigrationPostgresTest` (2).
- `.../infrastructure/processing/JdbcPackageProcessingLeaseAdapterAttemptBudgetTest` (1), `JdbcPackageProcessingLeaseAdapterExportJobTest` (1).
- `backend/securedoc-api/src/test/.../api/processing/InProcessPackageProcessingDispatcherTest` (5), `InProcessPackageProcessingDispatcherAttemptCapTest` (5), `PackageProcessingRecoverySchedulerTest` (4), `WorkersThatGrowTest` (7), `BulkNightPostgresTest` (4); `api/platform/PipelineQueueControllerTest` (3); `api/support/OperationalContinuityPostgresTest` (7); `api/config/FinishedJobCleanupStartupTest` (3); `api/lifecycle/RetentionPurgeSchedulerCleanupTest` (2).
- `backend/securedoc-application/src/test/.../processing/service/AiServerOutageTest` (4), `StorageOutageTest` (3, task 0142), `PackageProcessingRecoveryServiceTest` (6), `processing/command/TriggerPackageProcessingCommandTest`, `pipeline/QueueViewTest` (3); domain `BulkWindowTest` (4).
- **No test found** for: `DatabaseProcessingLockAdapter`; `OutboxDomainEventPublisher`; `PackageFinalizationService` / `/finalize`; `ProcessingPauseController`; `PipelineMode.parse` / `ExportMode.parse` refusing `inline`; WorkGate blocking claims; S1 (stage jobs in IT queue); S2 (storage settling during a step); S3 (first_failed_at for non-scheduled failures); renewal under a slow sweep (S7).

## Files read (every main file, with line count)

Domain (`backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/`): pipeline/BulkWindow.java (54), DestinationState.java (10), ExportDestinationStatus.java (57), ExportDestinations.java (28), PipelineJob.java (123), PipelineJobStatus.java (19), PipelinePriority.java (16), PipelineStage.java (21); processing/ProcessingIncident.java (121), ProcessingIncidentEvent.java (48), ProcessingIncidentEventType.java (18), ProcessingIncidentStatus.java (12), ProcessingStage.java (29); workflow/TimelineEntry.java (61), WorkflowStateMachine.java (86), WorkflowTimeline.java (96); event/DomainEvent.java (33) read fully; the 19 event records (AccessRequestDecided 51, ArtifactAccessed 52, DocumentDetectionCompleted 45, DocumentDetectionFailed 46, DocumentProcessingFailed 47, DocumentProcessingStarted 40, DocumentUploaded 45, FindingDetected 47, PackageCreated 44, PackageProcessingStarted 38, PackageSubmitted 37, PackageVaulted 39, RedactionCompleted 46, RedactionFailed 46, ReviewCompleted 47, ReviewTaskCreated 40, TextExtractionCompleted 48, TextExtractionFailed 46, VaultEntryCreated 52) read for fields and event names only (owned by their publishing areas).

Application (`APP/`): pipeline/ExportJobAttempt.java (27), ExportJobQueue.java (98), ExportJobScheduler.java (12), ExportJobService.java (1213), ExportJobSettings.java (129), ExportMode.java (23), FinishedJobCleanupService.java (75), FinishedJobCleanupSettings.java (36), MasterExportCompletion.java (69), PageBatch.java (30), PageBatchCommand.java (20), PageBatchFiles.java (158), PageBatchPlan.java (39), PipelineMode.java (23), QueueView.java (80), SplitExportScheduler.java (17), StagedProcessingSettings.java (44), StagedStepScope.java (58); processing/command/FailDocumentProcessingCommand.java (55), FinalizePackageCommand.java (30), StartDocumentProcessingCommand.java (32), StartPackageProcessingCommand.java (30), TriggerPackageProcessingCommand.java (51); processing/result/FinalizePackageResult.java (16), ProcessingWorkItem.java (32), StartDocumentProcessingResult.java (37), StartPackageProcessingResult.java (31); processing/service/AiServerOutage.java (116), CaseFieldGate.java (17), DocumentProcessingService.java (221), FailureReasonSanitizer.java (84), PackageFinalizationService.java (121), PackageProcessingRecoveryService.java (203), PackageProcessingService.java (98), StagedProcessingService.java (1059), TriggerPackageProcessingService.java (299); port/out/PipelineJobRepository.java, PackageProcessingLeasePort.java, PackageProcessingDispatcher.java, ProcessingLockPort.java, ExportDestinationStateRepository.java (63), ExportReachabilityAlertRepository.java (41), ExportDestinationProbePort.java (15), FinishedJobCleanupPort.java (38), QueueWorkPort.java (14), UndeliveredExports.java (39), CapacityRepository.java (33), TransactionPort.java (21), WorkGate.java (25); port/in/TriggerPackageProcessingUseCase.java, StartPackageProcessingUseCase.java, StartDocumentProcessingUseCase.java, FailDocumentProcessingUseCase.java.

Infrastructure (`INF/`): pipeline/JdbcPipelineJobRepository.java (740), JdbcQueueWork.java (149), PriorityTurns.java (43), JdbcCasePriorityRepository.java (112), JdbcCaseInstructionsRepository.java (52, border), JdbcBulkSourceRepository.java (93), JdbcCapacityRepository.java (110), JdbcFinishedJobCleanupRepository.java (93), JdbcExportDestinationStateRepository.java (233), JdbcExportReachabilityAlertRepository.java (95), JdbcExportRetentionRepository.java (132); processing/JdbcPackageProcessingLeaseAdapter.java (310); lock/DatabaseProcessingLockAdapter.java (78); event/OutboxDomainEventPublisher.java (125); persistence/entity/OutboxEventEntity.java, ProcessingLockEntity.java; persistence/repository/SpringDataOutboxEventRepository.java, SpringDataProcessingLockRepository.java.

API (`API/`): processing/InProcessPackageProcessingDispatcher.java (252), PackageProcessingDispatchLease.java (47), DatabasePackageProcessingDispatchLease.java (147), PackageProcessingRecoveryScheduler.java (210), StageJobWorkers.java (184), ExportJobWorkers.java (171), ElasticWorkers.java (93), WorkerLimits.java (80), ProcessingCapacity.java (325); pipeline/ExportJobController.java (201), ExportRetentionController.java (72); platform/PipelineQueueController.java, ProcessingCapacityController.java; controller/ProcessingPauseController.java, PackageWorkflowController.java (100); config/ApplicationServiceConfig.java lines 1230-1600 and 1735-1766 (pipeline wiring only).

Modules: backend/securedoc-worker/pom.xml (29), WorkerModule.java (14), processing/ProcessingWorkCoordinator.java (147), ProcessingWorker.java (85), ProcessingWorkerConfig.java (42); backend/securedoc-agent/pom.xml (16), AgentModule.java (14).

Changelogs (`CL/`): 027-package-processing-ha.xml (45), 043-pipeline-jobs.xml (158), 044-export-followups.xml (read fully), 045-pipeline-job-queue-seq.xml (48), 049-pipeline-stage-jobs.xml (62), 081-processing-capacity.xml (33); relevant parts of 001-initial-schema.xml (outbox_events, processing_locks), 031-operational-continuity.xml (attempt_count), 080-vision-routing.xml (VISION stage), 083-bulk-sources.xml (rollback).

Total: about 136 main files, about 12,700 lines (measured with `wc -l`).
