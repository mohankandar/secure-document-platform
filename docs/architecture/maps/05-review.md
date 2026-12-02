# Map: Review and manual redaction (backend)
_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

Paths are relative to `/tmp/sdp`. Short prefixes used below:
`API` = `backend/securedoc-api/src/main/java/com/securedoc/platform/api`,
`APP` = `backend/securedoc-application/src/main/java/com/securedoc/platform/application`,
`DOM` = `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain`,
`INF` = `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure`,
`CL` = `backend/securedoc-infrastructure/src/main/resources/db/changelog`,
`UI` = `frontend/securedoc-ui/src`.
`FRS` = `FocusedReviewService`, `MFS` = `ManualFallbackService`, `RPPS` = `ReviewPagePreviewService`.

## What this area does (plain English, 5-15 lines)
When LexaVault is not sure about something it found (a low score, no place on the page, a page it could not read, or the entity says "send everything to a person"), the item waits in **Review**. A case waiting there has status PENDING_REVIEW (or IN_REVIEW).
The Review screen asks the backend for the list of waiting items (the "queue"), shows each item's page as a picture (with things already decided blacked out), and shows the text that was found.
For each item a person chooses **Redact** (confirm, possibly after moving the box) or **Keep visible** (dismiss). "Redact all like this" is only the screen calling Redact once per item; the backend has no bulk call.
A **page to check** (an unreadable page, or a page the second/final check sent back) is decided only with "I have reviewed this page", and the person can draw any number of boxes on it. Each box becomes its own redaction.
When the last waiting item of the case is decided, the case goes back to processing by itself (redaction, checks, export). There is no "Submit review" button in the product flow.
Two people deciding the same item: the first wins; the second gets one fixed answer (409 REVIEW_ALREADY_DECIDED) and the screen moves on.
A person may also **reject** the case from Review (fixed list of reasons); nothing is then exported.
**Manual fallback** ("continue by hand") is a separate path for a stopped case (**0151, owner rule:** whatever step stopped it, as long as the document file itself opens): a person looks at every page, draws boxes, ticks "I reviewed it", and the normal redaction pipeline then runs on those boxes.
There is also an **old review-task API** (`/review-tasks`, `/findings/...`) from before V1. No screen calls it, but it is still switched on and reachable.

## Main flows

