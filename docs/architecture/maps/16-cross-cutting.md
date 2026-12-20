# 16 Cross-cutting review

Checked at commit `336cdc2` (clone in `/tmp/sdp`, read only). Main code only (backend `*/src/main`, frontend `securedoc-ui/src`), tests excluded. Six topics: temp files and plain copies, fixed caps, transactions and races, security defaults, AI trust, unbounded growth.

"Known from review" means one of the two independent reviews already raised it (temp copies in the OS temp folder, sign-in only on `/api/v1/**`, prompt injection, review queue 250). The entry gives only the new facts. Areas: see README table (01–15).

Abbreviations: `API` = `backend/securedoc-api/src/main/java/com/securedoc/platform/api`, `APP` = `backend/securedoc-application/src/main/java/com/securedoc/platform/application`, `INF` = `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure`, `AI` = `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis`, `BR` = `backend/securedoc-scan-bridge/src/main`.

## Summary

| Id | Finding | Severity | Area | New / known |
|---|---|---|---|---|
| X-1 | Full inventory of plain temp copies: decrypted copies of password PDFs, OCR page images and text, Tomcat upload parts and PDFBox scratch files too. No sweep at start. A comment says "No plain copy is ever written" | high | 15 (also 02, 03, 07) | Known from review. New facts | **FIXED in 0144 (LV-002).**
| X-2 | Scan Bridge keeps scanned PDFs as plain files in its work folder; ATTENTION_REQUIRED scans are never removed and can't be cancelled. (The problem folder is written only in simulator mode.) | medium | 02 | new | **Partly fixed in 0144 (LV-030).**
| X-3 | Polling stages PDFs in a fixed, shared folder (`<tmp>/lexavault-polling-staging`) | low | 02 | new | **FIXED in 0144 (LV-089).**
| X-4 | Retention purge takes the 100 oldest due cases, then skips some in memory. Skipped or failing cases stay at the front, so purging can stop for every entity | high | 07 | FIXED (0137) |
| X-5 | Empty-case expiry takes 100 CREATED cases, then filters "no documents" in memory. 100 old abandoned cases with files stop it for good, and their files never get a delete time | medium | 04 / 07 | FIXED (0137; the abandoned case with files still gets no delete time) |
| X-6 | Export "Waiting for you", the IT queue, its groups and "retry group" read only the first 500 jobs. Counts and retries silently leave out the rest | medium | 06 | known: 03 S10 (merged in REGISTER LV-024); FIXED (0137) |
| X-7 | Recovery of SUBMITTED cases reads 100 unordered rows and filters live leases in memory | low | 03 | new |
| X-8 | Intake cleanup and held-batch join retry the same first N rows; permanent failures block the rest | low | 02 | new (likely) |
| X-9 | Final retention purge does not lock the case. A next batch arriving at the same time can have its new originals erased, and the lifecycle save overwrites the batch reset | medium | 07 / 04 | new (likely) |
| X-10 | `lockForUpdate` silently does nothing outside a transaction. Retention, empty-case expiry, intake expiry, watched folder and polling run without one; `DeliveryApprovals` (TransactionTemplate) and every staged step (REQUIRES_NEW) do open one | medium | 04 / 02 / 07 | partly known (02 S11, 04 S6, 05 #6). The full picture is new |
| X-11 | The "reload then copy fields" save pattern defeats `@Version` in every JPA adapter: documents, artifacts, lifecycles and findings outside decisions | medium | 12 (04, 07) | known for packages (04 S3) and connections (06 S2). New for the others |
| X-12 | The duplicate-file and next-batch checks are check-then-insert: no unique `(package, sha256)`, and `openBatch` accepts two batches at once. This matters for the planned fingerprint check | medium | 02 | new |
| X-13 | The AI server's own context length decides how much of a page the model sees (since 0139 the request sends none); input cut by the server is not detected | medium | 01 | new (likely) |
| X-14 | The PDF password is cleared, but `new String(password)` makes an immutable copy that cannot be cleared | low | 02 / 10 | new |
| X-15 | A purge or cleanup that always fails writes a failure audit row every sweep (every 15 min) for ever | low | 11 / 07 | new (likely) |
| X-16 | The per-node `dispatchFailures` map keeps an entry for a case whose retry later succeeds on another node | low | 03 | new |

Checked and already well covered (skipped): review queue 250 (05, SUSPECTS), health 250 (09 #6), Cases list 5,000 (13a S5), review items 500 (13a S4), `X-Forwarded-Proto` (02 S13), tokens in `sessionStorage` (10 #10), outbox growth (03 S6, 12), sign-in test map (10 #13), polling without a transaction (02 S11), approve not one transaction (04 S6), connection lost update (06 S2), policy without version (08 S7), tenant-profile model pin (01 AI #7). Also checked: `oidcSecurityFilterChain` (`API/security/SecurityConfig.java:87-95`) is known from review. Today every controller maps under `/api/v1/**`, including `BrandingController` and `CaseFieldCheckController`, which use method-level paths. Actuator exposes only health. The CORS default is empty. Logs print exception types, never messages or values. Records that hold secrets override `toString` (`install/InstallDb.java:64`, `ModelServerCheck.java:34`). Content responses send `no-store`.

## Findings

### X-1 Plain copies of customer content in the OS temp folder: full list (high, checked)
- **Fixed in 0144:** every copy below now goes to the one work folder (`INF/pdf/WorkFolder.java`; setting `securedoc.work-folder.path`, owner-only, one subfolder per server, emptied at start and swept every 15 min of anything older than 12 h by `API/config/WorkFolderConfig.java`). PDFBox scratch files too (`WorkFolder.pdfScratch`), and Tomcat's upload parts (multipart location `<work>/<server>/uploads`). Upload and polling copies are encrypted with a key held in memory only (`INF/pdf/SealedWorkFile.java`). The upload leak is fixed (`API/upload/MultipartUploadContent.java`). The notes below describe the state before 0144.
- **Regression fixed (P1-A S1):** the turned-text reading (on by default) made its page image and OCR output in the OS temp folder and ignored a failed delete. It now uses the work folder (`INF/redaction/TesseractTurnedLines.java:59,89`) and logs `TEMP_FILE_DELETE_FAILED component=turned-lines` (`:182-185`). **Guard:** `WorkCopiesStayInTheWorkFolderTest` (infrastructure tests) fails when any main code makes a temporary file or folder without naming its folder, or reads `java.io.tmpdir` outside `WorkFolder`.
- **Work folder space measured (P1-A S9):** the intake gate's safety stop measures the work folder too (`API/intake/IntakeGateConfig.java:39-41`), so a folder batch stops before the work folder's disk fills; the Support page shows it as "Folder: work" (missing or not writable: down; over 90 % full: problems; not needed to start), `API/config/WorkFolderConfig.java:60-71`. IN USE. Test: WorkFolderSpaceTest.
Known from review, which said copies are never swept after a crash. New facts:
- **Every PDF step makes its own plain copy.** `PdfBoxTempFileSupport.stage` copies the plain stream to `Files.createTempFile` (`INF/pdf/PdfBoxTempFileSupport.java:26-29`) and opens it with `IOUtils.createTempFileOnlyStreamCache()` (`:30`, `:42`). Outputs are saved into their pre-created work file through a stream (`saveInto`, `:54-59`, task 0155), so the file keeps its safe name and rights and PDFBox does not warn about overwriting it. PDFBox scratch files hold decoded streams in the same folder. Callers: intake validation (`INF/intake/PdfBoxIntakeValidationAdapter.java:29`), identity (`PdfBoxFileIdentityAdapter.java:37`), text (`extraction/PdfBoxTextExtractionAdapter.java:49,101`, `HybridPdfTextExtractionAdapter.java:88,117`), page images (`PdfPageImageAdapter.java:27,45`), review pictures (`review/PdfBoxReviewPageRenderAdapter.java:84`), redaction source and output (`redaction/PdfBoxBurnFlatRedactionAdapter.java:109,150`), verification (`PdfBoxRedactionVerificationAdapter.java:84`), routing and split output (`routing/PdfRoutingMarkerDetectionAdapter.java:73`, `PdfBoxDerivedPdfBuilderAdapter.java:28,39`). Normal path: deleted on close. Crash: left behind.
- **Decrypted copies of password-protected PDFs.** `INF/intake/PdfBoxDecryptionAdapter.java:37-44` writes the encrypted input (`lexavault-decrypt-in-`) and a decrypted copy with all security removed (`lexavault-decrypt-out-`). The plaintext of a file the sender protected sits in temp until `Copy.close` (`:73-75`).
- **OCR writes the page image and the recognised text.** `INF/ocr/TesseractOcrAdapter.java:188-192` (`page.png`) and the Tesseract `result.tsv` output. Deleted in `finally` (`:102`). On a timeout the process is force-killed (`:70`), and on Windows its files can still be locked when the delete runs.
- **Uploads are written twice before storage.** Tomcat spools any part over 4 KB to its own temp folder (`backend/securedoc-api/src/main/resources/application.yml:53`, `file-size-threshold: 4KB`). Then `MultipartUploadContent.from` copies it again (`API/upload/MultipartUploadContent.java:37-40`). Scanner uploads: `RequestBodyUploadContent.java:34`.
- **Leak on the normal path:** if the copy fails, `MultipartUploadContent.from` throws without deleting the temp file (`:42-43`). `RequestBodyUploadContent` does delete in the same case (`:48-53`).
- **No sweep exists.** Searched for `lexavault-`, `securedoc-upload`, `securedoc-ocr`, `sweep.*Temp`: only `UnrecordedFileSweepAdapter`, and it covers storage, not temp. None of these copies is encrypted.
- **OUT OF DATE comment:** `INF/storage/FileEncryption.java:23-24` says "No plain copy is ever written." **Fixed in 0143.**
- Map 15 (`map 15-leftovers`) describes staging and delete-on-close but not the crash case, decryption, OCR or the double upload copy.

### X-2 Scan Bridge plain PDFs on the workstation (medium, checked)
- **Partly fixed in 0144:** `ScanSessionService.sweepFolders` deletes work-folder entries no session owns (older than `work-sweep-max-age-hours`, 12) and problem-folder files (older than `problem-retention-days`, 7), at start and every 15 min. ATTENTION_REQUIRED scans are kept: never deleted automatically (owner 30 Nov 13:48).

_Review 2 (29 Nov): the problem folder is written only by `ScannerSimulatorService`; the real scanner path never writes there. The ATTENTION_REQUIRED part stands._
- Defaults `work-path` and `problem-path` (`BR/resources/application.yml:62-63`). Scans are kept there as plain PDFs until LexaVault accepts them.
- `purgeExpiredTerminalSessions` removes only SUBMITTED and CANCELLED sessions (`BR/java/com/securedoc/platform/scanbridge/service/ScanSessionService.java:464-475`). ATTENTION_REQUIRED scans keep their PDF with no time limit.
- `moveToProblem` keeps rejected files as `<id>.rejected` plus `.reason.txt` (`ScannerSimulatorService.java:311-316`). Nothing ever deletes the problem folder (searched for `Files.delete` in the bridge).
- Defaults also: `mode: SIMULATOR` (`:45`, already 02 O4), `tenant-id` = the demo entity (`:40`).
- Map 02 covers the bridge flow, not its on-disk content.

### X-3 Polling staging folder is fixed and shared (low, checked)
- **Fixed in 0144:** polling copies are sealed files in the server's own work folder (`HttpPollingSourceAdapter.retrieveDocument`).
`INF/intake/polling/HttpPollingSourceAdapter.java:46` uses `<java.io.tmpdir>/lexavault-polling-staging`, created with default permissions (`:89`). Files are deleted on the normal path (`:105`, and the cleanup at `:109`).
- On a Linux host with a shared `/tmp`, another local account can create that folder first and own it. It cannot read the files (0600), but it can swap them after the SHA-256 was taken (`:89-106`).
- On Windows, temp is per user.
- Crash: left behind (see X-1).

### X-4 Retention purge can stop for every entity (high, checked)
- `RetentionPurgeScheduler.java:48` (`API/lifecycle`) runs `limit 100` every 15 min.
- The queries cover all entities, oldest first: `findDueRedacted ... order by redactedDeleteAt asc` and `findDueFinal ... order by updatedAt asc` (`INF/persistence/repository/SpringDataPackageLifecycleRepository.java:17,20`).
- The loop then skipped cases in memory: not terminal, master export open or any export open, and caught failures. **Fixed in 0137:** the status is in the SQL (`SpringDataPackageLifecycleRepository.java:23-61`), the sweep pages past rows skipped for an open export (`APP/lifecycle/service/PackageLifecycleService.java:462-511`), and a failing row backs off (`:486-496`).
- A skipped or failed case is not changed, so it stays at the front. With 100 such cases (a paused destination, cases sent back to Review, a file that always fails to erase), nothing behind them is ever purged, in any entity. Nothing tells IT.
- Map 07 #2 has the per-case skip, but not this blocking.

### X-5 Empty-case expiry: first 100, then filter (medium, checked)
- `JpaPackageRepositoryAdapter.findEmptyCasesCreatedBefore` (`INF/persistence/adapter/JpaPackageRepositoryAdapter.java:93-99`) takes `PageRequest.of(0, limit)` CREATED cases, oldest first. Only then does it `.filter(pkg -> pkg.documentCount() == 0)`.
- The caller limit is 100 (`API/lifecycle/EmptyCaseExpiryScheduler.java:32`). `EmptyCaseExpiryService.java:74-121` also skips API_SUBMISSION cases and entities whose cut-off comes later. **Fixed in 0137:** no documents and not API_SUBMISSION are in the SQL (`SpringDataDocumentPackageRepository.java:48-64`), and the run pages past cases not yet due.
- 100 old CREATED cases that have files but were never submitted (an abandoned New case) stop all expiry for good.
- Those abandoned cases also never get a delete time (times are set only at delivery or failure, 07 #1). Their originals stay for ever.
- Map 04 F7 describes the flow, not the cap.

### X-6 Export attention lists stop at 500 (medium, checked)

_Review 2 (29 Nov): not new; it was 03 S10, merged in REGISTER as LV-024._
- `LIST_LIMIT = 500` (`APP/pipeline/ExportJobService.java:101`) was used by `waitingForYou`, `needsIt` and `needsItGroups`, and `retryGroup`, which filtered destination and code in memory after the cap. **Fixed in 0137:** totals and counts per code from SQL (`JdbcPipelineJobRepository.java:348-376`), each group lists at most 500 of its own jobs (`ExportJobService.java:262-282`, `:294-325`) and the screens say "Showing 500 of N"; `retryGroup` reads every job of the group (`:416-434`).
- SQL: `ORDER BY updated_at, queue_seq LIMIT :limit` (`INF/pipeline/JdbcPipelineJobRepository.java:343-344`).
- When a destination is down for a day, more than 500 jobs is likely. Group counts are then too low and "Retry group" retries only the part it saw. Nothing on screen says the list is cut.
- Not in map 06.

### X-7 SUBMITTED recovery reads 100 unordered rows (low, checked)
- `PackageProcessingRecoveryScheduler.recoverSubmitted` calls `findByStatus(SUBMITTED, batchSize)` (`API/processing/PackageProcessingRecoveryScheduler.java:95`). That is `PageRequest.of(0, limit)` with no sort (`JpaPackageRepositoryAdapter.java:119-120`). Cases with a live lease are then skipped in memory (`PackageProcessingRecoveryScheduler.java:108-109`).
- The other two recovery queries filter in SQL (`INF/processing/JdbcPackageProcessingLeaseAdapter.java:126-149`).
- On a busy node with more than 100 SUBMITTED cases, an orphan may not be seen until the queue drains.

### X-8 Intake maintenance: blocked first rows (low, likely)
- `findExpiredCleanupPending(limit)` is ordered by `expiredAt` (`INF/persistence/repository/SpringDataExternalIntakeRepository.java:23`). A cleanup that always fails stays first (`APP/intake/external/ExternalIntakeMaintenanceService.java:159-160`, `:182-188`).
- `held.waiting(limit)` rows that stay WAITING are tried again first (`:125-136`).
- The ordering of `waiting()` was not read.

### X-9 Final purge races a next batch (medium, likely)
- Steps: the purge checks the case is terminal (`PackageLifecycleService.java:482`), then calls `erasure.eraseCaseFiles` for the whole case (`:567`), then `lifecycle.markFinalPurged` and `save` (`:383-384`). It takes no lock on the case and no transaction.
- A COMPLETED case accepts a next batch (`DocumentPackage.takesNextBatchNow`, 02 S2). `startNextBatch` clears the purge marks and delete times (`domain/.../lifecycle/PackageLifecycle.java:152-163`).
- If a batch joins between the check and the erase, the new originals are erased. The purge's save then writes back the old lifecycle with `purgedAt` set (the lifecycle adapter copies every field, `INF/persistence/adapter/JpaPackageLifecycleRepositoryAdapter.java:30-40`), and the case is hidden from the dashboard.
- By contrast, case-field erasure does take a lock "so new cases don't join meanwhile" (`INF/erasure/LexaVaultErasures.java:72-75`).

### X-10 Locks that do nothing (medium, checked)

_Review 2 (29 Nov): narrowed. `DeliveryApprovals` uses a TransactionTemplate (`DeliveryApprovals.java:120,137`) and staged steps run in REQUIRES_NEW transactions (`ApplicationServiceConfig.java:901-913`). Fix only the paths named above; there are 12 `@Scheduled` methods in 10 classes._
- `JpaPackageRepositoryAdapter.lockForUpdate` returns without locking when there is no read-write transaction (`:65-69`; the comment at `:59-63` admits this for watched folder and polling).
- Transactions come only from `@Transactional` controllers (38 classes, all API or persistence). The application services are plain beans. None of the 13 `@Scheduled` jobs opens one: retention, empty-case expiry, intake expiry, watched folder, polling, recovery, notices.
- So every scheduled path reads, checks and writes as separate statements, and the case-row lock that upload relies on (`APP/service/UploadDocumentService.java:102`) protects it only against other request paths.
- Already raised one by one: 02 S11, 04 S6, 05 #6.

### X-11 `@Version` defeated by reload-then-copy saves (medium, checked)
- The same `save` shape appears in `JpaDocumentRepositoryAdapter.java:26-35`, `JpaArtifactRepositoryAdapter.java:26-35`, `JpaFindingRepositoryAdapter.java:31-40` (outside `saveDecisionIfPending`) and `JpaPackageLifecycleRepositoryAdapter.java:30-40`. Each re-reads the current row and copies the domain object onto it.
- Outside one transaction (X-10), the version is never compared, so the last writer wins.
- Only the finding decision path guards against this (`:46-59`). Map 04 S3 covers packages only.

### X-12 Duplicate-file and next-batch checks race (medium, checked)
- `CaseBatchIntake.receivedBefore` and `alreadyRecorded` compare SHA-256 values in memory (`APP/intake/batch/CaseBatchIntake.java:159-164`, `:213-223`). Then `recordFile` inserts (`INF/intake/JdbcCaseBatchStore.java:271-279`).
- `idx_case_batch_files_fingerprint` is not unique (`backend/securedoc-infrastructure/src/main/resources/db/changelog/094-case-batches-versions.xml:56-58`).
- `openBatch` handles "Two batches for one case at once" by taking the next number (`JdbcCaseBatchStore.java:250-267`).
- With X-10, two arrivals of the same file (watched folder plus push, or two polling nodes) can both pass.
- For the planned duplicate-file fingerprint check: it needs a unique key or an advisory lock that also works outside a transaction, not a read-then-insert.

### X-13 AI prompt may be cut without notice (medium, likely)
- Before 0139 `ollama-context-window-tokens` defaulted to 0, so no `num_ctx` was sent and Ollama used its own default context. **0139:** the setting is gone; the connector sends no context length at all (`AI/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:366-376`); it is the AI server's own setting (the local start gives a local Ollama `OLLAMA_CONTEXT_LENGTH` 8192, `Start-LexaVault-Local.ps1:65`).
- One page is sent whole, with no character cap per page (the 14,000 cap applies to batches, `AI/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:268`).
- A server may cut long input on its own. **0139:** the prompt token count (`usage.prompt_tokens`) is logged (`AI/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:635-640`) but never compared, and only `finish_reason` "length" on the output is checked (`:445-448`; it makes the answer unusable, so the page goes to a person).
- A dense page could lose the instructions or part of the text, so values are missed and nobody is told. The rule reader still runs.
- Map 01 (`map 01-detection/02-ai-reader`) lists the setting, not the risk. How a server cuts the input was not tested here. Still open after 0139.

### X-14 PDF password copied into a String (low, checked)
`PdfPasswordPart` clears its arrays (`API/intake/external/PdfPasswordPart.java:50,55`), but `PdfBoxDecryptionAdapter.java:39` passes `new String(password)` to PDFBox. That copy stays in the heap until garbage collection. Map 02 (`map 02-intake`) says "cleared after use".

### X-15 Failure audit every sweep (low, likely)
- The retention purge (`PackageLifecycleService.java:365`, `:429`; since 0137 a failing row backs off 15 min doubling to 24 h, `:486-496`, so far fewer rows), intake cleanup (`ExternalIntakeMaintenanceService.java:183-188`) and held join (`:137-142`) write a `recordFailure` row on each try.
- Combined with X-4 and X-8, one stuck case adds about 96 audit rows a day to `audit_records`, which only grows (12).

### X-16 `dispatchFailures` map (low, checked)
`API/processing/InProcessPackageProcessingDispatcher.java:49,202-209`: counts are per node, and an entry is removed only on success on this node (`:164`) or at the stop. An entry stays when the case's retry later succeeds on another node, so it grows slowly in a cluster. Also, the per-node count means a case retried across nodes can need more than `maxDispatchAttempts` failures before it stops.

### X-17 A component Spring can't make stops the whole app, and only whole-app tests see it (fixed, P1-A S3 CI)
- A second constructor added for a test (`LocalFileStorageAdapter`, the free-space seam) without `@Autowired` left Spring with no constructor to choose ("No default constructor found"): every whole-app PostgreSQL test failed in CI (run 50628813708) while the module suites passed.
- Guard: `BeansCanBeMadeTest` (api) scans every `com.securedoc` component; each needs one constructor, or exactly one marked `@Autowired` (a constructor without parameters is not enough: Spring would take it silently). Fixed: `@Autowired` on `LocalFileStorageAdapter`'s public constructor (`INF/storage/LocalFileStorageAdapter.java:59`).

## Files read for this review
Code: the files named above, plus `application.yml`, `application-local.yml`, the logback files, `SecurityConfig.java`, the AI adapters and parser, `FocusedReviewService.java` (cap section), `JpaAuditQueryPortAdapter.java`, `StoredNotices.java`, `JpaOperationsReadAdapter.java` (dashboard), `frontend/securedoc-ui/src/api/client.ts:716-727`, `studio/data.ts:246-261`, and `api/auth.ts` (storage use). Searches: `createTempFile|tmpdir`, `PageRequest.of|LIMIT|setMaxResults`, the cap constants, `@Version|FOR UPDATE`, `@Transactional`, `@Scheduled`, `getHeader|@RequestHeader`, secret fields and logs, `ConcurrentHashMap` fields, `localStorage|sessionStorage`, `CacheControl`.