### Flow A: show the Review queue
1. Screen: `UI/studio/data.ts:232-236` `useReviewQueue` calls `GET /api/v1/review-items?limit=500` every 5 s (no `packageId`; a case filter `?case=` is applied in the browser).
2. `API/controller/FocusedReviewController.java:61-76` `list` (capability MANUAL_REVIEW, line 62) → `FRS.execute(tenantId, packageScope, limit)`; answer has `Cache-Control: no-store` (line 72-74) because it carries found text.
3. `APP/review/service/FocusedReviewService.java:95` limit is clamped to 1..100 (so the screen's 500 becomes 100).
4. `FRS:104-107` loads either the one named case or `packageRepository.findInReview(tenantId)`: every case of the entity in PENDING_REVIEW or IN_REVIEW, chosen in SQL, oldest first, no cut-off (Task 0135, LV-001; `APP/port/out/PackageRepository.java:41-53`, `INF/persistence/adapter/JpaPackageRepositoryAdapter.java:82-90`, `SpringDataDocumentPackageRepository.java:39-40`). Each case comes with its documents.
5. `FRS:113-130` keeps cases in PENDING_REVIEW/IN_REVIEW (needed for the one-case path), takes the documents from the loaded case (`FRS:117-118`; read once, Task 0135), then every finding with status DETECTED and page >= 1 → `toSummary` (`FRS:315-347`).
6. `FRS:132-142` sort: case priority (Task 0073, Urgent/Normal/Low via `CasePriorityService`, wired at `API/config/ApplicationServiceConfig.java:1144`), then case created time, case id, document id, page, finding id.
7. `FRS:144-147` adds the entity's `autoRedactThreshold` and the found text for the returned items only (`FRS:154-168` → `ReviewFoundTextReader.read`, `APP/review/service/ReviewFoundTextReader.java:52-73`).
8. DTO mapping `FocusedReviewController.java:149-213` flattens ids to strings; `toString()` never prints found text (lines 157-160, 180-185, 206-210).

### Flow B: show the page picture of an item
1. Screen: `UI/studio/Review.tsx:460` → `UI/api/client.ts:880-905` `GET /review-items/{findingId}/page-preview`.
2. `FocusedReviewController.java:78-95` (MANUAL_REVIEW) → `RPPS.execute` (`APP/review/service/ReviewPagePreviewService.java:70-160`).
3. `RPPS:79-83` item must still be DETECTED, else REVIEW_ALREADY_DECIDED (Task 0023); `RPPS:89-93` case must be in review, else IllegalStateException (409 INVALID_STATE via `API/exception/GlobalExceptionHandler.java:313-319`).
4. `RPPS:95-104` uses the stored ORIGINAL artifact; `RPPS:107-129` blacks out every CONFIRMED/REDACTED finding of that page; if one of them has no box, the preview is refused (fail closed, `RPPS:115-125`).
5. `INF/review/PdfBoxReviewPageRenderAdapter.java:40-71` renders one page at 144 DPI (line 32), paints black boxes with 2 px padding (lines 33, 73-90). Audit `REVIEW_PAGE_PREVIEWED` (`RPPS:150-153`). Headers carry page number and pixel size (`FocusedReviewController.java:91-93`).

### Flow C: Redact (confirm) or Keep visible (dismiss) one item
1. Screen: `UI/studio/Review.tsx:139-140` (single) and `Review.tsx:164-177` ("Redact all like this": one `confirm` call per item, same type and same case, rule in `UI/studio/reviewRules.ts:42`).
2. `FocusedReviewController.java:97-115` (FINDING_DECISION) → `resolve` (lines 117-141) builds `ResolveReviewItemCommand` (`APP/review/command/ResolveReviewItemCommand.java:12-40`; a box must have all four numbers, line 32).
3. `FRS.execute(ResolveReviewItemCommand)` `FRS:180-237`:
   - not DETECTED → REVIEW_ALREADY_DECIDED (`FRS:185-188`);
   - case not in review → REV_002 (`FRS:194-196`);
   - a "page to check" (UNREAD_PAGE) is refused here, REV_004 (`FRS:198-201`, Task 0074);
   - a box that differs from the stored one is recorded as placed by a person (`FRS:205-206`, `Finding.placeByPerson` `DOM/finding/Finding.java:145-155`, Task 0105);
   - Redact without a box → REV_006 (`FRS:210-212`); Keep visible needs no box;
   - decision saved with `saveDecisionIfPending` (`FRS:175-177`, `INF/persistence/adapter/JpaFindingRepositoryAdapter.java:48-60`) BEFORE any audit (`FRS:217-219`, Task 0023);
   - audits `FINDING_BOUNDING_BOX_UPDATED` (if moved), `FINDING_CONFIRMED` / `FINDING_DISMISSED` with the case id (`FRS:220-233`);
   - `resumeWhenDecided` (`FRS:291-313`).
4. Answer: `{findingId, packageId, status, processingResumed}` (`FocusedReviewController.java:136-140`).

### Flow D: "I have reviewed this page" (page check, drawn boxes)
1. Screen: `UI/studio/Review.tsx:137` → `UI/api/client.ts:920-923` `POST /review-items/{id}/page-checked` with `{reviewed:true, boxes:[...]}`.
2. `API/controller/ReviewPageCheckController.java:43-64` (FINDING_DECISION, line 44). Boxes are validated (`:66-76`: width/height > 0 and inside the page, else REV_006). The whole step runs in one transaction (`:53-54`); an optimistic-lock clash becomes REVIEW_ALREADY_DECIDED (`:55-58`).
3. `FRS.checkPage` `FRS:248-288`: `reviewed` must be true (REV_004, `:251`); at most 200 boxes (`:240`, `:252-254`); item must be DETECTED (`:257`) and UNREAD_PAGE (`:258-260`); case in review (`:265-267`).
4. Each box → a new finding of type UNREAD_PAGE, confidence 1, detector `review-page-check`, path PAGE_CHECK, placement "drawn by" the person, status CONFIRMED (`FRS:269-279`), saved with `saveAll` (`:280`).
5. The page item itself is DISMISSED ("Page reviewed by hand", `:278`) and saved with `saveDecisionIfPending` (`:279`); audit `REVIEW_PAGE_CHECKED` with page number and box count only (`:280-282`); then `resumeWhenDecided` (`:283-284`).

### Flow E: the case goes on after the last decision
1. `FRS:291-313` `resumeWhenDecided`: if no finding of the case is DETECTED (`FRS:361-365`), the case is set to PROCESSING (`DOM/document/DocumentPackage.java:163-169`) with a guarded status change from PENDING_REVIEW/IN_REVIEW (`FRS:299`). If a rejection won the race, REV_002 (`FRS:300-302`, Task 0071).
2. Audit `PACKAGE_PROCESSING_STARTED` (`FRS:303-305`), then `PackageProcessingDispatcher.dispatch(TriggerPackageProcessingCommand)` (`FRS:307-308`). The staged pipeline then re-queues REDACT jobs (border: pipeline map; `APP/processing/service/StagedProcessingService.java:911-932`, Task 0112 re-run after `HELD_FOR_A_PERSON`/`WAITING_FOR_REVIEW`, `:800-808`).

### Flow F: one review stop per case (Task 0119), as seen from Review
1. Before a case first stops for a person, the gate makes every REDACTING document run its REDACT job in this cycle (`StagedProcessingService.java:902-905`, `:943-967`).
2. A document with items for a person does not get redacted; instead `redactDocument.checkBeforeReview` runs the final check (and second check if on) on a trial file with the waiting items covered as proposed (`StagedProcessingService.java:778-783`; `APP/redaction/service/DocumentRedactionService.java:207-266`). What they find is added to the SAME review as "pages to check". The other documents are redacted and checked (their final check may also hold pages).
3. When the last REDACT run ends, the case goes to Review once (`StagedProcessingService.java:906-909`).
4. After the review, redaction runs again; pages "finished by a person" are not read again (`DocumentRedactionService.java:187-205`, `:467-476`). "Finished" = a finding a person decided (read from the audit trail through `AuditQueryPort.findingsDecidedByAPerson`, actions FINDING_CONFIRMED/FINDING_DISMISSED/FINDING_BOUNDING_BOX_UPDATED/REVIEW_PAGE_CHECKED, `APP/port/out/AuditQueryPort.java:17-27`, `INF/audit/JpaAuditQueryPortAdapter.java:44-61`), a box a person placed, or a dismissed page check.
5. A value still found on a finished page stops the document (our defect, LV-RED-002), it is not sent back to Review (`DocumentRedactionService.java:614-616`). A value on a page nobody looked at still goes to a person — so a **second stop is still possible** for pages nobody saw (see Suspects).

### Flow G: reject the case from Review (Task 0071)
1. Screen: `UI/studio/Review.tsx:281`, `:603` and `UI/studio/CaseDrawer.tsx:130` → `UI/api/client.ts:813-815` `POST /packages/{id}/review/reject {reasonCode}`.
2. `API/controller/RejectCaseController.java:34-41` (MANUAL_REVIEW, `@Transactional`) → `APP/review/service/RejectCaseService.java:58-77`.
3. Reason must be one of the fixed codes LV-REV-010..014 (`RejectCaseService.java:60-61`, `DOM/review/RejectionReason.java`), case row locked (`RejectCaseService.java:62`), case must be PENDING_REVIEW/IN_REVIEW (`:32-34`, `:65`), guarded status change (`:68`), open stage jobs removed (`:70`), rejection saved (`:71`), keep-time recorded as for a stopped case (`:72`, border: retention), audit `PACKAGE_REJECTED` (`:74-75`).

### Flow H: manual fallback (continue by hand)
1. Screen: case drawer asks eligibility (`UI/studio/CaseDrawer.tsx:45`) → `GET /packages/{id}/manual-fallback/eligibility` (`API/controller/ManualFallbackController.java:67-82`, MANUAL_REVIEW). Not eligible is answered 200 `{eligible:false, reason}`. **0151:** the answer also has `itReference`, the reference of the case's latest Support incident (`MFS.itReference` `ManualFallbackService.java:156` → `ProcessingIncidentService.latestReference` `APP/technical/service/ProcessingIncidentService.java:159`), shown on the case panel as "IT has been told (reference R-…)" (map 13a).
2. Start (`UI/studio/caseActionRunner.ts:39`) → `POST .../start` (`ManualFallbackController.java:82-91`) → `MFS.execute(ManualFallbackCommand)` `APP/manual/service/ManualFallbackService.java:112-132`: re-checks eligibility (**0151:** `checkEligibility` `ManualFallbackService.java:170`: case FAILED; at least one FAILED document; every other document PROCESSED, else "a step on this case is still running"; per failed document the original still stored and **opened** (`openedPages` `:205`, through the storage port and `OriginalPdfPagesPort`, PDFBox adapter `INF/intake/PdfBoxOriginalPdfPagesAdapter.java`): missing, damaged, password-protected or no pages → LV-REV-008 "This case can't be continued by hand: the document itself can't be opened (…)"; no DETECTED finding. The `AI_ANALYSIS` condition is gone. A document that stopped before its pages were read takes them from the original (`Document.knowPagesFromOriginal`, `DOM/document/Document.java:208`, called at `ManualFallbackService.java:134`); the audit names the real failed stage (`failedStage` `:243`)), sets FAILED documents to REDACTING and the case to IN_REVIEW (`DocumentPackage.java:298-304`), marks the Support incident (`:122`), audits `BUSINESS_MANUAL_FALLBACK_STARTED` (`:124-128`).
3. Workbench `UI/studio/support/ManualCase.tsx`: `GET .../manual-fallback` (`ManualFallbackController.java:93-100` → `MFS:174-178`, `buildDetail` `ManualFallbackService.java:289-307`), page pictures `GET .../documents/{d}/pages/{n}/preview` (`ManualFallbackController.java:102-118` → `APP/manual/service/ManualFallbackPagePreviewService.java:66-109`, confirmed boxes blacked out).
4. Draw a box `POST .../regions` (REDACTION_ADJUST; `ManualFallbackController.java:120-133` → `MFS:181-219`): document must be REDACTING in this case, page inside the document, type enabled by entity policy, box inside the page; creates a CONFIRMED finding with detector `MANUAL_FALLBACK` (`MFS:61`, `ManualFallbackService.java:206-213`), placement "drawn by" (Task 0105), audit `BUSINESS_MANUAL_FALLBACK_REGION_ADDED`.
5. Remove a box `DELETE .../regions/{findingId}` (REDACTION_ADJUST; `ManualFallbackController.java:135-145` → `MFS:223-242`): only an active MANUAL_FALLBACK box of this case; status set to OVERRIDDEN (`DOM/finding/Finding.java:206-213`); audit `..._REGION_REMOVED`.
6. Submit `POST .../submit {reviewAttested}` (REVIEW_SUBMIT; `ManualFallbackController.java:147-157` → `MFS:245-287`): attestation must be true (REV_004), originals present, no DETECTED finding, no confirmed finding without a box; case to PROCESSING with guarded change from IN_REVIEW (`ManualFallbackService.java:275-279`); incident marked submitted; audit `..._SUBMITTED`; pipeline dispatched once (`:285-286`). Answer 202.
7. "Is a fallback active?" is decided by finding a `BUSINESS_MANUAL_FALLBACK_STARTED` audit row for the case (`MFS:333-337`, `ManualFallbackPagePreviewService.java:111-115`), together with status IN_REVIEW.

### Flow I: old review-task API (not used by any screen)
1. `API/controller/ReviewController.java` `/api/v1/review-tasks` create (`:54-70`), assign (`:72-88`), start (`:90-106`), complete (`:108-126`) → `APP/review/service/ReviewWorkflowService.java`.
2. `API/controller/FindingReviewController.java` `/api/v1/findings/{id}/confirm|dismiss|bounding-box` (`:47-113`) → `APP/review/service/FindingReviewService.java`, requires an IN_PROGRESS task assigned to the caller (`:117-147`).
3. Frontend client keeps the methods but marks them "Legacy review endpoints (not used by the V1 workbench)" (`UI/api/client.ts`); search below shows no caller. **Removed in 0143.**

## Features and rules
- **Queue = DETECTED findings of cases in review** — only items still waiting, page >= 1, in PENDING_REVIEW/IN_REVIEW cases. `FRS:113-130`. IN USE (Review screen). Test: `ReviewFoundTextReaderTest.queueAddsTheTextOnlyToTheItemsItReturns`; `ReviewQueueAllCasesPostgresTest` (Task 0135: a case in Review after 300 finished cases is listed and counted; both review statuses and no other; another entity's cases not listed; 100 items returned while `totalItems` counts all).
- **Queue limit 1..100** — `FRS:95`. IN USE. The screen asks 500 (`UI/studio/data.ts:234`): OUT OF DATE between screen and backend; see Suspects. Test: `ReviewQueueAllCasesPostgresTest.theReturnedItemsStayCappedAt100WhileTheCountHasThemAll`.
- **Case scope filter (`packageId` query param)** — `FocusedReviewController.java:65-70`, `FRS:104-106`. NOT CALLED by screens: the only caller `useReviewQueue` passes no packageId (`UI/studio/data.ts:234`; search `git grep -n listReviewItems frontend/securedoc-ui/src`). No test found.
- **Urgent cases first** — Task 0073. `FRS:85-89`, `:132-142`. IN USE (wired `ApplicationServiceConfig.java:1150`). Test: `ReviewQueueAllCasesPostgresTest.urgentCasesComeFirstThenTheOldestCaseFirst` (Task 0135).
- **Why a person is asked (held reason)** — `ReviewReason` LOW_CONFIDENCE / LOCATION_UNCERTAIN / POLICY_REVIEW (`APP/review/model/ReviewReason.java:4-8`), worked out at read time from the box and the CURRENT policy (`FRS:316-329`), plus `foundBy` paths (Task 0064, `FRS:337`) and `secondCheck` kinds (Task 0083/0099, `FRS:350-359`; final-check kinds prefixed `FINAL`). Shown by `UI/studio/Review.tsx:362-374`. IN USE. SUSPECT: the reason is a reconstruction, not the stored reason (see Suspects). The stored `person_reason` (Task 0105) is never shown. Test: `FocusedReviewControllerSerializationTest` (shape only).
- **Found text with the same line around it** — max 200 chars, 40 chars context, never across a line, artifact max 20 MB, fail closed on any doubt, logs carry reason codes only. `ReviewFoundTextReader.java:37-39`, `:75-106`, `:108-147`. IN USE. Test: `ReviewFoundTextReaderTest` (10 tests: slice rules, page-count mismatch, artifact count, read error, gone artifact).
- **Found text never in logs** — redacted `toString()` on `ReviewFoundText`, `ReviewItemSummary`, response DTOs. `APP/review/result/ReviewFoundText.java`, `ReviewItemSummary.java`, `FocusedReviewController.java:157-212`. IN USE. Test: `FocusedReviewControllerSerializationTest.foundTextIsSerializedForTheBrowserButNeverAppearsInToString`.
- **Page preview masks decided items** — CONFIRMED/REDACTED boxes on the page are painted black; refused if one has no box. `RPPS:107-129`; `PdfBoxReviewPageRenderAdapter.java:73-90`. IN USE. Test: `ReviewPagePreviewServiceTest.masksOnlyPreviouslyConfirmedSensitiveFindingsOnTheReviewPage`, `ReviewPageRenderExactPageTest` (exact 1-based page; masks only on the picture).
- **Only the relevant page, never the original file** — `GetReviewPagePreviewQuery` Javadoc; `FocusedReviewController.java:37-41`. IN USE.
- **One answer for "already decided" (409 REVIEW_ALREADY_DECIDED)** — Task 0023 (D5, #160). `APP/exception/ReviewAlreadyDecidedException.java`; thrown at `FRS:176`, `FocusedReviewService.java:187`, `:257`, `RPPS:82`, `ReviewPageCheckController.java:55-58`; mapped `GlobalExceptionHandler.java:509-518` (LV-REV-001). IN USE. Test: `ReviewAlreadyDecidedTest` (3: already decided; losing race writes no decision audit; winning saved+audited), `ReviewAlreadyDecidedHandlerTest` (409 with the one code), `JpaFindingRepositoryDecisionTest` (3: pending saved; decided not overwritten; two saves meeting in DB answer false, not 500).
- **Decision saved before audit** — Task 0023. `FRS:217-219`. IN USE. Test: `ReviewAlreadyDecidedTest.aDecisionThatLosesTheRaceGivesTheSameCodeAndWritesNoDecisionAudit`.
- **Redact needs a box; Keep visible does not** — `FRS:210-212`. IN USE. Test: `UnplacedFindingHoldsTheCaseTest` (3: redact without place refused and case waits; place by a person lets it go on; keep visible counts as a decision).
- **A moved box is a person's placing; the same box is not** — Task 0105. `FRS:203-206`, `Finding.java:145-160`. IN USE. Test: `UnplacedFindingHoldsTheCaseTest.aPlaceMarkedByAPersonLetsTheCaseGoOn` (covers moved box); no test found for "same box is not recorded".
- **Page to check only via "I have reviewed this page"** — Task 0074. `FRS:198-201`, `:251`, `:258-260`. IN USE. Test: `ReviewPageCheckTest.nothingGetsRoundTheConfirmation`, `.onlyAPageToCheckAndOnlyWhileTheCaseWaits`.
- **Drawn boxes become confirmed findings, in one transaction with the page decision** — Task 0074/0105. `FRS:242-288`, `ReviewPageCheckController.java:53`. Max 200 boxes. IN USE. Test: `ReviewPageCheckTest.theCaseGoesOnOnlyWhenBothPagesAreConfirmed`, `.whoAndThePageNumbersAreAudited`, `.aPageSomeoneElseCheckedIsRefusedAndNotAudited`. No test of the 200 cap.
- **Case goes on by itself after the last decision** — `FRS:291-313`. IN USE. Test: `ReviewPageCheckTest.theCaseGoesOnOnlyWhenBothPagesAreConfirmed`; `StagedPipelinePostgresTest` (pipeline side).
- **A rejection that came first stands** — Task 0071. `FRS:299-302`, `MFS:276-279`, `RejectCaseService.java:68`. IN USE. Test: `RejectCaseServiceTest.aDecisionThatCameFirstStands`, `.anApprovalThatLosesToARejectionExportsNothing`.
- **Reject case with a fixed reason** — Task 0071 (BL8). `RejectCaseService.java:24-82`. IN USE (Review screen, case drawer). Test: `RejectCaseServiceTest` (6: every reason both steps; wrong step/state/reason changes nothing; race; permissions per place; only reviewers/approvers hold them).
- **One review stop per case** — Task 0119 (owner decision). `StagedProcessingService.java:778-783`, `:943-967`; `DocumentRedactionService.java:207-266`. IN USE. Test: `StagedPipelinePostgresTest` (lines 441-453: checks run on every document before review, one goes to PENDING_REVIEW, the other finished), `ReviewedPageStaysTest` (6: a reviewed page is never read again; an unreadable page nobody reviewed goes to the same review; a value left on a finished page stops the document; a value on a page nobody looked at goes to a person; re-read off; one vision reading serves both checks). Matches owner decision, but see Suspects (second stop still possible).
- **Pages finished by a person, from the audit trail** — Task 0119. `AuditQueryPort.java:17-27`, `JpaAuditQueryPortAdapter.java:44-61` (system actor excluded, at most 20,000 rows). IN USE (wired `ApplicationServiceConfig.java:1112-1113`). Test: `ReviewedPageStaysTest`.
- **Reviewer reason text is cleaned** — SSN/email/phone/8+ digits/paths/stack traces/class names masked, 200 chars (reason) or 500 (comment). `APP/review/service/ReviewTextSanitizer.java:19-99`. IN USE (`FRS:208`) but the cleaned reason DOES NOTHING afterwards (see Settings/Delete). No test found for the sanitizer (search `git grep -n ReviewTextSanitizer backend/*/src/test` → none).
- **Who reviewed a case (four-eyes)** — Task 0076. `INF/audit/JdbcCaseReviewers.java:20-46` (decision actions incl. FINDING_*, REVIEW_PAGE_CHECKED, REVIEW_APPROVED, BUSINESS_MANUAL_FALLBACK_*). IN USE by `APP/lifecycle/service/BulkApprovalService.java:61`, `:72` (approval area). Test: `CaseReviewersPostgresTest.everyReviewDecisionCountsAndNothingElseDoes`.
- **Manual fallback for any stopped case whose file opens** (0151, owner rule; was: only after AI analysis failed) — `MFS:151-241`. IN USE. Test: `ManualFallbackServiceTest` (17: eligible whatever step stopped (5 stages); D21's FIND stop with its reference; a TEXT stop takes its pages from the original and a box can be drawn; refused for a missing original, a file not read back, damaged, password-protected, no pages, a step still running, unknown pages without the PDF port; start keeps pages; attestation and one dispatch), `PdfBoxOriginalPdfPagesAdapterTest` (4), `TechnicalExceptionQueryServiceManualFallbackTest` (failure class kept after leaving FAILED). The two tests that asserted "non-AI failure refused" were replaced (the owner's rule changed).
- **Manual box types limited to the entity's enabled types** — `MFS:194-198`. IN USE. No test found for refusal.
- **Manual submit needs attestation** — `MFS:247-249`. IN USE. Test: `ManualFallbackServiceTest.requiresBusinessReviewAttestationAndDispatchesNormalPipelineExactlyOnce`.
- **Old review tasks (assign/start/approve, assigned reviewer only)** — `DOM/review/ReviewTask.java:59-94`, `ReviewWorkflowService.java`, `FindingReviewService.java`. NOT CALLED by screens (see Delete). Tests: only `GlobalExceptionHandlerSafeMessagesTest.domainStateRulesGetTheFixedMessageAndTheRawTextIsNotLogged` (uses `ReviewTask.start/approve` refusals) and `AuthorizationEndpointContractTest:25-28` (capability annotations).

## Screens, API endpoints and jobs
| Endpoint | Class:line | What it does | Who calls it | Label |
|---|---|---|---|---|
| `GET /api/v1/review-items?limit&packageId` | `FocusedReviewController.java:61` | Queue (MANUAL_REVIEW) | `UI/studio/data.ts:234` (Review screen, top bar count `UI/studio/CaseFileApp.tsx:83`) | IN USE; `packageId` NOT CALLED |
| `GET /api/v1/review-items/{findingId}/page-preview` | `FocusedReviewController.java:78` | PNG of one page (MANUAL_REVIEW) | `UI/studio/Review.tsx:460` | IN USE |
| `POST /api/v1/review-items/{findingId}/confirm` | `FocusedReviewController.java:97` | Redact, optional moved box (FINDING_DECISION) | `Review.tsx:139`, `:177` | IN USE |
| `POST /api/v1/review-items/{findingId}/dismiss` | `FocusedReviewController.java:107` | Keep visible (FINDING_DECISION) | `Review.tsx:140` | IN USE |
| `POST /api/v1/review-items/{findingId}/page-checked` | `ReviewPageCheckController.java:43` | Page check with boxes (FINDING_DECISION) | `Review.tsx:137` | IN USE |
| `POST /api/v1/packages/{id}/review/reject` | `RejectCaseController.java:34` | Reject from Review (MANUAL_REVIEW) | `UI/studio/RejectCase.tsx:26` | IN USE |
| `POST /api/v1/packages/{id}/approval/reject` | `RejectCaseController.java:43` | Reject from Approval (PACKAGE_APPROVE_DELIVERY) | `RejectCase.tsx:26` via `CaseDrawer.tsx:130` | IN USE (approval area border) |
| `GET /api/v1/packages/{id}/manual-fallback/eligibility` | `ManualFallbackController.java:67` | Can it continue by hand (MANUAL_REVIEW) | `UI/studio/CaseDrawer.tsx:45` | IN USE |
| `POST .../manual-fallback/start` | `ManualFallbackController.java:82` | Start fallback (MANUAL_REVIEW) | `UI/studio/caseActionRunner.ts:39` | IN USE |
| `GET .../manual-fallback` | `ManualFallbackController.java:93` | Documents, boxes, enabled types | `UI/studio/support/ManualCase.tsx:36` | IN USE |
| `GET .../manual-fallback/documents/{d}/pages/{n}/preview` | `ManualFallbackController.java:102` | PNG of a page | `ManualCase.tsx:231` | IN USE |
| `POST .../manual-fallback/regions` | `ManualFallbackController.java:120` | Add box (REDACTION_ADJUST) | `ManualCase.tsx:99` | IN USE |
| `DELETE .../manual-fallback/regions/{findingId}` | `ManualFallbackController.java:135` | Remove box (REDACTION_ADJUST) | `ManualCase.tsx:105` | IN USE |
| `POST .../manual-fallback/submit` | `ManualFallbackController.java:147` | Submit (REVIEW_SUBMIT) | `ManualCase.tsx:114` | IN USE |
| `POST /api/v1/review-tasks` | `ReviewController.java:54` | Create task, case → IN_REVIEW | none (client method `UI/api/client.ts` has no caller) | NOT CALLED | **Removed in 0143.**
| `POST /api/v1/review-tasks/{id}/assign` | `ReviewController.java:72` | Assign to caller | none | NOT CALLED |
| `POST /api/v1/review-tasks/{id}/start` | `ReviewController.java:90` | Start | none | NOT CALLED |
| `POST /api/v1/review-tasks/{id}/complete` | `ReviewController.java:108` | Approve task (REVIEW_SUBMIT) | none | NOT CALLED |
| `POST /api/v1/findings/{id}/confirm` | `FindingReviewController.java:47` | Confirm under a task | none | NOT CALLED |
| `POST /api/v1/findings/{id}/dismiss` | `FindingReviewController.java:68` | Dismiss under a task | none | NOT CALLED |
| `POST /api/v1/findings/{id}/bounding-box` | `FindingReviewController.java:89` | Move box under a task (REDACTION_ADJUST) | none | NOT CALLED |
| `GET /api/v1/case-field-checks/held`, `GET/POST /api/v1/packages/{id}/case-field-check[/decision]` | `API/controller/CaseFieldCheckController.java:81`, `:89`, `:106` | Case field check shown inside Review when the queue is empty or as a notice (`Review.tsx:44`, `:244-296`, `:581-608`); opened for one case, only that case's own check is named (task 0148, D17) | Review screen | IN USE — mapped in area 08 |

Search for the "NOT CALLED" rows: `git grep -n -E "createReviewTask|assignReviewTask|startReviewTask|completeReviewTask|confirmFinding|dismissFinding|updateFindingBoundingBox" frontend/securedoc-ui/src` → only the definitions in `UI/api/client.ts`; also none in `frontend/securedoc-ui/e2e*`, `scripts`, `test-tools`. **Removed in 0143.**

No jobs belong to this area. The resume after review goes through `PackageProcessingDispatcher` (pipeline area).

Capabilities (`API/security/ProductAuthorizationPolicy.java:15-23`, `:40-44`): MANUAL_REVIEW, FINDING_DECISION, REDACTION_ADJUST and REVIEW_SUBMIT are always granted together, to DOCUMENT_PROCESSOR and DOCUMENT_SUPERVISOR only. DUPLICATE in effect: four names, one group; no role has only some of them. Test: `ManualFallbackAuthorizationContractTest` (2: Processor can do fallback without IT rights; endpoints reuse these capabilities), `RejectCaseServiceTest.onlyReviewersAndApproversHoldThePermissions`.

## Settings and switches
- **Review mode** (`UNCERTAIN_ONLY` / `REVIEW_ALL`, `DOM/business/ReviewMode.java`) — stored in `tenant_redaction_policies` (border: admin area). Read here only to label the reason (`FRS:322`). Which findings go to Review is decided in detection (`APP/detection/service/SensitiveDataDetectionService.java:774`, see detection map). IN USE.
- **Auto-redact threshold** — same table; read for the reason label (`FRS:324`) and sent to the screen (`FRS:144-146`). IN USE.
- **Enabled sensitive types** — same table; limits manual-fallback box types (`MFS:194-198`) and is sent to the workbench (`MFS:305-306`). IN USE.
- **`reason` in confirm/dismiss body** (`ConfirmRequest`, `DismissRequest`, `FocusedReviewController.java:215-216`) — sanitized (`FRS:208`) and passed to `Finding.confirm/dismiss`, which put it only in the in-memory evidence history (`Finding.java:178`, `:189`). Evidence history is not stored (`JpaFindingRepositoryAdapter.java:184` "evidence history not persisted"), and audit detail does not include it (`FRS:226-232`). DOES NOTHING. Search: `git grep -n evidenceHistory backend/*/src/main`.
- **`comment` on complete review task** — sanitized (`ReviewWorkflowService.java:152`) into `FeedbackRecord`, which is never stored (`JpaReviewTaskRepositoryAdapter.java:91`). DOES NOTHING (and the whole endpoint is NOT CALLED).
- **`reviewed` flag in page check** — must be true (`FRS:251`). IN USE (screen always sends true, `UI/api/client.ts:922`).
- **`reviewAttested` in manual submit** — must be true (`MFS:247`). IN USE.
- Fixed numbers in code (no setting): queue 100 items (`FRS:95`; the 250-case cut-off is gone since Task 0135), 200 boxes (`FRS:240`), found text 200/40 chars and 20 MB (`ReviewFoundTextReader.java:37-39`), preview 144 DPI, 2 px mask padding (`PdfBoxReviewPageRenderAdapter.java:32-33`), 20,000 person decisions (`JpaAuditQueryPortAdapter.java:46`), 10 audit rows for "fallback started" (`MFS:336`).

## Database tables used
- **findings** (`INF/persistence/entity/FindingEntity.java`; changelogs `CL/002-findings-table.xml`, `003-findings-tenant-scope.xml`, `004-findings-bounding-box.xml`, `039-findings-drop-snippet.xml`, `087-finding-placement.xml`; comments `CL/090-schema-comments.xml:135-163`).
  - Read: `FRS` (queue, decide, pending check), `RPPS`, `ReviewFoundTextReader` (via finding offsets), `MFS`, `ManualFallbackPagePreviewService`, `FindingReviewService`, `ReviewWorkflowService`.
  - Written: status + box + placement on decision (`JpaFindingRepositoryAdapter.java:115-132`); new rows for drawn page-check boxes (`FRS:280`) and manual boxes (`MFS:213`).
  - `version` is the optimistic lock behind Task 0023 (`FindingEntity.java:92-94`, `JpaFindingRepositoryAdapter.java:48-60`).
  - `person_reason` written (`JpaFindingRepositoryAdapter.java:129`, cut to 48 chars) and read back into the domain (`:163`), but never shown to a reviewer or used in a decision (search `git grep -n -E "placement\(\)\.reason|personReason" backend/*/src/main frontend/securedoc-ui/src` → only the adapter/entity; plus `backend/securedoc-api/src/main/resources/db/comments/useful-queries.md:72-80`). For this area: never read for behaviour.
  - Decision reason text: there is no column for it (see Settings).
- **review_tasks** (`INF/persistence/entity/ReviewTaskEntity.java`, `CL/005-review-tasks-table.xml`). Read/written only by the old API (`JpaReviewTaskRepositoryAdapter.java`). In the V1 flow no row is ever written. `version` column managed by JPA. Feedback/comments have no column. `findByPackageIdAndTenantId` and `findByStatusAndTenantId` (`ReviewTaskRepository`) are NOT CALLED (search `git grep -n -e "reviewTaskRepository.findByPackageIdAndTenantId" -e "findByStatusAndTenantId(" backend` → only the port/adapter and the unrelated access-request repository). OUT OF DATE docs: `docs/data/DATA-DICTIONARY.md:78` says "one per case sent to a person"; `docs/product/REPORTING.md:46` measures straight-through by the absence of a `review_tasks` row (no reporting code reads this table: `git grep -n review_tasks backend` → only entity, changelog and `API/../install/DataDictionary.java:54`).
- **audit_records** — written by every decision (FINDING_CONFIRMED/DISMISSED/BOUNDING_BOX_UPDATED, REVIEW_PAGE_CHECKED, REVIEW_PAGE_PREVIEWED, PACKAGE_PROCESSING_STARTED, PACKAGE_REJECTED, BUSINESS_MANUAL_FALLBACK_*). Read for behaviour in three places: pages finished by a person (Task 0119), "fallback started" (`MFS:333-337`), four-eyes (`JdbcCaseReviewers.java:37-42`). So the audit trail is also a state store for this area.
- **document_packages**, **documents**, **artifacts** — read (status, page count, ORIGINAL / EXTRACTED_TEXT artifacts); package status changed through guarded `changeStatus` (`FRS:299`, `MFS:276`, `RejectCaseService.java:68`) and unguarded `save` (`MFS:123`, `ReviewWorkflowService.java:91`).
- **package_rejections** — written by `RejectCaseService.java:71` (rejection area/persistence not mapped here).
- **pipeline_jobs** — stage jobs removed on reject (`RejectCaseService.java:70`).

## Borders
- Receives from detection: findings with status DETECTED, their boxes, `found_by`, placement and the UNREAD_PAGE pages (see detection map). Which findings need a person: `SensitiveDataDetectionService.java:769` (see detection map).
- Receives from second/final checks: UNREAD_PAGE findings whose detector name/version encodes the kinds; decoded by `SecondCheck.kindsOf` (`APP/secondcheck/SecondCheck.java:123-127`) and `FinalPatternCheck.kindsOf` (`APP/secondcheck/FinalPatternCheck.java:168-172`), used at `FRS:350-359` (see detection map 05). **0165:** the final check now sends a value it can place as a finding of its own kind with its box, detector `final-check`, and the reason on its placement (`reasonCode` on the Review item: `LEFT_READABLE` or the own-label rule's code, with `labelWords`); it is confirmed or dismissed like any finding. Only a value without a place, or a page the model could not read, is still an UNREAD_PAGE page check.
- Receives from pipeline: case status PENDING_REVIEW set by the gate (`StagedProcessingService.java:906-909` → inline gate; `DocumentPackage.java:155`).
- Hands to pipeline: `PackageProcessingDispatcher.dispatch(TriggerPackageProcessingCommand)` after the last decision (`FRS:307`) or manual submit (`MFS:285`).
- Hands to redaction: CONFIRMED findings with boxes (including drawn page-check and manual boxes), DISMISSED findings (kept visible), and the person-decision audit rows read by `DocumentRedactionService.finishedByAPerson` (`DocumentRedactionService.java:192-205`).
- Hands to approval: `CaseReviewersPort` (`JdbcCaseReviewers`) for the four-eyes rule (`BulkApprovalService.java:61`, `:72`; LV-REV-015 "You reviewed this case yourself").
- Hands to Support: `ProcessingIncidentService.markBusinessContinuityStarted/Submitted` (`MFS:124`, `:280`); receives `GetTechnicalExceptionQuery.failedStage()` (`MFS:142-145`).
- Hands to retention: `PackageLifecycleService.recordRejection` on reject (`RejectCaseService.java:73`; task 0141: a never-delivered case is deleted 7 days after the rejection, a case delivered before keeps its own dates) and `nextExportCycle` (`:66`).
- Case field check (0107, Save / Keep as entered): shown in Review, backend in `CaseFieldCheckController` — area 08.
- Outbox: `ReviewTaskCreatedEvent`/`ReviewCompletedEvent` go to the outbox (`INF/event/OutboxDomainEventPublisher.java:95-96`, `:118-119`); no consumer reads them (`git grep -n -E "ReviewCompleted|ReviewTaskCreated" backend` → only producer and publisher).

## Delete / clean-up candidates
- **Old review-task API** — `API/controller/ReviewController.java`, `API/controller/FindingReviewController.java`, `APP/review/service/ReviewWorkflowService.java`, `APP/review/service/FindingReviewService.java`, the commands `AssignReviewTaskCommand`, `CompleteReviewTaskCommand`, `ConfirmFindingCommand`, `CreateReviewTaskCommand`, `DismissFindingCommand`, `StartReviewTaskCommand`, `UpdateFindingBoundingBoxCommand`, `ReviewTaskResult`, the seven port-in use cases (`AssignReviewTaskUseCase`, `CompleteReviewTaskUseCase`, `ConfirmFindingUseCase`, `CreateReviewTaskUseCase`, `DismissFindingUseCase`, `StartReviewTaskUseCase`, `UpdateFindingBoundingBoxUseCase`), `ReviewTaskRepository`, `JpaReviewTaskRepositoryAdapter`, `ReviewTaskEntity`, `SpringDataReviewTaskRepository`, `DOM/review/ReviewTask.java`, `FeedbackRecord`, `ReviewAction`, `ReviewStatus`, `DOM/identity/ReviewTaskId.java`, `DOM/event/ReviewTaskCreatedEvent.java`, `DOM/event/ReviewCompletedEvent.java`, the bean definitions `ApplicationServiceConfig.java:1114-1135`, the frontend client methods `UI/api/client.ts`, and table `review_tasks`. NOT CALLED by any screen (search above). Fits owner decision 0117 (old screens removed). Note: removing `ReviewTask` touches `GlobalExceptionHandlerSafeMessagesTest:43` and `AuthorizationEndpointContractTest:25-28`; `REVIEW_TASK_CREATED`/`REVIEW_APPROVED` audit actions (`DOM/audit/AuditAction.java:92`) and the `REVIEW_APPROVED` entry in `JdbcCaseReviewers.java:21` would become dead too. LV-REV-005 is only used by this API (`FindingReviewService.java:131`, `ReviewTask.java:76`, `:89`). The frontend client methods were removed in 0143; the backend API stays.
- **`ReviewTask.reject/escalate/addComment/cancel/isComplete`** — `ReviewTask.java`. NOT CALLED even inside the old API (`git grep -n -e "\.escalate(" -e "\.addComment(" -e "task.cancel(" -e "task.reject(" -e "isComplete()" backend frontend/securedoc-ui/src` → none). **Removed in 0143.**
- **`FindingReviewCommand`** — `APP/review/command/FindingReviewCommand.java`. NOT CALLED (`git grep -n "FindingReviewCommand\b"` → only its own file). DUPLICATE of `ConfirmFindingCommand`/`DismissFindingCommand` (same fields). **Removed in 0143.**
- **`ListReviewItemsQuery.execute(TenantId, int)` default** — `APP/port/in/ListReviewItemsQuery.java:12-14`. NOT CALLED (the controller uses the 3-argument form, `FocusedReviewController.java:71`).
- **`ReviewQueueResult(items, totalItems)` 2-arg constructor and `ReviewItemSummary` 11-arg constructor** — kept for older callers; unsure whether only tests use them (not searched exhaustively in tests; main code uses the full forms at `FRS:147`, `:333-338`).
- **Confirm/dismiss `reason` and task `comment`** — DOES NOTHING (see Settings). Either store them or stop sending/sanitizing them. The frontend always sends fixed strings (`UI/api/client.ts:910`, `:926`).
- **`packageId` filter of `GET /review-items`** — NOT CALLED by screens; either use it from `Review.tsx` (`?case=`) or drop it (prefer using it; see Suspects).
- **`findings.person_reason`** — DOES NOTHING for behaviour (see Tables). Keep for queries or show it as the held reason.
- **`ReviewPageRenderPort.render(InputStream,int,List)` default that ignores masks** — `APP/port/out/ReviewPageRenderPort.java:18-19`. The only adapter overrides it (`PdfBoxReviewPageRenderAdapter.java:40`), so the default is NOT CALLED in main code; it is a trap for a future adapter (masks silently dropped). **Fixed in 0143:** the default is gone; the 3-argument `render` is abstract.
- **Docs**: `docs/data/DATA-DICTIONARY.md:78` and `docs/product/REPORTING.md:46` describe `review_tasks` as live — OUT OF DATE. **Partly fixed in 0143** (REPORTING.md; the dictionary line needs a remarks migration).

## Suspect bugs, gaps and risks
1. **Queue only looked at 250 cases, in no fixed order.** FIXED in Task 0135 (REGISTER LV-001): `FRS:107` now calls `findInReview`, which selects PENDING_REVIEW and IN_REVIEW in SQL with no cut-off, oldest first (`INF/persistence/adapter/JpaPackageRepositoryAdapter.java:82-90`); test `backend/securedoc-api/src/test/java/com/securedoc/platform/infrastructure/persistence/adapter/ReviewQueueAllCasesPostgresTest.java`. Before: `findByTenantId(tenantId, 0, 250)`, which pages with `PageRequest.of(page, limit)` and no sort (`INF/persistence/adapter/JpaPackageRepositoryAdapter.java:74-80`; `SpringDataDocumentPackageRepository.java:37`). An entity with more than 250 cases (any status, including finished ones) can have cases in Review that never appear in the queue, nor in the top-bar count. The screen cannot reach them either, because it never uses the `packageId` scope (`UI/studio/data.ts:234`). SUSPECT (cases silently stuck in Review).
2. **Screen asks 500 items, backend returns at most 100.** `UI/studio/data.ts:234` vs `FRS:95`. The case filter `/review?case=` filters the 100 returned items in the browser, so a case whose items sort after the first 100 shows an empty list; "Redact all N like this" counts only loaded items. `totalItems` is still the full count (`FRS:147`). SUSPECT.
3. **Heavy polling.** Every 5 s (`data.ts:235`) each open Review screen loads every case in Review (since Task 0135; before, up to 250 cases of any status), their documents once and all their findings, one policy read per finding (`FRS:320-321` inside `toSummary`), and reads the EXTRACTED_TEXT artifact (up to 20 MB) of every document in the returned page (`ReviewFoundTextReader.java:75-106`). Risk of load with many reviewers or big cases. Unsure of real impact (not measured).
4. **Held reason is guessed from today's policy, not stored.** `FRS:316-329`: a finding with a box is labelled LOW_CONFIDENCE only if its score is below the CURRENT threshold, else POLICY_REVIEW, even when it was held for another reason (OCR safety, plausibility, vision, placement step). The stored reason (`findings.person_reason`, Task 0105) is not used. After an admin changes the threshold, the label can be wrong. SUSPECT (misleading text to reviewers).
5. **Old API is live and bypasses the V1 rules.** `FindingReviewController` + `FindingReviewService` (reachable by any Processor/Supervisor with a task they created and assigned to themselves via `ReviewController`): it saves with plain `save` (`FindingReviewService.java:66`, `:85`), not `saveDecisionIfPending` (Task 0023); does not check the case is in review; can confirm an UNREAD_PAGE without the page check (Task 0074) and a finding without a box; and never resumes the case (no `resumeWhenDecided`). If all items of a case are decided this way, the case stays IN_REVIEW with an empty queue: nothing restarts it. `complete` (`ReviewWorkflowService.java:141-169`) only writes the task and an outbox event nobody reads. Also `ReviewWorkflowService.java:97` audits a person's action as the system actor. SUSPECT; remove the API (see Delete).
6. **Decision and resume are not one transaction in Flow C.** `FocusedReviewController` and `FocusedReviewService` have no `@Transactional`, the application module uses `@Transactional` nowhere (`git grep -c "@Transactional" -- backend/securedoc-application/src/main` → 0), and this service is not run inside `withUnit` (bean `ApplicationServiceConfig.java:1138-1151`). (Corrected 29 Nov: an earlier version said the bean is not proxied for lack of a transaction advisor; Spring Boot proxies by itself, so adding `@EnableTransactionManagement` would change nothing.) So the decision row, the audit rows, the status change and the dispatch are separate commits. If the process stops after the decision is saved but before `resumeWhenDecided` changes the status, the case stays in Review with no item left and nothing restarts it (no "missed gate" covers PENDING_REVIEW cases with no DETECTED findings — unsure; `StagedProcessingService.runMissedGates` `:1021-1028` looks at pipeline jobs, not review state). The page check (Flow D) is in one transaction (`ReviewPageCheckController.java:53`). SUSPECT.
7. **Two last decisions at the same time.** Two reviewers decide the last two items of a case at once: each sees the other's item still DETECTED in `packageHasPendingFindings` (`FRS:361-365`, separate reads, no lock), so neither resumes. Same outcome as 6: case stuck IN/PENDING_REVIEW with an empty queue. If both see none pending, the guarded `changeStatus` (`FRS:299`) lets only one win, and the loser gets REV_002 although its decision was saved. SUSPECT (no test found).
8. **"Fallback active" is read from the audit trail.** `MFS:333-337` and `ManualFallbackPagePreviewService.java:111-115` decide state by finding a `BUSINESS_MANUAL_FALLBACK_STARTED` audit row (any time in the past, first 10 rows). A case that once had a fallback, was submitted, failed again and is now IN_REVIEW for a normal review would still count as "fallback active", so manual boxes could be added to it if a document is REDACTING. Also, if writing that audit row failed after the status change (`MFS:122-130` are separate saves, no transaction), the case is IN_REVIEW but every fallback call answers REV_002 and the case is stuck. SUSPECT.
9. **Manual fallback start is not guarded against a double start.** `MFS:118-123` uses plain `save` without `changeStatus` or a lock; two clicks at once both pass `validateEligibility` and both write. Low impact (same end state, two audit rows). Unsure.
10. **Remove manual box does not check the document is still in the session.** `MFS:231-233` checks case, detector and CONFIRMED but not `DocumentStatus.REDACTING` (add does, `:187`). Low risk.
11. **Manual-fallback case shares IN_REVIEW with Review.** `prepareForManualFallback` sets IN_REVIEW (`DocumentPackage.java:302`), the status the Review queue and `FRS.execute` accept (`FRS:114`, `:192`). Eligibility forbids DETECTED findings in failed documents (`MFS:164-168`), so normally nothing shows, but if a DETECTED finding exists in a PROCESSED document of that case, deciding it in Review would resume the case without the fallback's attestation. Unsure (depends on whether PROCESSED documents can keep DETECTED findings; not proven).
12. **One review stop per case (0119) is not absolute.** After the review, the final/second check on the finished file still sends pages nobody looked at to a person (`DocumentRedactionService.java:617-621`; test `ReviewedPageStaysTest.aValueOnAPageNobodyLookedAtGoesToAPerson`), and Task 0112 re-runs the REDACT job (`StagedProcessingService.java:792-808`), giving a second review stop. The trial-file check before review (Flow F) makes this rare, and a failure of the trial check is swallowed (`DocumentRedactionService.java:216-224`), which makes a second stop more likely. Matches the code comments; whether the owner accepts a second stop in this case is unsure.
13. **Preview of an item in a case no longer in review answers 409 INVALID_STATE, not REV_002.** `RPPS:92` throws IllegalStateException; the decision endpoints answer ValidationException REV_002 for the same situation (`FRS:195`). Inconsistent codes for the screen. Minor.
14. **Reviewer reasons are lost.** See Settings (`reason` DOES NOTHING). If the product promises "why it was kept visible" in the audit, it is not there. Unsure whether promised (no doc checked).

## Tests
| Test class | What it proves |
|---|---|
| `backend/securedoc-api/src/test/java/com/securedoc/platform/api/controller/FocusedReviewControllerSerializationTest.java` | Queue DTO ids are plain UUID strings; found text is in JSON but never in `toString()` |
| `.../api/exception/ReviewAlreadyDecidedHandlerTest.java` | Already decided → 409 with the one code |
| `.../api/review/ReviewPageRenderExactPageTest.java` | Renders the exact 1-based page; masks only on the picture |
| `.../api/security/ManualFallbackAuthorizationContractTest.java` | Processor can run the fallback; fallback endpoints use the business capabilities |
| `.../api/security/AuthorizationEndpointContractTest.java` (lines 25-28) | Old API capability annotations |
| `.../api/exception/GlobalExceptionHandlerSafeMessagesTest.java` (line 41-46) | `ReviewTask` state refusals get the fixed message |
| `.../application/review/service/RejectCaseServiceTest.java` | 6 tests: reasons, wrong step/state/reason, races, permissions |
| `.../application/review/service/ReviewAlreadyDecidedTest.java` | Already decided code; losing race leaves no decision audit; winner saved and audited |
| `.../application/review/service/ReviewPageCheckTest.java` | Case goes on only when both pages checked; who/page audited; no way round the confirmation; only a page to check, only while waiting; someone else's check refused, no audit |
| `.../application/review/service/UnplacedFindingHoldsTheCaseTest.java` | Redact without a place refused, case waits; a person's place lets it go on; keep visible is a decision |
| `.../application/redaction/ReviewedPageStaysTest.java` | Task 0119 page rules (6 tests, listed in Features) |
| `.../application/processing/service/StagedPipelinePostgresTest.java` (around line 441) | Task 0119: every document's checks run before the one review stop |
| `.../infrastructure/persistence/adapter/ReviewQueueAllCasesPostgresTest.java` | Task 0135: a case in Review after 300 finished cases is in the queue and the count; only PENDING_REVIEW/IN_REVIEW; Urgent, Normal, Low, then oldest first; other entity left out; 100 items, full `totalItems` |
| `.../infrastructure/persistence/JpaFindingRepositoryDecisionTest.java` | `saveDecisionIfPending`: pending saved; decided not overwritten; concurrent saves → false |
| `backend/securedoc-application/src/test/java/com/securedoc/platform/application/manual/service/ManualFallbackServiceTest.java` | Eligibility does not mutate; non-AI failures refused; start + confirmed manual region; attestation and single dispatch |
| `.../application/review/service/ReviewFoundTextReaderTest.java` | 10 tests on found-text slicing and fail-closed cases |
| `.../application/review/service/ReviewPagePreviewServiceTest.java` | Only confirmed findings of that page are masked |
| `.../application/technical/service/TechnicalExceptionQueryServiceManualFallbackTest.java` | AI failure class kept after leaving FAILED |
| `backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/pipeline/CaseReviewersPostgresTest.java` | Every review decision action counts for four-eyes, nothing else |
| `frontend/securedoc-ui/e2e-oidc/review.spec.ts`, `e2e-tablet/tablet.spec.ts:259`, `src/studio/reviewRules.test.ts` | Screen side: "Redact all like this" one call each, same type/case, unplaced skipped; 0023 race counted |

Important behaviour with no test found:
- The held-reason labels (`FRS:316-329`) and `secondCheck`/`FINAL` kinds in the queue (`FRS:350-359`).
- 200-box cap and box validation in `ReviewPageCheckController.java:66-76`.
- `ReviewTextSanitizer` (no test class).
- Manual fallback remove-region, preview service, entity-type refusal, and the audit-based "active" check.
- Concurrency of two "last" decisions (Suspect 7) and crash between decision and resume (Suspect 6).
- `FindingReviewService` and `ReviewWorkflowService` behaviour (no unit test; NOT CALLED).

## Files read (every main file, with line count)
Read in full:
- `API/controller/FocusedReviewController.java` (216), `API/controller/ReviewPageCheckController.java` (83), `API/controller/ReviewController.java` (138), `API/controller/FindingReviewController.java` (113), `API/controller/ManualFallbackController.java` (193), `API/controller/RejectCaseController.java` (64), `API/security/ProductAuthorizationPolicy.java` (87), `API/security/UserCapability.java` (36)
- `APP/review/service/FocusedReviewService.java` (358), `FindingReviewService.java` (148), `ReviewWorkflowService.java` (198), `RejectCaseService.java` (82), `ReviewFoundTextReader.java` (148), `ReviewPagePreviewService.java` (161), `ReviewTextSanitizer.java` (100)
- `APP/review/command/AssignReviewTaskCommand.java` (27), `CompleteReviewTaskCommand.java` (30), `ConfirmFindingCommand.java` (36), `CreateReviewTaskCommand.java` (27), `DismissFindingCommand.java` (36), `FindingReviewCommand.java` (36), `ResolveReviewItemCommand.java` (40), `StartReviewTaskCommand.java` (27), `UpdateFindingBoundingBoxCommand.java` (48)
- `APP/review/model/ReviewReason.java` (8), `ReviewResolution.java` (7)
- `APP/review/result/ResolveReviewItemResult.java` (12), `ReviewBoundingBoxSummary.java` (12), `ReviewFoundText.java` (23), `ReviewItemSummary.java` (55), `ReviewPagePreviewResult.java` (21), `ReviewQueueResult.java` (21), `ReviewTaskResult.java` (39)
- `APP/manual/service/ManualFallbackService.java` (345), `ManualFallbackPagePreviewService.java` (116)
- `APP/manual/command/AddManualRedactionRegionCommand.java` (24), `ManualFallbackCommand.java` (18), `RemoveManualRedactionRegionCommand.java` (21), `SubmitManualFallbackCommand.java` (18)
- `APP/manual/result/ManualFallbackDetail.java` (14), `ManualFallbackDocumentSummary.java` (5), `ManualFallbackPagePreviewResult.java` (13), `ManualRedactionRegionSummary.java` (9)
- `APP/exception/ReviewAlreadyDecidedException.java` (18)
- `APP/port/in/AddManualRedactionRegionUseCase.java` (8), `AssignReviewTaskUseCase.java` (8), `CompleteReviewTaskUseCase.java` (8), `ConfirmFindingUseCase.java` (10), `CreateReviewTaskUseCase.java` (11), `DismissFindingUseCase.java` (10), `GetManualFallbackPagePreviewQuery.java` (13), `GetManualFallbackQuery.java` (9), `GetReviewPagePreviewQuery.java` (19), `ListReviewItemsQuery.java` (15), `RemoveManualRedactionRegionUseCase.java` (7), `ResolveReviewItemUseCase.java` (8), `StartManualFallbackUseCase.java` (11), `StartReviewTaskUseCase.java` (8), `SubmitManualFallbackUseCase.java` (7), `UpdateFindingBoundingBoxUseCase.java` (10)
- `APP/port/out/CaseReviewersPort.java` (14), `FindingRepository.java` (36), `ReviewPageRenderPort.java` (33), `ReviewTaskRepository.java` (27), `AuditQueryPort.java` (28)
- `DOM/review/ReviewTask.java` (174), `FeedbackRecord.java` (31), `RejectionReason.java` (29), `ReviewAction.java` (28), `ReviewStatus.java` (28)
- `DOM/business/ReviewMode.java` (14), `DOM/event/ReviewCompletedEvent.java` (47), `DOM/event/ReviewTaskCreatedEvent.java` (40), `DOM/identity/ReviewTaskId.java` (32)
- `INF/review/PdfBoxReviewPageRenderAdapter.java` (91), `INF/audit/JdbcCaseReviewers.java` (46)
- `INF/persistence/adapter/JpaFindingRepositoryAdapter.java` (212), `JpaReviewTaskRepositoryAdapter.java` (103)
- `INF/persistence/entity/FindingEntity.java` (175), `ReviewTaskEntity.java` (68)
- `INF/persistence/repository/SpringDataFindingRepository.java` (19), `SpringDataReviewTaskRepository.java` (19)
- `CL/005-review-tasks-table.xml` (51)

Read in part (only the sections that touch this area; owned by other maps):
- `APP/processing/service/StagedProcessingService.java` lines 700-780, 840-990 (pipeline)
- `APP/redaction/service/DocumentRedactionService.java` lines 170-260, 450-480, 560-600 (redaction, see detection map 05)
- `APP/secondcheck/SecondCheck.java` 117-135, `FinalPatternCheck.java` 140-160 (detection map)
- `INF/audit/JpaAuditQueryPortAdapter.java` 30-80 (audit)
- `API/config/ApplicationServiceConfig.java` 1055-1162, 1718-1728 (wiring)
- `API/controller/CaseFieldCheckController.java` endpoint lines (area 08)
- `API/exception/GlobalExceptionHandler.java` 313-319, 509-518
- `DOM/finding/Finding.java` 145-220, `DOM/finding/FindingPlacement.java` 104-107, `DOM/document/DocumentPackage.java` 157-315 (selected methods)
- `INF/persistence/adapter/JpaPackageRepositoryAdapter.java` 74-80
- `CL/002`, `003`, `004`, `039`, `087` (column lists), `CL/090-schema-comments.xml` 135-163
- `UI/api/client.ts` 870-1060, `UI/studio/data.ts` 225-376 (callers only)
