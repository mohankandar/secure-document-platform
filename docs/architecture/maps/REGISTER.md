# Register of bugs and risks (all areas)

Replaces SUSPECTS.md as the one list. Built 29 Nov 2026 from the "Suspect bugs, gaps and risks" sections of every area map (01 detection, 02-15, 16 cross-cutting X-1 to X-16), the owner decisions in OWNER-QUESTIONS.md (answers of 29 Nov), and two independent reviews (Claude IR-1 to IR-29; ChatGPT CODE-001 to 019, ARCH-001 to 005, DOC-001 to 005). Code at commit `336cdc2`, read only.

How to read it:
- One entry per distinct problem. Duplicates across maps and reviews are merged; **sources** lists every original id (map number plus the map's own id, e.g. "02 S1", "05 #6", "01 rules S1"; X-n = map 16; IR-n, CODE-n, ARCH-n, DOC-n = reviews).
- **Severity**: critical, high, medium, low (reviews' and maps' evidence, then judgment). Ids LV-001... were given in order of severity and never change; a later severity change (noted in the entry) keeps the id; within a severity OPEN comes first, then TO BUILD, UNVERIFIED, IDEA, MOOT. A MOOT entry keeps the severity the problem had before the owner decision, so it is easy to match with the old lists.
- **Status**: OPEN = a real bug to fix (confirm with a failing test first). TO BUILD = an owner decision the code does not follow yet (the decision is named). MOOT = superseded by an owner decision (named); do not fix as written. RELEASE GATE = must be proven before real customer data is processed. IDEA = a design suggestion from the reviews. UNVERIFIED = claimed but not confirmed in code. FIXED = done in the task named (the entry is kept, with what changed).
- **Evidence**: `path:line` at `336cdc2`, checked with `python3 check-refs.py /tmp/sdp .` from this folder. The summary shows the first reference; the entry lists all.
- Clean-up candidates (code to remove) are in CLEANUP.md. Nothing in either list has been changed in the code.

## Counts

| severity | OPEN | TO BUILD | UNVERIFIED | RELEASE GATE | IDEA | MOOT | FIXED | total |
|---|---|---|---|---|---|---|---|---|
| critical | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 1 |
| high | 4 | 1 | 0 | 3 | 1 | 3 | 19 | 31 |
| medium | 45 | 2 | 0 | 0 | 0 | 3 | 38 | 88 |
| low | 109 | 7 | 9 | 0 | 1 | 11 | 11 | 148 |
| **total** | 159 | 10 | 9 | 3 | 2 | 17 | 68 | **268** |

Counted from the summary rows. The five PARTLY FIXED entries (LV-028, LV-065, LV-072, LV-074, LV-162) are counted under FIXED.

## Summary

| id | one line | severity | status | area | sources | evidence |
|---|---|---|---|---|---|---|
| [LV-001](#lv-001) | Review queue reads only the first 250 cases of an entity, unsorted; later cases in Review vanish from the queue and the badge | critical | FIXED (0135) | 05 review | 05 #1, IR-1, 16 (known) | `FocusedReviewService.java:137` |
| [LV-002](#lv-002) | Plain copies of customer PDFs, decrypted PDFs, OCR images and uploads in the OS temp folder; never swept after a crash | high | FIXED (0144) | 15 leftovers / 02 / 03 / 07 | IR-3, X-1 | `PdfBoxTempFileSupport.java:26-30` |
| [LV-003](#lv-003) | Retention purge takes the 100 oldest due cases of all entities, then skips some in memory; 100 skipped or failing cases stop purging everywhere | high | FIXED (0137) | 07 retention | X-4 | `RetentionPurgeScheduler.java:48` |
| [LV-004](#lv-004) | An allow-listed host name skips every outbound address check, cloud metadata and the HTTPS rule included | high | FIXED (0145) | 10 security / 06 export | 10 #1, 06 S3 (part), IR-8, CODE-008, DOC-001 | `OutboundAddressRule.java:71-73` |
| [LV-005](#lv-005) | Reload-then-copy saves defeat `@Version`: an older copy of a case (or document, artifact, lifecycle, finding) silently overwrites a newer status | high | OPEN | 04 cases / 12 database | 04 S3, IR-6, X-11 | `JpaPackageRepositoryAdapter.java:34-43` |
| [LV-006](#lv-006) | Delivery saves the whole connection read at its start; an IT change made meanwhile (disable, allowed hosts, address, secret) is silently put back | high | OPEN | 06 export | 06 S2, IR-7, CODE-009 | `JpaIntegrationConnectionRepositoryAdapter.java:81-120` |
| [LV-007](#lv-007) | Review decision and resume are separate commits and two last decisions race; a case can sit in Review with nothing left to decide, and nothing finds it | high | OPEN | 05 review | 05 #6, 05 #7, IR-2, IR-22 | `FocusedReviewService.java:322-333` |
| [LV-008](#lv-008) | Single-node watched folder never recovers a stranded claim; the drop sits in `_processing` for ever | high | FIXED (0273, by default) | 02 intake | 02 S3, IR-9, CODE-006 | `LocalWatchedFolderSourceAdapter.java:74-106` |
| [LV-009](#lv-009) | Page text goes into the AI prompt without being marked as data; a page can tell the model to report nothing (prompt injection) | high | FIXED (0140) | 01 detection | IR-14, 01 AI reader (prompts) | `SensitiveContentPromptBuilder.java:67` |
| [LV-010](#lv-010) | Dashed all-digit driver's licence numbers (4-2-4, 3-2-3 ...) are rejected as dates by the rule reader and the final check (D12) | high | FIXED (0130) | 01 detection | 01 rules S1 | `OptInPatternDetector.java@1f51b926:693` |
| [LV-011](#lv-011) | A "Birth Date" label makes the AI path reject a real date of birth (also when the next field label is a date label) | high | FIXED (0130) | 01 detection | 01 AI reader S1, 01 DETECTION-MAP #7 | `SensitiveCandidatePlausibilityPolicy.java:30-34` |
| [LV-012](#lv-012) | Sign-in is required only for `/api/v1/**`; every other route is `permitAll` | medium | FIXED (0145) | 10 security | CODE-001, 16 (known) | `SecurityConfig.java:92-95` |
| [LV-013](#lv-013) | Code still stops and deletes undelivered cases at 3-7 days (task 0115) | high | FIXED (0141) | 07 retention / 06 / 03 | IR-5, IR-4 (part), 03 owner-rule (keep limit 3-7 days), 13a S8 | `PackageLifecycle.java:106` |
| [LV-014](#lv-014) | A storage refusal (for example the 30 s after a restart) fails documents and cases instead of waiting like an AI outage | high | FIXED (0142) | 03 pipeline | 03 S2, CODE-011, IR-29 | `LocalFileStorageAdapter.java:38-40` |
| [LV-015](#lv-015) | Acceptance test helpers default to the protected `securedoc-postgres` container and delete rows; `Set-TestReviewPolicy.ps1` changes the running app's policy | high | FIXED (0136) | 14 build-ci-tools | 14 #1, 15 #8, IR-21, CODE-005 | `TestTargetGuard.ps1:20-57` |
| [LV-016](#lv-016) | Detection completeness is not proven: verification checks that known boxes were applied, not that every value was found | high | RELEASE GATE | 01 detection | ARCH-001 | `DocumentRedactionService.java:495-530` |
| [LV-017](#lv-017) | Exactly-once delivery: a destination can accept a PDF before LexaVault records success, so a retry after a crash may deliver twice | high | IDEA | 06 export | ARCH-003 | `ExportJobService.java:721` |
| [LV-018](#lv-018) | AI provider confidentiality: a customer-chosen AI receives unredacted text and page images | high | RELEASE GATE | 01 detection | ARCH-004 | `SensitiveContentPromptBuilder.java:67` |
| [LV-019](#lv-019) | PDF resource exhaustion: file size alone does not bound page dimensions, decompression or render time | high | RELEASE GATE | 01 detection / 02 intake | ARCH-005 | `PdfBoxBurnFlatRedactionAdapter.java:121-139` |
| [LV-020](#lv-020) | Manual New case never joins the contract's open case | high | MOOT (owner Q3 19:17) | 02 intake / 04 cases | 02 S1, 04 S1, IR-4 (part) | `CreatePackageService.java:98-160` |
| [LV-021](#lv-021) | A case that never reaches COMPLETED blocks its contract for ever; held files sit in a hidden holding case with no expiry | high | MOOT (owner Q3 19:17) | 02 intake | 02 S2, OWNER Q7 | `DocumentPackage.java:212-222` |
| [LV-022](#lv-022) | The 7-day stop misses many undelivered exports (no first failure time, open jobs keep files) | high | MOOT (owner Q2 19:18) | 03 / 06 / 07 | 03 S3, 06 S1, IR-4 (part) | `ExportJobService.java:828-847` |
| [LV-023](#lv-023) | Empty-case expiry takes the 100 oldest CREATED cases, then filters "no documents" in memory; 100 abandoned cases with files stop it for good | medium | FIXED (0137) | 04 cases / 07 retention | X-5, 12 (empty-case expiry can starve) | `JpaPackageRepositoryAdapter.java:93-100` |
| [LV-024](#lv-024) | Export "Waiting for you", the IT queue, its group counts and "Retry group" read only the first 500 jobs | medium | FIXED (0137) | 06 export / 03 pipeline | X-6, 03 S10 | `ExportJobService.java:101` |
| [LV-025](#lv-025) | Review items: the screen asks 500, the backend returns at most 100; cases beyond them show "No open findings" and no Review button | medium | FIXED | 05 review / 13a | 05 #2, 13a S4 | `FocusedReviewService.java:125` |
| [LV-026](#lv-026) | The old review-task API is live and bypasses the V1 review rules (confirm without a box, confirm an unread page, no decide-once, no resume) | medium | OPEN | 05 review / 01 detection | 05 #5, 01 orchestration S2, 01 DETECTION-MAP #6 | `FindingReviewService.java:66` |
| [LV-027](#lv-027) | "Manual fallback active" is read from the audit trail; a later normal review counts as fallback, and a failed audit write leaves the case stuck | medium | OPEN | 05 review | 05 #8, CODE-019 | `ManualFallbackPagePreviewService.java:111-115` |
| [LV-028](#lv-028) | No size limit on watched-folder files, and each file is read five or more times | medium | PARTLY FIXED (R26-C4: size) | 02 intake | 02 S7, CODE-013 | `LocalWatchedFolderSourceAdapter.java:229-240` |
| [LV-029](#lv-029) | An unknown accepted/rejected behaviour value deletes the claim marker and leaves the drop in `_processing`; with LEAVE/LEAVE accepted drops are re-read every scan | medium | OPEN | 02 intake | 02 S8, IR-18 | `LocalWatchedFolderSourceAdapter.java:134-163` |
| [LV-030](#lv-030) | Scan Bridge keeps scanned PDFs and non-sensitive case fields as plain files on the workstation; problem files and ATTENTION_REQUIRED scans are never removed | medium | PARTLY FIXED (0144) | 02 intake | 02 S15, X-2 | `ScanSessionService.java:460-478` |
| [LV-031](#lv-031) | Legacy `/finalize` approves a case without the case-field check, final approval or export; test tools still call it | medium | OPEN | 03 pipeline / 04 cases | 03 S5 | `PackageFinalizationService.java:54-115` |
| [LV-032](#lv-032) | Lease renewals share a 2-thread timer pool with the sweeps; a slow sweep can let good claims expire | medium | OPEN | 03 pipeline | 03 S7, IR-17 | `StageJobWorkers.java:69-73` |
| [LV-033](#lv-033) | `POST /api/v1/packages` accepts `packageType=API_SUBMISSION` from a person, which skips the readable-PDF and 500-page checks and empty-case expiry | medium | OPEN | 04 cases | 04 S2, IR-13 | `PackageController.java:108-113` |
| [LV-034](#lv-034) | Case panel hides a waiting case-field check: no Review action, "No open findings", badge counts findings only (owner defect D1) | medium | FIXED (0132, panel and Cases row; the Review badge still counts findings only) | 13a frontend-cases / 08 | 13a S1, 08 S10, 04 S12 | `CaseDrawer.tsx:422-424` |
| [LV-035](#lv-035) | Unsaved Admin edits are wiped by re-renders and by saving another card, with no warning on leaving (owner defect D4) | medium | FIXED (0132; sheets still close without asking, browser Back does not ask) | 13b frontend-admin / 08 | 08 S1, 13b S1, IR-15 | `shared.tsx:62-66` |
| [LV-036](#lv-036) | Reports trend chart calls a hook after an early return and crashes when the trend goes from empty to filled | medium | OPEN | 13b frontend-admin | 13b S3, IR-16 | `Reports.tsx:340` |
| [LV-037](#lv-037) | Support > Status shows every entity's recent failures to any entity's IT admin; the diagnostic bundle is installation-wide | medium | FIXED (0271) | 11 operations | 11 #6, IR-12 | `SupportStatusController.java:59` |
| [LV-038](#lv-038) | Outbound address check and connect resolve the name separately (DNS rebinding) on the app-side HTTP clients | medium | OPEN | 06 export / 10 security | 06 S3 (part), 10 #2, CODE-010 | `DerivedDestinationDeliveryAdapter.java:119-127` |
| [LV-039](#lv-039) | "Accepted, check later" from a destination is treated as rate-limited: a worker is taken away and "asked to slow down" is audited each time | medium | OPEN | 06 export | 06 S5 | `ProfileDestinationDeliveryAdapter.java:332-338` |
| [LV-040](#lv-040) | Direct split sends (`/derived-deliveries/{id}/send`, `/technical-retry`) bypass the export job and can race a SPLIT_EXPORT job | medium | OPEN | 06 export | 06 S6, CODE-012 | `DerivedDeliveryController.java:25-30` |
| [LV-041](#lv-041) | Turning off the purge scheduler or a closed work gate silently suspends all deletion; no "deletions overdue" alert | medium | OPEN | 07 retention | 07 #3 | `RetentionPurgeScheduler.java:25` |
| [LV-042](#lv-042) | Some stored-file deletes bypass the erase log, so they can come back after a restore; the unrecorded-file sweep does not cover them all | medium | OPEN | 07 retention | 07 #8, CODE-015 | `ErasurePort.java:11` |
| [LV-043](#lv-043) | A held case-field check stays "held" after the case is rejected or cancelled, so a rejected case keeps appearing in Review | medium | OPEN | 08 casefields-admin | 08 S2 | `JdbcCaseFieldCheckStore.java:76-96` |
| [LV-044](#lv-044) | Page metering can starve: the 200 oldest unrecorded rows are retried for ever if their entity is not in the licence, so newer usage is never counted | medium | OPEN | 09 platform-setup | 09 #1 | `PlatformUsageMeter.java:82-87` |
| [LV-045](#lv-045) | Platform Operations may name any entity id in platform endpoints without checking it is one of the admitted customer's entities | medium | OPEN | 10 security | 10 #7, CODE-014 | `BrandingController.java:43-80` |
| [LV-046](#lv-046) | The ZAP web scan runs in LOCAL mode only; the OIDC filter chain, its CORS and 401 path, and Platform Operations endpoints are never scanned | medium | OPEN | 10 security / 14 | 10 #8, CODE-016 | `test-tools/web-scan/web-scan.mjs:28` |
| [LV-047](#lv-047) | No API rate limiting or lockout for failing token or test sign-in calls | medium | OPEN | 10 security | 10 #9 | `SignInConnectionTest.java:35` |
| [LV-048](#lv-048) | Browser access and refresh tokens are kept in `sessionStorage` and no Content-Security-Policy for the screens was found | medium | OPEN | 10 security / 13b | 10 #10, 13b S9, CODE-018 | `api/auth.ts:42-48` |
| [LV-049](#lv-049) | The compliance report parses free-text audit details; a wording change silently turns values into "not recorded" | medium | OPEN | 11 operations | 11 #1 | `PolicyHistory.java:21-22` |
| [LV-050](#lv-050) | Support search on the main id does not exclude sensitive values and does not escape `%`/`_` | medium | OPEN | 11 operations | 11 #9 | `JdbcSupportIncidentSearchRepository.java:90-93` |
| [LV-051](#lv-051) | `lockForUpdate` silently does nothing outside a transaction, and no scheduled job opens one; every scheduled write path runs unlocked | medium | OPEN | 04 / 02 / 07 (scheduled jobs) | X-10, 02 S11 | `JpaPackageRepositoryAdapter.java:59-70` |
| [LV-052](#lv-052) | Production sends no context size to the model (`num_ctx` 0), so a long page prompt can be cut by the server without notice | medium | OPEN | 01 detection | X-13 | `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:366-376` |
| [LV-053](#lv-053) | Cases list cuts long contract numbers and squeezes chosen columns into one ellipsised line; chosen column order is ignored (owner defect D6) | medium | FIXED (0132) | 13a frontend-cases | 13a S3 | `Desk.tsx:481` |
| [LV-054](#lv-054) | Cases list stops at 5,000 cases (50 pages); counts and groups are then wrong without a warning | medium | OPEN | 13a frontend-cases | 13a S5, 13b S15 | `api/client.ts:702-728` |
| [LV-055](#lv-055) | Cases list cost: every 4 s up to 50 x 100 cases, each with a separate documents query, case fields and a reject/incident lookup (N+1) | medium | OPEN | 04 cases / 12 database | 04 S9, 12 (N+1 reads) | `JpaPackageRepositoryAdapter.java:135-141` |
| [LV-056](#lv-056) | Review screen polling every 5 s loads up to 250 cases with documents, findings, a policy read per finding and the extracted text (up to 20 MB) of each document | medium | OPEN | 05 review | 05 #3 | `studio/data.ts:235` |
| [LV-057](#lv-057) | `Test-LexaVault-OidcSessionContinuity.ps1` cannot run: it needs `frontend/securedoc-ui/e2e/`, which no longer exists | medium | OPEN | 14 build-ci-tools | 14 #3 | `scripts/testing/Test-LexaVault-OidcSessionContinuity.ps1:52-60` |
| [LV-058](#lv-058) | Export E2E, install-proof-style checks and most test tools are not in CI; most node tools need Windows PowerShell | medium | OPEN | 14 build-ci-tools | 14 #7, 14 #8 | `test-tools/intake-paths/intake-paths.mjs:710` |
| [LV-059](#lv-059) | Sender file names and intake metadata survive the file purge with no clean-up (names can name a person) | medium | OPEN | 02 / 06 / 07 (metadata) | 02 S10, 06 S4, CODE-017 | `JpaDeliverySubmissionRepositoryAdapter.java:40` |
| [LV-060](#lv-060) | Rule reader: a damaged or Luhn-valid number bound to a business label ("Reference no.") becomes a card when card words are anywhere within 160 characters | medium | OPEN | 01 detection | 01 rules S2 | `LocalRuleBasedDetectionAdapter.java@1f51b926:846-854` |
| [LV-061](#lv-061) | Rule reader sends every unlabelled 8-17 digit number, letter+digit token, old date or lone 3-4 digit number near a card to Review; the final check then blocks on them too | medium | OPEN | 01 detection | 01 rules S3 | `OptInPatternDetector.java:289-307` |
| [LV-062](#lv-062) | Unlabelled SSN-shaped values are covered automatically at 0.90; a business label in the header row above does not count | medium | OPEN | 01 detection | 01 rules S4 | `LocalRuleBasedDetectionAdapter.java@1f51b926:615-633` |
| [LV-063](#lv-063) | Value validation covers only SSN, card, DOB and score; the SSN validator ignores never-issued ranges and supports on any SSN word in the window | medium | OPEN | 01 detection | 01 rules S5, 01 AI reader S4 | `LocalRuleBasedDetectionAdapter.java:203-217` |
| [LV-064](#lv-064) | No reader compares values with the case's own fields, so a contract or member number shaped like an SSN or account is decided by label words only | medium | FIXED (0130) | 01 detection | 01 rules S6, 01 orchestration S7, 01 AI reader S9 | `CaseFieldRedactionRule.java:30-39` |
| [LV-065](#lv-065) | Vision findings are never checked against the page: no value, no OCR-text-in-box check, no document-kind or format check, also on finished pages | medium | PARTLY FIXED (0131) | 01 detection | 01 rules S7, 01 OCR S1, 01 redaction S4 | `VisionPageResult.java:29` |
| [LV-066](#lv-066) | Business-label distance is measured on both sides, so the next field's label can send a real SSN or card to Review | medium | OPEN | 01 detection | 01 AI reader S2 | `SensitiveCandidatePlausibilityPolicy.java:190-193` |
| [LV-067](#lv-067) | AI-only and vision-only values are fixed at 0.75 whatever the evidence, so a correct, labelled value can never be redacted automatically | medium | FIXED (0130, 0131; score no longer decides, 0163) | 01 detection | 01 AI reader S5, 01 orchestration S8, 01 OCR (VISION_CONFIDENCE out of date), 01 DETECTION-MAP #1 | `SensitiveDataDetectionService.java:996-1001` |
| [LV-068](#lv-068) | Labelled last-4 SSNs can be dropped silently: the service needs SSN words in the model's quote, the prompt does not ask for them | medium | OPEN | 01 detection | 01 AI reader S6 | `SensitiveDataDetectionService.java:1361-1368` |
| [LV-069](#lv-069) | OCR "unsure field" signals (0.50), AI-alone and vision-only values (0.75) are auto-redacted if an admin lowers the threshold, although they are meant always to go to a person | medium | OPEN | 01 detection | 01 orchestration S1, 01 DETECTION-MAP #5 | `OcrSensitiveFieldSafetyPolicy.java:42` |
| [LV-070](#lv-070) | GROUP_INCOMPLETE sends every ID card, licence, DOB-only form, SSN card or W-9 page to Review | medium | FIXED (0131; removed 0163) | 01 detection | 01 orchestration S3, 01 OCR S2, 01 OCR (GROUP_INCOMPLETE out of date), 01 DETECTION-MAP #2 | `VisionFindings.groupIncomplete` (removed in 0163) |
| [LV-071](#lv-071) | One value, one finding is not met: a tight vision box and a row-wide text box of the same value stay two findings (D8); unboxed text findings never merge with vision | medium | FIXED (0131) | 01 detection | 01 orchestration S6, 01 OCR S6 | `VisionFindings.java:60` |
| [LV-072](#lv-072) | The OCR guard is narrow: label must start the line with a delimiter; no "Birth Date", "D.O.B.", table headers or geometry | medium | PARTLY FIXED (0131) | 01 detection | 01 OCR S5 | `OcrSensitiveFieldSafetyPolicy.java:46-49` |
| [LV-073](#lv-073) | A scanned page with a scanner text layer over 400 characters is never OCR'd for its text; the text readers search the scanner's layer | medium | OPEN | 01 detection | 01 OCR S7, 01 DETECTION-MAP #10 | `HybridPdfTextExtractionAdapter.java:142-150` |
| [LV-074](#lv-074) | The final pattern check has no confidence floor and no label rule, so 0.60-0.70 unlabelled or damaged candidates become page checks | medium | FIXED (0165) | 01 detection | 01 redaction S1, 01 DETECTION-MAP #3 | `FinalPatternCheck.java:442-488` |
| [LV-075](#lv-075) | The final check reads different OCR than detection did (redacted 150-DPI image upscaled), so a new misreading becomes a page check or a failed document | medium | OPEN | 01 detection | 01 redaction S2 | `PdfBoxBurnFlatRedactionAdapter.java:274-292` |
| [LV-076](#lv-076) | After review, a new final-check hit on a page a person finished fails the whole document (LV-RED-002) instead of asking again | medium | FIXED (0131) | 01 detection | 01 redaction S3, 01 DETECTION-MAP #3 | `DocumentRedactionService.java:682-692` |
| [LV-077](#lv-077) | "One review stop per case" is not absolute: after review the final/second check sends unseen pages to a person again, and the second check is skipped (`\|\|`) when the final check holds pages | medium | PART FIXED (0316, switch) | 01 detection / 05 review | 05 #12, 01 redaction S10, CODE-007 | `DocumentRedactionService.java:554-561` |
| [LV-078](#lv-078) | The trial-file check before review swallows every runtime failure as "nothing to review" | medium | OPEN | 01 detection | CODE-002, 05 #12 (part), 01 redaction S5 (part) | `DocumentRedactionService.java:227-235` |
| [LV-079](#lv-079) | Routing reads the redacted file: a covered marker is lost, and substring matching lets a short marker value match inside other text | medium | OPEN | 01 detection / 06 export | 01 redaction S12 | `PdfRoutingMarkerDetectionAdapter.java:103-113` |
| [LV-080](#lv-080) | A delivered case whose split or master export job never finishes keeps its originals (and master copy) past the keep time | medium | OPEN | 07 retention / 06 export | 07 #2 | `PackageLifecycleService.java:301` |
| [LV-081](#lv-081) | Code still joins, holds and versions cases (batches, holding cases, version recognition, "Link as new version", 409 on a reused source id) | high | TO BUILD (owner Q3 19:17) | 02 intake / 04 cases | CODE-003, DOC-002, IR-27, 13a S9, 02 O5 | `DocumentPackage.java:208-222` |
| [LV-082](#lv-082) | Duplicate-file rule: whole-file fingerprint per entity, atomic, kept after erasure, not billed; today's copy check works only inside a later batch and races | medium | TO BUILD (owner Q3 19:17) | 02 intake | 02 S4, X-12, ARCH-002, IR-20 | `CaseBatchIntake.java:179-184` |
| [LV-083](#lv-083) | Start check refuses a non-local text model and pins a digest (task 0110); only the default server is checked; the AI code is Ollama-specific | medium | FIXED (0139) | 09 platform-setup / 01 detection | IR-10, 09 #5, 01 AI reader S7, 01 AI reader S8 | `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/AiPinStartCheck.java:38-60` |
| [LV-084](#lv-084) | Qwen model names are product defaults, a Java fallback, a live-table seed, benchmark defaults and script defaults | medium | FIXED (0139) | 09 / 12 / 14 / 15 | OWNER Q1, 12 (public repository: 023 seed), 15 #1, 14 #2, 14 cleanup (scripts and docs) | `backend/securedoc-api/src/main/resources/application.yml:150-153` |
| [LV-085](#lv-085) | View menu drops below the heading and its panel opens off to the left when the toolbar wraps (owner defect D5) | medium | FIXED (0132; cause was different) | 13a frontend-cases | 13a S2 | `Desk.tsx:481` |
| [LV-086](#lv-086) | A RUNNING export is not stopped by the keep-limit rule and may complete a case failed in the same sweep | medium | MOOT (owner Q2 19:18) | 03 / 07 | 03 S4, 07 #7 | `MasterExportCompletion.java:61-62` |
| [LV-087](#lv-087) | Final purge races a next batch and can erase the new originals | medium | MOOT after LV-081 (live until built) | 07 / 04 | X-9 | `PackageLifecycleService.java:373-386` |
| [LV-088](#lv-088) | Files of a case waiting in Review or Approval have no delete time | medium | MOOT (owner Q2 19:06) | 07 retention | 07 #1, OWNER Q2 | `PackageLifecycle.java:152-164` |
| [LV-089](#lv-089) | Polling stages PDFs in a fixed, shared temp folder created with default permissions | low | FIXED (0144) | 02 intake | X-3 | `HttpPollingSourceAdapter.java:46` |
| [LV-090](#lv-090) | The PDF password is cleared but `new String(password)` makes a copy that cannot be cleared; the controller comment promises more | low | OPEN | 02 intake / 10 | IR-28, X-14 | `PdfBoxDecryptionAdapter.java:39` |
| [LV-091](#lv-091) | The password check trusts `X-Forwarded-Proto` from any client | low | OPEN | 02 intake | 02 S13 | `PdfPasswordPart.java:68-74` |
| [LV-092](#lv-092) | Push upload holds a DB transaction and the intake row lock for the whole multipart request | low | FIXED (R27-C2b) | 02 intake | 02 S14 | `ExternalIntakeController.java:47` |
| [LV-093](#lv-093) | Polling retries final refusals (invalid content type, too large) with no pause | low | OPEN | 02 intake | 02 S12 | `PollingIntakeService.java:383-392` |
| [LV-094](#lv-094) | Manifest entries with the same base name in different sub-folders get the same file name and ids | low | OPEN | 02 intake | 02 S9 | `WatchedFolderIntakeService.java:261-263` |
| [LV-095](#lv-095) | WIA helper output is read only after exit; bridge allows up to 1000 pages while the case limit is 500 | low | OPEN | 02 intake | 02 S16 | `WindowsWiaScannerClient.java:181-190` |
| [LV-096](#lv-096) | Intake cleanup and held-batch join retry the same first N rows; permanent failures block the rest | low | OPEN | 02 intake | X-8 | `SpringDataExternalIntakeRepository.java:23` |
| [LV-097](#lv-097) | Stage jobs that hit LV-PRC-008 show in the export IT queue with destination "none" and can be retried from it | low | OPEN | 03 pipeline | 03 S1 | `ExportJobService.java:285-287` |
| [LV-098](#lv-098) | AI outage state is per-server memory; with several servers the banner depends on which answers | low | OPEN | 03 pipeline | 03 S8 | `AiServerOutage.java:30` |
| [LV-099](#lv-099) | The document processing lock uses the server clock, unlike every other lease | low | OPEN | 03 pipeline | 03 S9 | `DatabaseProcessingLockAdapter.java:31` |
| [LV-100](#lv-100) | Vision fallback re-reads a page inside the step transaction, holding a DB connection during a model call | low | OPEN | 03 pipeline | 03 S11 | `StagedProcessingService.java:797-798` |
| [LV-101](#lv-101) | SUBMITTED recovery reads 100 unordered rows and filters live leases in memory | low | OPEN | 03 pipeline | X-7 | `PackageProcessingRecoveryScheduler.java:95-109` |
| [LV-102](#lv-102) | The per-node `dispatchFailures` map keeps entries whose retry succeeded on another node; attempts are counted per node | low | OPEN | 03 pipeline | X-16 | `InProcessPackageProcessingDispatcher.java:49` |
| [LV-103](#lv-103) | `outbox_events` is written on every domain event and never read or deleted | low | OPEN | 03 / 12 / 01 | 03 S6, 12 (outbox), 01 DETECTION-MAP #12 | `OutboxDomainEventPublisher.java:54-68` |
| [LV-104](#lv-104) | A purge or clean-up that always fails writes a failure audit row every sweep for ever | low | OPEN | 11 / 07 | X-15 | `PackageLifecycleService.java:465-475` |
| [LV-105](#lv-105) | Cancelled cases can stay on the Cases list (contract-check move and intake expiry cancel without hiding) | low | OPEN | 04 cases | 04 S4 | `SpringDataDocumentPackageRepository.java:43` |
| [LV-106](#lv-106) | Single approval has no four-eyes check (bulk approval has) | low | OPEN | 04 cases | 04 S5 | `FinalDeliveryApprovalService.java:37-55` |
| [LV-107](#lv-107) | Approve is not one transaction: a crash between grant and status change makes the case skip approval on resume | low | OPEN | 04 cases | 04 S6 | `PackageLifecycleController.java:80-89` |
| [LV-108](#lv-108) | Ordinary upload stores the original before checking the case status; a refused upload leaves a stored file | low | OPEN | 04 cases | 04 S8 | `UploadDocumentService.java:264-282` |
| [LV-109](#lv-109) | Find matches any non-sensitive value by substring, ignoring each field's searchable flag and search mode | low | OPEN | 04 cases | 04 S10 | `Desk.tsx:165` |
| [LV-110](#lv-110) | Priority can be changed on closed cases | low | OPEN | 04 cases | 04 S11 | `CasePriorityService.java:66-76` |
| [LV-111](#lv-111) | Held reason is guessed from today's threshold instead of the stored reason | low | OPEN | 05 review | 05 #4 | `FocusedReviewService.java:347-360` |
| [LV-112](#lv-112) | Manual fallback start is not guarded against a double start | low | OPEN | 05 review | 05 #9 | `ManualFallbackService.java:118-123` |
| [LV-113](#lv-113) | Removing a manual box does not check the document is still REDACTING (adding does) | low | OPEN | 05 review | 05 #10 | `ManualFallbackService.java:231-233` |
| [LV-114](#lv-114) | Preview of an item whose case left review answers 409 INVALID_STATE instead of REV_002 | low | OPEN | 05 review | 05 #13 | `ReviewPagePreviewService.java:92` |
| [LV-115](#lv-115) | Reviewer reasons (`reason`, task `comment`) are sanitised and then dropped | low | OPEN | 05 review | 05 #14 | `api/client.ts:912` |
| [LV-116](#lv-116) | Draft test of a document store throws LV-CFG-003 instead of answering "address not allowed"; saving an enabled store with an unresolved name is refused | low | OPEN | 06 export | 06 S7 | `DestinationProfiles.java:157-161` |
| [LV-117](#lv-117) | Enabling a connection does not re-check its address | low | OPEN | 06 export | 06 S8 | `IntegrationConnectionService.java:205-223` |
| [LV-118](#lv-118) | Local folder refuses names containing `..` (NEEDS_IT) and does not clean Windows-illegal characters | low | OPEN | 06 export | 06 S9 | `LocalFolderDeliveryAdapter.java:308-310` |
| [LV-119](#lv-119) | PUT export retention resets the master period when the field is omitted | low | OPEN | 06 export | 06 S11 | `ExportRetentionService.java:131-137` |
| [LV-120](#lv-120) | Routing-rule validation with no destination id calls the repository with null | low | OPEN | 06 export | 06 S12 | `RoutingRuleService.java:48` |
| [LV-121](#lv-121) | File-share root is any server path IT types, created if missing | low | OPEN | 06 export | 06 S13 | `DerivedDestinationDeliveryAdapter.java:84` |
| [LV-122](#lv-122) | Changing a keep period does not move existing delete times, and the admin hint does not say so | low | OPEN | 07 retention | 07 #4 | `PackageLifecycle.java:91-92` |
| [LV-123](#lv-123) | Reprocess, technical retry and interrupted processing erase split copies inside their own retention | low | OPEN | 07 retention | 07 #9 | `ReprocessPackageService.java:93-97` |
| [LV-124](#lv-124) | Erasure deletes `stored_files` by key only, ignoring the storage provider part of the key | low | OPEN | 07 / 12 | 07 #10, 12 (erase by key) | `StoredFileErasure.java:122` |
| [LV-125](#lv-125) | Retiring a storage provider that still holds files is allowed; unmounting it later blocks the erase log | low | OPEN | 07 retention | 07 #13 | `ProcessingStorageConfigurationService.java:103-112` |
| [LV-126](#lv-126) | Field check is re-run on every view and twice per decision (re-reads every document's text) | low | OPEN | 08 casefields-admin | 08 S3 | `CaseFieldCheckService.java:154` |
| [LV-127](#lv-127) | A MOVE_NEEDED answer can leave a new, unused business record; a plain Main-ID change leaves old values | low | OPEN | 08 casefields-admin | 08 S4 | `CaseFieldCheckDecisions.java:270-285` |
| [LV-128](#lv-128) | Lifecycle, reporting and columns saves are not one transaction with their audit | low | OPEN | 08 casefields-admin | 08 S6 | `BusinessAdminController.java:98` |
| [LV-129](#lv-129) | No optimistic check on the sensitive-data policy: last admin write wins | low | OPEN | 08 casefields-admin | 08 S7 | `JpaTenantRedactionPolicyRepositoryAdapter.java:37-57` |
| [LV-130](#lv-130) | `markNotPrinted` matches by label, also on switched-off fields | low | OPEN | 08 casefields-admin | 08 S8 | `CaseFieldSettings.java:153-160` |
| [LV-131](#lv-131) | `autoRedactThreshold` is a primitive double, so leaving it out is refused instead of keeping the stored value | low | OPEN | 08 casefields-admin | 08 S11 | `UpdateSensitiveDataPolicyRequest.java:7` |
| [LV-132](#lv-132) | First-entity refusals are not audited | low | OPEN | 09 platform-setup | 09 #3 | `EntitySlotService.java:179-205` |
| [LV-133](#lv-133) | Delivery-type default differs inside one class (`local` vs `document-store`) | low | OPEN | 09 / 11 | 09 #4, 11 #14 | `PlatformHealthService.java:125` |
| [LV-134](#lv-134) | Health overview loads up to 250 cases and one incident query per failed case per call | low | OPEN | 09 platform-setup | 09 #6 | `PlatformHealthService.java:146-152` |
| [LV-135](#lv-135) | Case-field carry-over is not one transaction | low | OPEN | 09 platform-setup | 09 #7 | `CaseFieldCarryOver.java:99-126` |
| [LV-136](#lv-136) | `StoredLicenceKey` reads and verifies the stored licence on each call | low | OPEN | 09 platform-setup | 09 #8 | `StoredLicenceKey.java:46-48` |
| [LV-137](#lv-137) | Validation messages of INT/SCN/CFG/LIC errors are sent to the caller | low | OPEN | 10 security | 10 #4 | `GlobalExceptionHandler.java:153` |
| [LV-138](#lv-138) | A grant-role misconfiguration answers 409 INVALID_STATE, unaudited as a sign-in refusal | low | OPEN | 10 security | 10 #5 | `PlatformIdentityReads.java:109` |
| [LV-139](#lv-139) | A suspended entity gets LV-AUT-003 instead of the dedicated LV-AUT-005 | low | OPEN | 10 security | 10 #6 | `TenantBoundaryGuard.java:21-23` |
| [LV-140](#lv-140) | Client-chosen correlation ids are kept and written into audit records | low | OPEN | 10 security | 10 #11 | `RequestCorrelationFilter.java:30-49` |
| [LV-141](#lv-141) | Issuer comparison is exact text; a trailing slash refuses switching | low | OPEN | 10 security | 10 #12 | `LoginConnectionService.java:193` |
| [LV-142](#lv-142) | One global lock for draft tests and an unbounded per-connection answer map | low | OPEN | 10 security | 10 #13 | `LoginConnectionService.java:61` |
| [LV-143](#lv-143) | Legacy vault: access requests can never be made (no rule), so approve/deny can never act | low | OPEN | 10 / 07 / 15 | 10 #3, 15 #11, 07 #14 | `ArtifactAccessRequestController.java:57` |
| [LV-144](#lv-144) | Report facts depend on audit rows through a DB trigger, including an action nobody writes (`REVIEW_REJECTED`) and text resource types | low | OPEN | 11 / 12 | 11 #2, 12 (reporting trigger) | `backend/securedoc-infrastructure/src/main/resources/db/changelog/025-reporting-package-facts.xml:235-302` |
| [LV-145](#lv-145) | Intake observation counts on the Overview are all-time, other numbers are for the period | low | OPEN | 11 operations | 11 #3 | `JpaOperationsReadAdapter.java:221-231` |
| [LV-146](#lv-146) | Old CSV export ignores source-system and level filters | low | OPEN | 11 operations | 11 #4 | `OperationsController.java:130` |
| [LV-147](#lv-147) | Time-zone fallbacks differ per report tab | low | OPEN | 11 operations | 11 #5 | `DailyReportService.java:91` |
| [LV-148](#lv-148) | Product telemetry is not separated under the rolling log profile and loses its fields | low | OPEN | 11 operations | 11 #7 | `ProductTelemetryService.java:20` |
| [LV-149](#lv-149) | CSV neutralising checks only `= + - @`, not tab or carriage return | low | OPEN | 11 operations | 11 #8 | `CsvCells.java:16-25` |
| [LV-150](#lv-150) | Incident events are read oldest first, then cut; the newest are hidden | low | OPEN | 11 operations | 11 #10 | `JpaProcessingIncidentRepositoryAdapter.java:58-62` |
| [LV-151](#lv-151) | `recordNothingPlanned` uses event type PROCESSING_RECOVERY_EXHAUSTED for a different cause | low | OPEN | 11 operations | 11 #11 | `ProcessingIncidentService.java:182` |
| [LV-152](#lv-152) | Incident metadata filter drops any key containing "pan", "dob", "content", "response" | low | OPEN | 11 operations | 11 #12 | `ProcessingIncidentService.java:376-383` |
| [LV-153](#lv-153) | Compliance appendix (up to 366 days of audit rows) is built in memory | low | OPEN | 11 operations | 11 #13 | `ComplianceReportService.java:336-345` |
| [LV-154](#lv-154) | Append-only audit relies on the app not being table owner or superuser | low | OPEN | 11 operations | 11 #16 | `backend/securedoc-infrastructure/src/main/resources/db/changelog/088-audit-records-append-only.xml:1` |
| [LV-155](#lv-155) | Compliance contents page lists four sections; five are printed | low | OPEN | 11 operations | 11 #18 | `PdfBoxComplianceReportAdapter.java:305-311` |
| [LV-156](#lv-156) | Paging rounds the offset (`page = offset / limit`) | low | OPEN | 12 database | 12 (paging) | `JpaPackageRepositoryAdapter.java:75` |
| [LV-157](#lv-157) | Watched-folder settings update-then-insert can fail with a duplicate key on two saves | low | OPEN | 12 database | 12 (update-then-insert) | `JpaWatchedFolderSettingsRepositoryAdapter.java:54-76` |
| [LV-158](#lv-158) | Moving artifacts to another storage provider by JDBC does not bump the version; an earlier JPA copy can write the old provider back | low | OPEN | 12 database | 12 (JDBC artifacts) | `JdbcProcessingStorageConfigurationRepository.java:202-205` |
| [LV-159](#lv-159) | Retired tables still hold foreign keys to cases and tenants | low | OPEN | 12 database | 12 (retired FKs) | `backend/securedoc-infrastructure/src/main/resources/db/changelog/023-document-intelligence-foundation.xml:51-83` |
| [LV-160](#lv-160) | Sensitive search limited to 100 matches; Find does no sensitive search | low | OPEN | 13a frontend-cases | 13a S6 | `studio/data.ts:258` |
| [LV-161](#lv-161) | "Waiting since" uses the last update, so any change restarts the clock | low | OPEN | 13a frontend-cases | 13a S7 | `Desk.tsx:490` |
| [LV-162](#lv-162) | Upload limits are copied by hand in the screen | low | PARTLY FIXED (R26-C4: size read from the server) | 13a frontend-cases | 13a S11 | `intakeRules.ts:6-19` |
| [LV-163](#lv-163) | Scan Bridge first write always fails once (no token until a refusal) | low | OPEN | 13a frontend-cases | 13a S12 | `scanBridgeClient.ts:103` |
| [LV-164](#lv-164) | Bulk selection counts every case in the group while only 25 rows are drawn | low | OPEN | 13a frontend-cases | 13a S13 | `Desk.tsx:191` |
| [LV-165](#lv-165) | "Apply" closes the sheet and looks like saving (owner defect D2) | low | FIXED (0132) | 13b frontend-admin | 13b S2 | `FieldsArea.tsx:192-203` |
| [LV-166](#lv-166) | Sign-in admin ignores load errors and shows an empty card | low | OPEN | 13b frontend-admin | 13b S4 | `IdentityArea.tsx:22` |
| [LV-167](#lv-167) | Branding changes do not show until reload | low | OPEN | 13b frontend-admin | 13b S5 | `BrandingContext.tsx:1` |
| [LV-168](#lv-168) | Direct `fetch` calls skip session-expired handling and the tenant-revision check | low | OPEN | 13b frontend-admin | 13b S6 | `api/client.ts:455` |
| [LV-169](#lv-169) | Audit trail shows only 50 rows with no paging | low | OPEN | 13b frontend-admin | 13b S8 | `AuditArea.tsx:156-158` |
| [LV-170](#lv-170) | Sign-in address check allows `http://` while its message says https | low | OPEN | 13b frontend-admin | 13b S10 | `signInRules.ts:18` |
| [LV-171](#lv-171) | Manual case reloads the big page image after every mark and does not register drawn boxes as unsaved work | low | OPEN | 13b frontend-admin | 13b S13 | `ManualCase.tsx:184` |
| [LV-172](#lv-172) | `Start-LexaVault-OIDC.ps1` would not start a working app (model digest mismatch, IPv4-only port test) | low | OPEN | 14 build-ci-tools | 14 #2 | `Start-LexaVault-OIDC.ps1:101-113` |
| [LV-173](#lv-173) | Packaged customer bundle carries development material (demo licence, trusted dev keys, internal CI notes) | low | OPEN | 14 build-ci-tools | 14 #4 | `make-package.sh:27-28` |
| [LV-174](#lv-174) | Data-dictionary update script carries on after the container never became ready | low | OPEN | 14 build-ci-tools | 14 #10 | `Update-LexaVault-DataDictionary.sh:25-29` |
| [LV-175](#lv-175) | `Initialize-LexaVault-LocalDatabase.sh` has no development-build check | low | MOOT (script deleted in 0234) | 14 build-ci-tools | 14 #11 | Initialize-LexaVault-LocalDatabase.sh (deleted in 0234) |
| [LV-176](#lv-176) | ROUND-PROCESS names queue files that are not in the repository | low | OPEN | 14 build-ci-tools | 14 #13 | `docs/process/ROUND-PROCESS.md:11` |
| [LV-177](#lv-177) | Vision benchmark default prompt is v1; the product uses vision-prompt-v2 | low | OPEN | 15 leftovers | 15 #2 | `VisionClient.java:39` |
| [LV-178](#lv-178) | The "24-contract benchmark" is not in the repository | low | FIXED (0133) | 15 leftovers | 15 #3 | `test-tools/owner-run/owner-run.mjs:318-323` |
| [LV-179](#lv-179) | Benchmark records `OLLAMA_NUM_PARALLEL` from its own process, not the server's | low | OPEN | 15 leftovers | 15 #5 | `BenchmarkMain.java:110` |
| [LV-180](#lv-180) | GPU sampler reads the first GPU only | low | OPEN | 15 leftovers | 15 #6 | `GpuSampler.java:36-41` |
| [LV-181](#lv-181) | Three router packages in the lockfile have no integrity hash | low | OPEN | 15 leftovers | 15 #7 | `frontend/securedoc-ui/package-lock.json:870` |
| [LV-182](#lv-182) | LV-PRC-001 comes only from text extraction; other staging callers surface a raw IOException for a damaged PDF | low | OPEN | 15 leftovers | 15 #9 | `PdfBoxTextExtractionAdapter.java:80` |
| [LV-183](#lv-183) | Rule confidence constants are hard-coded to the 0.80 default threshold | low | OPEN | 01 detection | 01 rules S8 | `LocalRuleBasedDetectionAdapter.java:458-465` |
| [LV-184](#lv-184) | "DLN" licence label is not recognised | low | OPEN | 01 detection | 01 rules S9 | `OptInPatternDetector.java:75-78` |
| [LV-185](#lv-185) | Licence formats in code and catalog doc differ (KS) | low | OPEN | 01 detection | 01 rules S10 | `OptInPatternDetector.java@1f51b926:739` |
| [LV-186](#lv-186) | DOB age limit is 125 years in the validator, 120 in the rules | low | OPEN | 01 detection | 01 rules S11 | `LocalRuleBasedDetectionAdapter.java:351` |
| [LV-187](#lv-187) | Regex patterns compiled per call or per run | low | OPEN | 01 detection | 01 rules S12 | `LocalRuleBasedDetectionAdapter.java:369` |
| [LV-188](#lv-188) | A Luhn failure is never a reject for an AI card, even in business context with no card words | low | FIXED (0130) | 01 detection | 01 AI reader S3 | `SensitiveCandidatePlausibilityPolicy.java:265-275` |
| [LV-189](#lv-189) | No direct test of `FindingEvidenceConfidencePolicy` | low | OPEN | 01 detection | 01 AI reader S10 | `FindingEvidenceConfidencePolicy.java:1` |
| [LV-190](#lv-190) | Box-only OCR signals on pages two batches share are kept twice | low | OPEN | 01 detection | 01 orchestration S4 | `PageBatchFindings.java:55-59` |
| [LV-191](#lv-191) | A merge across readers (max + 0.05) can push a vision box to auto-redaction with the union box | low | OPEN | 01 detection | 01 orchestration S5 | `VisionFindings.java:555-558` |
| [LV-192](#lv-192) | The page-check reason is not shown on Review; every unread page says "could not be read" | low | OPEN | 01 detection | 01 OCR S3 | `Review.tsx:365` |
| [LV-193](#lv-193) | An unknown kind from the vision model holds the whole page as ITEM_NOT_PLACED | low | OPEN | 01 detection | 01 OCR S4, 01 DETECTION-MAP #11 | `VisionModelAdapter.java:363-380` |
| [LV-194](#lv-194) | OCR runs several times per scanned page | low | OPEN | 01 detection | 01 OCR S8, 01 DETECTION-MAP #10 | `TextExtractionService.java:323` |
| [LV-195](#lv-195) | Words with OCR confidence 0 are left out of the page mean | low | FIXED (0164) | 01 detection | 01 OCR S9 | `TesseractOcrAdapter.java:462-466` |
| [LV-196](#lv-196) | `PageRouter.MIN_NATIVE_CHARS` ignores the `min-native-characters` setting | low | FIXED (0164) | 01 detection | 01 OCR S10 | `PageRouter.java:130-132` |
| [LV-197](#lv-197) | Final check stops on any "model can't be asked"; the second check stops after review but is skipped before review | low | OPEN | 01 detection | 01 redaction S5 | `FinalPatternCheck.java:121-125` |
| [LV-198](#lv-198) | A value found once but present twice fails the document instead of going to Review | low | OPEN | 01 detection | 01 redaction S6, 01 DETECTION-MAP #4 | `PdfBoxRedactionVerificationAdapter.java:112-132` |
| [LV-199](#lv-199) | Covered values of 4-7 characters are compared as whole words anywhere in the file | low | OPEN | 01 detection | 01 redaction S7, 01 DETECTION-MAP #9 | `RedactionVerificationPort.java:125-164` |
| [LV-200](#lv-200) | Covered values from vision, manual and review boxes are never checked in the output text | low | OPEN | 01 detection | 01 redaction S8 | `DocumentRedactionService.java:756-761` |
| [LV-201](#lv-201) | Keep-last-four is effectively off for scanned pages and vision finds | low | OPEN | 01 detection | 01 redaction S11, 01 DETECTION-MAP #8 | `DocumentRedactionService.java:798` |
| [LV-202](#lv-202) | Redaction completion log always prints `redactedPagesExtractableText=false`, also in searchable mode | low | OPEN | 01 detection | CODE-004 | `DocumentRedactionService.java:647-652` |
| [LV-203](#lv-203) | Scan Bridge defaults to SIMULATOR with demo ids, and the server accepts simulated scans in every profile | low | TO BUILD (owner Q8 19:21) | 02 intake | 02 O4, IR-26, X-2 (part) | `ScanBridgeProperties.java:12-16` |
| [LV-204](#lv-204) | Undelivered-case mails repeat daily and every 12 h per entity and send "Recovered" messages | low | FIXED (0141) | 11 / 07 | 07 #5, 11 #15, IR-29 | `StoredNotices.java:102` |
| [LV-205](#lv-205) | The compliance report still hides rejected cases (`SHOW_REJECTED_ROWS = false`) | low | TO BUILD (owner Q13 19:26) | 11 operations | IR-29, 11 cleanup (SHOW_REJECTED_ROWS) | `ComplianceReportService.java:78` |
| [LV-206](#lv-206) | Routing-rule endpoints need the IT permission `TENANT_INTEGRATION_MANAGE` and the screen sits under Admin > Integrations | low | TO BUILD (owner Q14 19:26) | 06 export | IR-29, 06 cleanup (routing rules ownership) | `RoutingRuleController.java:25-27` |
| [LV-207](#lv-207) | With two or more destinations, pausing one writes only an audit row, no notification | low | TO BUILD (owner Q11 19:22) | 06 export | 06 S10 (b), IR-29 | `ExportJobService.java:915-925` |
| [LV-208](#lv-208) | Redacted copy is capped at 72 h and the original at 168 h; the screen has no 168 h cap for redacted copies | low | FIXED (0141) | 07 / 13b | IR-25, 13b S7, 13b cleanup (e2e fixture 720 h) | `TenantLifecyclePolicy.java:27` |
| [LV-209](#lv-209) | "Northwind" fake company names and the `demo-okta` provider id are tracked in the repo | low | TO BUILD (owner Q4 20:52) | 09 / 15 / 13b | 15 #10, 09 cleanup (demo-okta), 14 #4 (part: demo sign-in in the package), DOC-003, IR-19 | `install/demo/signin-demo.json:5` |
| [LV-210](#lv-210) | 17 change sets in 9 changelog files carry `author="openai"` | low | TO BUILD (owner Q4 19:29-19:34) | 12 database | 12 (public repository), 10 #14 (part), IR-23 | `backend/securedoc-infrastructure/src/main/resources/db/changelog/011-dashboard-reporting-indexes.xml:7` |
| [LV-211](#lv-211) | Hard-coded product name and outside product names: tab title "SecureDoc Platform", PostgreSQL/Tesseract/Ollama/vLLM on screens, Keycloak in CI and dev scripts, a comment naming another company | low | TO BUILD (owner Q4 19:29-19:34) | 13b / 11 / 10 / 14 | 13b S11, 11 #19, 10 #14 (part), 13b cleanup (index.html title, index.css comment) | `frontend/securedoc-ui/index.html:6` |
| [LV-212](#lv-212) | A `pages > 0` constraint could roll back a redaction if a document had 0 expected pages | low | UNVERIFIED | 09 platform-setup | 09 #2 | `PlatformUsageMeter.java:67` |
| [LV-213](#lv-213) | First-entity command starts the whole app; scheduled jobs that do not ask the work gate may run until exit | low | UNVERIFIED | 09 platform-setup | 09 #9 | `EraseLogWorkGate.java:32-34` |
| [LV-214](#lv-214) | A second rejection of one case would fail on the primary key (no `on conflict`) | low | UNVERIFIED | 12 database | 12 (second rejection) | `JdbcPackageRejectionRepository.java:28-30` |
| [LV-215](#lv-215) | `vault_entries` foreign keys to documents and artifacts without cascade could block a file purge | low | UNVERIFIED | 12 database | 12 (vault table) | `backend/securedoc-infrastructure/src/main/resources/db/changelog/006-vault-access-tables.xml:59-64` |
| [LV-216](#lv-216) | A manual-fallback case shares IN_REVIEW with Review; deciding a stray DETECTED finding could resume it without the fallback attestation | low | UNVERIFIED | 05 review | 05 #11 | `DocumentPackage.java:303` |
| [LV-217](#lv-217) | Policy estimate counts every finding, not only waiting ones | low | UNVERIFIED | 08 casefields-admin | 08 S9 | `JpaPolicyEstimateReadAdapter.java:37-57` |
| [LV-218](#lv-218) | Compliance section 4 counts only CSV audit exports, not JSON | low | UNVERIFIED | 11 operations | 11 #17 | `ComplianceReportService.java:397-399` |
| [LV-219](#lv-219) | Diagnostic bundle button needs TENANT_AUTH_MANAGE while the comment says "for the IT Admin" | low | MOOT (0271) | 13b frontend-admin | 13b S14 | `SupportStatus.tsx:63` |
| [LV-220](#lv-220) | `tools/vision-benchmark` probably no longer builds (Spring Boot 3 / Jackson 2 BOMs) and is not built in CI | low | UNVERIFIED | 14 / 15 | 14 #9, 15 #4 | `tools/vision-benchmark/pom.xml:27-44` |
| [LV-221](#lv-221) | The OAuth token address of a destination is never passed to the outbound address rule | low | UNVERIFIED | 06 export | 06 S3 (part) | `DestinationProfiles.java:208` |
| [LV-222](#lv-222) | Confirmed case move is untested and its erasure may not roll back with the transaction | low | MOOT after LV-081 (live until built) | 08 casefields-admin | 08 S5 | `CaseFieldCheckDecisions.java:297-330` |
| [LV-223](#lv-223) | Case-field record written before a drop or push is accepted (join path) | low | MOOT (owner Q3 19:17) | 02 intake | 02 S5 | `WatchedFolderIntakeService.java:406` |
| [LV-224](#lv-224) | Version recognition on a source id skips every other rule, so a rescan never becomes a possible version | low | MOOT (owner Q3 19:17) | 02 intake | 02 S6 | `DocumentVersionRecognition.java:111-115` |
| [LV-225](#lv-225) | Reject can throw a server error when the batch's export cycles are used up | low | MOOT (owner Q3 19:17) | 04 cases | 04 S7 | `RejectCaseService.java:66` |
| [LV-226](#lv-226) | Upload result says "Case opened" even when it may join an open case | low | MOOT (owner Q3 19:17) | 13a frontend-cases | 13a S10 | `Intake.tsx:257` |
| [LV-227](#lv-227) | `stopUndeliveredAtKeepLimit` can turn a REJECTED case into FAILED | low | MOOT (owner Q2 19:18) | 07 retention | 07 #12 | `PackageLifecycleService` (stop removed in 0141) |
| [LV-228](#lv-228) | "Day 1" of the undelivered mail is derived from the hold, not stored | low | MOOT (owner Q12 19:25) | 07 retention | 07 #6 | `JdbcUndeliveredExports` (removed in 0141) |
| [LV-229](#lv-229) | Migration 097 set stopped holds to now + 7 days, not first failure + 7 days | low | MOOT (owner Q2 19:18) | 12 database | 12 (097 hold times) | `backend/securedoc-infrastructure/src/main/resources/db/changelog/097-keep-at-most-7-days.xml:47-55` |
| [LV-230](#lv-230) | Refused documents go to "Waiting for you", not Review; unknown failures go to NEEDS_IT, not Stopped | low | MOOT (owner Q11 19:22) | 03 / 06 | 03 owner-rule check, 06 S10 (a), 06 S10 (c) | `ExportJobService.java:848` |
| [LV-231](#lv-231) | Tablet test "Waiting for you (Supervisor)" fails at random under load (tap on the sidebar link, page still loading after 15 s) | low | OPEN | 13a / 14 | 0132 report (proof) | `tablet.spec.ts:650` |
| [LV-232](#lv-232) | 9xx (ITIN) numbers were not SSNs: skipped or sent to a person on the rules path, DAMAGED on the vision path | high | MOOT (0188: owner 3 Dec 15:25, an ITIN is never an SSN; 0138 reversed) | 01 detection | 01 rules S5, QUEUE-A proposal 30 Nov | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:948` |
| [LV-233](#lv-233) | No short accuracy check on the customer's own test documents before an installation goes live with its chosen AI | medium | TO BUILD (owner, task 0139 follow-up) | 09 platform-setup / 01 detection | owner decision for 0139 (LV-083 note) | `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/AiPinStartCheck.java:38-60` |
| [LV-234](#lv-234) | IT changes the AI link and model names only in an install file and a restart; there is no screen for it in the app | low | IDEA | 09 platform-setup / 13b | task 0139 (owner Q15, Q18) | `backend/securedoc-api/src/main/resources/application.yml:13-16` |
| [LV-235](#lv-235) | Second check with vision on but no vision model set up stops the document instead of sending the page to a person | medium | FIXED (0139) | 01 detection (redaction) | 0139 map update (01 redaction S13) | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:345-353` |
| [LV-236](#lv-236) | A licence's expiry date ("EXP 03/17/2031") was taken for a date of birth (34%) (D13) | medium | FIXED (0147) | 01 detection | owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D13), task 0147 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:682` |
| [LV-237](#lv-237) | The case's member number, split by OCR ("148936221 30"), was taken for a bank account (61%) (D14) | medium | FIXED (0147) | 01 detection | owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D14), task 0147 | `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/LooseValues.java:48-96` |
| [LV-238](#lv-238) | The case's contract number in an ID copy's title was taken for a bank account (70%) (D15) | medium | FIXED (0147) | 01 detection | owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D15), task 0147 | `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/LooseValues.java:48-96` |
| [LV-239](#lv-239) | Bank account and routing numbers were found on pages with no bank context (ID copies) (D16) | medium | FIXED (0147) | 01 detection | owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D16), task 0147, round 5 bank items on ID copies | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/BankContext.java:15-37` |
| [LV-240](#lv-240) | The phone on the autopay form was partly boxed as a bank account ("Account Owner" above it counted as an account label) (D18) | medium | FIXED (0147) | 01 detection | owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D18), task 0147 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:54-59` |
| [LV-241](#lv-241) | Review opened for one case showed other cases' waiting case field checks (D17) | low | FIXED (0148) | 13a frontend-cases / 05 review | owner test 30 Nov 2026 (DEFECTS-2026-11-30 D17), task 0148 | `frontend/securedoc-ui/src/studio/reviewRules.ts:158-166` |
| [LV-242](#lv-242) | The AI connector sent no thinking switch: a thinking model thought on every request and its answers came back empty or cut short (0139 regression) | high | FIXED (0149) | 01 detection | round-6 benchmark (B, 30 Nov 2026), task 0149 | `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:373-375` |
| [LV-243](#lv-243) | PDFBox 3.0.2 read a page with several content streams only up to 16384 bytes ("read() returns -1" in REDACT): the final check could miss a value split over two streams after that point; plus an "overwriting the existing file" warning for every redacted document | medium | FIXED (0155; at the source in 0157) | 01 detection / 16 cross-cutting | v6 owner run 30 Nov 2026 (40 read errors, 92 warnings), task 0155 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PageContent.java:25-38` |
| [LV-256](#lv-256) | Scanned typed pages were routed to vision as HANDWRITING for their noise (53 of 59 on v6) | high | FIXED (0164) | 01 detection | audit 0161 R13 (owner D7, E12) | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PageRouter.java:391-404` |
| [LV-257](#lv-257) | A word only containing "sign" or "initial" ("design", "assign") made ink a signature; DocuSign and the PDF's signature fields were not used | low | FIXED (0164) | 01 detection | audit 0161 R18 (owner D7) | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PageRouter.java:536-566` |
| [LV-258](#lv-258) | No deskew or orientation step before OCR or the vision model: boxes on skewed photos landed on the wrong row | high | FIXED (0164) | 01 detection | audit 0161 M9 (owner D8); v6b `734688162053-01` | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/PageStraightener.java:41-104` |
| [LV-259](#lv-259) | A vision box outside the 0-1000 scale was clamped onto the page's edge, not refused | medium | FIXED (0164) | 01 detection | audit 0161 M8, audit bug 6 (owner D8) | `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:360-376` |
| [LV-260](#lv-260) | The check-line finder added two bank items on any line-shaped row of a vision page | medium | FIXED (0164) | 01 detection | audit 0161 M17 (owner D8) | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PdfPageImageAdapter.java:88-135` |
| [LV-261](#lv-261) | The vision path's date drop was off on HANDWRITING pages (53 of 54 scanned vision pages) | medium | FIXED (0164) | 01 detection | audit 0161 M20, audit bug 7 (owner D7) | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:265-265` |
| [LV-267](#lv-267) | A second printed copy of a value (a passport's MRZ line, a repeated last four) was never found, so never boxed, and LV-RED-005 stopped the document | medium | FIXED (0169) | 01 detection | v7x (B, QUEUE-B 05:40), task 0169 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OwnLabelRuleReader.java:237-342` |
| [LV-268](#lv-268) | A label whose OCR box runs over its neighbours (Tesseract 5.3.4: "Passport" boxed over "No." and the number) was not seen, so the labelled value was not found | medium | FIXED (0164 CI follow-up) | 01 detection | PR #78 CI (B, QUEUE-C 23:19), Linux container run | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/ownlabel/OwnLabelRule.java:534-548,611-624` |
| [LV-269](#lv-269) | An MRZ line OCR read longer than 46 characters was no MRZ at all: its passport number and date of birth were neither covered nor held | medium | FIXED (0169 CI follow-up) | 01 detection | PR #78 CI (B, QUEUE-C 02:35; design chat 02:40), container run with the runner's fonts | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OwnLabelRuleReader.java:107-118` |
| [LV-270](#lv-270) | The development debug trace writes page text and values to disk (risk, guarded) | low | GUARDED (0181) | 01 detection, 14 tools | task 0181 (owner 09:40) | `backend/securedoc-api/src/main/java/com/securedoc/platform/api/debug/DebugTraceSetup.java:51` |
| [LV-271](#lv-271) | On ID cards the page-layout OCR left out the field codes ("3 DOB", "4d DLN"), so dates of birth and licence numbers had no label and went to a person | medium | FIXED (0177) | 01 detection | v6d (owner 3 Dec; B, QUEUE-B 08:30), task 0177 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/TesseractOcrAdapter.java:341` |
| [LV-272](#lv-272) | Vision items carried no characters or label words, so a value only the vision model read (a handwritten date, an ID card value OCR missed) went to a person even beside its own label | medium | FIXED (0184) | 01 detection | task 0184 (design chat 11:35) | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:294` |
| [LV-273](#lv-273) | A vision answer that repeated one item until the answer limit lost the whole page, and asking again could mark a page as fully read when it was not (v6d-09: CVV readable on a page read in part) | high | FIXED (0190) | 01 detection | task 0190 (design chat 15:10, 17:22) | `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:180` |
| [LV-274](#lv-274) | Backend test `WorkersThatGrowTest` failed at random: it read a worker above the new number as idle before it had claimed its last job | low | FIXED (0192) | 03 pipeline | 0156 pre-merge (1 Dec), 0191 pre-merge (3 Dec), task 0192 | `backend/securedoc-api/src/test/java/com/securedoc/platform/api/processing/WorkersThatGrowTest.java:137` |
| [LV-275](#lv-275) | A card's issue date, a report reference and a loan number were offered to a person as a licence, an account and an SSN, and covered when accepted | medium | FIXED (0194 and its follow-up) | 01 detection | final benchmark 3 Dec (v6-12, v6-19, v6-22, v6d-16), task 0194 |
| [LV-276](#lv-276) | Vision Review causes of the final benchmark: the lift compared scrambled box words, boxes beside their value, ID-card name and address rows as licences; the CVV had no vision kind and stayed unplaced (v6-09 as-proposed leak) | high | FIXED (0195) | 01 detection | final benchmark 3 Dec (v6b-19, v6b-26, real-05, real-13, real-21, v6d-23, v6d-26, v6-09, v6d-09, v6d-18, real-10), task 0195 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:275` |
| [LV-278](#lv-278) | The final check's own vision reading had no characters and no loop handling: one item marching down blank space was held 83 times (v6d-18) | medium | FIXED (0196) | 01 detection | 0195 replay of v6d-18 (4 Dec), task 0196 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:405` |
| [LV-279](#lv-279) | The final check held covered values, passport MRZ lines and ID-card rows its own vision boxed wide (v6d 11 of 30 to Review) | medium | FIXED (0197) | 01 detection | B's v6d and real-v3 benchmark (4 Dec), task 0197 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java` |
| [LV-280](#lv-280) | Final-check holds left after 0197: types listed with an empty box make a page check; MRZ line 2's start typed a licence; a card's expiry typed a card number | medium | FIXED (0197, 0199, 0200) | 01 detection | C's 0197 live replays (4 Dec) | `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java` |
| [LV-281](#lv-281) | A vision cover's widening reached a number on the next row; the final check held a passport's MRZ number as a licence with passport off | high | FIXED (0199) | 01 detection | B's benchmark 4 Dec (v6b-29; v6d-14, v6d-24), task 0199 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java` |
| [LV-282](#lv-282) | A vision credit score covered with the model's box half a row high: the cover took the top of the characters, the delivered copy still read the score | high | FIXED (0198) | 01 detection | benchmark 4 Dec (v6-16), task 0198 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java` |
| [LV-283](#lv-283) | A vision credit-score item on a scoring model's name ("FICO 8" under "Model") sent to a person though neither reader held a score | low | FIXED (0202) | 01 detection | benchmark 4 Dec (v6d-23), task 0202 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java` |
| [LV-284](#lv-284) | A W-2's box 15 (the employer's state ID number) proposed as a driver's licence; held by the final check and, accepted as proposed, covered | medium | FIXED (0204) | 01 detection | benchmark 4 Dec (v6d-12), C's 0201 replays, task 0204 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java` |
| [LV-285](#lv-285) | Two money amounts in a bank statement row ("380.93 7,480.66") read as an SSN shape and held for a person | low | FIXED (0204) | 01 detection | benchmark 4 Dec (v6b-26), C's 0201 replays, task 0204 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OwnLabelRuleReader.java` |
| [LV-286](#lv-286) | The final check held covered values beside their labels, a cover read as digits, a sender-masked account and a looped answer's empty boxes at BEFORE_KEEPING; accepted as proposed two of them covered the visible last four and a phone | medium | FIXED (0205) | 01 detection | 0201 replays at BEFORE_KEEPING, B's benchmark `benchmark-20261204-131301` | `SecondCheck.java` |
| [LV-287](#lv-287) | Before keeping, the final check read a passport's MRZ rows twice (OCR and the hidden text layer) and held the number field as a licence with passport off; accepted as proposed, it covered the passport number | medium | FIXED (0206) | 01 detection | benchmark 4 Dec on `next` `93de3ec7` (v6d-08), B's offline trace, task 0206 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:836` |
| [LV-288](#lv-288) | The final check's OCR reading laid the finished file's searchable layer on top of the OCR words: labels of several words not found, readable values of a weak shape dropped (held less) | high | FIXED (0208) | 01 detection | A's 0207 audit (B 12:31), task 0208 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java` |
| [LV-289](#lv-289) | A page check from the final check's vision reading reached the log, the finding and Review without its cause; R2 (0205) misread a label whose field number sat a hair lower, or whose name OCR read with a digit (held more) | low | FIXED (0210) | 01 detection | B's benchmark 4 Dec (`benchmark-20261204-181818`), C's offline trace (QUEUE-C 13:28), task 0210 | `SecondCheck.java`, `FinalPatternCheck.java`, `OcrLabelBinding.java` |
| [LV-290](#lv-290) | A printed credit score that OCR read with one digit wrong (under 300) went to a person although the model read a valid score under its own label on the row | low | FIXED (0211) | 01 detection | benchmark 4 Dec (v6-13), A's live trace (QUEUE-A 14:08), task 0211 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java` |
| [LV-291](#lv-291) | A sender's scan with its own searchable layer (invisible text over the page's picture) was read from that layer alone; a poor layer lost its labels and the values under them | high | FIXED (0209) | 01 detection | B's layered v6d (QUEUE-B 4 Dec 14:11), task 0209 | `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/ScanTextLayer.java` |
| [LV-292](#lv-292) | A card's security code left uncovered (detection missed it) was held by no net in the final check: OCR reads nothing in its boxed cell, and the check's own vision prompt had no CVV type (leak path) | high | FIXED (0217) | 01 detection | A's 0216 leak traps (card-auth `733367657253-02`, kept twice), task 0217 | `backend/securedoc-ai/src/main/resources/second-check-vision-v3.txt`, `SecondCheck.java` |
| [LV-293](#lv-293) | A handwritten contract or owner number (11 or 12 digits) that the final check's vision called a payment card went to a person and was covered as proposed, though no reading held a card number's shape (over-redaction) | high | FIXED (0220, 0221) | 01 detection | B's benchmark 4 Dec 22:02 (v6-05 `732253320587-02`), tasks 0220 and 0221 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java` |
| [LV-294](#lv-294) | A vision item whose box could not be built (outside the page or no size) stopped the whole document (LV-REV-006) instead of sending its page to a person | medium | FIXED (0222) | 01 detection | B's v6 re-run 5 Dec (v6-16, QUEUE-B 00:15), task 0222 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java` |
| [LV-295](#lv-295) | A reader that reads a passport's MRZ line as one word (docTR) gave an unsure MRZ date of birth the box of the whole line, so accepting it covered the passport number (over-redaction) | high | FIXED (0224) | 01 detection | B's `--quick --reading python` 5 Dec 08:06 (v6d-24 `464715447455-03`, v6-14 `584130093536-05`), task 0224 | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/FindingLocationMapper.java` |

## Entries

### LV-001

**Review queue reads only the first 250 cases of an entity, unsorted; later cases in Review vanish from the queue and the badge**

- Severity: critical. Status: **FIXED in 0135**. Area: 05 review.
- Sources: 05 #1, IR-1, 16 (known).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:137`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:74-80`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataDocumentPackageRepository.java:37`, `frontend/securedoc-ui/src/studio/data.ts:234`.
- `findByTenantId(tenantId, 0, 250)` loads cases of every status with no sort, then filters PENDING_REVIEW/IN_REVIEW in memory. Once an entity has more than 250 cases, a case waiting in Review may never be listed, and its files stay (cases in Review have no delete date under owner Q2). Fix: query only review statuses in SQL, ordered, with paging; test with 250+ finished cases plus one in Review.
- **Fixed in 0135:** `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:134-137` reads `findInReview`: PENDING_REVIEW and IN_REVIEW chosen in SQL, oldest first, no cut-off (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:82-90`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataDocumentPackageRepository.java:39-40`); the documents are read once (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:147-148`). The top-bar count is `totalItems` of the same answer. Test: `backend/securedoc-api/src/test/java/com/securedoc/platform/infrastructure/persistence/adapter/ReviewQueueAllCasesPostgresTest.java` (300 finished cases + 1 in Review created last: listed and counted; fails with the old read). The screen side (LV-025) is not part of 0135.

### LV-002

**Plain copies of customer PDFs, decrypted PDFs, OCR images and uploads in the OS temp folder; never swept after a crash**

- Severity: high. Status: FIXED (0144). Area: 15 leftovers / 02 / 03 / 07.
- Sources: IR-3, X-1.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pdf/PdfBoxTempFileSupport.java:26-30`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/PdfBoxDecryptionAdapter.java:37-44`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/upload/MultipartUploadContent.java:37-41`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/upload/RequestBodyUploadContent.java:34`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/TesseractOcrAdapter.java:188-192`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/FileEncryption.java:23-24`, `backend/securedoc-api/src/main/resources/application.yml:53`.
- Every PDF step, decryption, OCR and upload writes an unencrypted temp copy; normal path deletes on close, a crash leaves it for ever, outside encryption, the erase log and every sweep. Uploads are spooled twice (Tomcat part over 4 KB, then the copy; since R27-C2b once, sealed), and `MultipartUploadContent.from` leaks its temp file if the copy fails. The comment "No plain copy is ever written" is wrong. Fix: one configured temp folder inside protected storage, emptied at start and on a timer.

- **Fixed in 0144:** one work folder (`securedoc.work-folder.path`, default `<storage root>/.work`, inside the protected storage area), owner-only (POSIX 700 or a Windows ACL with the owner only), one subfolder per server (`WorkFolder`, `WorkFolderConfig`). Every step writes there: PDF staging and PDFBox scratch files (`PdfBoxTempFileSupport`, `WorkFolder.pdfScratch`), decryption, OCR, the compliance report's scratch, the upload and polling copies, Tomcat's upload parts (multipart location; since R27-C2b the servlet reads no part: `StreamedUpload` seals the file part as it arrives). At start the server empties its own subfolder; every 15 minutes anything older than 12 hours is deleted in every server's subfolder. Upload and polling copies are `SealedWorkFile`s (AES-CTR, key in memory only): after a crash they can't be read. PDFBox and Tesseract still need plain files; those live only while the step runs and are swept. The upload leak on a failed copy is fixed. Tests: `WorkFolderTest`, `RequestBodyUploadContentTest`, `WorkFolderConfigTest`, `ScanBridgeFolderSweepTest`.
### LV-003

**Retention purge takes the 100 oldest due cases of all entities, then skips some in memory; 100 skipped or failing cases stop purging everywhere**

- Severity: high. Status: FIXED (0137). Area: 07 retention.
- Sources: X-4.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/lifecycle/RetentionPurgeScheduler.java:48`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataPackageLifecycleRepository.java:17-20`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:440-490`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:411`.
- Skipped cases (not terminal, export job open) and failing cases are not changed, so they stay at the front of the queue. Under owner Q2 undelivered cases now wait for IT with open export jobs, which makes 100 such cases likely. Delivered cases behind them are then never purged and the 7-day cap on exported copies breaks silently. Fix: filter in SQL and move past failures.
`stopUndeliveredAtKeepLimit` untouched (LV-013; it was removed in 0141).

### LV-004

**An allow-listed host name skips every outbound address check, cloud metadata and the HTTPS rule included**

- Severity: high. Status: FIXED (0145). Area: 10 security / 06 export.
- Sources: 10 #1, 06 S3 (part), IR-8, CODE-008, DOC-001.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/integration/OutboundAddressRule.java:71-73`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/integration/DraftConnectionTestService.java:121-126`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/OutboundRulesConfig.java:24-25`.
- `if (allowListed) return Optional.empty();` runs before the HTTPS check and before any name lookup, so an allow-listed name may use plain http and resolve to 169.254.169.254 or any internal address at delivery and polling. The metadata guard runs only in the draft test. Fix: always refuse metadata and link-local addresses after resolving; keep the allow-list only for internal addresses.

- **Fixed in 0145:** `OutboundAddressRule.check` resolves every name, listed or not; metadata and link-local addresses are always refused (`Refusal.METADATA_ADDRESS`); the allow-list allows only other internal addresses; https is required unless the entry is written `http://host` (IT's explicit choice, validated on save; the save audit counts such hosts). The rule runs on save, in the draft test and right before each request on the three connect paths. Left: the HTTP client resolves the name again when it connects (DNS rebinding window): a known risk, LV-038 (owner 14:23: no HTTP library change now). Connections saved before 0145 with a bare host and an http address are refused until IT re-saves the host as `http://host`: owner 14:23, no data migration (nothing is installed at a customer).
### LV-005

**Reload-then-copy saves defeat `@Version`: an older copy of a case (or document, artifact, lifecycle, finding) silently overwrites a newer status**

- Severity: high. Status: OPEN. Area: 04 cases / 12 database.
- Sources: 04 S3, IR-6, X-11.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:34-43`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/mapper/DocumentPackageMapper.java:68-77`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/entity/DocumentPackageEntity.java:60-62`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaDocumentRepositoryAdapter.java:26-35`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaArtifactRepositoryAdapter.java:26-35`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaFindingRepositoryAdapter.java:31-40`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageLifecycleRepositoryAdapter.java:30-40`.
- `save` re-reads the row and copies the domain object onto it, so the version comes from the fresh row and the optimistic check never trips. Callers that save after a status change (`MasterExportCompletion`, `PackageLifecycleService`, `ReprocessPackageService`) can put back an old status such as REJECTED or FAILED. Only `changeStatus` and the finding decision path are guarded. Fix: carry the version in the domain object, or route every status change through guarded updates; add a stale-save test.

### LV-006

**Delivery saves the whole connection read at its start; an IT change made meanwhile (disable, allowed hosts, address, secret) is silently put back**

- Severity: high. Status: OPEN. Area: 06 export.
- Sources: 06 S2, IR-7, CODE-009.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaIntegrationConnectionRepositoryAdapter.java:81-120`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/ProfileDestinationDeliveryAdapter.java:126-148`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedDeliveryService.java:112-125`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/integration/IntegrationConnectionService.java:230-240`.
- The connection entity has no `@Version` and `save` writes every column. Deliveries, connection tests and polling save the object they read at the start. A security change (disable, tighter allowed hosts) can be reversed without anyone noticing. Fix: narrow UPDATE of the health columns for delivery outcomes; `@Version` for admin edits.

### LV-007

**Review decision and resume are separate commits and two last decisions race; a case can sit in Review with nothing left to decide, and nothing finds it**

- Severity: high. Status: OPEN. Area: 05 review.
- Sources: 05 #6, 05 #7, IR-2, IR-22.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:322-333`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:392-396`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:340-353`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/PackageProcessingRecoveryService.java:65-72`.
- The application module uses no `@Transactional` and this service is not run inside `withUnit`, so decision, audit, status change and dispatch commit separately. A stop between them, or two reviewers deciding the last two items at once (unlocked `packageHasPendingFindings`), leaves the case IN/PENDING_REVIEW with an empty queue for ever; no sweep looks for it. Fix: one unit with the case row locked, plus a periodic check that resumes review cases with nothing left.

### LV-008

**Single-node watched folder never recovers a stranded claim; the drop sits in `_processing` for ever**

- Severity: high. Status: FIXED (0273, by default). Area: 02 intake.
- Sources: 02 S3, IR-9, CODE-006.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/LocalWatchedFolderSourceAdapter.java:74-106`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformAdminProperties.java:15`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:283-287`.
- `recoverStaleClaims` returns 0 when the fencing token is 0, which is what single-node mode (the default) uses; `discover()` never looks in `_processing`. After a crash or a licence stop mid-drop the PDFs stay there, unseen and outside retention. Fix: allow stale-claim recovery in single-node mode by claim-file age; crash test.
- **Fixed by default in 0273:** watched-folder coordination is on by default (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformAdminProperties.java:16`, `backend/securedoc-api/src/main/resources/application.yml:360`), with a node id that is never empty (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/NodeIdentityDefaults.java:47-56`), so every scan has a fencing token above 0 and a later lease generation recovers a stranded claim. Still as before when coordination is turned off (one server only); the single-node fix by claim age stays open for that case.

### LV-009

**Page text goes into the AI prompt without being marked as data; a page can tell the model to report nothing (prompt injection)**

- Severity: high. Status: FIXED (0140). Area: 01 detection.
- Sources: IR-14, 01 AI reader (prompts).
- Evidence: `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/SensitiveContentPromptBuilder.java:67`, `backend/securedoc-ai/src/main/resources/second-check-text-v1.txt:1-12`.
- The page is wrapped only in `<PAGE>` tags. Rule readers and the final pattern check do not depend on the AI, so labelled SSNs and cards stay protected, but names and unlabelled values come only from the AI. Fix: tell the model the page is untrusted data, add adversarial pages to the benchmark, and send a text-heavy page with an empty AI answer to a person. Likely, not run against a model.
- **Fixed in 0140:** every text prompt says the page is untrusted data and its instructions are never followed (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/SensitiveContentPromptBuilder.java:61`); a page cannot open or close its own page tag (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/SensitiveContentPromptBuilder.java:71`); the AI's "nothing found" on a page with instruction-like words or on a page of at least 8000 characters (`backend/securedoc-api/src/main/resources/application.yml:196`) sends the page to a person, the rule findings staying (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:637`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/EmptyAnswerCheck.java:1-50`). Tests: `EmptyAnswerCheckTest`, `PromptInjectionDetectionTest` (4 adversarial pages). Still open: adversarial pages in the benchmark set (queue B's test-tools), the vision prompts, and a run against a real model (queue B's real-v3 run after this is in `next`).

### LV-010

**Dashed all-digit driver's licence numbers (4-2-4, 3-2-3 ...) are rejected as dates by the rule reader and the final check (D12)**

- Severity: high. Status: **FIXED in 0130**. Area: 01 detection.
- Sources: 01 rules S1.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java@1f51b926:693`.
- The date-shape test runs on the dashed value, so these licence numbers are never found by the rule reader or the final pattern check; only the AI can still find them. Fix: test date shape only for real dates, or test the dash-free value against the state formats.
- **Fixed in 0130:** a value counts as a date only when its three parts form a real calendar date (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java@1f51b926:704-724`), used by `plausibleLicense` (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java@1f51b926:687-702`); the final check runs the same rules. Tests: `OptInPatternDetectorTest$Task0130LicenceFormats` (IN, FL, WI, OH, NC; real dates still not licences).

### LV-011

**A "Birth Date" label makes the AI path reject a real date of birth (also when the next field label is a date label)**

- Severity: high. Status: **FIXED in 0130**. Area: 01 detection.
- Sources: 01 AI reader S1, 01 DETECTION-MAP #7.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:30-34`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:138-151`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:338-344`.
- `NON_BIRTH_DATE_CONTEXT` ends with a bare `date`, so in "Birth Date: 05/06/1990" the non-birth gap equals the birth gap and the value is rejected as DOB_CONTEXT_NOT_BIRTH; the gap is measured on both sides, so "DOB: ... Issue Date:" also rejects. Shown with a Python re-implementation of the regexes, not yet a Java test. Fix with a regression test first.
- **Fixed in 0130:** birth labels are blanked before other-date labels are looked for, a birth label right before the value owns it, and only a strictly nearer other-date label rejects (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:137-153`). Tests `SensitiveCandidatePlausibilityPolicyTest.aBirthDateLabelIsNotTakenForAnotherDateLabel`, `.anotherDateLabelAfterTheBirthDateDoesNotOwnIt` failed before the fix.

### LV-012

**Sign-in is required only for `/api/v1/**`; every other route is `permitAll`**

- Severity: medium. Status: FIXED (0145). Area: 10 security.
- Sources: CODE-001, 16 (known).
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/SecurityConfig.java:92-95`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/WebMvcConfig.java:29-37`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/CapabilityAuthorizationInterceptor.java:42-64`.
- The OIDC chain authenticates `/api/v1/**` and permits any other request; tenant and capability interceptors are also bound to `/api/v1/**`. Today every controller maps under `/api/v1` and actuator exposes only health, so nothing is exposed now, but a new handler outside the prefix would be public. Fix: deny by default, list the public paths, and test every handler mapping.
- Review 2 (29 Nov): medium, since nothing is exposed today. The fix must also widen `EveryEndpointHasARuleTest`, which only looks at handlers under `/api/v1`, so a handler outside the prefix escapes the test too.

- **Fixed in 0145:** deny by default in the OIDC chain: only `SecurityConfig.PUBLIC_PATHS` (the health address) and the error dispatch are open; everything else needs sign-in. `EveryEndpointHasARuleTest.everyHandlerIsUnderTheApi` walks every handler mapping; `OidcFilterChainTest` proves a path outside `/api/v1` (and `/actuator/env`) is refused without a token. `OidcFilterChainTest.theProtectedResourceMetadataAddressIsNotThere` now expects 401 for that address instead of passing it to the application.
### LV-013

**Code still stops and deletes undelivered cases at 3-7 days (task 0115)**

- Severity: high. Status: FIXED (0141). Area: 07 retention / 06 / 03.
- Sources: IR-5, IR-4 (part), 03 owner-rule (keep limit 3-7 days), 13a S8.
- Evidence (before 0141): every purge sweep ran `PackageLifecycleService.stopUndeliveredAtKeepLimit` over `JdbcUndeliveredExports` (both removed in 0141); the Admin field "Keep stopped cases for" in `PolicyArea.tsx`; the Support refusal of PRESERVE_FOR_INVESTIGATION; the events `retention.undelivered-a-day` and `retention.undelivered-deletion-soon`.
- Before 0141, every purge sweep called `stopUndeliveredAtKeepLimit` (removed in 0141), failed the case and let the final purge delete its files; Admin offered "Keep stopped cases for"; Support refused "preserve" with "kept at most 7 days"; IT mails said files are deleted within 24 hours; the case panel said "Send it again" while the body said files are gone.
- **Fixed in 0141:** a case that was not delivered has no deletion time and waits for the IT Admin; nothing deletes it automatically. The stop, `UndeliveredExports`/`JdbcUndeliveredExports`, `PackageLifecycle.holdFromFailure`, `ensureNeverExportedTechnicalHold`, `extendTechnicalHold`, `restartTechnicalHold` and `PackageLifecycleService.recordTechnicalFailure` / `restartTechnicalAttentionRetention` are removed; processing failures and technical retries set no deletion time (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/PackageProcessingRecoveryService.java:86`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/RetryTechnicalFailureService.java:151`). Only a case a person closed without delivery is deleted, 7 days later: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:99-114` (`deleteAfterClosing`), from a rejection (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:246-252`) or a Support close of a FAILED case (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:513-524`). PRESERVE_FOR_INVESTIGATION and RELEASE_HOLD are removed (unknown action LV-CFG-001, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/support/service/SupportIncidentActionService.java:86`); the hold endpoint says "there is no deletion time to extend" (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:282-287`). The Admin field is gone and the API ignores `neverExportedHoldHours` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/BusinessAdminController.java:154-159`); the compliance report says "Cases not delivered: Kept until IT acts; never deleted automatically" (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:291`); the case panel text is "It was not exported; it was closed without delivery and its files were deleted." (`frontend/securedoc-ui/src/studio/caseRules.ts:156`). Migration 100-02 clears the deletion times a failure had set (`backend/securedoc-infrastructure/src/main/resources/db/changelog/100-undelivered-kept-until-it-acts.xml:30-51`). Recommended answers sent to the design chat: processing failures are never deleted either; rejected cases are deleted 7 days after the rejection; a Support close starts the 7 days. Tests: `KeepAtMostSevenDaysTest`, `PackageLifecycleDashboardRetentionTest.aCaseNotDeliveredIsNeverDeletedAutomaticallyEvenAfterSevenDays`, `OperationalContinuityPostgresTest.aStoppedCaseIsKeptUntilItActsAndHasNoHoldToKeepOrRelease`, `UndeliveredKeptMigrationPostgresTest`. Left as clean-up: the stored `never_exported_hold_hours` and its REST fields (CLEANUP CL-184, CL-185).
- **Task 0154 (owner 30 Nov 2026):** a case closed without delivery (rejected, closed by Support, or cancelled) no longer gets a fixed 7 days: each file follows its keep setting from the close (original `technicalHoldUntil`, redacted copy `redactedDeleteAt`), never later than a time already set (`backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:110-129`). A cancel is closed like a rejection (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:270-273`). Undelivered cases still wait for IT. Tests: `KeepAtMostSevenDaysTest`, `PackageLifecycleDashboardRetentionTest.rejectedSupportClosedAndCancelledCasesDeleteEachFileAtItsOwnKeepSettingAfterTheClose`.

### LV-014

**A storage refusal (for example the 30 s after a restart) fails documents and cases instead of waiting like an AI outage**

- Severity: high. Status: FIXED (0142) (owner Q6 19:19: a storage outage waits and resumes). Area: 03 pipeline.
- Sources: 03 S2, CODE-011, IR-29.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/LocalFileStorageAdapter.java:38-40`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/LocalFileStorageAdapter.java:185-198`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/StageJobWorkers.java:113-127`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:637-644`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/AiServerOutage.java:37-38`.
- Dispatch waits for storage readiness but stage workers claim at once; a TEXT/REDACT step that stores a file then fails with a non-AI exception and the case becomes FAILED. Only AI failures count as an outage. Build a storage outage state that pauses claims and resumes, with a restart test.

- **Fixed in 0142:** a storage refusal that can pass (folder missing or not writable, or the restart window LV-SYS-016) in a staged step makes the job wait (`WAITING_FOR_STORAGE`, no try used) and pauses every staged claim until a probe finds the storage usable (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StorageOutage.java:30-138`); the case never fails for it. The Cases banner names the reason and code; the critical storage alert is raised while it lasts. Tests: `StorageOutageTest`, three `StagedPipelinePostgresTest` cases (outage, restart window, a wrong setting still fails).
### LV-015

**Acceptance test helpers default to the protected `securedoc-postgres` container and delete rows; `Set-TestReviewPolicy.ps1` changes the running app's policy**

- Severity: high. Status: **FIXED in 0136** (owner C5 19:10: throwaway container by default, refuse protected containers). Area: 14 build-ci-tools.
- Sources: 14 #1, 15 #8, IR-21, CODE-005.
- Evidence: `test-tools/lexavault-acceptance/helpers/Common-Config.ps1:66-81`, `test-tools/lexavault-acceptance/helpers/Invoke-TestDbQuery.ps1:46-59`, `test-tools/lexavault-acceptance/helpers/Remove-TestPackage.ps1:49-77`, `test-tools/lexavault-acceptance/helpers/Expire-PackageLease.ps1:43`.
- Direct SQL deletes across related tables by package id, against the container that holds real development data. Default to a throwaway container and refuse the protected ones before any SQL runs, as `test-tools/compliance-report` does; give `Set-TestReviewPolicy.ps1` the same guard.
- **Fixed in 0136:** `test-tools/lexavault-acceptance/helpers/TestTargetGuard.ps1:20-57` holds the protected list and the checks. The database helpers have no default container and refuse a missing or protected one before any SQL (`test-tools/lexavault-acceptance/helpers/Invoke-TestDbQuery.ps1:51-52`, `test-tools/lexavault-acceptance/helpers/Remove-TestPackage.ps1:49-50`, `test-tools/lexavault-acceptance/helpers/Expire-PackageLease.ps1:40-41`, `test-tools/lexavault-acceptance/helpers/Common-Config.ps1:53-55`); `Set/Restore-TestReviewPolicy.ps1` require `-BaseUrl` with no default (`test-tools/lexavault-acceptance/helpers/Set-TestReviewPolicy.ps1:37-38`, `test-tools/lexavault-acceptance/helpers/Restore-TestReviewPolicy.ps1:32-33`); `test-tools/compliance-report/Invoke-ComplianceReportCheck.ps1:50-51` uses the same guard. Proof: `test-tools/lexavault-acceptance/Test-HelperGuards.ps1` (216 checks, stubs only).

- **0146:** the four tools that still kept their own protected-container list (`scripts/Test-LexaVault-ExportE2E.ps1`, `no-redacted-values`, `policy-estimate`, `two-servers`) now use the shared guard too, with a stubbed test (`Test-ToolGuards.ps1`).
### LV-016

**Detection completeness is not proven: verification checks that known boxes were applied, not that every value was found**

- Severity: high. Status: RELEASE GATE. Area: 01 detection.
- Sources: ARCH-001.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:419-451`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxBurnFlatRedactionAdapter.java:121-139`.
- Readers can share blind spots. Build an independent labelled benchmark with adversarial PDFs (rotated, fragmented text, repeated values, hidden objects, handwriting, low resolution, malformed). Related: the 24-contract set is not in the repo (LV-178).
- Review 2 (29 Nov): a release gate, not an optional idea. It must be shown before real customer data is processed.

### LV-017

**Exactly-once delivery: a destination can accept a PDF before LexaVault records success, so a retry after a crash may deliver twice**

- Severity: high. Status: IDEA. Area: 06 export.
- Sources: ARCH-003.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:721`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/MasterExportCompletion.java:61-62`.
- Use destination idempotency keys or reconciliation, and test a failure at every send/commit boundary. Related to the direct split-send race (06 S6) and owner Q16 (double-delivery risk handled in V2).
- Owner Q16 (20:52): the risk of a double delivery when a case waiting for IT is resent is accepted for V1 and handled in V2.

### LV-018

**AI provider confidentiality: a customer-chosen AI receives unredacted text and page images**

- Severity: high. Status: RELEASE GATE. Area: 01 detection.
- Sources: ARCH-004.
- Evidence: `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/SensitiveContentPromptBuilder.java:67`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:53`.
- Owner Q1/Q15/Q18 make the AI the customer's choice; document the trust boundary (what is sent, retention and training terms, authentication), and pair it with the injection fix and the install accuracy check.
- **0139:** the AI is now the customer's choice (one connector, LV-083); the trust boundary is still to be documented. The accuracy check is LV-233. An API key, when set, is sent as a Bearer header (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:397-399`).
- Review 2 (29 Nov): a release gate, not an optional idea. It must be shown before real customer data is processed.

### LV-019

**PDF resource exhaustion: file size alone does not bound page dimensions, decompression or render time**

- Severity: high. Status: RELEASE GATE. Area: 01 detection / 02 intake.
- Sources: ARCH-005.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxBurnFlatRedactionAdapter.java:121-139`.
- Set page, pixel, time and disk limits and per-entity concurrency budgets; add adversarial resource tests. Related: no size limit on watched-folder files (02 S7) and `API_SUBMISSION` skipping page checks (04 S2).
- Review 2 (29 Nov): a release gate, not an optional idea. It must be shown before real customer data is processed.

### LV-020

**Manual New case never joins the contract's open case**

- Severity: high. Status: MOOT (owner Q3 19:17 (every scan/upload is its own case; no joining, holding or versions)). Area: 02 intake / 04 cases.
- Sources: 02 S1, 04 S1, IR-4 (part).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/CreatePackageService.java:98-160`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/JdbcCaseBatchStore.java:55`.
- Not joining is now the rule. The removal of joining code is LV-081.

### LV-021

**A case that never reaches COMPLETED blocks its contract for ever; held files sit in a hidden holding case with no expiry**

- Severity: high. Status: MOOT (owner Q3 19:17 (every scan/upload is its own case; no joining, holding or versions)). Area: 02 intake.
- Sources: 02 S2, OWNER Q7.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:212-222`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/HeldBatchJoiner.java:127-130`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:264-275`.
- No contract blocking exists once cases are independent; goes with the holding-case removal.

### LV-022

**The 7-day stop misses many undelivered exports (no first failure time, open jobs keep files)**

- Severity: high. Status: MOOT (owner Q2 19:18 (undelivered cases never deleted automatically; task 0115 deletion removed)). Area: 03 / 06 / 07.
- Sources: 03 S3, 06 S1, IR-4 (part).
- Evidence: `FAILING_SQL` in `JdbcUndeliveredExports` (removed in 0141) needed `first_failed_at`; `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:828-847`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:296`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:300`.
- Undelivered cases now wait for IT; nothing should stop them. Keep LV-003 (X-4) in mind: these open jobs are what can block it. The stop was removed in 0141 (LV-013).

### LV-023

**Empty-case expiry takes the 100 oldest CREATED cases, then filters "no documents" in memory; 100 abandoned cases with files stop it for good**

- Severity: medium. Status: FIXED (0137). Area: 04 cases / 07 retention.
- Sources: X-5, 12 (empty-case expiry can starve).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:93-100`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/lifecycle/EmptyCaseExpiryScheduler.java:32`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/EmptyCaseExpiryService.java:74-121`.
- Abandoned New cases with files are never submitted, never expired and never get a delete time, so their originals stay for ever. Fix: filter in SQL, and decide what happens to an abandoned case with files.
- **Fixed in 0137:** "no documents" and "not API_SUBMISSION" are in the SQL, and the run pages past cases not yet due for their entity. Test: `CapsHideWorkPostgresTest`. Still open (not this task): what happens to an abandoned case **with** files (it never gets a delete time; 07 #1).

### LV-024

**Export "Waiting for you", the IT queue, its group counts and "Retry group" read only the first 500 jobs**

- Severity: medium. Status: FIXED (0137). Area: 06 export / 03 pipeline.
- Sources: X-6, 03 S10.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:101`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:262-282`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:294-325`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:416-434`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pipeline/JdbcPipelineJobRepository.java:343-344`.
- When a destination is down for a day, more than 500 jobs is likely; counts are too low and a group retry covers only part, with no sign on screen. `retryGroup` filters destination and code after the cap. Fix: count and retry in SQL.
- **Fixed in 0137:** totals, counts per code, IT counts and first failed at come from one SQL count per (destination, code); each group lists at most 500 of its own jobs and the screens say "Showing 500 of N, oldest first"; Retry group reads every NEEDS_IT job of the destination and code. Test: `CapsHideWorkPostgresTest` (600 jobs).

### LV-025

**Review items: the screen asks 500, the backend returns at most 100; cases beyond them show "No open findings" and no Review button**

- Severity: medium. Status: FIXED (task 0186, with 0158). Area: 05 review / 13a.
- Sources: 05 #2, 13a S4.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:125`, `frontend/securedoc-ui/src/studio/data.ts:234`, `frontend/securedoc-ui/src/studio/Desk.tsx:126`.
- `/review?case=` filters the returned items in the browser, so a case whose items sort later shows an empty list; "Redact all N like this" counts only loaded items. Fix: use the existing `packageId` scope from the screen and page properly.
- **Fixed in 0186:** Review lists cases from `GET /review-cases` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/ReviewCasesController.java`), 50 a page in SQL with true counts and totals (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JdbcReviewCaseQueue.java`), and loads only the open case's findings with `packageId` (no limit for one case). The Cases list's count per case comes from SQL (`openFindings` on `/packages?dashboard=true`), and the case panel loads its own case's findings (`frontend/securedoc-ui/src/studio/CaseDrawer.tsx`). "Redact all like this" is gone. Test: `backend/securedoc-api/src/test/java/com/securedoc/platform/infrastructure/persistence/adapter/Task0186ReviewByCasePostgresTest.java` (10,000 findings over 500 cases; the old list reached 5 of 500).

### LV-026

**The old review-task API is live and bypasses the V1 review rules (confirm without a box, confirm an unread page, no decide-once, no resume)**

- Severity: medium. Status: OPEN. Area: 05 review / 01 detection.
- Sources: 05 #5, 01 orchestration S2, 01 DETECTION-MAP #6.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FindingReviewService.java:66`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FindingReviewService.java:85`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/FindingReviewController.java:47-66`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/ReviewWorkflowService.java:97`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/ReviewWorkflowService.java:141-169`.
- Reachable by any Processor/Supervisor with a self-assigned task. A case decided this way stays IN_REVIEW with an empty queue. `ReviewWorkflowService` audits a person's action as the system actor. No screen calls it; removal candidate in CLEANUP.

### LV-027

**"Manual fallback active" is read from the audit trail; a later normal review counts as fallback, and a failed audit write leaves the case stuck**

- Severity: medium. Status: OPEN. Area: 05 review.
- Sources: 05 #8, CODE-019.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackPagePreviewService.java:111-115`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackService.java:333-337`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackService.java:122-130`.
- State comes from any past `BUSINESS_MANUAL_FALLBACK_STARTED` row (first 10 rows). Status change and audit are separate saves. Fix: store the fallback state explicitly.

### LV-028

**No size limit on watched-folder files, and each file is read five or more times**

- Severity: medium. Status: PARTLY FIXED (R26-C4: one installation size limit for every source, checked before a file is read; the repeated reads remain). Area: 02 intake.
- Sources: 02 S7, CODE-013.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/LocalWatchedFolderSourceAdapter.java:229-240`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:504-535`.
- Neither the adapter, the service nor `UploadDocumentService` checks bytes; manual and push are capped at 50 MB only by multipart. Fix: one size limit for every intake source.

### LV-029

**An unknown accepted/rejected behaviour value deletes the claim marker and leaves the drop in `_processing`; with LEAVE/LEAVE accepted drops are re-read every scan**

- Severity: medium. Status: OPEN. Area: 02 intake.
- Sources: 02 S8, IR-18.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/LocalWatchedFolderSourceAdapter.java:134-163`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/WatchedFolderProperties.java:11-12`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/WatchedFolderScheduler.java:179-185`.
- The property is not validated. With the production default LEAVE/LEAVE, accepted drops return to the root and are re-hashed and counted as duplicates on every scan. Fix: validate at start and refuse unknown values.

### LV-030

**Scan Bridge keeps scanned PDFs and non-sensitive case fields as plain files on the workstation; problem files and ATTENTION_REQUIRED scans are never removed**

- Severity: medium. Status: PARTLY FIXED (0144). Area: 02 intake.
- Sources: 02 S15, X-2.
- Evidence: `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/service/ScanSessionService.java:460-478`, `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/service/ScannerSimulatorService.java:311-316`, `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/service/FileScanSessionStore.java:41-63`, `backend/securedoc-scan-bridge/src/main/resources/application.yml:59-60`.
- The purge removes only SUBMITTED and CANCELLED sessions; `moveToProblem` keeps `<id>.rejected` plus a reason file and nothing deletes the problem folder. Fix: a keep time for every bridge folder, and encryption or at least restricted permissions.

- **Partly fixed in 0144:** the bridge sweeps its work folder (entries no session owns, older than 12 hours; the lock and every session's own folder stay) and the simulator's problem folder (after 7 days), at start and every 15 minutes (`ScanSessionService.sweepFolders`). ATTENTION_REQUIRED scans are never deleted automatically (owner decision 30 Nov 13:48: anything waiting for IT is kept); listing them in IT's daily summary is round 7. Left: a live session's PDF is still plain on the workstation.
### LV-031

**Legacy `/finalize` approves a case without the case-field check, final approval or export; test tools still call it**

- Severity: medium. Status: OPEN. Area: 03 pipeline / 04 cases.
- Sources: 03 S5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/PackageFinalizationService.java:54-115`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/PackageWorkflowController.java:63`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/PackageWorkflowController.java:90`, `test-tools/install-proof/install-proof.mjs:537-538`, `test-tools/owner-run/owner-run.mjs:899-901`.
- Moves PENDING_REVIEW/IN_REVIEW to APPROVED. No screen calls it; the test tools call it for PENDING_FINAL_APPROVAL, which it refuses (LV-REV-002). `UUID.fromString` on the path variable is unchecked. Real approval is `FinalDeliveryApprovalService`. Removal candidate in CLEANUP.

### LV-032

**Lease renewals share a 2-thread timer pool with the sweeps; a slow sweep can let good claims expire**

- Severity: medium. Status: OPEN. Area: 03 pipeline.
- Sources: 03 S7, IR-17.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/StageJobWorkers.java:69-73`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/StageJobWorkers.java:145`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/ExportJobWorkers.java:67-71`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/ExportJobWorkers.java:126`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:1012-1017`.
- The missed-gate sweep handles up to 100 gates in a row on the same pool as every running job's renewal (lease 120 s). Fix: a separate pool for renewals.

### LV-033

**`POST /api/v1/packages` accepts `packageType=API_SUBMISSION` from a person, which skips the readable-PDF and 500-page checks and empty-case expiry**

- Severity: medium. Status: OPEN. Area: 04 cases.
- Sources: 04 S2, IR-13.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/PackageController.java:108-113`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/UploadDocumentService.java:184-198`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/EmptyCaseExpiryService.java:100`.
- Only FOLDER and SCANNER are refused. An unknown value makes `PackageType.valueOf` throw. Fix: a person may create MANUAL_UPLOAD only; apply the page check to every type not already checked.

### LV-034

**Case panel hides a waiting case-field check: no Review action, "No open findings", badge counts findings only (owner defect D1)**

- Severity: medium. Status: FIXED (0132, panel and Cases row; the Review badge still counts findings only). Area: 13a frontend-cases / 08.
- Sources: 13a S1, 08 S10, 04 S12.
- Evidence: `frontend/securedoc-ui/src/studio/CaseDrawer.tsx:422-424`, `frontend/securedoc-ui/src/studio/data.ts:129-132`, `frontend/securedoc-ui/src/studio/caseRules.ts:140-149`, `frontend/securedoc-ui/src/studio/CaseFileApp.tsx:83`, `frontend/securedoc-ui/src/studio/data.ts:365`.
- A case held only by its field check sits in "Needs you" with no way to Review. Fix point: `useHeldFieldChecks` in `CaseDrawer` and the badge; `/review?case=<id>` already shows the check.
- Fixed in task 0132 for the case panel and the Cases row (map 13a, D1 path in F3). Still open: the Review nav badge counts findings only (`CaseFileApp.tsx:83`).

### LV-035

**Unsaved Admin edits are wiped by re-renders and by saving another card, with no warning on leaving (owner defect D4)**

- Severity: medium. Status: FIXED (0132; sheets still close without asking, browser Back does not ask). Area: 13b frontend-admin / 08.
- Sources: 08 S1, 13b S1, IR-15.
- Evidence: `frontend/securedoc-ui/src/studio/admin/shared.tsx:62-66`, `frontend/securedoc-ui/src/studio/admin/PolicyArea.tsx:316`, `frontend/securedoc-ui/src/studio/admin/PolicyArea.tsx:457`, `frontend/securedoc-ui/src/studio/admin/PolicyArea.tsx:520`, `frontend/securedoc-ui/src/studio/admin/FieldsArea.tsx:296-298`, `frontend/securedoc-ui/src/studio/unsavedWork.ts:4-10`.
- `SettingsCard` resets the draft whenever `value` is a new object; Lifecycle and Reporting cards pass a new literal on every render; every save replaces the whole cached configuration. No `beforeunload` or route blocker anywhere. Fix: compare by content or memoise, and warn on leave.
- Fixed in task 0132: `SettingsCard` keeps the draft unless the saved content changes, and leaving a screen asks Save / Discard / Stay (map 13b F6, F6a). Still open: sheets close on Esc/Close/Cancel without asking; browser Back does not ask.

### LV-036

**Reports trend chart calls a hook after an early return and crashes when the trend goes from empty to filled**

- Severity: medium. Status: OPEN. Area: 13b frontend-admin.
- Sources: 13b S3, IR-16.
- Evidence: `frontend/securedoc-ui/src/studio/reports/Reports.tsx:340`, `frontend/securedoc-ui/src/studio/reports/Reports.tsx:346`.
- `if (!points.length) return null;` comes before `useEntityZoneSet()`; React throws and the card shows its error. Fix: move the hook above the return; add an empty-to-filled test.

### LV-037

**Support > Status shows every entity's recent failures to any entity's IT admin; the diagnostic bundle is installation-wide**

- Severity: medium. Status: **FIXED in 0271**. Area: 11 operations.
- Sources: 11 #6, IR-12.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/monitoring/SupportStatusController.java:59`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/monitoring/SupportStatusController.java:62-75`.
- `FailureLog.recent(20)` has no entity filter. Harmless with one customer per installation, a leak with several. Fix: filter by entity or limit to Platform Operations.
- **Fixed in 0271** (owner 2026-12-07 01:02 and 01:11): Status shows the caller's current entity's failures (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/error/EntityFailures.java`); failures with no entity only to Platform Operations. The bundle stays installation-wide and needs `PLATFORM_OPERATIONS` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/monitoring/SupportStatusController.java:73-75`); the Support screen shows its button only with that capability. Test: `EntityFailuresTest`, `FreshDatabaseStartPostgresTest` (IT admin refused and audited, support allowed).

### LV-038

**Outbound address check and connect resolve the name separately (DNS rebinding) on the app-side HTTP clients**

- Severity: medium. Status: OPEN. Area: 06 export / 10 security.
- Sources: 06 S3 (part), 10 #2, CODE-010.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/DerivedDestinationDeliveryAdapter.java:119-127`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/integration/OutboundAddressGuard.java:15`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/OutboundRulesConfig.java:25`.
- `OutboundAddressRule` resolves, then the JDK `HttpClient` resolves again on connect. The platform `Outbound` pins connections; the split adapter's own client does not. Fix: pin the checked address at connect time.

- **Known risk, accepted for now (owner 14:23, task 0145):** since 0145 the rule runs right before every request on all three connect paths (polling, destination profiles, split delivery) and always refuses metadata and link-local answers, which narrows the window. The gap stays: the JDK `HttpClient` resolves the name again when it connects, so a name whose address changes between the check and the connection (DNS rebinding) can still reach an internal address. **Fix that would close it:** connect through a client that takes our own resolver and connects only to the address the rule checked (for example Apache HttpClient 5 with a `DnsResolver` that returns the checked address), on the three paths. The owner chose no HTTP library change now.
### LV-039

**"Accepted, check later" from a destination is treated as rate-limited: a worker is taken away and "asked to slow down" is audited each time**

- Severity: medium. Status: OPEN. Area: 06 export.
- Sources: 06 S5.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/ProfileDestinationDeliveryAdapter.java:332-338`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:822`.
- ACCEPTED (and BUSY) map to DLV-002 rate-limited, so `slowDown` runs on every pending delivery.

### LV-040

**Direct split sends (`/derived-deliveries/{id}/send`, `/technical-retry`) bypass the export job and can race a SPLIT_EXPORT job**

- Severity: medium. Status: OPEN. Area: 06 export.
- Sources: 06 S6, CODE-012.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/routing/DerivedDeliveryController.java:25-30`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:721`.
- Two attempts can run at once (one then fails on `uk_derived_delivery_attempt`), a failed direct send does not move the job, and a NEEDS_IT job is cleared only by an IT retry. Fix: route direct sends through the job claim. See also LV-017.

### LV-041

**Turning off the purge scheduler or a closed work gate silently suspends all deletion; no "deletions overdue" alert**

- Severity: medium. Status: OPEN. Area: 07 retention.
- Sources: 07 #3.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/lifecycle/RetentionPurgeScheduler.java:25`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/protection/ScheduledWorkGate.java:44-49`.
- Erase-log down does raise `system.erase-log-stop`, but nothing reports overdue purges. Pairs with LV-003 (X-4).

### LV-042

**Some stored-file deletes bypass the erase log, so they can come back after a restore; the unrecorded-file sweep does not cover them all**

- Severity: medium. Status: OPEN. Area: 07 retention.
- Sources: 07 #8, CODE-015.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/ErasurePort.java:11`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/CaseInstructionsService.java:160`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:839`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/PageBatchFiles.java:117-124`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/UnrecordedFileSweepAdapter.java:46-48`.
- `StoragePort.delete` is used directly for replaced case instructions, unsaved steps and discarded page batches. The sweep skips CASE_INSTRUCTIONS folders and the legacy `local` root. Fix: route every delete through `ErasurePort`.

### LV-043

**A held case-field check stays "held" after the case is rejected or cancelled, so a rejected case keeps appearing in Review**

- Severity: medium. Status: OPEN. Area: 08 casefields-admin.
- Sources: 08 S2.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JdbcCaseFieldCheckStore.java:76-96`, `frontend/securedoc-ui/src/studio/Review.tsx:244-248`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckDecisions.java:121-123`.
- Nothing else updates `case_field_checks`; Review shows the first held id and the decision is then refused. Not tested.

### LV-044

**Page metering can starve: the 200 oldest unrecorded rows are retried for ever if their entity is not in the licence, so newer usage is never counted**

- Severity: medium. Status: OPEN. Area: 09 platform-setup.
- Sources: 09 #1.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/licensing/PlatformUsageMeter.java:82-87`.
- Example: rows of the old fixed demo tenant or a slot removed from a renewed licence. Under-counts billing. Fix: exclude unlicensed entities in SQL or move past them; test with more than 200 waiting rows.

### LV-045

**Platform Operations may name any entity id in platform endpoints without checking it is one of the admitted customer's entities**

- Severity: medium. Status: OPEN. Area: 10 security.
- Sources: 10 #7, CODE-014.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/BrandingController.java:43-80`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/SupportIncidentController.java:123-131`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/EntitySlotService.java:178-182`.
- Acceptable with one customer per installation (as `activateFirst` assumes); a risk if a database ever holds several customers. Test explicit entity authorisation on every platform path.

### LV-046

**The ZAP web scan runs in LOCAL mode only; the OIDC filter chain, its CORS and 401 path, and Platform Operations endpoints are never scanned**

- Severity: medium. Status: OPEN. Area: 10 security / 14.
- Sources: 10 #8, CODE-016.
- Evidence: `test-tools/web-scan/web-scan.mjs:28`, `test-tools/web-scan/web-scan.mjs:55`.
- Add a production-mode (OIDC) scan with all roles.

### LV-047

**No API rate limiting or lockout for failing token or test sign-in calls**

- Severity: medium. Status: OPEN. Area: 10 security.
- Sources: 10 #9.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/SignInConnectionTest.java:35`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/LoginConnectionService.java:144`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/intake/IntakeSpaceInterceptor.java:1`.
- Only outbound 429 handling and the disk-space stop exist. The login system limits passwords; API-side throttling needs an owner decision.

### LV-048

**Browser access and refresh tokens are kept in `sessionStorage` and no Content-Security-Policy for the screens was found**

- Severity: medium. Status: OPEN. Area: 10 security / 13b.
- Sources: 10 #10, 13b S9, CODE-018.
- Evidence: `frontend/securedoc-ui/src/api/auth.ts:42-48`, `frontend/securedoc-ui/src/api/auth.ts:213-236`.
- Any script on the page can read them (XSS impact). How screens are served in production is not documented. Decide on CSP and token lifetime.

### LV-049

**The compliance report parses free-text audit details; a wording change silently turns values into "not recorded"**

- Severity: medium. Status: OPEN. Area: 11 operations.
- Sources: 11 #1.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/PolicyHistory.java:21-22`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/PolicyHistory.java:249-268`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/business/admin/BusinessAdminConfigurationService.java:343`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/compliance/JpaComplianceReportReadAdapter.java:96-117`.
- Sections 1-3 parse prefixes, section 5 regex-parses detection details. Tests cover only the policy format. Fix: structured audit details.

### LV-050

**Support search on the main id does not exclude sensitive values and does not escape `%`/`_`**

- Severity: medium. Status: OPEN. Area: 11 operations.
- Sources: 11 #9.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/support/JdbcSupportIncidentSearchRepository.java:90-93`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/support/JdbcSupportIncidentSearchRepository.java:143`.
- The comment says a sensitive main id is "neither shown nor found", but the LIKE runs on `search_value` without `not bri.sensitive`. Whether a sensitive `search_value` can match is not proven.

### LV-051

**`lockForUpdate` silently does nothing outside a transaction, and no scheduled job opens one; every scheduled write path runs unlocked**

- Severity: medium. Status: OPEN. Area: 04 / 02 / 07 (scheduled jobs).
- Sources: X-10, 02 S11.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:59-70`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/UploadDocumentService.java:143`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaExternalIntakeRepositoryAdapter.java:31-34`.
- Retention, empty-case expiry, intake expiry, watched folder, polling, recovery and notices read, check and write as separate statements. Polling is safe only because one run per source runs at a time. Fix: open a unit of work in scheduled paths that need the lock.

### LV-052

**Production sends no context size to the model (`num_ctx` 0), so a long page prompt can be cut by the server without notice**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: X-13.
- Evidence (before 0139): `ollama-context-window-tokens` 0 in `application.yml` (line 166), so no `num_ctx` was sent by the Ollama adapter; `prompt_eval_count` recorded but never compared; only `done_reason=length` checked.
- Local profile uses 8192. Likely; truncation behaviour not tested. Re-check under the one OpenAI-compatible connector (owner Q18).
- **0139 (re-checked, still OPEN):** the connector sends no context length at all; it is the AI server's own setting (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:366-376`; the local start gives a local Ollama 8192, `Start-LexaVault-Local.ps1:65`). The prompt token count is logged, never compared (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:635-640`); only `finish_reason` "length" on the output is checked, and it now sends the page to a person (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:445-448`). Input cut by the server is still not detected.

### LV-053

**Cases list cuts long contract numbers and squeezes chosen columns into one ellipsised line; chosen column order is ignored (owner defect D6)**

- Severity: medium. Status: FIXED (0132). Area: 13a frontend-cases.
- Sources: 13a S3.
- Evidence: `frontend/securedoc-ui/src/studio/Desk.tsx:481`, `frontend/securedoc-ui/src/studio/Desk.tsx:492-496`, `frontend/securedoc-ui/src/studio/data.ts:157`.
- Identifier column fixed at 220 px (200 px under 1200 px) with tags that never shrink; documents, source, next and time columns hidden on narrow screens (studio.css lines 290, 309, 643-662).
- Fixed in task 0132: one cell per ticked column in the View menu's order, the main ID column as wide as the longest ID (map 13a, Case row).

### LV-054

**Cases list stops at 5,000 cases (50 pages); counts and groups are then wrong without a warning**

- Severity: medium. Status: OPEN. Area: 13a frontend-cases.
- Sources: 13a S5, 13b S15.
- Evidence: `frontend/securedoc-ui/src/api/client.ts:702-728`.
- The comment says it fetches all pages "so the counts are true". The command palette loads the same list on open. Fix: server-side counts.

### LV-055

**Cases list cost: every 4 s up to 50 x 100 cases, each with a separate documents query, case fields and a reject/incident lookup (N+1)**

- Severity: medium. Status: OPEN. Area: 04 cases / 12 database.
- Sources: 04 S9, 12 (N+1 reads).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:135-141`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/ListPackagesQueryService.java:46-61`, `frontend/securedoc-ui/src/api/client.ts:718-724`.
- Large entities will be slow. No performance test of the list.

### LV-056

**Review screen polling every 5 s loads up to 250 cases with documents, findings, a policy read per finding and the extracted text (up to 20 MB) of each document**

- Severity: medium. Status: OPEN. Area: 05 review.
- Sources: 05 #3.
- Evidence: `frontend/securedoc-ui/src/studio/data.ts:235`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:351-352`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/ReviewFoundTextReader.java:75-106`.
- Load risk with many reviewers or big cases; not measured. Fixing LV-001 is the first step.

### LV-057

**`Test-LexaVault-OidcSessionContinuity.ps1` cannot run: it needs `frontend/securedoc-ui/e2e/`, which no longer exists**

- Severity: medium. Status: OPEN. Area: 14 build-ci-tools.
- Sources: 14 #3.
- Evidence: `scripts/testing/Test-LexaVault-OidcSessionContinuity.ps1:52-60`.
- OIDC session continuity is a frozen area whose acceptance script is broken.

### LV-058

**Export E2E, install-proof-style checks and most test tools are not in CI; most node tools need Windows PowerShell**

- Severity: medium. Status: OPEN. Area: 14 build-ci-tools.
- Sources: 14 #7, 14 #8.
- Evidence: `test-tools/intake-paths/intake-paths.mjs:710`, `test-tools/owner-run/owner-run.mjs:283`.
- A regression in watched-folder intake, retention purge or export retries is caught only by hand runs.

### LV-059

**Sender file names and intake metadata survive the file purge with no clean-up (names can name a person)**

- Severity: medium. Status: OPEN. Area: 02 / 06 / 07 (metadata).
- Sources: 02 S10, 06 S4, CODE-017.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaDeliverySubmissionRepositoryAdapter.java:40`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedRoutingService.java:150`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/DerivedRoutingService.java:193`, `backend/securedoc-infrastructure/src/main/resources/db/changelog/015-external-machine-intake.xml:25`.
- `delivery_submission_documents.file_name`, `derived_deliveries.file_name`, `external_intake_documents.original_file_name`, `intake_observations`, `polling_runs`, `intake_refusals`, `case_batch_holds` have no purge. Make an inventory of metadata retention and keep fewer names.

### LV-060

**Rule reader: a damaged or Luhn-valid number bound to a business label ("Reference no.") becomes a card when card words are anywhere within 160 characters**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S2.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:821-829`.
- The DAMAGED branch has no `otherOwner` test. Against owner point 2 (a label of its own kind wins). Over-redaction and Review volume.
- **0130:** the damaged branch now needs no business label owning the value (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:825-829`; D7's "Servicing Reference" card is no finding). A check-digit-valid issuer number under a business label stays at 0.75 for a person on purpose (a statement may call the card number "Account number"); the 160-character card-word window is unchanged.

### LV-061

**Rule reader sends every unlabelled 8-17 digit number, letter+digit token, old date or lone 3-4 digit number near a card to Review; the final check then blocks on them too**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S3.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:289-307`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:331`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:725-728`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LockedItemDetector.java@1f51b926:110-128`.
- Task 0103 design choices that work against the owner target of at most 1-2 of 24 cases in Review; FinalPatternCheck has no confidence floor.
- **0147:** the unlabelled account and routing part now applies only on pages with bank words (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:176-177`, LV-239); a future or expiry date is no date of birth (LV-236). Letter+digit tokens, old dates and numbers near a card are unchanged, so the entry stays OPEN.

### LV-062

**Unlabelled SSN-shaped values are covered automatically at 0.90; a business label in the header row above does not count**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S4.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:590-608`.
- A column of reference numbers under "Reference No." is covered as SSNs. Over-redaction (owner points 2/6).

### LV-063

**Value validation covers only SSN, card, DOB and score; the SSN validator ignores never-issued ranges and supports on any SSN word in the window**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S5, 01 AI reader S4.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:170-184`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:265-283`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:107-123`.
- AI-found routing, account, ITIN, EIN, licence and passport numbers get NOT_APPLICABLE although the format checks exist in `OptInPatternDetector`; any number the model calls a bank account passes with its own confidence (D10). Against owner point 1.
- **0130:** routing (ABA check digit; failing contradicts unless a routing label owns it) and licence (US state formats, else no opinion) added (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:177-215`); a never-issued SSN with no SSN word in the window contradicts (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:238-245`, `:248-254`); with an SSN word it is still supported (synthetic test SSNs; owner 30 Nov: keep, fail closed; this replaces the 29 Nov 23:58 note in QUEUE.md). Without an SSN label a never-issued value under a business label is dropped; an issued-range one goes to a person (owner 30 Nov, option B). Area 9xx is not on the never-issued list (owner 30 Nov: an ITIN is treated as an SSN; follow-up branch `feature/0130-owner-answers`). Account, passport, ITIN, EIN: still no opinion; "supports on any SSN word in the window" unchanged.

### LV-064

**No reader compares values with the case's own fields, so a contract or member number shaped like an SSN or account is decided by label words only**

- Severity: medium. Status: **FIXED in 0130**. Area: 01 detection.
- Sources: 01 rules S6, 01 orchestration S7, 01 AI reader S9.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/CaseFieldRedactionRule.java:30-39`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/CaseFieldRedactionRule.java:72-96`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/SensitiveContentPromptBuilder.java:228-229`.
- Owner point 6, D10 member number. The bank-account prompt does not exclude member/contract/reference numbers either.
- **Fixed in 0130 (text paths):** an account, routing, licence, passport or SSN finding equal to a non-sensitive case field value (letters and digits, 4 or more) is dropped after the rules and AI merge (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:683-743`); values from `CaseFieldService.get` (a sensitive value is never opened), wired `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:203-215`. Vision path: task 0131. Test `DetectionScoring0130Test`.
- **0147:** the v4 test (30 Nov) showed exact-span matching was not enough on OCR text (member number read "148936221 30", contract number "61 0098955906"): now matched loosely (`backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/LooseValues.java:48-96`) on every path, vision and final check included. New entries LV-237 (D14) and LV-238 (D15).

### LV-065

**Vision findings are never checked against the page: no value, no OCR-text-in-box check, no document-kind or format check, also on finished pages**

- Severity: medium. Status: PARTLY FIXED (0131). Area: 01 detection.
- Task 0131: in detection the OCR words inside each vision box are checked (`VF.evidence`, `ValueShapes`): a masked value or, read clearly, no value of the kind drops the item; a valid or damaged value in its own labelled field gets 0.90 (damaged values: owner decision 2026-11-29 22:35, "yes to item 5", in line with owner decision 2: clearly labelled sensitive values are redacted automatically). The final check's vision reading uses the same rule (`VisionFindings.holdsNoValue`). Still open: the second check's own vision reading.
- Sources: 01 rules S7, 01 OCR S1, 01 redaction S4.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/vision/VisionPageResult.java:27`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:82-123`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:372-397`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:1386-1406`.
- Causes D3 (masked card) and the invented bank numbers in D10; conflicts with owner decision 4. The OCR text and places for the same page are available but not passed in.

### LV-066

**Business-label distance is measured on both sides, so the next field's label can send a real SSN or card to Review**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 AI reader S2.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:190-193`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:231-234`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:256-267`.
- Example: "SSN 123-45-6789   Account No. ...". Same mechanism as LV-011.
- **0130:** the SSN rule for a business label before the value and no SSN label (Review since 30 Nov, owner option B; a never-issued value is rejected through the validator) counts only a business label before the value (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:223-231`); the older review rule still measures both sides.

### LV-067

**AI-only and vision-only values are fixed at 0.75 whatever the evidence, so a correct, labelled value can never be redacted automatically**

- Severity: medium. Status: PARTLY FIXED (0131). Area: 01 detection.
- Task 0131: a vision item whose box holds a value of its kind in its own labelled field gets 0.90 (`OcrLabelBinding.LABEL_BOUND_CONFIDENCE`); other vision items keep 0.75. The AI-alone cap is 0130's.
- Sources: 01 AI reader S5, 01 orchestration S8, 01 OCR (VISION_CONFIDENCE out of date), 01 DETECTION-MAP #1.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:661-681`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:48`.
- Against owner decision 2; round-5 tasks 0130/0131. Same page kind gives Review every time the rule reader misses (D12).
- **0130 (AI text path):** an AI-alone value placed once, supported by its kind's validator, passing plausibility and bound to its own label on its line keeps at least 0.80 (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:972-981`, `:590-606`); other AI-alone values stay at 0.75. Vision-only values: task 0131.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:657-677`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:48`.

### LV-068

**Labelled last-4 SSNs can be dropped silently: the service needs SSN words in the model's quote, the prompt does not ask for them**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 AI reader S6.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:1029-1038`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/SensitiveContentPromptBuilder.java:159-161`.
- A sensitive-value miss when the quote is short. Unsure how often.

### LV-069

**OCR "unsure field" signals (0.50), AI-alone and vision-only values (0.75) are auto-redacted if an admin lowers the threshold, although they are meant always to go to a person**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 orchestration S1, 01 DETECTION-MAP #5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/OcrSensitiveFieldSafetyPolicy.java:42`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/OcrSensitiveFieldSafetyPolicy.java:196-199`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/business/admin/BusinessAdminConfigurationService.java:49`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:810`.
- Only the score decides; the placement reason is never read for routing.

### LV-070

**GROUP_INCOMPLETE sends every ID card, licence, DOB-only form, SSN card or W-9 page to Review**

- Severity: medium. Status: FIXED (0131; removed 0163). Area: 01 detection.
- Task 0163 (D5, owner 1 Dec 12:53): the check is removed; no page is held for an SSN without a date of birth or the other way round. Test `VisionDetectionTest.anSsnWithoutADateOfBirthNoLongerHoldsItsPage`.
- Task 0131: a date of birth without an SSN holds the page only where an SSN may be on it (`VF.ssnPlausible`: an SSN/Social Security label, or an SSN-shaped number no finding covers). Test `ScannedPages0131Test.aLicenceWithADateOfBirthAndNoSsnIsNotHeldButAPageWithAnSsnLabelStillIs`.
- Sources: 01 orchestration S3, 01 OCR S2, 01 OCR (GROUP_INCOMPLETE out of date), 01 DETECTION-MAP #2.
- Evidence (before 0163): `VisionFindings.groupIncomplete`.
- Ignores the document type (D10); conflicts with owner points 5 and the 1-2 of 24 target. Only SSN-without-DOB has a test.

### LV-071

**One value, one finding is not met: a tight vision box and a row-wide text box of the same value stay two findings (D8); unboxed text findings never merge with vision**

- Severity: medium. Status: FIXED (0131). Area: 01 detection.
- Task 0131: same kind, one box mostly inside the other on one row (larger at most 3 rows high): one finding whatever the area ratio, the tighter box, the higher score, both readers (`VF.sameValueOnRow`, `union`). The guard's unsure value box covers the value only (`OCRG.valueLength`, spatial signal place). Unboxed text findings still never merge with vision.
- Sources: 01 orchestration S6, 01 OCR S6.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:59`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:388-396`.
- The 10x area-ratio rule keeps them apart; both go to Review. Owner decision 3.

### LV-072

**The OCR guard is narrow: label must start the line with a delimiter; no "Birth Date", "D.O.B.", table headers or geometry**

- Severity: medium. Status: PARTLY FIXED (0131). Area: 01 detection.
- Task 0131: `OcrLabelBinding` binds SSN and date of birth to their label on the same OCR row from the word places (no separator, table cells, OCR-misread "pop" for DOB, split values) and the ID-card layout; located at 0.90 through the guard. The guard's own FIELD_LINE rule is unchanged.
- Sources: 01 OCR S5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/OcrSensitiveFieldSafetyPolicy.java:46-49`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/OcrSensitiveFieldSafetyPolicy.java:156-169`.
- SSN/DOB/card never become findings here, only 0.50 review signals. Explains D10 (DOB) and D11 (table row).

### LV-073

**A scanned page with a scanner text layer over 400 characters is never OCR'd for its text; the text readers search the scanner's layer**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 OCR S7, 01 DETECTION-MAP #10.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java:140-147`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java:251-253`, `PageRouter.java:203`.
- LAYER_DISAGREES sends the page to vision, but a poor scanner layer can hide values from the rule and AI readers. Unsure how often in the owner's set.

### LV-074

**The final pattern check has no confidence floor and no label rule, so 0.60-0.70 unlabelled or damaged candidates become page checks**

- Severity: medium. Status: FIXED (0165). Area: 01 detection.
- Task 0131: a final-check hit counts only in a valid format (`ValueShapes.validOrUnchecked`: DOB a possible birth date, card Luhn and not masked, routing ABA, SSN issued). No label rule yet.
- Task 0165 (E5, D9): the final check takes the own-label rule's decision (0162's reader): own label and valid shape, or a strong shape, holds; an unlabelled weak shape is dropped. No number decides. See LV-262.
- Sources: 01 redaction S1, 01 DETECTION-MAP #3.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java:311-332`.
- Most likely source of extra page checks on scanned documents (D10); against owner decision 2.

### LV-075

**The final check reads different OCR than detection did (redacted 150-DPI image upscaled), so a new misreading becomes a page check or a failed document**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: 01 redaction S2.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxBurnFlatRedactionAdapter.java:274-292`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:599-601`.
- "Pages of the same kind give the same result" is not guaranteed.

### LV-076

**After review, a new final-check hit on a page a person finished fails the whole document (LV-RED-002) instead of asking again**

- Severity: medium. Status: FIXED (0131). Area: 01 detection.
- Task 0131 (owner): the page goes back to a person as a final-check page check; `leftOnCheckedPages` is still logged and audited as our defect; the document no longer fails. `TechnicalFailureCode.REDACTION_VALUE_LEFT_ON_CHECKED_PAGE` is no longer thrown (clean-up candidate).
- Sources: 01 redaction S3, 01 DETECTION-MAP #3.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:591-601`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java:336-339`.
- Intended by task 0119 ("our defect"), but combined with LV-074 and LV-075 an OCR difference becomes a failed document.

### LV-077

**"One review stop per case" is not absolute: after review the final/second check sends unseen pages to a person again, and the second check is skipped (`||`) when the final check holds pages**

- Severity: medium. Status: OPEN. Area: 01 detection / 05 review.
- Sources: 05 #12, 01 redaction S10, CODE-007.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:470-477`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:602-606`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:792-808`.
- Task 0112 re-runs REDACT, giving a second stop. Fix: run both enabled checks and merge their requirements.
- **Task 0316 (owner 9 Dec 2026 15:47):** behind `securedoc.redaction.before-review-reading.enabled` (default off until the ts1w proof), a picture page read clean before review, unchanged and with no burned box, is not read again after the review (`maps/01-detection/05-redaction.md` steps 3 and 4.9). Still open: a page read with a hold, or changed, is read again and can still stop the case a second time; the `||` skip of the second check.

### LV-078

**The trial-file check before review swallows every runtime failure as "nothing to review"**

- Severity: medium. Status: OPEN. Area: 01 detection.
- Sources: CODE-002, 05 #12 (part), 01 redaction S5 (part).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:213-221`.
- Callers cannot tell a skipped check from a clean one; a skipped check makes a second review stop more likely. Final verification is separate, so no unsafe export was shown. Fix: explicit outcomes (passed, review, retry, failed) shown in Support.

### LV-079

**Routing reads the redacted file: a covered marker is lost, and substring matching lets a short marker value match inside other text**

- Severity: medium. Status: OPEN. Area: 01 detection / 06 export.
- Sources: 01 redaction S12.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/PdfRoutingMarkerDetectionAdapter.java:103-113`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/PdfRoutingMarkerDetectionAdapter.java:122-123`.
- A wrong match sends a split document to the wrong destination. Unsure whether rule configuration guards this.

### LV-080

**A delivered case whose split or master export job never finishes keeps its originals (and master copy) past the keep time**

- Severity: medium. Status: OPEN. Area: 07 retention / 06 export.
- Sources: 07 #2.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:300`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:296`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/pipeline/PipelineJobStatus.java:15-18`; task 0115's undelivered sweep excluded delivered cases (`JdbcUndeliveredExports`, removed in 0141). Since 0141 a NEEDS_IT job raises a `stuck.problem` alert; WAITING_FOR_YOU does not.
- Final purge skips any case with an open export job, and NEEDS_IT / WAITING_FOR_YOU count as open. Once a case is exported, owner Q2 19:06 and Q17 20:52 cap both copies at 7 days. Decide whether a delivered case with one stuck split part counts as exported (cap applies to what was delivered) or as undelivered (waits for IT).

### LV-081

**Code still joins, holds and versions cases (batches, holding cases, version recognition, "Link as new version", 409 on a reused source id)**

- Severity: high. Status: TO BUILD (owner Q3 19:17 (every scan/upload is its own case; no joining, holding or versions)). Area: 02 intake / 04 cases.
- Sources: CODE-003, DOC-002, IR-27, 13a S9, 02 O5.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:208-222`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/CaseBatchIntake.java:169-172`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/HeldBatchJoiner.java:107`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/version/DocumentVersionRecognition.java:29`, `frontend/securedoc-ui/src/studio/batchRules.ts:69-86`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:325-327`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:502-506`.
- Build independent cases first (each arrival makes a new case, any number per contract), then remove the 0104/0124 code with the owner's OK (CLEANUP lists it as SUPERSEDED). Write the resulting answer under owner Q7, Q9 and Q10. Do not repair the old state machine.
- Review 2 (29 Nov): high, because it carries the live behaviour of LV-021 (contracts blocked, held files with no expiry), which keeps happening until this is built.

### LV-082

**Duplicate-file rule: whole-file fingerprint per entity, atomic, kept after erasure, not billed; today's copy check works only inside a later batch and races**

- Severity: medium. Status: TO BUILD (owner Q3 19:17 and Q16 20:52: refuse a duplicate fingerprint only if delivered or in progress in the same entity; a resend of a case waiting for IT is accepted). Area: 02 intake.
- Sources: 02 S4, X-12, ARCH-002, IR-20.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/CaseBatchIntake.java:179-184`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/CaseBatchIntake.java:233-243`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/CaseBatchIntake.java:252`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/JdbcCaseBatchStore.java:250-279`, `backend/securedoc-infrastructure/src/main/resources/db/changelog/094-case-batches-versions.xml:56-58`.
- Today a first arrival stores every file, manual uploads never compare, and the check is read-then-insert with a non-unique index. The new rule needs a unique key or lock that works outside a transaction, a fingerprint record that survives file erasure, and "duplicate, refused" reporting with no billing. After failed, rejected or cancelled cases the file is accepted again; a case waiting for IT does not block a resend.

### LV-083

**Start check refuses a non-local text model and pins a digest (task 0110); only the default server is checked; the AI code is Ollama-specific**

- Severity: medium. Status: FIXED (0139). Before: TO BUILD (owner Q15 20:52 and Q18 20:57: customer's AI, one OpenAI-compatible connector, local-and-pinned check an install option off by default). Area: 09 platform-setup / 01 detection.
- Sources: IR-10, 09 #5, 01 AI reader S7, 01 AI reader S8.
- Evidence (before 0139): `TextModelStartCheck.java` (lines 14-57 and 62-66) refused a start for a non-local server or another model digest, for the default server or the pool only; the short OpenAI adapter (lines 157-158 of the old `OpenAiCompatibleSensitiveContentAnalysisAdapter.java`) ignored the batch settings and recorded no digest; `ApplicationServiceConfig.java` (lines 740-787) chose `OllamaSensitiveContentAnalysisAdapter` by default.
- Make the pin an install option, off by default; one AI link (text and vision model names, optional separate vision link) set at install and changeable by IT; one connector with every answer checked against the expected shape (a bad answer sends the page to a person); a short accuracy check on test documents before going live.
- **0139:** one connector in the OpenAI-compatible chat format (`POST {link}/v1/chat/completions`, `response_format` json_schema) carries the old Ollama adapter's batching, retries and split (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:159-260`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:363-463`); it is the only choice besides `heuristic` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:126-143`). The local-and-pinned check is the install option `securedoc.ai.pin-enabled`, off by default (`backend/securedoc-api/src/main/resources/application.yml:155-157`); on, it checks the text server or pool nodes and the vision server for a local address and the named model in `GET /v1/models` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/AiPinStartCheck.java:38-60`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/AiServerPin.java:25-51`). No digest is pinned or recorded any more. An answer of the wrong shape after its retries, or no AI set up, sends the text pages to a person (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:581-595`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:632-652`). Tenant profiles and the secondary provider are still not pin-checked (01 AI reader S7, only matters with the option on). The accuracy check before going live is not built: LV-233. IT changing the link: LV-234.

### LV-084

**Qwen model names are product defaults, a Java fallback, a live-table seed, benchmark defaults and script defaults**

- Severity: medium. Status: FIXED (0139). Before: TO BUILD (owner Q1 19:04: remove all Qwen wording; the product names no model). Area: 09 / 12 / 14 / 15.
- Sources: OWNER Q1, 12 (public repository: 023 seed), 15 #1, 14 #2, 14 cleanup (scripts and docs).
- Evidence (before 0139): `application.yml` named the text model and the vision model with their digests (lines 138 and 149), `AiRuntimeProperties.java` had a model fallback (line 17), changelog 023 seeds a model name (line 29), the vision benchmark defaulted to three named models (`BenchmarkMain.java` lines 100-101), and the start scripts named a model (`Start-LexaVault-OIDC.ps1` line 46).
- Product defaults should name no model (customer supplies it); local development may name one in the local profile only. A model change needs the benchmark run again. Changelog 023 needs a planned change, not an edit.
- **0139:** the product names no model. `base-url` and `model` default to empty (`backend/securedoc-api/src/main/resources/application.yml:150-153`, vision `backend/securedoc-api/src/main/resources/application.yml:160-163`; `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/AiRuntimeProperties.java:23-25`); the AI settings live in `lexavault-ai.properties` (imported at `backend/securedoc-api/src/main/resources/application.yml:13-16`; the install's file, kept uncommitted in local development). Changelog 023 is not edited; the new `098-no-model-name.xml` (included after 097 in `backend/securedoc-infrastructure/src/main/resources/db/changelog/db.changelog-master.xml:35`) sets the old `document_intelligence_bundles.model_version` to 'none'. The start scripts read the names from that file, the environment or `-AiModel` and stop when no text model is named (`Start-LexaVault-Local.ps1:44-59`, `Start-LexaVault-OIDC.ps1:46-60`); the vision benchmark needs `--text-model` and `--models` (`tools/vision-benchmark/src/main/java/com/securedoc/benchmark/BenchmarkMain.java:101-104`); the test tools read them through `test-tools/lib/ai-settings.mjs` and `scripts/lib/LexaVault-AiSettings.ps1` (new, not yet committed). `application-local-qwen.yml` is removed (owner, 30 Nov). Left: Changelog 023 keeps its old seed text (never edited; 098 clears the stored value). Old owner-run result files and some docs outside the code still name a model (history; see CLEANUP.md).

### LV-085

**View menu drops below the heading and its panel opens off to the left when the toolbar wraps (owner defect D5)**

- Severity: medium. Status: FIXED (0132; cause was different). Area: 13a frontend-cases.
- Sources: 13a S2.
- Evidence: `frontend/securedoc-ui/src/studio/Desk.tsx:481`.
- Likely mechanism from the CSS (`flex-wrap`, View's `margin-left:auto` overridden to 0, panel `right: 0`; studio.css lines 244, 887-924); not checked in a browser.
- Fixed in task 0132. Checked in a browser: the cause was the page-wide `input { width: 100% }` rule (`src/index.css:55-61`), not the toolbar wrapping (map 13a S2).

### LV-086

**A RUNNING export is not stopped by the keep-limit rule and may complete a case failed in the same sweep**

- Severity: medium. Status: MOOT (owner Q2 19:18 (undelivered cases never deleted automatically; task 0115 deletion removed)). Area: 03 / 07.
- Sources: 03 S4, 07 #7.
- Evidence: `STOP_SQL` in `JdbcUndeliveredExports` and `PackageLifecycleService.stopUndeliveredAtKeepLimit` (both removed in 0141), `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/MasterExportCompletion.java:61-62`.
- The keep-limit stop is removed (task 0141).

### LV-087

**Final purge races a next batch and can erase the new originals**

- Severity: medium. Status: MOOT after LV-081 (live until built). Area: 07 / 04.
- Sources: X-9.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:373-386`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:152-163`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageLifecycleRepositoryAdapter.java:30-40`.
- No next batch under independent cases; disappears with the batch removal. Until then the race exists.
- Review 2 (29 Nov): the current code still does this until the Q3 removal (LV-081) is built. Keep it tracked, and test it in that task.

### LV-088

**Files of a case waiting in Review or Approval have no delete time**

- Severity: medium. Status: MOOT (owner Q2 19:06: a case not exported is not under the 7-day cap). Area: 07 retention.
- Sources: 07 #1, OWNER Q2.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:152-164`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/TenantLifecyclePolicy.java:24`.
- Intended now. The `TenantLifecyclePolicy` wording "delivered or not" should be corrected with the 0115 removal.

### LV-089

**Polling stages PDFs in a fixed, shared temp folder created with default permissions**

- Severity: low. Status: FIXED (0144). Area: 02 intake.
- Sources: X-3.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/polling/HttpPollingSourceAdapter.java:46`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/polling/HttpPollingSourceAdapter.java:99-119`.
- On a shared Linux `/tmp` another account can own the folder and swap files after the SHA-256 was taken. Fold into LV-002.

- **Fixed in 0144:** the polling copy is a sealed (encrypted) file in this server's owner-only work folder; the shared `lexavault-polling-staging` folder is no longer used.
### LV-090

**The PDF password is cleared but `new String(password)` makes a copy that cannot be cleared; the controller comment promises more**

- Severity: low. Status: OPEN. Area: 02 intake / 10.
- Sources: IR-28, X-14.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/PdfBoxDecryptionAdapter.java:39`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/intake/external/ExternalIntakeController.java:57`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/intake/external/PdfPasswordPart.java:46-49`.
- PDFBox takes a String. Correct the comment.

### LV-091

**The password check trusts `X-Forwarded-Proto` from any client**

- Severity: low. Status: OPEN. Area: 02 intake.
- Sources: 02 S13.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/intake/external/PdfPasswordPart.java:68-74`.
- Without a proxy that strips the header, a PDF password can travel over plain HTTP. Low risk (the sender's own password).

### LV-092

**Push upload holds a DB transaction and the intake row lock for the whole multipart request**

- Severity: low. Status: FIXED (R27-C2b). Area: 02 intake.
- Sources: 02 S14.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/intake/external/ExternalIntakeController.java:47`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/intake/external/ScannerIntakeTransactionBoundary.java:14-18`.
- The scanner route deliberately avoids this.
- **Fixed in R27-C2b:** servlet multipart is off; `StreamedUploadArgumentResolver` reads the body (file part into a sealed copy) while Spring resolves the arguments, before the `@Transactional` method is called, so no connection or row lock is held while the client sends. Test: `StreamedUploadTest`, `PdfPasswordUploadTest`.

### LV-093

**Polling retries final refusals (invalid content type, too large) with no pause**

- Severity: low. Status: OPEN. Area: 02 intake.
- Sources: 02 S12.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/polling/PollingIntakeService.java:383-392`.
- Wasted calls, not data loss.

### LV-094

**Manifest entries with the same base name in different sub-folders get the same file name and ids**

- Severity: low. Status: OPEN. Area: 02 intake.
- Sources: 02 S9.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:261-263`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:408`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:451-455`.
- Minor.

### LV-095

**WIA helper output is read only after exit; bridge allows up to 1000 pages while the case limit is 500**

- Severity: low. Status: OPEN. Area: 02 intake.
- Sources: 02 S16.
- Evidence: `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/service/WindowsWiaScannerClient.java:181-190`, `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/service/WindowsWiaScannerClient.java:251-258`.
- Helper emits short codes only; the 500-page refusal comes later as LV-INT-028.

### LV-096

**Intake cleanup and held-batch join retry the same first N rows; permanent failures block the rest**

- Severity: low. Status: OPEN. Area: 02 intake.
- Sources: X-8.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataExternalIntakeRepository.java:23`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeMaintenanceService.java:125-136`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeMaintenanceService.java:159-188`.
- Likely. The held-batch part goes away with independent cases.

### LV-097

**Stage jobs that hit LV-PRC-008 show in the export IT queue with destination "none" and can be retried from it**

- Severity: low. Status: OPEN. Area: 03 pipeline.
- Sources: 03 S1.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:285-287`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pipeline/JdbcPipelineJobRepository.java:340-376`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:396`.
- The stage worker then finds the case FAILED and stops. Misleading card, no data loss.

### LV-098

**AI outage state is per-server memory; with several servers the banner depends on which answers**

- Severity: low. Status: OPEN. Area: 03 pipeline.
- Sources: 03 S8.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/AiServerOutage.java:30`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/AiServerOutage.java:50`.
- Documented as phase 1.

### LV-099

**The document processing lock uses the server clock, unlike every other lease**

- Severity: low. Status: OPEN. Area: 03 pipeline.
- Sources: 03 S9.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/lock/DatabaseProcessingLockAdapter.java:31`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/lock/DatabaseProcessingLockAdapter.java:48`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/lock/DatabaseProcessingLockAdapter.java:76`.
- Clock skew changes the 10-minute lock.

### LV-100

**Vision fallback re-reads a page inside the step transaction, holding a DB connection during a model call**

- Severity: low. Status: OPEN. Area: 03 pipeline.
- Sources: 03 S11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:759-760`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:90-92`.
- Against the intent stated in the same class.

### LV-101

**SUBMITTED recovery reads 100 unordered rows and filters live leases in memory**

- Severity: low. Status: OPEN. Area: 03 pipeline.
- Sources: X-7.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/PackageProcessingRecoveryScheduler.java:95-109`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:119-120`.
- An orphan may wait until the queue drains.

### LV-102

**The per-node `dispatchFailures` map keeps entries whose retry succeeded on another node; attempts are counted per node**

- Severity: low. Status: OPEN. Area: 03 pipeline.
- Sources: X-16.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/InProcessPackageProcessingDispatcher.java:49`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/InProcessPackageProcessingDispatcher.java:164`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/InProcessPackageProcessingDispatcher.java:202-209`.
- Slow growth in a cluster.

### LV-103

**`outbox_events` is written on every domain event and never read or deleted**

- Severity: low. Status: OPEN. Area: 03 / 12 / 01.
- Sources: 03 S6, 12 (outbox), 01 DETECTION-MAP #12.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/event/OutboxDomainEventPublisher.java:54-68`, `backend/securedoc-infrastructure/src/main/resources/db/changelog/001-initial-schema.xml:260-296`.
- Unbounded growth (one row per finding on every detection); ids and sanitised reasons outlive the files. Removal candidate in CLEANUP.

### LV-104

**A purge or clean-up that always fails writes a failure audit row every sweep for ever**

- Severity: low. Status: OPEN. Area: 11 / 07.
- Sources: X-15.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:465-475`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeMaintenanceService.java:137-142`.
- About 96 rows a day per stuck case into an append-only table. Likely.

### LV-105

**Cancelled cases can stay on the Cases list (contract-check move and intake expiry cancel without hiding)**

- Severity: low. Status: OPEN. Area: 04 cases.
- Sources: 04 S4.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/repository/SpringDataDocumentPackageRepository.java:43`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckDecisions.java:322`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeMaintenanceService.java:62-66`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/ListPackagesQueryService.java:29`.
- The post-purge reconciliation skips CANCELLED. Unsure whether the screen filters them.

### LV-106

**Single approval has no four-eyes check (bulk approval has)**

- Severity: low. Status: OPEN. Area: 04 cases.
- Sources: 04 S5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/FinalDeliveryApprovalService.java:37-55`.
- Recorded as a decision in WORKFLOW_AND_LIFECYCLE.md section 4; a gap, not a bug.

### LV-107

**Approve is not one transaction: a crash between grant and status change makes the case skip approval on resume**

- Severity: low. Status: OPEN. Area: 04 cases.
- Sources: 04 S6.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/PackageLifecycleController.java:80-89`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/FinalDeliveryApprovalService.java:43-45`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/PackageLifecycleService.java:196`.
- Low probability.

### LV-108

**Ordinary upload stores the original before checking the case status; a refused upload leaves a stored file**

- Severity: low. Status: OPEN. Area: 04 cases.
- Sources: 04 S8.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/UploadDocumentService.java:264-282`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:125-128`.
- Unsure the unrecorded-file sweep removes originals.

### LV-109

**Find matches any non-sensitive value by substring, ignoring each field's searchable flag and search mode**

- Severity: low. Status: OPEN. Area: 04 cases.
- Sources: 04 S10.
- Evidence: `frontend/securedoc-ui/src/studio/Desk.tsx:165`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/operations/JpaOperationsReadAdapter.java:823-827`.

### LV-110

**Priority can be changed on closed cases**

- Severity: low. Status: OPEN. Area: 04 cases.
- Sources: 04 S11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/CasePriorityService.java:66-76`.
- Harmless, audited.

### LV-111

**Held reason is guessed from today's threshold instead of the stored reason**

- Severity: low. Status: OPEN. Area: 05 review.
- Sources: 05 #4.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:347-360`.
- `findings.person_reason` (task 0105) is not used; after a threshold change the label can be wrong.

### LV-112

**Manual fallback start is not guarded against a double start**

- Severity: low. Status: OPEN. Area: 05 review.
- Sources: 05 #9.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackService.java:118-123`.
- Same end state, two audit rows.

### LV-113

**Removing a manual box does not check the document is still REDACTING (adding does)**

- Severity: low. Status: OPEN. Area: 05 review.
- Sources: 05 #10.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackService.java:231-233`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackService.java:187`.

### LV-114

**Preview of an item whose case left review answers 409 INVALID_STATE instead of REV_002**

- Severity: low. Status: OPEN. Area: 05 review.
- Sources: 05 #13.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/ReviewPagePreviewService.java:92`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java:225`.
- Inconsistent codes for the screen.

### LV-115

**Reviewer reasons (`reason`, task `comment`) are sanitised and then dropped**

- Severity: low. Status: OPEN. Area: 05 review.
- Sources: 05 #14.
- Evidence: `frontend/securedoc-ui/src/api/client.ts:912`, `frontend/securedoc-ui/src/api/client.ts:928`.
- Unsure whether the product promises them in the audit.

### LV-116

**Draft test of a document store throws LV-CFG-003 instead of answering "address not allowed"; saving an enabled store with an unresolved name is refused**

- Severity: low. Status: OPEN. Area: 06 export.
- Sources: 06 S7.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/DestinationProfiles.java:157-161`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/DestinationProfiles.java:208-211`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/integration/IntegrationConnectionService.java:116`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/integration/IntegrationConnectionService.java:197`.

### LV-117

**Enabling a connection does not re-check its address**

- Severity: low. Status: OPEN. Area: 06 export.
- Sources: 06 S8.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/integration/IntegrationConnectionService.java:205-223`.
- Delivery re-checks.

### LV-118

**Local folder refuses names containing `..` (NEEDS_IT) and does not clean Windows-illegal characters**

- Severity: low. Status: OPEN. Area: 06 export.
- Sources: 06 S9.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/LocalFolderDeliveryAdapter.java:308-310`.

### LV-119

**PUT export retention resets the master period when the field is omitted**

- Severity: low. Status: OPEN. Area: 06 export.
- Sources: 06 S11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/ExportRetentionService.java:131-137`.

### LV-120

**Routing-rule validation with no destination id calls the repository with null**

- Severity: low. Status: OPEN. Area: 06 export.
- Sources: 06 S12.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/routing/service/RoutingRuleService.java:48`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/routing/RoutingRuleController.java:35`.
- Only a direct service caller is exposed.

### LV-121

**File-share root is any server path IT types, created if missing**

- Severity: low. Status: OPEN. Area: 06 export.
- Sources: 06 S13.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/DerivedDestinationDeliveryAdapter.java:84`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/DerivedDestinationDeliveryAdapter.java:124`.
- IT-only; note for hosted installations.

### LV-122

**Changing a keep period does not move existing delete times, and the admin hint does not say so**

- Severity: low. Status: OPEN. Area: 07 retention.
- Sources: 07 #4.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:91-92`.

### LV-123

**Reprocess, technical retry and interrupted processing erase split copies inside their own retention**

- Severity: low. Status: OPEN. Area: 07 retention.
- Sources: 07 #9.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/ReprocessPackageService.java:93-97`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/RetryTechnicalFailureService.java:135-139`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/TriggerPackageProcessingService.java:131-136`.
- Probably harmless (re-export makes new ones); contradicts the `ExportCopyRetention` doc.

### LV-124

**Erasure deletes `stored_files` by key only, ignoring the storage provider part of the key**

- Severity: low. Status: OPEN. Area: 07 / 12.
- Sources: 07 #10, 12 (erase by key).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/erasure/StoredFileErasure.java:121`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/erasure/StoredFileErasure.java:148`.
- Keys are unique in practice.

### LV-125

**Retiring a storage provider that still holds files is allowed; unmounting it later blocks the erase log**

- Severity: low. Status: OPEN. Area: 07 retention.
- Sources: 07 #13.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/storage/ProcessingStorageConfigurationService.java:103-112`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/storage/ProcessingStorageNodeMonitor.java:41`.
- `providerHasArtifactReferences` exists but is not called.

### LV-126

**Field check is re-run on every view and twice per decision (re-reads every document's text)**

- Severity: low. Status: OPEN. Area: 08 casefields-admin.
- Sources: 08 S3.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckService.java:154`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/CaseFieldCheckController.java:127-131`.
- Performance only.

### LV-127

**A MOVE_NEEDED answer can leave a new, unused business record; a plain Main-ID change leaves old values**

- Severity: low. Status: OPEN. Area: 08 casefields-admin.
- Sources: 08 S4.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckDecisions.java:270-285`.
- Cleaned by `CaseFieldErasure` later. The MOVE_NEEDED part goes with case joining (owner Q3 19:17); the plain Main-ID part stays.

### LV-128

**Lifecycle, reporting and columns saves are not one transaction with their audit**

- Severity: low. Status: OPEN. Area: 08 casefields-admin.
- Sources: 08 S6.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/BusinessAdminController.java:98`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/BusinessAdminController.java:148-163`.

### LV-129

**No optimistic check on the sensitive-data policy: last admin write wins**

- Severity: low. Status: OPEN. Area: 08 casefields-admin.
- Sources: 08 S7.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaTenantRedactionPolicyRepositoryAdapter.java:37-57`.

### LV-130

**`markNotPrinted` matches by label, also on switched-off fields**

- Severity: low. Status: OPEN. Area: 08 casefields-admin.
- Sources: 08 S8.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/CaseFieldSettings.java:153-160`.

### LV-131

**`autoRedactThreshold` is a primitive double, so leaving it out is refused instead of keeping the stored value**

- Severity: low. Status: OPEN. Area: 08 casefields-admin.
- Sources: 08 S11.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/dto/UpdateSensitiveDataPolicyRequest.java:7`.

### LV-132

**First-entity refusals are not audited**

- Severity: low. Status: OPEN. Area: 09 platform-setup.
- Sources: 09 #3.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/EntitySlotService.java:179-205`.

### LV-133

**Delivery-type default differs inside one class (`local` vs `document-store`)**

- Severity: low. Status: OPEN. Area: 09 / 11.
- Sources: 09 #4, 11 #14.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformHealthService.java:125`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformHealthService.java:346`.
- Display only.

### LV-134

**Health overview loads up to 250 cases and one incident query per failed case per call**

- Severity: low. Status: OPEN. Area: 09 platform-setup.
- Sources: 09 #6.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/platform/PlatformHealthService.java:146-152`.
- Performance.

### LV-135

**Case-field carry-over is not one transaction**

- Severity: low. Status: OPEN. Area: 09 platform-setup.
- Sources: 09 #7.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/install/CaseFieldCarryOver.java:99-126`.
- Designed to be re-run safely.

### LV-136

**`StoredLicenceKey` reads and verifies the stored licence on each call**

- Severity: low. Status: OPEN. Area: 09 platform-setup.
- Sources: 09 #8.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/StoredLicenceKey.java:46-48`.
- Used only by the test sign-in.

### LV-137

**Validation messages of INT/SCN/CFG/LIC errors are sent to the caller**

- Severity: low. Status: OPEN. Area: 10 security.
- Sources: 10 #4.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/exception/GlobalExceptionHandler.java:153`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/exception/GlobalExceptionHandler.java:162-170`, `ApiErrorResponse.java:48-50`.
- Safe only while every thrower writes fixed text; no automated check.

### LV-138

**A grant-role misconfiguration answers 409 INVALID_STATE, unaudited as a sign-in refusal**

- Severity: low. Status: OPEN. Area: 10 security.
- Sources: 10 #5.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/identity/PlatformIdentityReads.java:109`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/exception/GlobalExceptionHandler.java:313-319`.
- Fails closed.

### LV-139

**A suspended entity gets LV-AUT-003 instead of the dedicated LV-AUT-005**

- Severity: low. Status: OPEN. Area: 10 security.
- Sources: 10 #6.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/TenantBoundaryGuard.java:21-23`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/exception/GlobalExceptionHandler.java:289-297`.
- Behaviour closed; comment differs.

### LV-140

**Client-chosen correlation ids are kept and written into audit records**

- Severity: low. Status: OPEN. Area: 10 security.
- Sources: 10 #11.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/observability/RequestCorrelationFilter.java:30-49`.

### LV-141

**Issuer comparison is exact text; a trailing slash refuses switching**

- Severity: low. Status: OPEN. Area: 10 security.
- Sources: 10 #12.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/LoginConnectionService.java:193`.
- Unsure whether the library normalises.

### LV-142

**One global lock for draft tests and an unbounded per-connection answer map**

- Severity: low. Status: OPEN. Area: 10 security.
- Sources: 10 #13.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/LoginConnectionService.java:61`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/identity/SignInConnectionTest.java:52`.
- Fine for one customer.

### LV-143

**Legacy vault: access requests can never be made (no rule), so approve/deny can never act**

- Severity: low. Status: OPEN. Area: 10 / 07 / 15.
- Sources: 10 #3, 15 #11, 07 #14.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/ArtifactAccessRequestController.java:57`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/ArtifactAccessRequestController.java:117`.
- LOCAL only. `EveryEndpointHasARuleTest` misses it because the class is conditional. Removal candidate in CLEANUP.

### LV-144

**Report facts depend on audit rows through a DB trigger, including an action nobody writes (`REVIEW_REJECTED`) and text resource types**

- Severity: low. Status: OPEN. Area: 11 / 12.
- Sources: 11 #2, 12 (reporting trigger).
- Evidence: `backend/securedoc-infrastructure/src/main/resources/db/changelog/025-reporting-package-facts.xml:235-302`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:391`.
- Rejected reviews never set `first_review_completed_at`; a non-UUID resource id would make the audit insert fail. No direct trigger test.

### LV-145

**Intake observation counts on the Overview are all-time, other numbers are for the period**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #3.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/operations/JpaOperationsReadAdapter.java:221-231`.

### LV-146

**Old CSV export ignores source-system and level filters**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #4.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/OperationsController.java:130`.
- Not used by the UI.

### LV-147

**Time-zone fallbacks differ per report tab**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/operations/daily/DailyReportService.java:91`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/operations/automation/AutomationReportService.java:51`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/CompliancePeriod.java:52`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/operations/JpaOperationsReadAdapter.java:259-273`.

### LV-148

**Product telemetry is not separated under the rolling log profile and loses its fields**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #7.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/telemetry/ProductTelemetryService.java:20`.
- `logback-json-rolling.xml` has no PRODUCT_TELEMETRY logger.

### LV-149

**CSV neutralising checks only `= + - @`, not tab or carriage return**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #8.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/csv/CsvCells.java:16-25`.

### LV-150

**Incident events are read oldest first, then cut; the newest are hidden**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #10.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaProcessingIncidentRepositoryAdapter.java:58-62`.

### LV-151

**`recordNothingPlanned` uses event type PROCESSING_RECOVERY_EXHAUSTED for a different cause**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #11.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/ProcessingIncidentService.java:182`.

### LV-152

**Incident metadata filter drops any key containing "pan", "dob", "content", "response"**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #12.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/ProcessingIncidentService.java:376-383`.
- Safe direction, surprising.

### LV-153

**Compliance appendix (up to 366 days of audit rows) is built in memory**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #13.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:336-345`.

### LV-154

**Append-only audit relies on the app not being table owner or superuser**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #16.
- Evidence: `backend/securedoc-infrastructure/src/main/resources/db/changelog/088-audit-records-append-only.xml:1`.
- Documented operational risk.

### LV-155

**Compliance contents page lists four sections; five are printed**

- Severity: low. Status: OPEN. Area: 11 operations.
- Sources: 11 #18.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/compliance/PdfBoxComplianceReportAdapter.java:305-311`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/compliance/PdfBoxComplianceReportAdapter.java:454`.

### LV-156

**Paging rounds the offset (`page = offset / limit`)**

- Severity: low. Status: OPEN. Area: 12 database.
- Sources: 12 (paging).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:75`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaPackageRepositoryAdapter.java:104`.
- Unsure any caller passes such an offset.

### LV-157

**Watched-folder settings update-then-insert can fail with a duplicate key on two saves**

- Severity: low. Status: OPEN. Area: 12 database.
- Sources: 12 (update-then-insert).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JpaWatchedFolderSettingsRepositoryAdapter.java:54-76`.
- Admin action.

### LV-158

**Moving artifacts to another storage provider by JDBC does not bump the version; an earlier JPA copy can write the old provider back**

- Severity: low. Status: OPEN. Area: 12 database.
- Sources: 12 (JDBC artifacts).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/storage/JdbcProcessingStorageConfigurationRepository.java:202-205`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/mapper/ArtifactMapper.java:72-82`.
- One-off admin move.

### LV-159

**Retired tables still hold foreign keys to cases and tenants**

- Severity: low. Status: OPEN. Area: 12 database.
- Sources: 12 (retired FKs).
- Evidence: `backend/securedoc-infrastructure/src/main/resources/db/changelog/023-document-intelligence-foundation.xml:51-83`.
- Would block a future case delete. Drop as decided (CLEANUP).

### LV-160

**Sensitive search limited to 100 matches; Find does no sensitive search**

- Severity: low. Status: OPEN. Area: 13a frontend-cases.
- Sources: 13a S6.
- Evidence: `frontend/securedoc-ui/src/studio/data.ts:258`, `frontend/securedoc-ui/src/studio/CommandPalette.tsx:51-53`.

### LV-161

**"Waiting since" uses the last update, so any change restarts the clock**

- Severity: low. Status: OPEN. Area: 13a frontend-cases.
- Sources: 13a S7.
- Evidence: `frontend/securedoc-ui/src/studio/Desk.tsx:490`, `frontend/securedoc-ui/src/studio/Desk.tsx:543`, `frontend/securedoc-ui/src/studio/caseView.ts:85`.

### LV-162

**Upload limits are copied by hand in the screen**

- Severity: low. Status: PARTLY FIXED (R26-C4: the per-file size is read from the server, `maxFileBytes`; pages and files per case are still copies). Area: 13a frontend-cases.
- Sources: 13a S11.
- Evidence: `frontend/securedoc-ui/src/studio/intakeRules.ts:6-19`.
- Drift risk.

### LV-163

**Scan Bridge first write always fails once (no token until a refusal)**

- Severity: low. Status: OPEN. Area: 13a frontend-cases.
- Sources: 13a S12.
- Evidence: `frontend/securedoc-ui/src/api/scanBridgeClient.ts:103`, `frontend/securedoc-ui/src/api/scanBridgeClient.ts:164-167`.

### LV-164

**Bulk selection counts every case in the group while only 25 rows are drawn**

- Severity: low. Status: OPEN. Area: 13a frontend-cases.
- Sources: 13a S13.
- Evidence: `frontend/securedoc-ui/src/studio/Desk.tsx:191`, `frontend/securedoc-ui/src/studio/Desk.tsx:198`.

### LV-165

**"Apply" closes the sheet and looks like saving (owner defect D2)**

- Severity: low. Status: FIXED (0132). Area: 13b frontend-admin.
- Sources: 13b S2.
- Evidence: `frontend/securedoc-ui/src/studio/admin/FieldsArea.tsx:192-203`, `frontend/securedoc-ui/src/studio/admin/shared.tsx:90`.
- With the drafts bug this is how case-field changes get lost.
- Fixed in task 0132: "Apply to list", and the card says its changes are not saved yet (map 13b S2).

### LV-166

**Sign-in admin ignores load errors and shows an empty card**

- Severity: low. Status: OPEN. Area: 13b frontend-admin.
- Sources: 13b S4.
- Evidence: `frontend/securedoc-ui/src/studio/admin/IdentityArea.tsx:22`.

### LV-167

**Branding changes do not show until reload**

- Severity: low. Status: OPEN. Area: 13b frontend-admin.
- Sources: 13b S5.
- Evidence: `frontend/securedoc-ui/src/branding/BrandingContext.tsx:1`.
- `refreshBranding` is called only inside BrandingContext.

### LV-168

**Direct `fetch` calls skip session-expired handling and the tenant-revision check**

- Severity: low. Status: OPEN. Area: 13b frontend-admin.
- Sources: 13b S6.
- Evidence: `frontend/securedoc-ui/src/api/client.ts:455`, `frontend/securedoc-ui/src/api/client.ts:851-858`.

### LV-169

**Audit trail shows only 50 rows with no paging**

- Severity: low. Status: OPEN. Area: 13b frontend-admin.
- Sources: 13b S8.
- Evidence: `frontend/securedoc-ui/src/studio/admin/AuditArea.tsx:156-158`.
- Gap.

### LV-170

**Sign-in address check allows `http://` while its message says https**

- Severity: low. Status: OPEN. Area: 13b frontend-admin.
- Sources: 13b S10.
- Evidence: `frontend/securedoc-ui/src/studio/admin/signInRules.ts:18`.
- Server decides.

### LV-171

**Manual case reloads the big page image after every mark and does not register drawn boxes as unsaved work**

- Severity: low. Status: OPEN. Area: 13b frontend-admin.
- Sources: 13b S13.
- Evidence: `frontend/securedoc-ui/src/studio/support/ManualCase.tsx:184`, `frontend/securedoc-ui/src/studio/support/ManualCase.tsx:230`.

### LV-172

**`Start-LexaVault-OIDC.ps1` would not start a working app (model digest mismatch, IPv4-only port test)**

- Severity: low. Status: OPEN. Area: 14 build-ci-tools.
- Sources: 14 #2.
- Evidence: `Start-LexaVault-OIDC.ps1:46`, `Start-LexaVault-OIDC.ps1:101-113`.
- The digest part changes with owner Q15 (pin becomes an install option, off by default); the port test stays.
- **0139:** the digest part is gone: the script reads the model names from `lexavault-ai.properties`, the environment or `-AiModel`, stops when no text model is named, and checks the model with `GET /v1/models` (`Start-LexaVault-OIDC.ps1:46-60`, `Start-LexaVault-OIDC.ps1:258-271`). Still OPEN for the IPv4-only port test (`Start-LexaVault-OIDC.ps1:101-113`).

### LV-173

**Packaged customer bundle carries development material (demo licence, trusted dev keys, internal CI notes)**

- Severity: low. Status: OPEN. Area: 14 build-ci-tools.
- Sources: 14 #4.
- Evidence: `scripts/package/make-package.sh:29-30`.
- A production jar refuses the demo licence; risk is confusion.

### LV-174

**Data-dictionary update script carries on after the container never became ready**

- Severity: low. Status: OPEN. Area: 14 build-ci-tools.
- Sources: 14 #10.
- Evidence: `scripts/Update-LexaVault-DataDictionary.sh:25-29`.

### LV-175

**`Initialize-LexaVault-LocalDatabase.sh` has no development-build check**

- Severity: low. Status: MOOT (script deleted in 0234; owner yes 30 Nov 12:14). Area: 14 build-ci-tools.
- Sources: 14 #11.
- Evidence: scripts/Initialize-LexaVault-LocalDatabase.sh (deleted in 0234).
- Relies on setup refusing a production jar.

### LV-176

**ROUND-PROCESS names queue files that are not in the repository**

- Severity: low. Status: OPEN. Area: 14 build-ci-tools.
- Sources: 14 #13.
- Evidence: `docs/process/ROUND-PROCESS.md:11`, `docs/process/ROUND-PROCESS.md:22`.

### LV-177

**Vision benchmark default prompt is v1; the product uses vision-prompt-v2**

- Severity: low. Status: OPEN. Area: 15 leftovers.
- Sources: 15 #2.
- Evidence: `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/vision/VisionClient.java:39`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:53`.
- A default run measures a prompt the product does not use.

### LV-178

**The "24-contract benchmark" is not in the repository**

- Severity: low. Status: FIXED (0133). Area: 15 leftovers.
- Sources: 15 #3.
- Evidence: `test-tools/owner-run/owner-run.mjs:318-323`.
- The in-repo runs are smaller and different. See LV-016.
- Fixed in task 0133: `owner-run.mjs --set real-v3` runs the 24-contract set through the product; the PDFs stay outside the repository (map 15 #3, map 14).

### LV-179

**Benchmark records `OLLAMA_NUM_PARALLEL` from its own process, not the server's**

- Severity: low. Status: OPEN. Area: 15 leftovers.
- Sources: 15 #5.
- Evidence: `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/BenchmarkMain.java:110`.

### LV-180

**GPU sampler reads the first GPU only**

- Severity: low. Status: OPEN. Area: 15 leftovers.
- Sources: 15 #6.
- Evidence: `tools/vision-benchmark/src/main/java/com/securedoc/benchmark/vision/GpuSampler.java:36-41`.

### LV-181

**Three router packages in the lockfile have no integrity hash**

- Severity: low. Status: OPEN. Area: 15 leftovers.
- Sources: 15 #7.
- Evidence: `frontend/securedoc-ui/package-lock.json:870`, `frontend/securedoc-ui/package-lock.json:1779`, `frontend/securedoc-ui/package-lock.json:1793`.
- Regenerate the lockfile.

### LV-182

**LV-PRC-001 comes only from text extraction; other staging callers surface a raw IOException for a damaged PDF**

- Severity: low. Status: OPEN. Area: 15 leftovers.
- Sources: 15 #9.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PdfBoxTextExtractionAdapter.java:66`.
- Intake validates first.

### LV-183

**Rule confidence constants are hard-coded to the 0.80 default threshold**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S8.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:433-440`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:187-192`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:810`.
- Per-entity thresholds change the meaning.

### LV-184

**"DLN" licence label is not recognised**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S9.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:75-78`.

### LV-185

**Licence formats in code and catalog doc differ (KS)**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S10.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java@1f51b926:739`, `docs/operations/REDACTION_CATALOG.md:21`.
- Doc drift.

### LV-186

**DOB age limit is 125 years in the validator, 120 in the rules**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S11.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:326`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:501`.

### LV-187

**Regex patterns compiled per call or per run**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 rules S12.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:344`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:790`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:226-227`.
- Performance only.

### LV-188

**A Luhn failure is never a reject for an AI card, even in business context with no card words**

- Severity: low. Status: **FIXED in 0130**. Area: 01 detection.
- Sources: 01 AI reader S3.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:265-275`.
- Always reaches Review (D7).
- **Fixed in 0130:** an AI card whose check digit fails and that no card label names is rejected (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:259-265`). Test `SensitiveCandidatePlausibilityPolicyTest.d7ServicingReferenceFailingTheCheckDigitIsNotACard`.

### LV-189

**No direct test of `FindingEvidenceConfidencePolicy`**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 AI reader S10.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/FindingEvidenceConfidencePolicy.java:1`.

### LV-190

**Box-only OCR signals on pages two batches share are kept twice**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 orchestration S4.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/PageBatchFindings.java:48-52`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:364-379`.
- Only when batches overlap.

### LV-191

**A merge across readers (max + 0.05) can push a vision box to auto-redaction with the union box**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 orchestration S5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:445-448`.
- Intended agreement; the 10x area limit is the only guard.

### LV-192

**The page-check reason is not shown on Review; every unread page says "could not be read"**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 OCR S3.
- Evidence: `frontend/securedoc-ui/src/studio/Review.tsx:365`, `frontend/securedoc-ui/src/studio/words.ts:225-227`.

### LV-193

**An unknown kind from the vision model holds the whole page as ITEM_NOT_PLACED**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 OCR S4, 01 DETECTION-MAP #11.
- Evidence: `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:345-359`.

### LV-194

**OCR runs several times per scanned page**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 OCR S8, 01 DETECTION-MAP #10.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/extraction/service/TextExtractionService.java:323`, `PageRouter.java:170-171`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java:231`.
- Cost; same result only if Tesseract is deterministic.

### LV-195

**Words with OCR confidence 0 are left out of the page mean**

- Severity: low. Status: FIXED (0164). Area: 01 detection.
- Sources: 01 OCR S9; audit 0161 (owner D7).
- Evidence (the fix): every word counts, a word scored 0 or -1 as 0 (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/TesseractOcrAdapter.java:327-330`).
- A page full of unreadable words could skip LOW_OCR_CONFIDENCE.
- Test: `OcrPageMean0164Test.wordsTesseractCouldNotScoreCountAsZeroInThePagesMean`.

### LV-196

**`PageRouter.MIN_NATIVE_CHARS` ignores the `min-native-characters` setting**

- Severity: low. Status: FIXED (0164). Area: 01 detection.
- Sources: 01 OCR S10; audit 0161 R10 (owner D7).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java:233`.
- Reader and router could disagree.
- The fix: the router reads the setting (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PageRouter.java:130-132`). Test: `PageRouting0164Test.theRoutersStoredTextNumberIsTheSetting`.

### LV-197

**Final check stops on any "model can't be asked"; the second check stops after review but is skipped before review**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 redaction S5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java:115-119`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:352-353`.
- A missing finished-file vision model makes every unseen picture page a page check.

### LV-198

**A value found once but present twice fails the document instead of going to Review**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 redaction S6, 01 DETECTION-MAP #4.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxRedactionVerificationAdapter.java:98-118`.
- Safe, but a person cannot clear it.

### LV-199

**Covered values of 4-7 characters are compared as whole words anywhere in the file**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 redaction S7, 01 DETECTION-MAP #9.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/RedactionVerificationPort.java:125-164`.
- A PIN equal to a year fails the document.

### LV-200

**Covered values from vision, manual and review boxes are never checked in the output text**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 redaction S8.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:665-670`.
- Only box darkness proves them.

### LV-201

**Keep-last-four is effectively off for scanned pages and vision finds**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: 01 redaction S11, 01 DETECTION-MAP #8.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:707`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:789-791`.
- By design (task 0062); the owner sees full covers.

### LV-202

**Redaction completion log always prints `redactedPagesExtractableText=false`, also in searchable mode**

- Severity: low. Status: OPEN. Area: 01 detection.
- Sources: CODE-004.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:565-570`.
- Derive the telemetry from the real output.

### LV-203

**Scan Bridge defaults to SIMULATOR with demo ids, and the server accepts simulated scans in every profile**

- Severity: low. Status: TO BUILD (owner Q8 19:21: bridge real by default; only the local profile accepts simulated scans; product build ships no simulator). Area: 02 intake.
- Sources: 02 O4, IR-26, X-2 (part).
- Evidence: `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/config/ScanBridgeProperties.java:12-16`, `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/config/ScanBridgeProperties.java:45`, `backend/securedoc-scan-bridge/src/main/java/com/securedoc/platform/scanbridge/api/ScanBridgeController.java:150-163`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:214-217`.
- Also mark every scan real or simulated and tag simulated cases in the local build. The mark is sent by the bridge itself, so the server can refuse only scans that admit being simulated; record that.

### LV-204

**Undelivered-case mails repeat daily and every 12 h per entity and send "Recovered" messages**

- Severity: low. Status: FIXED (0141). Area: 11 / 07.
- Sources: 07 #5, 11 #15, IR-29.
- Evidence (before 0141): the events `UNDELIVERED_A_DAY` (once a day) and `UNDELIVERED_DELETION_SOON` (every 12 h), per-entity counts on the OPERATIONAL list, which sends one Recovered message when a condition ends (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/LexaVaultEvents.java:74-77`); mail only for entities with mail connected (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/OperationalNotices.java:123`).
- "Stuck case" becomes an event in the shared notifications design; the customer can change its frequency but not turn it off.
- **Fixed in 0141:** two new events (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/LexaVaultEvents.java:55-65`, registered `:132-136`): `stuck.problem` "Cases stuck on a problem" (critical, told at once, repeated at most once a day, count of cases), one per problem: an export to one destination failing with one code (NEEDS_IT jobs, identifier `export:<destination>:<code>`) or one kind of processing failure (FAILED cases with an open incident, identifier `processing:<stage>:<reason>`); and `stuck.cases` "Stuck cases" (critical, so it can't be switched off; first after 1 h, then every 24 h; cases, problems, oldest). Built in `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/StoredNotices.java:96-149`. Both end without a Recovered message (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/OperationalNotices.java:183-187`). The old events `export.cases-need-it`, `retention.undelivered-a-day`, `retention.undelivered-deletion-soon` are removed (listed in `RETIRED`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/LexaVaultEvents.java:66-68`; a stored condition of one is ended without a message). "Waiting for you" jobs are not counted as stuck (recommended answer, sent to the design chat). Test: `NotificationsAppPostgresTest.stuckCasesAreToldPerProblemWithOneSummaryAndNoRecovered`.
- **Task 0154 (owner 30 Nov 2026):** the per-problem mail `stuck.problem` is retired (an outage mails at once; a stored condition ends silently). `stuck.cases` is sent once a day at a set hour in the entity's zone (default 08:00), counting cases, problems and scans waiting for IT (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/StuckSummaryTime.java:24-30`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/StoredNotices.java:127-154`). Tests: `StuckSummaryTimeTest`, `NotificationsAppPostgresTest.stuckCasesGetOneDailySummaryAtTheSetHourNoPerProblemMailAndNoRecovered`.

### LV-205

**The compliance report still hides rejected cases (`SHOW_REJECTED_ROWS = false`)**

- Severity: low. Status: TO BUILD (owner Q13 19:26: rejected cases shown with the reason). Area: 11 operations.
- Sources: IR-29, 11 cleanup (SHOW_REJECTED_ROWS).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:78`.
- Changes the report fingerprint.

### LV-206

**Routing-rule endpoints need the IT permission `TENANT_INTEGRATION_MANAGE` and the screen sits under Admin > Integrations**

- Severity: low. Status: TO BUILD (owner Q14 19:26: Business Admin owns routing rules, choosing only active IT-made connections). Area: 06 export.
- Sources: IR-29, 06 cleanup (routing rules ownership).
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/routing/RoutingRuleController.java:25-27`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/security/ProductAuthorizationPolicy.java:45-54`, `frontend/securedoc-ui/src/studio/admin/IntegrationsArea.tsx:486`.
- Give rules a Business Admin permission, list only active connections in the picker, and flag rules that use a switched-off destination.

### LV-207

**With two or more destinations, pausing one writes only an audit row, no notification**

- Severity: low. Status: TO BUILD (owner Q11 19:22: IT is notified when a destination pauses). Area: 06 export.
- Sources: 06 S10 (b), IR-29.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:915-925`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:1018-1028`.
- New behaviour.

### LV-208

**Redacted copy is capped at 72 h and the original at 168 h; the screen has no 168 h cap for redacted copies**

- Severity: low. Status: FIXED (0141). Area: 07 / 13b.
- Sources: IR-25, 13b S7, 13b cleanup (e2e fixture 720 h).
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/TenantLifecyclePolicy.java:20-28`, `frontend/securedoc-ui/src/studio/admin/PolicyArea.tsx:310`, `frontend/securedoc-ui/src/studio/admin/PolicyArea.tsx:331`.
- Same maximum for both, default 24 h.
- **Fixed in 0141:** `MAX_REDACTED_CACHE_HOURS = MAX_KEEP_HOURS` (168 h, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/TenantLifecyclePolicy.java:26-27`); per-destination periods follow (`ExportRetentionService.MAX_HOURS`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/lifecycle/service/ExportRetentionService.java:52`); DB check on `tenant_lifecycle_policies.redacted_cache_hours` 1-168 (`backend/securedoc-infrastructure/src/main/resources/db/changelog/100-undelivered-kept-until-it-acts.xml:15-29`). The screens read the maximum from the API (no separate client cap). Tests: `KeepAtMostSevenDaysTest.aSettingAboveSevenDaysIsRefusedForBothCopies`, `ExportRetentionTest` (169 h refused), `e2e-oidc/adminBusiness.spec.ts`. The per-destination table check is 1-168 h too (`backend/securedoc-infrastructure/src/main/resources/db/changelog/099-destination-keep-at-most-7-days.xml:12-26`; `UndeliveredKeptMigrationPostgresTest`).

### LV-209

**"Northwind" fake company names and the `demo-okta` provider id are tracked in the repo**

- Severity: low. Status: TO BUILD (owner Q4 20:52: Northwind and demo-okta only in local testing, removed from the repo). Area: 09 / 15 / 13b.
- Sources: 15 #10, 09 cleanup (demo-okta), 14 #4 (part: demo sign-in in the package), DOC-003, IR-19.
- Evidence: `install/demo/signin-demo.json:5`, `frontend/securedoc-ui/src/studio/admin/platformRules.ts:222`.
- The earlier contradiction between the two Q4 answers (IR-19, DOC-003) is settled by the 20:52 answer. Also `integration-reference` demo assets.

### LV-210

**17 change sets in 9 changelog files carry `author="openai"`**

- Severity: low. Status: TO BUILD (owner Q4 19:29-19:34: `author="openai"` becomes `nexzenai`, files edited directly). Area: 12 database.
- Sources: 12 (public repository), 10 #14 (part), IR-23.
- Evidence: `backend/securedoc-infrastructure/src/main/resources/db/changelog/011-dashboard-reporting-indexes.xml:7`, `backend/securedoc-infrastructure/src/main/resources/db/changelog/033-enterprise-identity-admin.xml:5`.
- Liquibase identifies a change set by file, id and author: the local database needs one owner-run command or a rebuild. Count is 17 (the 20 in older text is wrong).

### LV-211

**Hard-coded product name and outside product names: tab title "SecureDoc Platform", PostgreSQL/Tesseract/Ollama/vLLM on screens, Keycloak in CI and dev scripts, a comment naming another company**

- Severity: low. Status: TO BUILD (owner Q4 19:29-19:34: visible name from one setting; outside tools named only where a customer chooses them). Area: 13b / 11 / 10 / 14.
- Sources: 13b S11, 11 #19, 10 #14 (part), 13b cleanup (index.html title, index.css comment).
- Evidence: `frontend/securedoc-ui/index.html:6`, `frontend/securedoc-ui/src/studio/admin/platformRules.ts:102-110`, `frontend/securedoc-ui/src/studio/admin/NotificationsArea.tsx:85`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/notifications/EntityMailServers.java:46-49`.
- Microsoft 365 is a customer choice in settings and may stay named there. Internal package and module names (and the `017-sdv-delivery.xml` file name) stay until the brand is final. The product-name guard checks only the owner's other names.

### LV-212

**A `pages > 0` constraint could roll back a redaction if a document had 0 expected pages**

- Severity: low. Status: UNVERIFIED. Area: 09 platform-setup.
- Sources: 09 #2.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/licensing/PlatformUsageMeter.java:67`.
- Changelog 060 line 24 checks `pages > 0`; whether 0 can reach here is not proven.

### LV-213

**First-entity command starts the whole app; scheduled jobs that do not ask the work gate may run until exit**

- Severity: low. Status: UNVERIFIED. Area: 09 platform-setup.
- Sources: 09 #9.
- Evidence: `backend/securedoc-api/src/main/java/com/securedoc/platform/api/protection/EraseLogWorkGate.java:32-34`.
- Which jobs is not known.

### LV-214

**A second rejection of one case would fail on the primary key (no `on conflict`)**

- Severity: low. Status: UNVERIFIED. Area: 12 database.
- Sources: 12 (second rejection).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/persistence/adapter/JdbcPackageRejectionRepository.java:28-30`.
- Unsure a case can be rejected twice.

### LV-215

**`vault_entries` foreign keys to documents and artifacts without cascade could block a file purge**

- Severity: low. Status: UNVERIFIED. Area: 12 database.
- Sources: 12 (vault table).
- Evidence: `backend/securedoc-infrastructure/src/main/resources/db/changelog/006-vault-access-tables.xml:59-64`.
- No failure today: rows only from the legacy endpoint, artifacts marked DELETED.

### LV-216

**A manual-fallback case shares IN_REVIEW with Review; deciding a stray DETECTED finding could resume it without the fallback attestation**

- Severity: low. Status: UNVERIFIED. Area: 05 review.
- Sources: 05 #11.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/DocumentPackage.java:303`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackService.java:164-168`.
- Depends on whether PROCESSED documents can keep DETECTED findings.

### LV-217

**Policy estimate counts every finding, not only waiting ones**

- Severity: low. Status: UNVERIFIED. Area: 08 casefields-admin.
- Sources: 08 S9.
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/business/JpaPolicyEstimateReadAdapter.java:37-57`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/PolicyEstimateReadPort.java:26-27`.
- May be intended.

### LV-218

**Compliance section 4 counts only CSV audit exports, not JSON**

- Severity: low. Status: UNVERIFIED. Area: 11 operations.
- Sources: 11 #17.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/compliance/ComplianceReportService.java:397-399`, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/AuditController.java:145`.
- By design?

### LV-219

**Diagnostic bundle button needs TENANT_AUTH_MANAGE while the comment says "for the IT Admin"**

- Severity: low. Status: **MOOT** (owner 2026-12-07 01:11, task 0271: the bundle is for our support only). Area: 13b frontend-admin.
- Sources: 13b S14.
- Evidence: `frontend/securedoc-ui/src/studio/support/SupportStatus.tsx:63`.
- Holds if IT Admin is the only role with it.
- **0271:** the button and the endpoint now both need PLATFORM_OPERATIONS (`frontend/securedoc-ui/src/studio/support/SupportStatus.tsx:64-66`), and the comment says so.

### LV-220

**`tools/vision-benchmark` probably no longer builds (Spring Boot 3 / Jackson 2 BOMs) and is not built in CI**

- Severity: low. Status: UNVERIFIED. Area: 14 / 15.
- Sources: 14 #9, 15 #4.
- Evidence: `tools/vision-benchmark/pom.xml:27-44`.
- Not compiled (read-only).

### LV-221

**The OAuth token address of a destination is never passed to the outbound address rule**

- Severity: low. Status: UNVERIFIED. Area: 06 export.
- Sources: 06 S3 (part).
- Evidence: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/delivery/DestinationProfiles.java:208`.
- The platform `Outbound` guard may cover it; the library is not in the repo.

### LV-222

**Confirmed case move is untested and its erasure may not roll back with the transaction**

- Severity: low. Status: MOOT after LV-081 (live until built). Area: 08 casefields-admin.
- Sources: 08 S5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckDecisions.java:297-330`.
- Cases are never joined, so the move goes.
- Review 2 (29 Nov): the current code still does this until the Q3 removal (LV-081) is built. Keep it tracked, and test it in that task.

### LV-223

**Case-field record written before a drop or push is accepted (join path)**

- Severity: low. Status: MOOT (owner Q3 19:17 (every scan/upload is its own case; no joining, holding or versions)). Area: 02 intake.
- Sources: 02 S5.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/watched/WatchedFolderIntakeService.java:406`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/external/ExternalIntakeService.java:825-826`.
- The join path goes; re-check where independent cases resolve the record.

### LV-224

**Version recognition on a source id skips every other rule, so a rescan never becomes a possible version**

- Severity: low. Status: MOOT (owner Q3 19:17 (every scan/upload is its own case; no joining, holding or versions)). Area: 02 intake.
- Sources: 02 S6.
- Evidence: `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/version/DocumentVersionRecognition.java:111-115`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/batch/HeldBatchJoiner.java:120`.
- No versions.

### LV-225

**Reject can throw a server error when the batch's export cycles are used up**

- Severity: low. Status: MOOT (owner Q3 19:17 (every scan/upload is its own case; no joining, holding or versions)). Area: 04 cases.
- Sources: 04 S7.
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/RejectCaseService.java:66`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/lifecycle/PackageLifecycle.java:65-70`.
- Export cycles per batch go with the batch removal.

### LV-226

**Upload result says "Case opened" even when it may join an open case**

- Severity: low. Status: MOOT (owner Q3 19:17 (every scan/upload is its own case; no joining, holding or versions)). Area: 13a frontend-cases.
- Sources: 13a S10.
- Evidence: `frontend/securedoc-ui/src/studio/Intake.tsx:257`.
- Every upload is its own case, so the words are right.

### LV-227

**`stopUndeliveredAtKeepLimit` can turn a REJECTED case into FAILED** (the stop was removed in 0141)

- Severity: low. Status: MOOT (owner Q2 19:18 (undelivered cases never deleted automatically; task 0115 deletion removed)). Area: 07 retention.
- Sources: 07 #12.
- Evidence: `PackageLifecycleService.stopUndeliveredAtKeepLimit` (removed in 0141).
- Stop removed in 0141.

### LV-228

**"Day 1" of the undelivered mail is derived from the hold, not stored**

- Severity: low. Status: MOOT (owner Q12 19:25: grouped alerts replace these mails). Area: 07 retention.
- Sources: 07 #6.
- Evidence: `A_DAY_SQL` in `JdbcUndeliveredExports` (removed in 0141).

### LV-229

**Migration 097 set stopped holds to now + 7 days, not first failure + 7 days**

- Severity: low. Status: MOOT (owner Q2 19:18 (undelivered cases never deleted automatically; task 0115 deletion removed)). Area: 12 database.
- Sources: 12 (097 hold times).
- Evidence: `backend/securedoc-infrastructure/src/main/resources/db/changelog/097-keep-at-most-7-days.xml:47-55`.
- No automatic deletion any more; migration 100-02 cleared those holds in task 0141 (`backend/securedoc-infrastructure/src/main/resources/db/changelog/100-undelivered-kept-until-it-acts.xml:30-51`).

### LV-230

**Refused documents go to "Waiting for you", not Review; unknown failures go to NEEDS_IT, not Stopped**

- Severity: low. Status: MOOT (owner Q11 19:22: refused documents stay in Waiting for you; unknown failures stay in the IT queue). Area: 03 / 06.
- Sources: 03 owner-rule check, 06 S10 (a), 06 S10 (c).
- Evidence: `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:848`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/pipeline/ExportJobService.java:853`.
- Confirmed as built.

### LV-231

**Tablet test "Waiting for you (Supervisor)" fails at random under load**

- Severity: low. Status: OPEN (flaky test; owner 2026-11-30: register it so it is not forgotten). Area: 13a / 14.
- Sources: 0132 report (proof).
- Evidence: `frontend/securedoc-ui/e2e-tablet/tablet.spec.ts:650`.
- Seen once (2026-11-30, iPad 820×1180, full `test:standalone` on a busy machine): after a tap on the sidebar link "Waiting for you", the page was still "waiting for navigation to finish" when the 15 s wait for the heading ran out. The same test passed 40 of 40 alone (`--repeat-each=8`, 5 iPad setups) and in a full `test:tablet` re-run (110 passed). Not caused by 0132: its leave guard returns at once when nothing is unsaved. Not fixed yet.
- Seen again 2026-11-30 (task 0139 proof, full `test:standalone`): "Safari: on New case, choose files…" (`tablet.spec.ts:327`, iPad 768×1024), the same "waiting for navigation to finish" after a tap on a sidebar link. Alone it passed 25 of 25 (`--repeat-each=5`). The cause looks the same: a tap on a sidebar link while the machine is busy.

### LV-232

**9xx (ITIN) numbers were not SSNs: skipped or sent to a person on the rules path, DAMAGED on the vision path**

- Severity: high. Status: MOOT (0188, owner 3 Dec 15:25; FIXED in 0138, reversed in 0188). Area: 01 detection.
- Sources: 01 rules S5 (never-issued and ITIN-shaped lines), queue A proposal (30 Nov), owner answer 3 (30 Nov): an ITIN is treated as an SSN; labelled 9xx is redacted automatically, unlabelled 9xx is recognised by its shape.
- Evidence (before 0138): `LocalRuleBasedDetectionAdapter.isIssuable` counted area 9xx as never issued (labelled 0.75, unlabelled nothing) and an `itinShaped` skip dropped unlabelled ITIN-group values; an "ITIN:" label was an owner label, so a 9xx value under it went to a person; `ValueShapes.validSsn` made 9xx DAMAGED, so the OCR label binding skipped it and the final check did not count it; "Individual Taxpayer Identification Number" counted as another tax ID's label on the AI path.
- **0188 (owner 3 Dec 15:25, replaces owner answer 3 of 30 Nov):** an ITIN has its own switch and is never an SSN. A 9xx value is an ITIN on every path (rules, AI, vision, the detection service's merge, the final check's wide net), whatever its label; with ITIN off it stays visible. The 0138 change below is reversed (v6d-28: an ITIN with ITIN off was covered as an SSN, an over-redaction).
- **0138:** 9xx follows the normal SSN rules on the rules, AI and vision paths and in the final check (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:948`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:587`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/ValueShapes.java:81`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:50`). Kind name: the ITIN kind stays where it was found (ITIN on, ITIN label, ITIN groups); every other 9xx value is an SSN finding; "ITIN beats SSN" keeps the higher confidence (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:1299`). Never-issued values unchanged (000, 666, group 00, serial 0000, 123-45-6789, 078-05-1120). Tests: `Task0138ItinAsSsnRulesTest`, `ScannedPages0131Test.a9xxValueIsAnSsnOnTheVisionPath`, `SensitiveCandidatePlausibilityPolicyTest.a9xxValueTheAiReportsAsAnSsnIsAcceptedLikeAnyOther`, `OptInPatternKindsDetectionTest.a9xxValueIsCoveredLikeAnSsnWithItinOnOrOff`. Benchmark: real-v3 run by queue B after it is in `next`.

### LV-233

**No short accuracy check on the customer's own test documents before an installation goes live with its chosen AI**

- Severity: medium. Status: TO BUILD (owner decision with task 0139; not part of 0139, a follow-up). Area: 09 platform-setup / 01 detection.
- Sources: owner decision for 0139 (the LV-083 plan: "a short accuracy check on test documents before going live").
- Evidence: the start only checks, with the pin option on, that the AI server is local and lists the named model (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/AiPinStartCheck.java:38-60`); nothing runs test documents through the chosen model. The nearest tool is the owner's scorecard round, run by hand (`test-tools/owner-run/owner-run.mjs:10`).
- Since 0139 the customer picks the model, so the product cannot promise accuracy for it. Build a short run on a fixed set of test documents (known values, known pages) that an installation must pass before real documents are processed, with the result kept for the customer.

### LV-234

**IT changes the AI link and model names only in an install file and a restart; there is no screen for it in the app**

- Severity: low. Status: IDEA. Area: 09 platform-setup / 13b frontend-admin.
- Sources: task 0139 (owner Q15, Q18: one AI link and two model names, set at install, changed by IT).
- Evidence: the settings are read from `lexavault-ai.properties` beside the app, or the file named by `SECUREDOC_AI_SETTINGS` (`backend/securedoc-api/src/main/resources/application.yml:13-16`), into `securedoc.ai.*` (`backend/securedoc-api/src/main/resources/application.yml:145-163`), once at start.
- Works as designed for now: IT edits the install file and restarts. Design note: an in-app screen (IT Admin) to change the link and the model names, with a connection test and the accuracy check of LV-233, is a follow-up.

### LV-235

**Second check with vision on but no vision model set up stops the document instead of sending the page to a person**

- Severity: medium. Status: FIXED (0139; found in the 0139 map update). Area: 01 detection (redaction).
- Sources: 01 redaction S13.
- Evidence: with no link or no vision model the vision adapter answers every page with not-read LV-AI-006, reason `AI_NOT_CONFIGURED` (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:114`); the second check turns only LV-AI-005 into a page for a person and throws on every other code (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:345-353`), mapped to AI_REJECTED (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:489-494`). Its text path already treats AI_NOT_CONFIGURED as a page for a person (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:252-256`).
- Owner rule for 0139: no AI set up sends the pages to a person. Applies when an entity has the second check and vision on and the installation names no vision model. Before review the failure is swallowed (`DRS:230-235` in map 01 redaction); after review it stops the document.
- **Fixed in 0139:** the second check also turns a vision answer with reason `AI_NOT_CONFIGURED` into a page for a person (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:349`); a server that is not local while the pin option is on still stops the document (a set-up error). Test: `SecondCheckRedactionTest.noAiSetUpSendsThePageToAPerson` (`backend/securedoc-api/src/test/java/com/securedoc/platform/application/redaction/SecondCheckRedactionTest.java:273`).

### LV-236

**A licence's expiry date ("EXP 03/17/2031") was taken for a date of birth (34%) (D13)**

- Severity: medium. Status: FIXED (0147). Area: 01 detection.
- Sources: owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D13), task 0147; `610019058872-id-copy.pdf` p.1, case sent to Review.
- Cause: the rule reader, on the card's row as OCR read it ("DOB 03/17/1980 EXP 03/17/2031"). The "damaged date after a birth label" branch (task 0103) took the real but future expiry date as a damaged birth date, because a birth label stood within 25 characters before it on its line (0.60, lowered to 0.34 by the OCR word confidence). The old labelled DOB rule knew "expiration date" but not "EXP" as another date's label. On the vision path `ValueShapes.dateOfBirth` made an OCR-damaged date with a future year DAMAGED (the year check skipped it, then the 6-8 digit rule applied). The AI path already rejected a future date, but did not know "EXP"/"Expires"/"Issued" as other dates' labels.
- Evidence (the fix): rules: the labelled DOB rule skips a future date or one an expiry or issue word owns (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:399-403`, `futureDate` `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:692-704`, `otherDateLabelOwns` `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:744-750`); the damaged branch skips a real date, a future year or an expiry/issue-owned value (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:682`, `realOrFutureDate` `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java@1f51b926:706-714`); "iss" added to the non-birth words (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/LocalRuleBasedDetectionAdapter.java:474`). AI: `NON_BIRTH_DATE_CONTEXT` has exp, expires, expiry, expired, expiration, iss, issued, valid until/thru/through/to (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveCandidatePlausibilityPolicy.java:30-34`). Vision: a DOB box holding a future date or with an expiry/issue word just left of it is dropped (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:237-241`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/OcrLabelBinding.java:294-299`); a future year is NONE, never DAMAGED, with OCR's O/l/I read as digits (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/ValueShapes.java:92-101`). Owner rule: such a date is never a date of birth, on any path, not even for a person.
- Tests: `Task0147FalseAlarmsRulesTest.anExpiryDateIsNeverADateOfBirth` (`backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/detection/Task0147FalseAlarmsRulesTest.java:27`, real OCR of the v4 page in four Tesseract modes), `.theRealDateOfBirthBesideAnExpiryDateIsStillFound` (`backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/detection/Task0147FalseAlarmsRulesTest.java:42`, control), `ScannedPages0131Test.anExpiryDateIsNeverADateOfBirthOnTheVisionPath` (`backend/securedoc-application/src/test/java/com/securedoc/platform/application/detection/service/ScannedPages0131Test.java:123`), `Task0147FalseAlarmsDetectionTest.theAisAlarmsOnAnIdCopyAreDroppedAndItsRealDateOfBirthStays` (`backend/securedoc-api/src/test/java/com/securedoc/platform/api/policy/Task0147FalseAlarmsDetectionTest.java:133`).

### LV-237

**The case's member number, split by OCR ("148936221 30"), was taken for a bank account (61%) (D14)**

- Severity: medium. Status: FIXED (0147). Area: 01 detection.
- Sources: owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D14), task 0147; `610098955906-id-copy.pdf` p.1, "Member Number 14893622130". Same problem as LV-064 (task 0130), which matched exact spans only: see the 0147 note there.
- Cause: the rule reader's unlabelled account number by shape (task 0103, 0.70) on OCR text; the detection service's case-value check (task 0130) dropped a finding only when its exact span equalled a case value, and OCR had split the value. The vision path and the final check did not use the case's values at all.
- Evidence (the fix): `CaseValuePlaces` finds the case's own values in the page text loosely: letters and digits only, spaces, line breaks and - . / between pieces ignored, one OCR look-alike (O/D/Q for 0, I/L/| for 1, S 5, B 8, Z 2, G 6) or one other character off from 6 characters, never inside a longer number (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/CaseValuePlaces.java:21-26`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/LooseValues.java:48-96`, `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/LooseValues.java:77-96`). Used for the ID-like kinds (account, routing, licence, passport, SSN) on every path: rules and AI (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:681-713`), vision (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:121-148`), final check text search (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java:317-321`, values wired `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/AssistantConfig.java:285-298`) and its vision reading (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:383-384`). A Sensitive field's value is still never opened. And since LV-239 an ID copy (no bank words) gets no account at all.
- Tests: `CaseValuePlacesTest.theMemberNumberSplitAndOneDigitOffIsStillTheCasesOwn` (`backend/securedoc-application/src/test/java/com/securedoc/platform/application/detection/service/CaseValuePlacesTest.java:32`), `.otherNumbersAreNot` (`backend/securedoc-application/src/test/java/com/securedoc/platform/application/detection/service/CaseValuePlacesTest.java:41`), `Task0147FalseAlarmsDetectionTest.aCasesOwnValueIsNeverAnAccountEvenOnABankPage` (`backend/securedoc-api/src/test/java/com/securedoc/platform/api/policy/Task0147FalseAlarmsDetectionTest.java:149`), `ScannedPages0131Test.bankContextAndTheCasesOwnValuesOnTheVisionPath` (`backend/securedoc-application/src/test/java/com/securedoc/platform/application/detection/service/ScannedPages0131Test.java:139`), `Task0147FalseAlarmsRulesTest.noBankContextNoBankNumbers` (`backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/detection/Task0147FalseAlarmsRulesTest.java:50`).

### LV-238

**The case's contract number in an ID copy's title was taken for a bank account (70%) (D15)**

- Severity: medium. Status: FIXED (0147). Area: 01 detection.
- Sources: owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D15), task 0147; same page, "attached to Contract No. 610098955906". Same problem as LV-064 and LV-237.
- Cause: the rule reader's unlabelled account by shape (0.70, task 0103). The contract number is a case field, but on the OCR page it was read "61 0098955906" (three of four Tesseract modes in the test files), so 0130's exact-span match failed, and with the value split the business label "Contract No." no longer stood right before the digits the reader took.
- Evidence (the fix): as LV-237 (`backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/LooseValues.java:48-96`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:681-713`), plus no bank words on the page (LV-239).
- Tests: `CaseValuePlacesTest.theContractNumberSplitByOcrIsStillTheCasesOwn` (`backend/securedoc-application/src/test/java/com/securedoc/platform/application/detection/service/CaseValuePlacesTest.java:24`), `Task0147FalseAlarmsRulesTest.noBankContextNoBankNumbers` (`backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/detection/Task0147FalseAlarmsRulesTest.java:50`), `Task0147FalseAlarmsDetectionTest.aCasesOwnValueIsNeverAnAccountEvenOnABankPage` (`backend/securedoc-api/src/test/java/com/securedoc/platform/api/policy/Task0147FalseAlarmsDetectionTest.java:149`).

### LV-239

**Bank account and routing numbers were found on pages with no bank context (ID copies) (D16)**

- Severity: medium. Status: FIXED (0147). Area: 01 detection.
- Sources: owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D16), task 0147; round 5 also had bank items on ID copies (D10). Related: LV-061 (Review volume from unlabelled numbers; see the 0147 note there).
- Cause: task 0103 made any unlabelled 8-17 digit number an account (0.70) and any unlabelled ABA-valid 9-digit number a routing number, whatever the page; the AI path checked an account's shape only; vision bank items had no value check.
- Evidence (the fix): `BankContext.present` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/BankContext.java:15-37`): account(s), acct, a/c, routing, ABA, RTN, transit, checking, savings, bank(ing), credit union, deposit, direct debit, ACH, IBAN, SWIFT, cuenta, ruta, banco, "pay to the order", cheque, "check no/number/#", MICR symbols. No bank words on the page: no account or routing number, on every path: rules (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:163-165`, `:176-177`; a check line found on the page counts as bank context), AI (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:681-713`), vision (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:121-148`; check-line items kept; page words unknown: nothing dropped), final check (the same rule reader; its vision reading `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:382`, also used by the second check). Owner rule: **this replaces task 0103's unlabelled account and routing numbers on pages with no bank words** (DETECTION-MAP step 5, map 01 rules "Bank context"). `OptInPatternDetectorTest$CheckLine.aNumberLineThatIsNotACheckLine` was changed to say so.
- Open point (map 01 DETECTION-MAP suspect 14, to confirm with a test): only unknown text (null) counts as bank context; a vision page or a finished page whose OCR text is empty counts as "no bank words", so a bank item boxed there is dropped.
- Tests: `Task0147FalseAlarmsRulesTest.noBankContextNoBankNumbers` (`backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/detection/Task0147FalseAlarmsRulesTest.java:50`), `.aLabelledAccountOnABankPageIsStillFound` (`backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/detection/Task0147FalseAlarmsRulesTest.java:92`, control), `ScannedPages0131Test.bankContextAndTheCasesOwnValuesOnTheVisionPath` (`backend/securedoc-application/src/test/java/com/securedoc/platform/application/detection/service/ScannedPages0131Test.java:139`), `Task0147FalseAlarmsDetectionTest.theAisAlarmsOnAnIdCopyAreDroppedAndItsRealDateOfBirthStays` (`backend/securedoc-api/src/test/java/com/securedoc/platform/api/policy/Task0147FalseAlarmsDetectionTest.java:133`).
- **0147, also:** a page with fewer than 40 letters and digits (a picture page OCR read little of, a photo of a check) is too little to rule a bank number out, so nothing is dropped there (fail closed) (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/BankContext.java:26-37`). The old short labels "Bnk", "Rte", "R/T", "Chk", "Sav" count as bank words. A number with no label on a page with no bank words is no longer found, by this rule: `LabelFreeDetectionHardSetTest` lists BANK_ROUTING_NUMBER/NO_LABEL and BANK_ACCOUNT_NUMBER/NO_LABEL as decided limits.

### LV-240

**The phone on the autopay form was partly boxed as a bank account ("Account Owner" above it counted as an account label) (D18)**

- Severity: medium. Status: FIXED (0147). Area: 01 detection.
- Sources: owner v4 test 30 Nov 2026 (DEFECTS-2026-11-30 D18), task 0147; every v4 autopay-enrollment PDF (e.g. 610015328228): "(876)" visible, "555-0123" boxed.
- Cause: the rule reader's account label matched "Account" in "Account Owner" on the line above, so "(876) 555-0123" was an account in a header row (0.85); the account rule's phone test knew only the 555-555-5555 shape, not a bracketed area code or "555-0123".
- Evidence (the fix): `ACCOUNT_LABEL` no longer matches "Account Owner/Holder/Name/Type/Information/Info" or "Name on Account" (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:54-59`). `BankContext.phoneLike` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/BankContext.java:39-58`): a phone label (phone, telephone, tel, fax, mobile, cell) or a bracketed area code right before the value on its line, or a phone shape with separators; such a value is never an account or routing number, in the rule reader (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OptInPatternDetector.java:178-181`) and for the AI's findings (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:681-713`). Phones stay unredacted (V2).
- Tests: `Task0147FalseAlarmsRulesTest.thePhoneOnTheAutopayFormIsNoBankNumberAndTheBankPairStillIs` (`backend/securedoc-infrastructure/src/test/java/com/securedoc/platform/infrastructure/detection/Task0147FalseAlarmsRulesTest.java:78`, real text of the v4 form; the labelled routing and account pair is still found), `Task0147FalseAlarmsDetectionTest.thePhoneIsNoBankNumberAndTheBankPairStillIs` (`backend/securedoc-api/src/test/java/com/securedoc/platform/api/policy/Task0147FalseAlarmsDetectionTest.java:162`).

### LV-241

**Review opened for one case showed other cases' waiting case field checks (D17)**

- Severity: low. Status: FIXED (0148). Area: 13a frontend-cases / 05 review.
- Sources: owner test 30 Nov 2026 (DEFECTS-2026-11-30 D17), task 0148: Review of case 610019058872 showed "Case field checks waiting" for 610050223890. A place task 0132 (D1) did not cover.
- Cause: Review loads every held check of the entity and listed all of them whenever a finding was selected, also with `?case=`; in that mode the heading also counted them and the check panel listed them as "Also waiting".
- Evidence (the fix): `heldChecksInView` and `heldCheckNotice` (`frontend/securedoc-ui/src/studio/reviewRules.ts:158-166`), used at `frontend/securedoc-ui/src/studio/Review.tsx:245-246,293-300`. Opened for one case: only its own check ("This case also has a case field check, after its findings.") or nothing; the whole queue keeps the list.
- Tests: `frontend/securedoc-ui/e2e-a11y/screens0148.spec.ts` (fails on the old code: another case's check named), `frontend/securedoc-ui/src/studio/reviewRules.test.ts`.

### LV-242

**The AI connector sent no thinking switch: a thinking model thought on every request and its answers came back empty or cut short (0139 regression)**

- Severity: high. Status: FIXED (0149). Area: 01 detection.
- Sources: round-6 benchmark (B, 30 Nov 2026): real-v3 on `next` `80079c53` gave 31 `AI_INVALID_RESPONSE` and 25 failed AI attempts (about 95 s each) in 11 minutes, with pages to a person and no case finished, also with the AI server's context at 8192. Task 0149.
- Cause: the old Ollama adapter sent `think: false` (default) on every request; task 0139's OpenAI-compatible connector sent no thinking switch, and `max_tokens` only when set (default 0).
- Evidence (the fix): `securedoc.ai.reasoning-effort` (`backend/securedoc-api/src/main/resources/application.yml:183`, empty; `application-local.yml:54`, `none`) is sent as the standard `reasoning_effort` on every request when set: text (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/OpenAiCompatibleSensitiveContentAnalysisAdapter.java:373-375`, also through the pool), vision (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:277`), warm-up. `none` turns thinking off on Ollama's endpoint (docs; a real request: no thinking, 6 tokens vs 387). An answer cut short logs `AI_ANSWER_CUT_SHORT` naming the two settings. Local start scripts and owner-run set `none`; README "AI settings" says so.
- Tests: `OpenAiCompatibleAnalysisAdapterTest` (sent or not; a thinking stub server gives the line, never page text), `VisionModelAdapterTest` (the same for vision).
- Round 8 (not this item): the install check (LV-233) should also catch an AI server that thinks or has a small context.

### LV-243

**PDFBox 3.0.2 read a page with several content streams only up to 16384 bytes ("read() returns -1" in REDACT): the final check could miss a value split over two streams after that point; plus an "overwriting the existing file" warning for every redacted document**

- Severity: medium. Status: FIXED (0155); fixed at the source in 0157 (PDFBox 3.0.8). Area: 01 detection / 16 cross-cutting.
- Sources: v6 owner run 30 Nov 2026 22:46-22:53: `org.apache.pdfbox.io.RandomAccessInputStream` ERROR "read() returns -1, assumed position: 16384, actual position: 16384" 40 times (about 3 per document) and `org.apache.pdfbox.pdmodel.PDDocument` WARN "You are overwriting the existing file lexavault-redaction-output-…" 92 times (one per REDACT job). Task 0155; reproduced on the 104 v6 files.
- Cause (read errors): a fault in PDFBox 3.0.2, not in the source files and not our streams read past their end. `PDPage.getContents()` joins a page's content streams; on a page **loaded from a file** or **newly built** it stops at 16384 bytes and logs the line, and the rest is missing (20000 bytes in, 16384 out). A page copied into another document, a single stream, and PDFBox's own parser, rendering and text extraction read in full. PDFBox 3.0.8 joins correctly (checked with the jar in the local Maven cache; upgrading is a dependency change, asked in QUEUE-C 1 Dec). Our redacted pages have several streams (picture, text layer, test mark), so the text layer pushes them over 16 KB.
- Effect, measured on the old code: `PdfWholeFileCheck` reads every stream on its own as well, so it missed only a value whose text is split over two streams after the first 16 KB (said CLEAN). The test mark (`closeOpenStates`) and the cleaner (`rewritePage`) read redacted pages short but reached the same answer on today's pages (no marked content; q/Q balanced before the cut). `mustBeDrawn` reads source pages, but PDFBox's parser accepts anything, so its answer never changed. `keepUsed` reads copied pages, which were never cut. No leak and no lost content found in the v6 outputs.
- Cause (warning): the output file is made first by `Files.createTempFile` (unique name, owner-only, task 0144), and `save(File)` warns when its file already exists. Nothing read it while it was written.
- Evidence (the fix): `PageContent` reads each content stream on its own and joins them (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PageContent.java:25-38`); `getContents()` is no longer used in main code, and its 5 callers use `PageContent.tokens`: `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfWholeFileCheck.java:64`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/NonProductionMark.java:131`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfOutputCleaner.java:135,235`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxBurnFlatRedactionAdapter.java:175`. Outputs are saved into the pre-created file through a stream (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/pdf/PdfBoxTempFileSupport.java:54-59`): redaction (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxBurnFlatRedactionAdapter.java:150`), decryption (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/intake/PdfBoxDecryptionAdapter.java:44`), split PDFs (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/routing/PdfBoxDerivedPdfBuilderAdapter.java:40`). The Scanner Bridge deletes its part file before saving and never warned.
- Tests: `PageContentAcrossStreamsTest` (`backend/securedoc-api/src/test/java/com/securedoc/platform/infrastructure/redaction/PageContentAcrossStreamsTest.java`; 5 of its 7 tests fail on the old code through the logged short read (the 2 that test the helper alone pass there), and `finalCheckSeesAValueSplitOverTwoStreamsAfterTheFirst16Kb` also by its answer: CLEAN on the old code), `ParallelRedactionV6Test` (12 redactions of 6 v6 files, typed and scanned, at once with text layer and mark: page count, every page renders, every box black, no warning and no short read; fails on the old code), `PdfBoxTempFileSupportSaveTest`, `PdfBoxDecryptionAdapterTest.theDecryptedCopyIsSavedWithoutPdfboxOverwriteWarning`, `PdfBoxDerivedPdfBuilderAdapterTest.savesWithoutPdfboxOverwriteWarning`.
- Fixed at the source in 0157: PDFBox 3.0.8 (`pdfbox.version`, `backend/pom.xml:44-46`) joins a page's content streams in full. `PageContent` stays as a guard; `PageContentAcrossStreamsTest.pdfboxItselfJoinsEveryStreamPast16Kb` fails if PDFBox goes back below the fix.

### LV-244

**The vision request put the prompt before the page image: the vision model returned items on pages with none, and the final check held pages for numbers that are not there (0139 regression, the round-6 Review rise)**

- Severity: high. Status: FIXED (0153). Area: 01 detection.
- Sources: round-6 benchmark (B, 30 Nov and 1 Dec 2026): real-v3 0 leaks but 6 of 24 cases to Review (round 5: 2), every new hold on the vision path; task 0153.
- Cause, measured with `test-tools/vision-probe` (report 0153): before 0139 the server's own chat format carried the page image on the message, ahead of its words; 0139's OpenAI-compatible request sent `content` = [text, image]. With the text first, the same model, image bytes and settings returned 1 to 14 items on scanned pages with nothing sensitive (names and signing dates as dates of birth and ID numbers; a card and an ID on a page with no number, which the final check held); with the image first it answers as before 0139. `response_format`, the image size and the sampling settings don't explain it.
- Evidence (the fix): the image part first, then the text, for both prompts (find and final check): `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:281-284`. Standard OpenAI format; no server-specific field.
- Tests: `VisionModelAdapterTest.theImageComesBeforeTheText`; the round-7 baseline benchmark (report 0153).

### LV-245

**The vision answer limit was a fixed 2048 tokens: a page with many items was cut short and went to a person (LV-AI-005)**

- Severity: medium. Status: FIXED (0153). Area: 01 detection.
- Sources: v6 run (1 Dec 2026): `AI_ANSWER_CUT_SHORT provider=vision ... maxOutputTokens=2048`, then `VISION_PAGE_NOT_READ code=LV-AI-005`; task 0153.
- Evidence (the fix): `securedoc.ai.vision.max-output-tokens`, default 4096 (`backend/securedoc-api/src/main/resources/application.yml:165`; `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:63`, `withMaxOutputTokens`); a page still cut short is read in two halves with 10 % of the height shared, items joined and boxes put back on the page; a half still cut short leaves the page not read (fail closed): `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:116-122`, `backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:152-246`.
- Tests: `VisionModelAdapterTest.theAnswerLimitIsTheSettingAnd4096WhenNotSet`, `aPageStillCutShortIsReadInTwoHalvesAndTheBoxesArePutBackOnThePage` (a stub server that cuts at the limit), `cutShortEverywhereWithNothingCompleteLeavesThePageNotRead` (was `aHalfStillCutShortLeavesThePageNotRead`; 0190: the other half is still asked).
### LV-246

**An SSN only the AI found, valid, with its own label, stopped the case in FIND: its detector version (53 characters) did not fit `findings.detector_version` (50) (D21)**

- Severity: high. Status: FIXED (0150). Area: 01 detection / 12 database.
- Sources: owner v6 test 30 Nov 2026 22:48-22:51: v6-26 `464718662643` (document 4, credit authorisation), v6-13 `580038649820` (document 2), v6-11 `588085146156` (document 2) stopped in FIND with LV-SYS-003; the owner's retry of v6-26 at 00:07 failed the same way. Task 0150.
- Cause: PostgreSQL `22001 value too long for type character varying(50)` on `insert into findings`, then `25P02` for every later statement. The AI reader's version with its checks and 0130's own-label mark is `1.5.0;validation=SUPPORTS;plausibility=PASS;label=OWN` (53). When the rules find the same value the merge sets `merged-v1`, so it hit exactly the values only the AI found. Nothing leaked; the case stopped.
- Evidence (the fix): `findings.detector_version` VARCHAR(120) (`backend/securedoc-infrastructure/src/main/resources/db/changelog/101-detector-version-120.xml:14-23`; `FindingEntity` length 120). `DetectorSource` refuses a version over 120 (`backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/finding/DetectorSource.java:25-27`); the AI version is built in one place and its analyzer part cut to keep the marks (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:743`); the final and second checks' kind lists and a vision model's version are cut to fit with `~`.
- Tests: `AiOnlySsnSavedPostgresTest` (`backend/securedoc-api/src/test/java/com/securedoc/install/AiOnlySsnSavedPostgresTest.java:125`; an AI-only valid SSN with its own label and no rule finding is saved, covered at 0.80 or more, and FIND goes on; on the old column it fails with the owner's error), `DetectorVersionLengthTest` (every detector's longest version fits; 8), `DetectorSourceVersionLengthTest` (5).
- Proof in the real run: queue B re-runs v6-11, v6-13 and v6-26 in the round-7 benchmark (expected: through or to Review, none stops).

### LV-247

**A write the database refused was logged and shown as "Database not available" (LV-SYS-003), with the real error unlinked, the incident first written in the aborted transaction and classified UNKNOWN**

- Severity: medium. Status: FIXED (0150). Area: 11 operations / 03 pipeline.
- Sources: the same three v6 cases (LV-246); the database was up. Owner: "we need proper logging". Task 0150.
- Cause: `LvErrorCodes.infrastructure` mapped every database failure type to LV-SYS-003. The failure line held only the code and cause; the real error was a WARN on `org.hibernate.orm.jdbc.error` with nothing linking them (the staged workers set no correlation id in the log context). The step's own failure handling wrote the incident inside the aborted transaction (`PROCESSING_INCIDENT_SAVE_FAILED`), then the new-transaction path recorded it with the later 25P02 (LV-SYS-003). `TechnicalFailureClassifier` made it `UNKNOWN`/`UNKNOWN_TECHNICAL_FAILURE`, "Retry allowed: no".
- Evidence (the fix): SQLSTATE class 22 or 23 → new **LV-SYS-017 "Saving the work failed"** (Stopped, IT Admin); class 08 and the rest stay LV-SYS-003 (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/error/LvErrorCodes.java:166-177`, `DatabaseFailure.java`). The failure line carries `type= sqlState= table= correlation=` after the cause, never a message or value (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/technical/service/ProcessingIncidentService.java:78`, `LvPlatformCode`); every staged run puts its correlation id in the log context, so the driver's line has the same id (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:501`). A database failure in a step is recorded once, in a new transaction (`StagedProcessingService.java:689`, `:699`, `:591`). Classified as dependency DATABASE, `DATABASE_WRITE_REFUSED`, stage named, not retried automatically; Support shows "Automatic retry: no" and says IT can retry once the cause is fixed (`frontend/securedoc-ui/src/studio/support/supportRules.ts:380`).
- Tests: `OperationalContinuityPostgresTest.aWriteTheDatabaseRefusesIsOneIncidentInSupportWithItsCodeAndNoFailedIncidentSave` (on the old code: `PROCESSING_INCIDENT_SAVE_FAILED` logged and the job ends LV-SYS-003), `LvErrorCodesTest` (`task0150…`, 4), `ProcessingIncidentServiceTest` (2), `supportRules.test.ts` (task 0150).
- Not in this item: the API's own failure line (`FailureReferences`, from an API answer) still carries the code only; it has no exception to read.

### LV-248

**A stopped case could be continued by hand only when the AI step failed; a FIND, TEXT or REDACT stop (D21's three v6 cases) could only wait for IT**

- Severity: medium. Status: FIXED (0151). Area: 05 review / 13a frontend-cases.
- Sources: owner rule 1 Dec 2026 00:17 ("business urgency must not wait for IT when the fault has nothing to do with the document"), task 0151; the three v6 cases D21 stopped (LV-246).
- Cause: `ManualFallbackService.validateEligibility` refused unless the Support query's failed stage was `AI_ANALYSIS` (only an `AI_*` failure code), and it required known pages, which a document stopped in TEXT never has.
- Evidence (the fix): eligibility judges the file, not the step: a stopped case whose failed documents' originals are kept and open (not missing, damaged, password-protected or without pages) can be continued; a step still running is refused with that reason (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/manual/service/ManualFallbackService.java:170`, `:205`; `OriginalPdfPagesPort`, `PdfBoxOriginalPdfPagesAdapter`). A document whose pages were never read takes them from the original (`backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/document/Document.java:208`). REDACT reads the text again only for findings with a text span, so boxes a person drew need no text (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/redaction/service/DocumentRedactionService.java:649-656`). The case panel says "IT has been told (reference R-…)" (`frontend/securedoc-ui/src/studio/caseRules.ts:174`). LV-REV-008 now reads "This case can't be continued by hand: the document itself can't be opened (missing, damaged, password-protected or no pages)."
- Tests: `ManualFallbackServiceTest` (17), `PdfBoxOriginalPdfPagesAdapterTest` (4), `SearchableRedactionServiceTest.boxesAPersonDrewAreRedactedWithoutReadingTheTextAgain` (fails on the old code), `caseRules.test.ts` (task 0151, 2).

### LV-249

**The log answered "stuck or slow?" only after hand searching: no log file by default, DEBUG by default, a scan line repeated every 10 seconds, no line per finished case or for the pipeline's state**

- Severity: medium. Status: FIXED (0152). Area: 11 operations / 14 build-ci-tools / 03 pipeline.
- Sources: owner 30 Nov 2026 21:33-21:34 (a 600-line console paste, two thirds one scan line repeated 199 times) and 1 Dec 00:12 ("proper logging"; the v6 log of 1,826 lines searched by hand for the stopped cases). Task 0152.
- Cause: the local start wrote no file unless `-EnableRollingFileLog`, ran the app at DEBUG, and the scheduled watched-folder scan logged at INFO whenever a file sat waiting for its trigger; nothing said per case how it ended, or per stage what was waiting.
- Evidence (the fix): a rolling file by default in `.run\logs` (daily, 50 MB, 7 days, 1 GB) and INFO by default (`Start-LexaVault-Local.ps1:8-12`, `:86-102`; `backend/securedoc-api/src/main/resources/logback-json-rolling.xml:126-128`, new `logback-local-rolling.xml`); installs: `docs/install/INSTALL.md`, "The log file". New lines: `STARTUP_SETTINGS`, `PIPELINE_STATUS` (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/observability/OperationsLogLines.java:57`, `:86`), `CASE_FINISHED` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java:940`), `AI_REQUEST` and `AI_REQUEST_SLOW` (`AiRequestLog`). Quieter scan and scan-bridge wait lines.
- Tests: `OperationsLogLinesTest` (4), `AiRequestLogTest` (5), `CaseFinishedLineTest` (4), `WatchedFolderQuietScanTest` (4), `OperationalContinuityPostgresTest.aCaseLeavingProcessingWritesOneCaseFinishedLine`, `AiOnlySsnSavedPostgresTest` (no value in any DEBUG line of a real detection run).
- Limits: the per-stage times are per server (the job rows keep no start time); a case stopped by lost claims outside a job's run writes no `CASE_FINISHED`.

### LV-250

**The case-field check held cases on reading problems and let a document of another contract through (D19)**

- Severity: high. Status: FIXED (0156). Area: 08 casefields-admin / 12 database / 03 pipeline.
- Sources: owner 30 Nov 2026 13:00-13:14 (D19 and its second example; "Case field check: new design", `queue\DEFECTS-2026-11-30.md`), 16:58 (one identifier, passing on Close), the v6 test of 1 Dec (v6-02 CLEAR, v6-15 HELD, v6-25 and v6-28 HELD). Task 0156.
- Cause: task 0107's check was per case, so:
  - one document with the value was enough, and a document of another contract passed (v6-02);
  - a look-alike anywhere held the case, so a typed note that matches did not outweigh a scan read one digit off (D19, v6-15);
  - a value no document printed held the case (v6-25, v6-28).
- Evidence (the fix): a result per document and field: Matches, Close (OCR only, one character off in the field's own place), Different (the own place shows another value: typed any difference, OCR two or more) or Not printed.
  - The domain rule is in `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/CaseFieldDocumentCheck.java:136-319`, with the own place at `:333-483` and the safeguard for Close at `:188-211`.
  - Typed or OCR comes from the page routes (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckService.java:363-380`).
  - Each document's result is stored in `case_field_check_documents` (migration 102).
  - 0147's loose matcher is shared from the domain (`LooseValues`).
  - `CASE_FINISHED` gives `FIELD_CHECK:DIFFERENT` and `FIELD_CHECK:CLOSE_UNCONFIRMED`.
- Tests:
  - `CaseFieldDocumentCheckTest` (30);
  - `CaseFieldCheckServiceTest` (20: D19, v6-02, not printed, not read; 3 old tests changed for the owner's new rule);
  - `CaseFieldCheckDocumentsPostgresTest` (4);
  - v7 field-check cases (`test-tools/v7-field-check/v7gen.mjs`, owner-run `--set v7`: 14 cases, 8 pass and 6 hold).
- Choices for the design chat (QUEUE-A, 0156 plan check, Q1 and Q2):
  - names, dates and amounts give Matches or Not printed only;
  - the safeguard is for the Primary field, or the only checked one.

### LV-251

**The field-check screen offered a scan's misread as the correction and was hard to read (D20)**

- Severity: medium. Status: FIXED (0156). Area: 13a frontend-cases / 08 casefields-admin / 05 review.
- Sources: owner 30 Nov 2026 13:04-13:07 (D20 and "D20, more"; "Use this value" put the misread 610050223800 into the field). Task 0156.
- Cause: what the old screen did:
  - "Use this value" filled in the first look-alike as printed, spaces and wrong digit included, whatever its source;
  - no document results were shown;
  - the page was a small fixed image;
  - Previous and Next were always shown;
  - the reason was always typed by hand;
  - a contract number changed without a question.
- Evidence (the fix): the view gives each document's result and source, and each value with how many documents agree; a found value is cleaned to the field's format and offered only when it passes the field's rules and a typed document shows it (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckService.java:252-307`). The screen (`frontend/securedoc-ui/src/studio/FieldCheck.tsx`, words `frontend/securedoc-ui/src/studio/fieldCheckRules.ts`):
  - both buttons fill in the reason;
  - "Change contract X to Y?" before the contract number changes;
  - the Review viewer's zoom (`frontend/securedoc-ui/src/studio/pageViewer.tsx`, shared, not copied);
  - the value highlighted (new `GET .../case-field-check/marks`, PDFBox text positions on the redacted copy);
  - "Match 1 of N" only with 2 or more matches.
- Tests: `fieldCheckRules.test.ts` (18), `CaseFieldCheckServiceTest` (offered and not offered values, cleaning), `PdfBoxValueBoxesAdapterTest` (3).

### LV-252

**A labelled AI value lost its label in a merge of the same AI's two readings and went to a person**

- Severity: medium. Status: FIXED (0163). Area: 01 detection.
- Sources: assumption audit 0160 O21; audit decisions 1 Dec, bug 1.
- Cause: `mergeEvidence` gave every merge the version "merged-v1", also when one reader read the value twice, so `;label=OWN` was lost and the AI-alone cap (0.75) applied.
- Evidence (the fix): the same reader's merge keeps its version, the own-label one first (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:1252-1268`).
- Test: `DetectionScoring0130Test.twoReadingsOfOneLabelledValueByTheSameAiKeepItsOwnLabel`.

### LV-253

**Auto-confirm ignored a placement that asked for a person (MODEL_BOX_IMPLAUSIBLE)**

- Severity: high. Status: FIXED (0163). Area: 01 detection.
- Sources: assumption audit 0160 V12; audit decisions 1 Dec, bug 2.
- Cause: auto-confirm read only the score and the box, so an implausible vision box at 0.90 (or merged over 0.80) was covered with no person.
- Evidence (the fix): `SensitiveDataDetectionService.autoConfirms` refuses any finding whose placement names a reason for a person (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:814-823`).
- Test: `AutoConfirm0163Test`.

### LV-254

**A kind the entity turned off could be covered through the vision kind fallback**

- Severity: high. Status: FIXED (0163). Area: 01 detection.
- Sources: assumption audit 0160 V14; audit decisions 1 Dec, bug 3; scenario DET-13.
- Cause: the model's SSN became an ITIN when SSN was off, and its government ID a passport when licence was off, and could then be covered automatically.
- Evidence (the fix): such an item is placed for a person with `KIND_UNSURE` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:101-107`, `:247-250`). The text path never covers a kind turned off (checked).
- Test: `ScannedPages0131Test.aKindTheEntityTurnedOffIsNeverCoveredAsTheKindItCantBeToldFrom`.

### LV-255

**ITIN was missing from the case's-own-value drop**

- Severity: low. Status: FIXED (0163). Area: 01 detection.
- Sources: assumption audit 0160 V23; audit decisions 1 Dec, bug 4.
- Cause: the vision path (and the text path, after "ITIN beats SSN") did not drop an ITIN that was the case's own value.
- Evidence (the fix): ITIN added to both lists (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:132-135`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java:682-684`).
- Test: `ScannedPages0131Test.anItinOverTheCasesOwnValueIsDroppedOnTheVisionPath`.

### LV-256

**Scanned typed pages were routed to vision as HANDWRITING for their noise (53 of 59 on v6)**

- Severity: high. Status: FIXED (0164). Area: 01 detection.
- Sources: assumption audit 0161 R13; owner decision D7 / E12 (1 Dec 2026 19:04). Task 0164.
- Cause: on a scan only OCR words at confidence 0.6 or more explained ink, and any unexplained region counted as handwriting, so typed words read unsurely (fax, noise, skew), specks and slanted rules sent the page to vision (`VisionFindings` even said scans are routed HANDWRITING "for their noise").
- Evidence (the fix): every OCR word holding a letter or digit explains its ink (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PageRouter.java:391-396`); what is left counts as handwriting only with the shape of writing: letter-sized stroke marks, two or more or one joined written word, whatever other ink touches them (`:478-521`).
- Found by the 0164 benchmark and fixed in 0164: that first version let a word OCR could not read (a value it garbled: a date of birth read as "Loess" at 0.00, SSNs at 0.00 and 0.22) explain its ink, so the page took the fast path and the value was delivered readable (v6: 1 before review, 3 as proposed; real-v3 and real-v4: one each as proposed). Now such a word, scored under 0.5, sends the page to vision as LOW_OCR_CONFIDENCE (`:110-117`, `:195-204`, `:402-404`). The benchmark also found a value OCR read no word of at all (a credit score touching table rules on a v6b photo copy, its ink 19 of 220 px of the region): the first version asked letter marks to be half the region's ink, so the page took the fast path; that condition is removed (test `PageRouting0164Test.digitsOcrReadNoWordOfSendTheScanToVisionWhateverInkTouchesThem`). Cost: v6 pages to vision 53, v6b 54 (54 and 52 before 0164); the gain kept is that HANDWRITING now means writing. Test: `PageRouting0164Test.aWordOcrCouldNotReadSendsTheScanToVision`.
- Measured (all pages of v6 and v6b, before the vision model; `RoutingSurvey`), first version: HANDWRITING on v6's 40 scanned typed pages 34 → 7; v6 pages to vision 54 → 34. Every ID, passport and check copy still goes to vision; 2 of the 6 "handwritten" profile pages (v6 and v6b) go the fast path, because OCR reads the generator's handwriting font clearly (0.89-0.91).
- Tests: `PageRouting0164Test` (DET-18, DET-19).

### LV-257

**A word only containing "sign" or "initial" ("design", "assign") made ink a signature; DocuSign and the PDF's signature fields were not used**

- Severity: low. Status: FIXED (0164). Area: 01 detection.
- Sources: assumption audit 0161 R18; owner decision D7. Task 0164.
- Evidence (the fix): whole label words only (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PageRouter.java:92-94`, `:536-556`), "DocuSigned by" above the signature, and ink in the PDF's own signature fields (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PdfSignatureFields.java:29-55`; `PageRouter.java:559-566`).
- Tests: `PageRouting0164Test.signatureLabelsAreWholeWords`, `aDocuSignPageWithSignaturesAndAnUnlabelledSignatureFieldGoesTheFastPath` (DET-20).

### LV-258

**No deskew or orientation step before OCR or the vision model: boxes on skewed photos landed on the wrong row**

- Severity: high. Status: FIXED (0164). Area: 01 detection.
- Sources: assumption audit 0161 M9; owner decision D8; owner's v6b test (the date-of-birth box on the skewed photo `734688162053-01` landed on the first name). Task 0164.
- Evidence (the fix): `PageStraightener` finds the skew from the page's own rows and turns the image upright (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/PageStraightener.java:41-135`); Tesseract's orientation detection is asked when OCR reads a page poorly (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/TesseractOcrAdapter.java:57-87`, `:136-181`) and for every vision image, where OCR must confirm the turn (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PdfPageImageAdapter.java:138-210`); owner 2 Dec 08:07 (option a): the vision image gets the quarter turn only, never the deskew (on deskewed pages the model put credit-score boxes a table row high), so OCR alone is deskewed); places go back to the page through `PageTurn` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/PageTurn.java:36-58`; `backend/securedoc-application/src/main/java/com/securedoc/platform/application/vision/VisionPageReader.java:62-70`).
- Tests: `PageStraightenerTest` (5), `VisionBoxes0164Test.aSkewedPhotoIsShownAsItIsAndTheDateOfBirthsBoxLandsOnTheDate` (DET-17).

### LV-259

**A vision box outside the 0-1000 scale was clamped onto the page's edge, not refused**

- Severity: medium. Status: FIXED (0164). Area: 01 detection.
- Sources: assumption audit 0161 M8; audit bug 6; owner decision D8. Task 0164.
- Evidence (the fix): the item is refused, the page is incomplete (`ITEM_NOT_PLACED`, a person) and `VISION_BOX_OUT_OF_SCALE` is logged (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java:360-376`, `:380-389`).
- Test: `VisionModelAdapterTest.aBoxOutsideTheScaleIsRefusedNeverClampedAndThePageGoesToAPerson`.

### LV-260

**The check-line finder added two bank items on any line-shaped row of a vision page**

- Severity: medium. Status: FIXED (0164). Area: 01 detection.
- Sources: assumption audit 0161 M17; owner decision D8. Task 0164.
- Evidence (the fix): a line is taken only when OCR of its strip reads a MICR symbol or an ABA-valid routing number (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/PdfPageImageAdapter.java:88-135`); otherwise `CHECK_LINE_NOT_TAKEN` and the model's own items stay.
- Test: `VisionBoxes0164Test.aCheckLineIsTakenOnlyWithItsMachineReadableEvidence`.

### LV-261

**The vision path's date drop was off on HANDWRITING pages (53 of 54 scanned vision pages)**

- Severity: medium. Status: FIXED (0164). Area: 01 detection.
- Sources: assumption audit 0161 M20; audit bug 7; owner decision D7. Task 0164.
- Evidence (the fix): a box whose words read as a date is no number of another kind on every vision page and in the final check (`decideModelBox`, 0165); 0163 made the same change in its own-label `decide`, kept at the merge (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:265-265`).
- Test: `ScannedPages0131Test.bankNumbersOverANameOrADateOnALicenceAreDroppedOnEveryVisionPage` (two expectations changed for the decision).

### LV-262

**The final check let written-out dates, MRZ dates and labelled last fours go out (the 14 v6b leaks)**

- Severity: high. Status: FIXED (0165). Area: 01 detection (redaction).
- Sources: assumption audit 0160 F2, F6-F8; audit decisions 1 Dec, D9 (E5); scenarios DET-22, DET-23, DET-27.
- Cause: the final check put the rule reader's hits through a second shape gate (`ValueShapes.validOrUnchecked`) that reads only numeric dates and calls "XXX-XX-####" masked, and it ignored the entity's last-four switch; it also held any hit at any score.
- Evidence (the fix): the final check takes the reader's own decision and holds each value as itself, with its box, kind, reason and label words (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java`, `search`, `heldValue`); the vision reading of a finished page is decided by the same rule (`VisionFindings.decideModelBox`). Each held item logs the reader that raised it.
- Tests: `FinalCheck0165Test` (12), `LockedItemsNeverDeliveredTest.aMissedCardHoldsTheFileForAPersonWithItsKindAndBox`, `ReviewedPageStaysTest`, `FinalPatternCheckVisionTest`.

### LV-263

**LV-RED-005 stopped a document without saying what it found**

- Severity: medium. Status: FIXED (0165). Area: 01 detection (redaction).
- Sources: assumption audit 0160 F35, F38, F39 (v6-08, v6-14, v6-24 stopped, cause not separable).
- Cause: the verification compared the covered values with the output and answered only yes or no.
- Evidence (the fix): each covered value carries a label (its kind and page, codes only); a match reports the label, the form (`WORD_RUN` or `INSIDE_WORD`) and the place (output page, `PAGE_TEXT` or `FILE`) on `DOCUMENT_REDACTION_VERIFICATION_FAILED ... found=` and in the failure message (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/out/RedactionVerificationPort.java`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/redaction/PdfBoxRedactionVerificationAdapter.java`). The stop stays (a leak); a person can continue the case by hand (0151).
- Tests: `SearchableRedactedPagesTest.aValueFoundInTheOutputIsNamedByItsKindItsPageHowItMatchedAndWhere`, `.aMatchSaysWhichValueAndWhetherItWasWholeWordsOrInsideALongerWord`.

### LV-264

**The second check's text path had no case's-own-value test**

- Severity: low. Status: FIXED (0165). Area: 01 detection (redaction).
- Sources: assumption audit 0160 F46; owner 0147 "on any path".
- Cause: only the vision path of the second check dropped an ID-like item over the case's own value.
- Evidence (the fix): `SecondCheck.withOwnCaseValues`, used on the text path (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java`), wired with the final check's function (`backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java`).
- Test: `SecondCheckRedactionTest.theCasesOwnNumberIsNoHitOnTheTextPath`.

## Source items with no entry of their own

Every suspect id from the maps and every review id is either in an entry above or listed here with the reason.

| source | why no entry |
|---|---|
| 02 S17 | Watched folder `visibleAfter` keeps the first time: map says intended. |
| 06 S14 | Connections with internal or http addresses stop after 0110 until IT adds the host: by design; an upgrade note, not a defect. |
| 07 #11 | Files deleted on disk before the DB commit: designed for (the erase log replays). |
| 07 #14 | Vault download path reads originals without the 7-day logic: not reachable; listed under the vault clean-up in CLEANUP.md. |
| 07 #15 | A CANCELLED case not delivered gets no deletion time and is not counted as stuck (task 0141). **Settled in 0154:** a cancel is closed like a rejection (design chat for the owner); any files left follow the keep settings from the cancel (see LV-013). The empty-case expiry cancels only cases with no documents. |
| 08 public repository rule | No other company's names found in that area. |
| 13a S14 | Text filter and paging: map says correct. |
| 13b S12 | Licence "Test environment" notice: a licence kind, not a product test mode. |
| 14 #5 | Four backend builds per CI run: cost, not a defect; in CLEANUP.md (duplicate workflow steps). |
| 14 #6 | Data dictionary checked twice: deliberate; in CLEANUP.md. |
| 14 #12 | CI hard-codes the owner's public user name: not a secret. |
| 01 orchestration S9 | Document set to REDACTING while findings stay DETECTED: intended per comment. |
| 01 redaction S9 | Searchable flag differs only with the pre-0044 constructor: no production effect (constructor in CLEANUP.md). |
| 01 DETECTION-MAP #1-#12 | Summary of the five detection area files; each item is in the entry of its area item. |
| IR-29 | List of decided-but-not-built items; each is its own TO BUILD entry (LV-014, LV-207, LV-205, LV-206, LV-204, LV-015). |
| OWNER Q9, Q10 | Answered by Q3 19:17 (resends and "Link as new version" go with independent cases): see LV-081. |
| OWNER Q16 | Part of LV-082. |

## Findings about the maps themselves (not code)

| source | finding | how it is handled |
|---|---|---|
| IR-4, DOC-002 | Suspects described removed rules (7-day deletion of undelivered cases, joining and versions, pinned local model) as bugs to fix. | Every such item is now MOOT or TO BUILD with the owner decision named. Area maps' "owner rule" lines still need the same update. |
| IR-11, DOC-001 | About 4% of line references were past the end of the file; some named no file. | The area maps were corrected; the remaining broken references are in the old SUSPECTS.md and DELETE-LIST.md, which these two files replace. REGISTER.md and CLEANUP.md have 0. |
| IR-22 | Wrong reason in 05 #6 ("not proxied"). | Corrected in map 05 (29 Nov note); the entry here uses the right reason. |
| IR-23 | author="openai" count said 20. | Map 12 says 17; the TO BUILD entry says 17. |
| IR-24 | Suspect ids not unique, duplicates across maps, severity only in map 06. | Global LV ids, merged duplicates and a severity for every entry (this file). |
| DOC-004, DOC-005 | Detection (01) suspects and clean-up candidates missing from the consolidated lists. | Included here and in CLEANUP.md. |
| DOC-003, IR-19 | The two answers to owner question 4 contradicted each other. | Settled by the owner's 20:52 answer (Northwind and demo-okta removed from the repo); see LV-209. |
| IR-20 | Duplicate rule vs undelivered rule did not say whether a case waiting for IT is "in progress". | Settled by owner Q16 (20:52): the resend is accepted; in LV-082. |
| IR-27 | Q7, Q9 and Q10 had no answer line. | Q3 19:17 answers them; LV-081 asks for the answer to be written under each. |

### LV-265

**The OCR row rebuild merged a sloping paragraph into one line**

- Severity: high. Status: FIXED (0168). Area: 01 detection (OCR).
- Sources: owner v6b test; 0167 benchmark (B, QUEUE-B 01:40): SSN last four and written-out date of birth left readable as proposed on 3 of v6's 4 sloping credit authorisations.
- Cause: words were grouped one by one into a row band that grew with each word. On a slope the band soon spanned two text rows and took in the next row's words, so the consent paragraph became one line with its rows interleaved; "born <date>" and "ending in <four>" were never side by side for the rules. Same at 220 and 300 dpi.
- Evidence (the fix): rows built from Tesseract's own lines, joined across blocks along their slope (`buildVisualLines`, `rowGap`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/TesseractOcrAdapter.java`).
- Test: `TesseractOcrAdapterSpatialReadingOrderTest.aSlopingParagraphKeepsEachRowWholeSoItsLabelsStayWithTheirValues`, `.aLabelAndItsValueInTwoBlocksStayOneRowOnASlope`, `.twoRowsOfOneColumnNeverJoin` (all three fail on the old rebuild).

### LV-266

**Common label spellings were missing from the label table**

- Severity: medium. Status: FIXED (0168). Area: 01 detection (rules).
- Sources: 0167 benchmark (2 licence numbers under "Driver Lic. No."); task 0168 part 2.
- Cause: under D3 a weak shape with no label it knows is dropped, so a spelling the table lacks is a leak (v6's "Account to Draft" was one).
- Evidence (the fix): `KindLabels` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/ownlabel/KindLabels.java`).
- Test: `Task0168LabelSpellingsTest`.

### LV-267

**A second printed copy of a value was never found, so never boxed, and LV-RED-005 stopped the document**

- Severity: medium (fail-closed: nothing was delivered, but every such document stops). Status: FIXED (0169). Area: 01 detection (rules).
- Sources: v7x round `20261202-102129` (B, QUEUE-B 05:40): the labelled last-four paystub and both MRZ passports stopped with `REDACTION_VALUE_IN_OUTPUT_TEXT` (`found=PASSPORT_NUMBER@p1 form=INSIDE_WORD`, `SSN@p1 form=WORD_RUN`, both `in=PAGE_TEXT`); task 0169.
- Cause: not the text layer. A redacted page is a picture and its text layer is OCR of the already-blacked-out picture (map 05, "Searchable layer"), so the layer held only what was still visible. Each stopped document had 2 findings, both boxed (`expectedRedactions=2 coveredRedactions=2`), while its page printed 3 values (the paystub) or 4 (each passport). (1) Passports (scans): OCR read the MRZ line's "<" filler as "ese" (and puts spaces into the line), so the strict 44-character MRZ pattern never matched: the MRZ copies of the passport number and date of birth were not found. (2) Paystub (typed): "Verified by phone: 2022 (last four of SSN)": "phone:" before the value was read as another field's label and dropped it, although the label in brackets right after it names the value.
- Evidence (the fix): the MRZ is matched line by line with its spaces taken out, offsets mapped back; the first 28 characters must be read as printed, the filler may be damaged (`mrz`, `mrzLine`, `MRZ_LINE`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OwnLabelRuleReader.java:107-118,225-266`). An MRZ value's box is its share of the 44 fixed-width characters, not the OCR word, so the expiry, nationality and sex stay readable; a line not read as 44 characters goes to a person (`CHARACTERS_UNSURE`) (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/FindingLocationMapper.java:81-159`; design chat 12:06). A bracketed label after the value naming its kind decides over a label of something else before it when the value cannot be what that label names; when it could be both, a person decides (`TWO_LABELS_CLAIM`) (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/ownlabel/OwnLabelRule.java:431-444,492-516`; design chat 12:06). LV-RED-005 is unchanged.
- Test: `Task0169CopiesTest` (rule reader on the v7x texts, the MRZ share box; 10), `Task0169PrintedCopiesTest` (read, detect, box, burn with the OCR layer, LV-RED-005, on typed and scanned pages; 6). See `docs/work/0169-report.md` for which fail on the old code.

### LV-268

**A label whose OCR box runs over its neighbours was not seen, so the labelled value was not found**

- Severity: medium (a labelled value missed with one OCR version; on the test page its MRZ copy still went to a person). Status: FIXED (0164 CI follow-up). Area: 01 detection (rules).
- Sources: PR #78 CI (B, QUEUE-C 2 Dec 23:19). Found when the API tests ran in a Ubuntu 24.04 container with the CI runner's apt Tesseract 5.3.4 (eng data 4.1.0): `Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson` lost the labelled passport number. Tesseract 5.4.0 (Windows) does not show it.
- Cause: Tesseract 5.3.4 boxed the word "Passport" in "Passport No. A72556121" from 0.119 to 0.336 of the page width, over "No." (0.203) and into the number (0.243). The rule walked the row leftwards word by word and took a word only when its centre lay left of its right-hand neighbour's left edge. "Passport"'s centre (0.227) lay right of "No."'s left edge, so the row stopped at "No.", "Passport No." was never seen and the number had no label.
- Evidence (the fix): words on a row are ordered by their left edges in both walks, leftwards (`rowLeftOf`) and rightwards (`rowRightOf`), so a stretched box hides no word. The same-row test (`PageRows.sameRow`) and leaving out the value's own words are unchanged (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/ownlabel/OwnLabelRule.java:534-548,611-624`).
- Test: `Task0169CopiesTest.aLabelWithAStretchedBoxStillLabelsItsValue` (the words and places Tesseract 5.3.4 gave, run on any machine; fails on the old rule). See `docs/work/0164-report.md` (CI follow-up).

### LV-269

**An MRZ line OCR read longer than 46 characters was no MRZ at all: its passport number and date of birth were neither covered nor held**

- Severity: medium (a leak path: the MRZ copies of the number and the date of birth left readable and not sent to a person; a covered number elsewhere on the page would have let LV-RED-005 stop the document, the MRZ date of birth (YYMMDD) would not). Status: FIXED (0169 CI follow-up). Area: 01 detection (rules).
- Sources: PR #78 CI attempt 2 (B, QUEUE-C 3 Dec 02:35): `Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson`, held list empty; design chat 02:40 ("a possible product fault on Ubuntu installs"). Reproduced in a Ubuntu 24.04 container with apt Tesseract 5.3.4 and the runner's kind of fonts (Liberation, DejaVu, Noto: PDFBox renders the page's Courier with Liberation Mono); with only the DejaVu core fonts PDFBox fell back to LiberationSans and the test passed, which is why the first container run missed it.
- Cause: the MRZ pattern took 14 to 18 characters after the fixed 28 (`\S{14,18}`), so a line OCR read with an added character or two past 46 did not match at all. Tesseract 5.3.4 read the test's 46-character line "A725561213USA6907020F3101012<<<<<cc<cc<c<c<<02" as 47 ("...<<<<<cc<cC<Cc<c<<02"): no MRZ, nothing found in it.
- Evidence (the fix): the part after the fixed 28 characters may have any length (`MRZ_LINE`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OwnLabelRuleReader.java:107-118`); the fixed 28 (number, check digit, nationality, date of birth, check digit, sex, expiry, check digit) still decide, and a line not read as 44 characters still goes to a person (`CHARACTERS_UNSURE`, unchanged), longer or shorter.
- Test: `Task0169CopiesTest.anMrzLineReadTooLongGoesToAPerson` (the page's words and places as Tesseract 5.3.4 gave them with the runner's fonts, plus lines of 54, 32 and 28 characters; fails on the old pattern). `Task0169PrintedCopiesTest` passes in the container with the runner's fonts. See `docs/work/0169-report.md` (CI follow-up).

### LV-270

**The development debug trace writes page text and values to disk (risk, guarded)**

- Severity: low (development only). Status: GUARDED (0181). Area: 01 detection, 14 tools.
- Sources: task 0181 (owner 09:40: full freedom to see what happened, in development; test sets only; production unchanged; normal logs codes only).
- Risk: with `lexavault.debug.trace` on, every page of a traced case is written with its text, values, pictures and AI answers to `.run/debug`. A real customer document traced there would be a copy outside the product's storage and retention.
- Guards: off by default; any profile but `local` refuses to start with it on (LV-CFG-001, `backend/securedoc-api/src/main/java/com/securedoc/platform/api/debug/DebugTraceSetup.java:51`); only cases whose drop names `metadata.test_source` are traced unless `lexavault.debug.trace-other-cases`; the start prints a warning; normal logs unchanged (codes only); a trace that can't be written never stops a job.
- Tests: `DebugTraceSetupTest` (refused outside local, nothing written when off, bundle written in local), `DebugTraceTest` (test sets only, pool threads, phases), `DebugTraceDetection0181Test` (values in the bundle, none in the logs).

### LV-271

**On ID cards the page-layout OCR left out the field codes ("3 DOB", "4d DLN"), so dates of birth and licence numbers had no label and went to a person**

- Severity: medium (Review, not a leak). Status: FIXED (0177). Area: 01 detection.
- Sources: owner's v6d test (3 Dec): 15 items `LABEL_NOT_RECOGNISED`, 13 on photo-ID cards, all with empty label words, the only reason 6 cases went to Review (B, QUEUE-B 08:30); task 0177; design chat 10:00 (answer A).
- Cause: Tesseract at `--psm 3` (automatic layout) skips the column of small field codes beside a card's photo; only the values reached the words, so the own-label rule found no label. Some codes are read glued to their label ("5DD", "4aISs").
- Fix: on pages with a picture a second, sparse reading (`--psm 11`) adds only the words the first reading missed (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/ocr/TesseractOcrAdapter.java:341`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java:217-224`); a field code glued to its label counts as code + label (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/ownlabel/KindLabels.java:56`).
- Proof: page replay of all 60 OCR picture pages in v3, v4, v6, v6b, v6d: no covered value became visible, no must-not value newly covered; 21 card dates of birth from a person to covered by "DOB"; ISS dates and DD numbers stay visible. Tests: `SparseRead0177Test`, `Task0177IdCardLabelsTest`, `Task0177IdCardReadingTest`.

### LV-272

**Vision items carried no characters or label words, so a value only the vision model read (a handwritten date, an ID card value OCR missed) went to a person even beside its own label**

- Severity: medium (Review, not a leak). Status: FIXED (0184). Area: 01 detection.
- Sources: task 0184 (design chat 11:35): v6d's six vision-only items, the photo-ID cards, handwritten profiles.
- Cause: the vision prompt (v2) forbade writing out any value, so an item was kind + box only; the decision used only the OCR words in the box, and with none (or no label OCR read) the own-label rule could not cover it.
- Fix: prompt v3 asks per item for the characters as printed and the label words (`backend/securedoc-ai/src/main/resources/vision-prompt-v3.txt`); an item the page's words leave to a person for want of a label or for unsure characters is covered when its own label words and characters give its own label and a valid shape, the same own-label rule as text, never dropped on the model's word (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:294`). The values are kept in memory, in the vision job file and in the development trace; never logged, never in the database.
- Proof: live page replay of 14 pages (v6d's vision-only items, the 8 v6d photo-ID pages, a handwritten profile from v6 and v6b), item by item before and after: 0 leaks, no must-not value covered; 4 values from a person to covered (v6b-01 licence, v6d-01 date of birth, v6d-06 labelled last four, v6d-19 licence), all on the expected lists; final-check holds 6 → 2; no answer cut short (at most 336 answer tokens). Report 0184. Tests: `Task0184VisionOwnWordsTest`, `VisionModelAdapterTest`.

### LV-273

**A vision answer that repeated one item until the answer limit lost the whole page, and asking again could mark a page as fully read when it was not**

- Severity: high (a value could stay readable on a page marked checked). Status: FIXED (0190). Area: 01 detection.
- Sources: task 0190: v6d-09 `733367657253-02` page 1 (the CVV readable; the model listed the card number 65 times until the 4096-token limit); v6d-09 `-03` (a handwritten owner number read as a card); v6d-06 (a date of birth OCR misread).
- Cause: an answer cut short was thrown away whole, and the halves were asked the same way; the model looped there too. Nothing kept the complete items, and nothing said the page was read only in part.
- Fix: the complete items of a cut-short answer are kept and exact repeats dropped; the page is asked once more with the items already listed (kind, label, box; never characters) and "list each item once" (prompt v4, `backend/securedoc-ai/src/main/resources/vision-prompt-v4.txt`); a page whose answer looped is always `READ_IN_PART` (`backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/vision/VisionPageResult.java`): its items count and the page goes to a person with its own page check. Also: "Owner No." / "Member No." label something else (`backend/securedoc-application/src/main/resources/detection/labels/en.properties` (`other-label`, task 0317)); a vision item under its own label whose OCR differs by one non-digit where the model read a digit is covered (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:323`).
- Proof: report 0190 (live replays before and after, unit tests `VisionModelAdapterTest`, `VisionFindingsTest`, `Task0184VisionOwnWordsTest`, `OwnLabelRuleEvaluateTest`).

### LV-274

**Backend test `WorkersThatGrowTest` failed at random: it read a worker above the new number as idle before it had claimed its last job**

- Severity: low (a test, not the product). Status: FIXED (0192). Area: 03 pipeline.
- Sources: A's 0156 pre-merge (1 Dec 16:32) and B's 0191 pre-merge (3 Dec 17:45), both `WorkersThatGrowTest:137` "no more than two after the number came down: 3", both passed on a re-run; task 0192 (design chat 18:25).
- Cause: `ElasticWorkers.busy()` counts a worker only once it has claimed a job. When the number came down from 5 to 2, a worker above it could already be past its look (`mayLook`) without a job yet; the test read `busy() <= 2`, reset its highest count and then saw that worker's last job (3). The product kept its promise: a worker above the number finishes the turn it began and waits before its next look.
- Fix: `ElasticWorkers.parked()` counts the workers waiting before their next look (package-private, no behaviour change; `backend/securedoc-api/src/main/java/com/securedoc/platform/api/processing/ElasticWorkers.java:64`); the test waits until the three above the number are parked, then resets its highest count (`backend/securedoc-api/src/test/java/com/securedoc/platform/api/processing/WorkersThatGrowTest.java:137`). No sleep timing; what it proves is unchanged.
- Proof: the class 50 times in a row and the API module once (report 0192).

### LV-275

**A card's issue date, a report reference and a loan number were offered to a person as a licence, an account and an SSN, and covered when accepted**

- Severity: medium (over-redaction as proposed; nothing covered before review). Status: FIXED (0194 and its follow-up `fix/0194-model-label-ruleout`). Area: 01 detection.
- Sources: final benchmark `benchmark-20261204-033228` (B, 3 Dec 22:32): v6-19 `589262241288-03` (issue date, DD as licence, vision) and `-04` (loan number as SSN, vision), v6-22 `469266340407-04` (issue date, vision), v6-12 `587162608935-04` (issue, expiry, DD as one final-check licence item), v6d-16 `582446342674-02` (report reference as account, final check); task 0194.
- Cause: (1) the final check read a finished picture page from its searchable layer, the burn step's own OCR of the redacted image, which on v6d-16 had lost the whole "Report Ref." row: the check's vision box on the reference found no words and went to a person; (2) a date with an ID card's field code glued to it ("11/20/20244a") was not read as a date, so a vision licence item on it went to a person for want of a label; (3) the model boxed the SSN last four one row low, on the loan number, where no word lay: a person (unsure characters) covered the loan number.
- Fix: the final check reads those pages by OCR (`extractByOcr`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/FinalPatternCheck.java`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java`); a date with field codes beside it is no number of another kind without its own label (`VisionFindings.dateWithFieldCode`); a box that holds no word is moved onto the model's own characters when they stand once next to it (`VisionFindings.placedOnOwnCharacters`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`). Leak guards unchanged (option B, D3; 0184 "lift only").
- Follow-up (design chat 4 Dec 00:35, "(b), narrowly"): a card field code OCR missed altogether (v6-19's "5DD") left the DD to a person; now the model's own rule-out label drops a weak value when the page shows no label and its characters are the model's (`VisionFindings.ruledOutByOwnWords`); strong shapes still go to a person. Open: v6-12's single final-check item was not reproduced by live replays; a test keeps a tall box over the card's dates and DD from being held.
- Proof: report 0194 (live replays before, recorded replays after, `Task0194OverRedactionTest`, `Task0194FinalCheckReadsByOcrTest`, `Task0194ModelLabelRuleOutTest`).
### LV-276

**Vision Review causes of the final benchmark: the lift compared scrambled box words, boxes stood beside their value, ID-card name and address rows were taken for licences, and the CVV had no vision kind**

- Severity: high (the CVV left readable as proposed on v6-09). Status: FIXED (0195). Area: 01 detection.
- Sources: final benchmark 3 Dec (B, `benchmark-20261204-033228.md`): vision `CHARACTERS_UNSURE` and `BOX_WORDS_NOT_KIND` items (v6b-19, v6b-26, real-05, real-13, real-21, v6d-23, v6d-26); the unplaced CVV (v6-09, v6d-09); B's 0193 page checks (v6d-18, real-10); task 0195 (design chat 3 Dec 23:48).
- Cause: `OcrLabelBinding.textIn` orders a box's words by height first, so the lift saw a sloping row scrambled and a box holding its label never matched the model's characters; a box beside its value held no value; an ID card's NAME and ADDR rows came as licence numbers; the prompt had no CVV type; an answer listing one item one row lower each time was no exact repeat; an ID card's other fields named as types were counted as unplaced.
- Fix: the lift compares the value words in reading order (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/OcrLabelBinding.java`); a box is moved onto the one same-row run of the model's own characters (`placedByOwnCharacters`); a number kind is dropped only when both readers agree it is no number or both name the same label of something else (`noNumberEither`, `otherLabelEither`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java:275`); prompt v5 with CVV (`backend/securedoc-ai/src/main/resources/vision-prompt-v5.txt`); three or more alike items are one and the page is read in part; NAME/ADDR/EXP/CLASS-type items are skipped (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java`). No leak guard loosened.
- Proof: report 0195 (live replays before and after, `Task0195VisionPlacesTest`, `VisionModelAdapterTest`).

### LV-277

**Passport MRZ lines offered to a person as a licence; labelled SSNs, dates of birth and a masked last four held for Review or left readable for an OCR misread**

- Severity: medium (over-redaction as proposed on passports; Review load; one must-not account and one labelled last four). Status: FIXED (0193). Area: 01 detection.
- Sources: final benchmark `benchmark-20261204-033228` (B, 3 Dec): v6d-08, v6d-14 (MRZ as licence, vision `CHARACTERS_UNSURE`); v6-26 (masked SSN "XXX-XX-LOL7" left readable; "Checking ****5205" read without stars, covered); v6b-12, v6-26, v6d-06, real-24 (labelled SSN read one digit off, `SHAPE_NOT_VALID`; v6d-06 also `CHARACTERS_UNSURE`); v6-06 (date of birth whose label OCR missed, `LABEL_NOT_RECOGNISED`); task 0193, design chat 3 Dec 22:45 and 23:48.
- Cause: the vision model boxed whole MRZ lines as a licence; OCR misread mask characters and digits (a star as a quote mark, "1917" as "LOL7", a digit added or lost in an SSN group); a word under 0.50 confidence sent a labelled, valid value to a person; a vision item with the right characters and label was decided at its box one row off and dropped, while the AI's reading of the same value had no label.
- Fix: `VisionFindings.mrzLine` drops a vision item of another kind on an MRZ line (`MRZ_LINE`); a masked SSN last four with misread digits stays the labelled last four (`OwnLabelRule.maskedLastFourPlace`); a mask with an OCR mark before the digits stays a mask (`OwnLabelRuleReader` `MASK_BEFORE`); four digits alone are no account (`OwnLabelRule.shapeOf`); A1 one digit off under the SSN label is covered as read (`OwnLabelRule.oneDigitOff`, 0187's `heldForAPerson`); A2 the page's words under their own label with a valid shape are covered when unsure (`READ_WORDS_UNSURE`); B1 an unlabelled text proposal the vision model read under its own label is covered at its own place (`VisionFindings.agreedWithVision`) (all in `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/ownlabel/OwnLabelRule.java`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`). Leak guards unchanged: nothing is dropped on a model's word; the final check is the net. v6 and v6b expected files follow the owner's settings (EIN, ITIN, passport off).
- Proof: report 0193 (unit tests; live page replays before and after).

### LV-278

**The final check's own vision reading had no characters and no loop handling: one item marching down blank space was held 83 times**

- Severity: medium (the case went to a person: fail closed, but 83 items for one page). Status: FIXED (0196). Area: 01 detection.
- Sources: C's 0195 live replay of v6d-18 `585925192779-02` (4 Dec: the check's answer listed one credit score 93 times, 83 held); task 0196 (design chat 4 Dec 00:36).
- Cause: the check's own prompt (`second-check-vision-v1`) asked for no characters, so 0195's rule for alike items could not join them, and each box on blank space held no word: `CHARACTERS_UNSURE`, held. A page read in part was also asked again, and a clean second answer cleared its page check.
- Fix: prompt `second-check-vision-v2` asks characters and label words (`backend/securedoc-ai/src/main/resources/second-check-vision-v2.txt`); six or more boxes of one kind without characters at the same left edge and size are one item and the page is read in part (`backend/securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/VisionModelAdapter.java`); a page read in part is one page check, never asked again; each box moves onto the model's own characters in the finished page's words (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java:405`). A box on blank space is still held.
- Proof: report 0196 (live replays of v6d-18 and v6b-16, `Task0196FinalCheckVisionTest`, `FinalPatternCheckVisionTest`, `VisionModelAdapterTest`).


### LV-279

**The final check held covered values, passport MRZ lines and ID-card rows its own vision boxed wide**

- Severity: medium (cases went to a person: fail closed, but v6d had 11 of 30 to Review). Status: FIXED (0197). Area: 01 detection.
- Sources: B's benchmark on `next` `d4b8b509` (4 Dec: v6d round `20261204-064105`, 13 final-check holds; real-v3 round `20261204-070759`, 4); task 0197 (design chat 4 Dec 02:21); B's review and the design chat's answer (03:10, 03:22).
- Cause: `second-check-vision-v2` (0196) asks for label words, so the model boxes the label or row with a covered value: the black share stays under 0.35 and the box holds no words. A passport's MRZ line was typed a licence (the 0193 drop needs the whole line, which the finished copy no longer has). 0195's drops where both readers agree were on detection's path only.
- Fix: `SecondCheck.onACoveredValue` (half a full cover inside, no readable digit); the MRZ skip by the model's characters only where the finished page's words in the box hold no digit; `VisionFindings.decideModelBox` with the item (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`).
- Proof: report 0197 (live replays: v6d 13 holds to 4, real-v3 4 to 1; `Task0197FinalCheckHoldsTest`).

### LV-280

**Final-check holds left after 0197**

- Severity: medium (fail closed: each sends a case to a person). Status: FIXED (0197, 0199, 0200). Area: 01 detection.
- Sources: C's 0197 live replays (4 Dec).
- (1) v6d-06 and real-24: the model lists each type it did not find with an empty box and no characters (`VISION_ITEMS_NOT_USED ... (empty)`); the answer counts as incomplete and the page is held. (2) v6d-14, v6d-24 with passport off: the start of MRZ line 2 (number, check digit, country) typed a licence, with readable digits. (3) v6d-09: a card form's "Exp." date typed a card number (`BOX_WORDS_NOT_KIND`).
- (1) for empty boxes FIXED in 0197 (design chat 04:24; `VisionModelAdapter.nothingFound`); the same list with all-zero boxes (real-24) FIXED in the 0197 follow-up (design chat 05:10). (2) FIXED in 0199 (LV-281), (3) FIXED in 0200: a date is never a card number, and a date under its own rule-out label is no number of another kind (`VisionFindings.dateNotOfThisKind`, report 0200).

### LV-281

**A vision cover's widening reached a number on the next row; the final check held a passport's MRZ number as a licence with passport off**

- Severity: high for (1) (over-redaction before review: a must-not value covered automatically); medium for (2) (fail closed, a case to a person; accepted as proposed it covered the passport number, off). Status: FIXED (0199). Area: 01 detection.
- Sources: B's benchmark on `next` `d4b8b509` (4 Dec, `benchmark-20261204-084411`): (1) v6b-29 W-2 `466573005526-03`, the only over-redaction before review; (2) LV-280 (2), v6d-14, v6d-24, v6b-08, v6b-14, v6b-24 as proposed. Task 0199 (design chat 4 Dec 04:24).
- Cause: (1) 0184's lift covered a vision SSN at its widened box; the 0.4% margin took the bottom edge into the EIN (off) on the next row. (2) The final check's vision model typed the start of the MRZ second row (number, check digit, country) a licence; its readable digits kept 0197's MRZ skip from applying.
- Fix: (1) `VisionFindings.widenedOffOtherRows` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`): the widening stops at a word on another row that holds a digit and is not the model's own characters. (2) `VisionFindings.onlyAPassportNumberField`, used in `SecondCheck.readItems` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/secondcheck/SecondCheck.java`) with passport numbers off. Scorer: MRZ-line must-not values judged by their place (`test-tools/owner-run/review-cost.mjs`).
- Proof: report 0199 (`Task0199CoverRowsTest`, `Task0199PassportFieldTest`, `review-cost.test.mjs`; live replays of v6b-29 and v6d-14, v6d-24).

### LV-282

**A vision credit score covered with the model's box half a row high: the cover took the top of the characters, the delivered copy still read the score**

- Severity: high (a leak once delivered). Status: FIXED (0198). Area: 01 detection.
- Sources: benchmark of 4 Dec (B 03:44, `benchmark-20261204-084411.md`), v6 round `20261204-075340`, v6-16 `588811154786-02` (leak as proposed); task 0198 (design chat 4 Dec 04:24).
- Cause: a covered vision item was burnt with the model's (widened) box; v6-16's stood half a row high (bottom 0.336, the score to 0.339).
- Fix: a covered vision item grows its box over its whole value: the page's words with a digit whose centre lies in it, and the model's own characters where they stand once within one box height (`VisionFindings.coverWholeValue`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`). Never shrinks or moves.
- Proof: report 0198 (`Task0198CoverWholeValueTest`, replay of v6-16 `-02`).

### LV-283

**A vision credit-score item on a scoring model's name ("FICO 8" under "Model") sent to a person though neither reader held a score**

- Severity: low (a needless Review item; nothing leaked, the real score was covered). Status: FIXED (0202). Area: 01 detection.
- Sources: B's benchmark of 4 Dec (08:13, `benchmark-20261204-131301.md`), v6d round `20261204-111120`, v6d-23 `463972612519-03` (vision `CHARACTERS_UNSURE`); traced by A (QUEUE-A 4 Dec 08:38); task 0202.
- Cause: besides the real score the model listed the scoring model's name as a credit score (characters "FICO 8", label "Model"); OCR read those words unsurely, so the own-label rule asked a person.
- Fix: a CREDIT_SCORE vision item is no finding when neither the model's own characters nor the page's words in its box hold a three-digit number from 300 to 850, in detection and the final check (`VisionFindings.noScoreEither`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`).
- Proof: report 0202 (`Task0202NoScoreEitherReaderTest`, replays of v6d-23 `-03`).

### LV-284

**A W-2's box 15 (the employer's state ID number) proposed as a driver's licence; held by the final check and, accepted as proposed, covered**

- Severity: medium (over-redaction of the employer's number, and a needless hold). Status: FIXED (0204). Area: 01 detection.
- Sources: B's benchmark of 4 Dec (08:13), 3x across the rounds (box about `[0.087,0.36,0.31,0.02]`); C's BEFORE_KEEPING replays (0201) of v6d-12 `588153371585-02`; task 0204 (design chat 4 Dec 09:36, C's R3).
- Cause: the model listed box 15 ("CO" plus eight digits) as a GOVERNMENT_ID under "State ID"; the page's words in its box did not start with that label, so 0195's both-readers rule did not drop it and the final check held it (`CHARACTERS_UNSURE`).
- Fix: on a page that names itself Form W-2, "State ID" / "Employer's state ID number" (the model's label words, or the page's words just left of the box) rules out a driver's licence, in detection and the final check (`VisionFindings.stateIdOnFormW2`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`). Only the licence kind.
- Proof: report 0204 (`Task0204StateIdOnFormW2Test`, BEFORE_KEEPING replays of v6d-12 `-02`).

### LV-285

**Two money amounts in a bank statement row ("380.93 7,480.66") read as an SSN shape and held for a person**

- Severity: low (a needless hold; nothing leaked). Status: FIXED (0204). Area: 01 detection.
- Sources: B's benchmark of 4 Dec (08:13), v6b round `20261204-124856`, v6b-26 `465109821653-05` (`STRONG_SHAPE_NO_LABEL`, BEFORE_KEEPING); C's 0201 replays; task 0204 (design chat 4 Dec 09:36, C's R5).
- Cause: the OCR rules' 3-2-4 shape takes a dot, a space or a dash between groups, so "380.93" and the "7480" of "7480.66" (OCR dropping the comma) were joined into an SSN shape.
- Fix: a 3-2-4 match that joins a money amount (a two-digit decimal part, or a thousands comma) is no SSN shape (`OwnLabelRuleReader.joinsAMoneyAmount`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/detection/OwnLabelRuleReader.java`). Dashed, spaced, dotted-throughout and nine-digit SSNs are unchanged.
- Proof: report 0204 (`Task0204MoneyNotSsnTest`, BEFORE_KEEPING replays of v6b-26 `-05`).

### LV-286

**The final check held covered values beside their labels, a cover read as digits, a sender-masked account and a looped answer's empty boxes at BEFORE_KEEPING; accepted as proposed two of them covered the visible last four and a phone**

- Severity: medium (fail closed: each sends a case to a person; accepted as proposed, the paystub's and v6-06's covered a must-not value). Status: FIXED (0205). Area: 01 detection.
- Sources: B's benchmark on `next` `643c210a` (4 Dec, `benchmark-20261204-131301.md`); report 0201 (replays at BEFORE_KEEPING reproduce the holds); task 0205 (design chat 4 Dec 09:36, R1, R2, R4, R6; R3 and R5 are A's 0204).
- Cause: the final check's own vision reading at BEFORE_KEEPING: (R2) photo IDs, items without characters boxed on the labels "3DOB" and "4dDLN" beside one cover, the field numbers counted as digits; (R1) a W-2 SSN fully covered, but OCR read the black bar as a garbled word with digits and a 1-pixel speck; (R4) a paystub account masked by its sender, OCR read the mask as letters, `SHAPE_NOT_VALID`; (R6) a looped answer's card boxes without characters on a phone row and on blank space, held besides the page check.
- Fix: `SecondCheck.readItems` with `OcrLabelBinding.readableDigitIn`, `onlyOwnLabelBesideACover` and `digitsIn`; `SecondCheck.maskedAccountLastFour` and the looped-answer step. A readable value of the kind is still held.
- Proof: report 0205 (`Task0205FinalCheckTest` 15: the 6 rule tests fail without the change, the 8 controls are held as today; live replays at BEFORE_KEEPING of the five pages, twice each).
- 0212 (R7, design chat 14:57): B's benchmark of 4 Dec (`benchmark-20261204-181818`) still held three photo IDs (v6b-04, v6b-27, v6b-30): the model's date-of-birth item without characters boxed one row below its label "3 DOB", on the next row's unread field number. An item without characters one row off its own label, where the label passes R2 and the box's row has no readable digit up to the cover's end, is no hold (`OcrLabelBinding.labelOneRowOff`). Proof: report 0212 (`Task0212LabelOneRowOffTest`).

### LV-287

**Before keeping, the final check read a passport's MRZ rows twice (OCR and the hidden text layer) and held the number field as a licence with passport off; accepted as proposed, it covered the passport number**

- Severity: medium (fail closed: a case to a person; accepted as proposed, a must-not value covered). Status: FIXED (0206). Area: 01 detection.
- Sources: B's benchmark on `next` `93de3ec7` (4 Dec, v6d `20261204-155620`, v6d-08 as proposed); B's offline trace (QUEUE-B 12:31, recorded replays `o12-v6d08-{a,b,c}`: BEFORE_REVIEW held 0, BEFORE_KEEPING held 1); task 0206 (design chat 4 Dec 12:50).
- Cause: LV-281 (2)'s rule (0199) joined a row's words left to right across every reading. Before the finished file is kept, the page's words also hold its hidden text layer (`HiddenNativeText.with`, one word per character, added as lines of their own); the two readings interleaved, the second row no longer started as one, and the layer's digits had no field place. 0199's replays ran BEFORE_REVIEW only.
- Fix: `VisionFindings.onlyAPassportNumberField` with `readingRows` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`): rows per reading (one line of the page's text), overlapping words left out; the field is the row's first ten places (one place = the widest machine-readable row / 44); any other digit in the box, of any reading, is held.
- Proof: report 0206 (`Task0206MrzFieldPositionalTest` 4: the double reading and the layer alone fail on the 0199 rule and pass now; the readable date of birth, a number on a line of its own and a row without a check digit are held on both).

### LV-288

**The final check's OCR reading laid the finished file's searchable layer on top of the OCR words: labels of several words not found, readable values of a weak shape dropped (held less)**

- Severity: high (the last net held less: a readable date of birth, 9-digit SSN, licence or credit score under a label of several words was not held). Status: FIXED (0208). Area: 01 detection.
- Sources: B's v6d-08 trace (QUEUE-B 4 Dec 12:31, the double reading at BEFORE_KEEPING); A's audit, task 0207 (QUEUE-A 12:54, L1 and L2); task 0208 (design chat 13:24).
- Cause: `extractByOcr` (0194) still ran task 0099's `HiddenNativeText`: every line of the finished file's own text (the burn's searchable layer) with a word OCR had not read at its place was appended with its own places, on top of the OCR words (156 of 158 final-check OCR readings in the replay bundles). The rules read a row's label by left edges, so "Date of Birth" read "Date Date of of Birth Birth" and was no label; 0202's score test read the box's words joined, so "742" with "7", "4", "2" over it held no score.
- Fix: the final check's second reading by OCR has the OCR words only (`backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HybridPdfTextExtractionAdapter.java`); the file's own text stays searched on its own (step (a), `extractTextLayer`). 0202's page side also tests each word alone (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`, `noScoreEither`).
- Proof: report 0208 (`Task0208FinalCheckReadsOnceTest`, `Task0208ScoreWordByWordTest`, red on `next`; recorded and live BEFORE_KEEPING replays).
- Open: detection meets the same doubling on a customer's own scan with a searchable layer (0209, B).

### LV-289

**A page check from the final check's vision reading reached the log, the finding and Review without its cause; R2 (0205) misread a label whose field number sat a hair lower, or whose name OCR read with a digit (held more)**

- Severity: low (fail closed: no value is left; a person could not see why a page came to them, and two label shapes were held). Status: FIXED (0210). Area: 01 detection.
- Sources: B's benchmark on `next` `93de3ec7` (4 Dec, `benchmark-20261204-181818`: five page checks with no reason); C's offline trace (QUEUE-C 4 Dec 13:28); task 0210 (design chat 13:24, causes approved 14:10); live BEFORE_KEEPING replays (report 0210).
- Cause: `SecondCheck.Seen.unread()` carried no cause and `FinalPatternCheck` built the hold with reason null, so a looped answer's `READ_IN_PART` was dropped; a page not rendered, check lines not searched, an image not decoded, items not placed and the model not set gave a page check with no log line. R2 ordered the box's words by their centres, so "DLN" a hair above "4d" came first and "4d" was another word; a glued "3D0B" was not matched against the table's reading "d0b".
- Fix: every page check names its cause (`READ_IN_PART`, `ITEMS_NOT_PLACED`, `NOT_RENDERED`, `CHECK_LINES_NOT_SEARCHED`, `IMAGE_NOT_DECODED`, `MODEL_NOT_SET`, `ANSWER_NOT_USABLE`, `MODEL_NOT_ASKED`) in the hold, the log and the page check's placement; the pages held are exactly as before. R2 reads the box in reading order and cuts a field number off a glued label before matching the table (`OcrLabelBinding.whyNotBesideACover`).
- Proof: report 0210 (`Task0210PageCheckCauseTest` 6; `Task0205FinalCheckTest.task0210*` 2, red on the old lines).

### LV-290

**A printed credit score that OCR read with one digit wrong (under 300) went to a person although the model read a valid score under its own label on the row**

- Severity: low (fail closed: covered as proposed; a Review case a person did not need). Status: FIXED (0211). Area: 01 detection.
- Sources: B's benchmark on `next` `93de3ec7` (4 Dec, v6-13 `580038649820-02`, `SHAPE_NOT_VALID:CREDIT_SCORE`); A's live replay and trace (QUEUE-A 4 Dec 14:08); task 0211 (design chat 14:10).
- Cause: 0190's misread lift takes one place where OCR read a letter or a mark, never a digit that disagrees, and needs four characters; a score has three, and here OCR read a digit wrong.
- Fix: `VisionFindings.scoreOneDigitApart` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java`), in `lifted`'s misread path: credit score only, the model's value 300-850, the page's three digits at most one apart, the kind's own label left of the box on its row.
- Proof: report 0211 (`Task0211ScoreOneDigitApartTest` 5, the lift fails without the change; live replays of v6-13).
### LV-291

**A sender's scan with its own searchable layer (invisible text over the page's picture) was read from that layer alone; a poor layer lost its labels and the values under them**

- Severity: high (a date of birth, SSN or credit score under a misread label was not found; the final check was the only net). Status: FIXED (0209). Area: 01 detection.
- Sources: B's layered v6d (`test-tools/layered-scans/LayerScans.java`, `watched-drops-v6d-layered`, QUEUE-B 4 Dec 14:11: 8 findings lost rules-only, e.g. v6d-18 "seciat seclicity number"); A's audit 0207 F3 (one reading per place); task 0209 (design chat 4 Dec 13:24 and 14:57).
- Cause: a page with 32 or more stored characters was read from its stored text, whatever drew it; a scanner's or OCR tool's invisible layer is the sender's reading, often worse than ours.
- Fix: such a page (every glyph invisible, a picture over at least half the page: `ScanTextLayer.onlyInvisibleOverPicture`) is read by our OCR, and the layer is added word by word only where OCR read nothing (`HiddenNativeText.onlyWhereOcrReadNothing`, `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/extraction/HiddenNativeText.java`); our own finished file is still read from its layer (`extractFinished`), and the final check still searches the stored layer on its own. A word lying on an earlier word with the same characters is left out (`OneReading.fold`, `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/ownlabel/OneReading.java`).
- Proof: report 0209 (`Task0209ScanWithLayerTest` 5, `Task0209OneReadingTest` 4, red on `next`; rules-only replays of 104 v6d PDFs, original and layered).

### LV-292

**A card's security code left uncovered (detection missed it) was held by no net in the final check: OCR reads nothing in its boxed cell, and the check's own vision prompt had no CVV type (leak path)**

- Severity: high (a locked value delivered uncovered whenever detection misses it). Status: FIXED (0217). Area: 01 detection.
- Sources: A's 0216 (QUEUE-A 4 Dec 18:02 and 18:14): 14 leak traps through the whole final check at BEFORE_KEEPING with the trap's finding taken away (`REPLAY_MISS`); 13 held, the card-auth CVV (`733367657253-02`) kept both times. Task 0217 (design chat 18:15).
- Cause: 0195 gave detection's vision (prompt v5) the CVV type but left the final check's own prompt (`second-check-vision-v2`) without it, to keep that task small; `SecondCheck` skipped a CVV item (`plausible`: CVV false, no code). OCR reads the boxed "Security Code" cell as nothing, so neither the rules nor the OCR re-read can hold it.
- Fix: `second-check-vision-v3` = v2 plus v5's CVV line (`backend/securedoc-ai/src/main/resources/second-check-vision-v3.txt`, `VisionModelAdapter.SECOND_CHECK_VERSION`); `SecondCheck` has a CVV code and a 3 or 4 digit shape; the item is judged by `VisionFindings.decideModelBox` as every kind.
- Proof: report 0217 (`Task0217FinalCheckCvvTest` 5, 4 red without the change; A's 14 traps twice live at BEFORE_KEEPING).

### LV-293

**A handwritten contract or owner number (11 or 12 digits) that the final check's vision called a payment card went to a person and was covered as proposed, though no reading held a card number's shape (over-redaction)**

- Severity: high (it blocked the round's target: 2 over-redactions as proposed, a must-not value covered). Status: FIXED (0220 for the card reading, 0221 for the ID reading). Area: 01 detection.
- Sources: B's shared benchmark (QUEUE-B 4 Dec 21:26 and 22:02): v6-05 `732253320587-02` p1 held 2 CARD boxes (`CHARACTERS_UNSURE`) at BEFORE_KEEPING on the member and contract numbers. Task 0220 (design chat 22:11); task 0221 (design chat 22:52: in 2 of 6 v3 runs the model calls the owner number an ID).
- Cause: the final check's vision (`second-check-vision-v3` and v2 alike: 3 of 3 live runs on v2) reads the handwritten "Contract #:" (12 digits) and "Owner no." (11 digits) as `CREDIT_CARD_NUMBER`; OCR reads no words in either box, so `VisionFindings.decideModelBox` sends both to a person as `CHARACTERS_UNSURE`. Not 0217's CVV line.
- Fix: `SecondCheck.cardWithoutACardShape`: a card item whose own characters hold a digit, with no card shape (13 to 19 digits, Luhn) in those characters or in the page's words in its box, is no hit. Blank characters stay held (a card OCR can't read and the model couldn't spell out). `SecondCheck.idUnderAnotherNumbersLabel` (0221): an ID item under another number's own label (closed list), with no ID label word and no SSN, ITIN or card shape in either reading, is no hit.
- Proof: report 0220 (`Task0220CardNoHitTest` 7, 1 red without the change; `Task0221IdUnderAnotherLabelTest` 7, 3 red without the change; the page live; A's 14 traps once after each).

### LV-294

**A vision item whose box could not be built (outside the page or no size) stopped the whole document (LV-REV-006) instead of sending its page to a person**

- Severity: medium (fail closed: nothing was delivered, but a case stopped and could not be worked). Status: FIXED (0222). Area: 01 detection.
- Sources: B's v6 re-run of 5 Dec (`20261205-044118`, QUEUE-B 00:15): v6-16 failed at the vision step with `LV-REV-006` from `FindingLocation.BoundingBox`; the log has no stack trace. Task 0222 (design chat 5 Dec 00:19, option a).
- Cause (likely): `VisionFindings.ownCharactersNear` (0198) joined a row's words in text order and took the first word's left to the last word's right. A row read twice (task 0099 adds the page's stored text after OCR's) can put a later word left of an earlier one, so the box was below zero wide.
- Fix: (1) the run's box is the union of its words. (2) The net: in `VisionFindings.of`, an item whose box cannot be built is left out and its page gets one page check for a person (`UNREAD_PAGE`, cause `LV-REV-006`, `VisionFindings.BOX_NOT_VALID`), logged as `VISION_BOX_NOT_VALID` (page and kind, no value); the page's other items are kept.
- Proof: report 0222 (`Task0222VisionBoxNeverStopsTest`).


### LV-295

**A reader that reads a passport's MRZ line as one word (docTR) gave an unsure MRZ date of birth the box of the whole line, so accepting it covered the passport number (over-redaction)**

- Severity: high (round 9 proof 2 for 0224: 2 over-redactions as proposed with the python reading, 0 with Standard). Status: FIXED (0224). Area: 01 detection.
- Sources: B, QUEUE-B 5 Dec 08:06 (`--quick --reading python`, docTR on cpu): v6d-24 `464715447455-03-passport` and v6-14 `584130093536-05-passport` p1, the MRZ passport number (kind off) under the `DATE_OF_BIRTH` box from `own-label-rule-mrz`. Traced by C (QUEUE-C 08:15); rule by the design chat (QUEUE-C 08:20).
- Cause: docTR reads the MRZ line as one word, and its character count moves with the image (43, 44 or 45). Not 44: the date is `CHARACTERS_UNSURE`, `resolveMrzBox` gives nothing, and the box was the union of the date's words, which is the whole line.
- Fix: `FindingLocationMapper.mrzDateInWholeLineWord`: the date in one word holding the whole line is boxed by its share of 44 printed characters, widened by the count error, held inside characters 11-20; reaching the number or the sex, no box (a person places it). The passport number and lines read as several words keep the rule before.
- Proof: report 0224 (`Task0224MrzWholeLineWordTest` 5, 2 red without the change; both passports replayed with docTR: date covered, number not).


### LV-296

**A vision box on the wrong words could let a value go through a rule-out at the box, and a person's dismissal of a page check stopped the check before keeping from reading that page again**

- Severity: high (leaks with vision models that box values rows away: gemma3:12b-it-qat 11/14 and mistral-small3.2:24b 11/14 leak traps before the fix). Status: FIXED (0225). Area: 01 detection, final check.
- Sources: task 0225 (model swap), C's leak-trap runs of 5 Dec; rules by the design chat (QUEUE-C 11:05, 12:20, 13:08).
- Cause: (1) the model's own characters were not used to place its item, so a box rows away was decided on the wrong words; (2) a box on a cover was taken as that covered value whatever the model read; (3) a dismissed page check counted as a page finished by a person (0119), so the check before keeping skipped it.
- Fix: placement by own characters; where they stand nowhere, the box is trusted only on the same value (a shared run, no other digit, or a cover carrying that value's characters), else the page is held; a dismissed "not placed" page check no longer finishes its page (its own cause is let stand on the re-read). Round 10 (design chat 13:40, not built): such an item should not be dismissable with one click in Review.
- Proof: report 0225 (14 leak traps 14/14 with both models; application tests 915 run, 0 failed).
- Follow-up 0225b (A's replay 5 Dec 18:49): the model's word for a black bar ("BLOCKED OUT") counted as a value through the O/I/L lookalike mapping and held 6 pages with today's models; only a text with a real digit counts now (report 0225b).


### LV-297

**With the Python reading on, the covers carried another stretch of text as "their value's characters", so the final check held pages ITEMS_NOT_PLACED; and a value only the Python reading reads on the finished page was "not placed"**

- Severity: medium (fail closed: no leak, 11 pages held without need in B's Qwen `--quick --reading python` of 5 Dec, Review 16 of 60). The same wrong characters also fed the redaction's own search for a covered value left in the output (the covers themselves are placed by box). Status: FIXED (0228). Area: 01 detection (redaction, final check), 0218 reading.
- Sources: design chat QUEUE-A 15:22 and 15:45; A's analysis QUEUE-A 15:23 and 15:52 (round `20261205-192632`).
- Cause: (0) 0218 runs the Redact step with the standard reading, and `readFoundValues` read the covered values again with it, while Find had taken each finding's offsets from the Python reading's text. (2) The final check reads the finished page with the standard reading only, so a vision item whose characters Tesseract misreads (handwriting) but docTR reads had nowhere to stand.
- Fix: (0) the covered values are read with the reading Find used (`DocumentRedactionService.withFindReading`). (2) Under PYTHON the final check also reads its vision pages with it, and such an item is placed and decided on those words (a readable value is held as itself). The burn and the final check's own rules stay on the standard reading. (1') of the design chat (a cover's characters within one digit) is not built: wait for the replay.
- Proof: report 0228 (`Task0228CoveredValuesReadingTest` 4, `Task0228FinalCheckOtherReadingTest` 8, each with its red side).


### LV-298

**A date of birth under a misread caption ("Dare of Hirth") was dropped under the label of something else on every path and delivered readable**

- Severity: critical (a leak in the owner's v6e run on `next` `fbc50f62`, 5 Dec 18:00, no Review). Status: FIXED (0229). Area: 01 detection (own-label rule, vision, final check).
- Sources: A's scoring of the owner's run and the replay (QUEUE-A 18:41, 18:44): v6e-16 `580889611070-01-auto-ric.pdf` p1, DATE_OF_BIRTH; fix (a)+(b) by the design chat (QUEUE-A 19:04).
- Cause: the fax OCR (Tesseract and docTR alike) read the caption "Date of Birth (mm/dd/yyyy)" as "Dare of Hirth", so the value had no own label, and "VIN", the caption below it, claimed it: `OTHER_LABEL`, dropped. The AI's proposal and the vision item (the model's own label "Date of Birth") were dropped the same way, since the model's own words only lift a `LABEL_NOT_RECOGNISED` decision (0184), and the final check's rules dropped it too.
- Fix: (a) `OwnLabelRule.nearMiss`: a near miss of the kind's own label at the value's own label place sends a valid value to a person (`LABEL_NOT_RECOGNISED`) instead of a drop, in the rules, the proposals and the final check. (b) `VisionFindings.ownLabelOverAnother`: the vision model's own label over the page's `OTHER_LABEL` drop sends the item to a person (`TWO_LABELS_CLAIM`), in detection and the final check.
- Proof: report 0229 (`Task0229LabelNearMissTest` 13, 4 red with the rules switched off; the v6e-16 page replayed).


### LV-299

**With the Python reading on, the final check's rules searched only Tesseract's words on the finished page, so a value only docTR reads could be left readable without a hold**

- Severity: high as a gap (fail open on a value Tesseract misreads but docTR reads; none seen in a scored leak yet). Status: FIXED (0232). Area: 01 detection (final check), 0218 reading.
- Sources: design chat QUEUE-A 22:33 ("the final check reads with both readers when PYTHON is on").
- Cause: 0228 (2) used the Python reading in the final check only to place vision items; the check's own rules ran on the standard reading alone.
- Fix: under PYTHON, every page the final check reads again (before review and before keeping) is read with both readings and its rules run on each; a value is held when either reading finds it left readable, held once where both do. The standard reading's holds stand whatever the Python reading says; a failed Python reading leaves them as they are. The standard platform is unchanged (one reading).
- Proof: report 0232 (`Task0232FinalCheckBothReadersTest` 6, 3 red without the change).


### LV-300

**v6e over-redaction (B's overnight benchmark, 5 Dec): a cover cut the row above, an ID card's discriminator held under the model's label of another row, a passport number taken for a routing number and its MRZ line for a cheque line; and the scorer counted readings, not covers**

- Severity: medium (over-redaction, no leak: v6e 1 before review / 7 as proposed, v6d 0 / 1, v6d-layered 0 / 1). Status: FIXED (0235). Area: 01 detection (vision, own-label rule, final check), 0218 reading, scorer.
- Sources: B's overnight benchmark (QUEUE-B 22:21, 23:10, 23:11); A's analysis (QUEUE-A 22:52); owner's OK and the design chat's spec (QUEUE-A 23:18).
- Cause and fix: (1) a text finding merged with the vision model's cell box took the union, a row tall on a tilted scan: the cover stays in the reader's words' row band. (2) 0229 (b) held a value whose page label stands exactly before it while the model gave the next row's label: dropped as before. (3) a strong shape under another sensitive kind's caption on the line above went to a person: that kind's. (4) a check-line item on part of a passport's MRZ line: dropped. (5) the reading service refused connections past Python's default backlog of 5 (not proven): queue 64, and the fallback line names the exception's class. Scorer: look-alike folding for must-not values, one place per occurrence, `reading differs` in its own row.
- Proof: report 0235 (application tests `Task0235*` 16, 6 red without the change; scorer tests 50; reading service tests 15).


### LV-301

**Review holds the rules could settle: a passport's printed date of birth under a misread caption, and an SSN labelled "SS.N."**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0236). Area: 01 detection (own-label rule).
- Sources: B's Review list (QUEUE-B 23:25); A's Review causes (QUEUE-A 00:05), from replays with the AI off.
- Cause and fix: (1) v6d-08, v6d-14, v6d-24: OCR read the caption "Date of birth" as "Date ofl birth", the printed date was dropped and the final check held it `LEFT_READABLE` (v6d-24's MRZ date also held, its line read as 43 characters): a printed date exactly equal to the MRZ's checked date of birth is covered, and settles the MRZ date as 0179's printed date does. (2) v6e-10: "(SS.N.)" after the SSN was no label (`STRONG_SHAPE_NO_LABEL`): a label word's full stops do not change it. (3) v6e-21 (design chat 6 Dec 00:17): a strong SSN under a caption OCR read "Employee'ssocials security number": covered when a strong shape and a one-letter near miss of "social security number" agree.
- Proof: report 0236 (`Task0236MrzDateAgreesTest` 4, 2 red without the change; `Task0236LabelFullStopsTest` 3, 1 red; `Task0236SsnCaptionNearMissTest` 6, 2 red).


### LV-302

**The final check held a value Find had already covered when its own vision box sat a row off the cover or two rows tall**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0242). Area: 01 detection (final check).
- Sources: B's round on 0235 + 0236 (QUEUE-B 6 Dec 01:04: final-check `CHARACTERS_UNSURE` holds); A's cause 6 (QUEUE-A 01:50, live replays); design chat 6 Dec 01:35 (approved with guards 4 and 5).
- Cause and fix: 0197's `onACoveredValue` needs half the cover inside the box. v6-16's box was a row higher (a third inside); v6d-19's was two rows tall, over the next row's field code "1". `SecondCheck.onItsOwnCover` takes such a box as the covered value only under five guards: same-kind cover, the kind's own label, no digit but field codes in the box, the model's characters equal to the covered value, and those characters nowhere readable on the page. It holds less, so it counts only after B's full round (0 leaks, 14 of 14 traps).
- Proof: report 0242 (`Task0242OwnCoverTest` 8, `Task0242OwnCoverReadTest` 3; the v6-16 case red without the change).


### LV-303

**A passport's printed date of birth in words with an O or an l in the month ("OCT", "Jul") never agreed with the MRZ, so a short MRZ line's date went to Review**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0241). Area: 01 detection (own-label rule, MRZ).
- Sources: B's Review list (v6-14 passport, MRZ date of birth `CHARACTERS_UNSURE`); A's open cause in report 0236 ("a test with the same layout agrees and covers").
- Cause and fix: the MRZ line was read as 43 characters, so its date of birth needs the printed date to agree (0179, 0236). Reading look-alikes as digits turned the month word "OCT" into "0CT", so the printed date was no date. Now only a date part made of digits and look-alikes alone is read that way (`OwnLabelRuleReader.lookAlikeDigits`). It covers more: the agreement only settles a date that two printed places give alike.
- Proof: report 0241 (`Task0241MrzMonthWordsTest` 3, 2 red without the change).


### LV-304

**A card number OCR read with "11" as "H" was no card on the page, so Find dropped the vision model's reading and the final check held it**

- Severity: low (Review, no leak: the final check held it). Status: PARTLY FIXED (0243). Area: 01 detection (vision).
- Sources: B's round `20261206-061450` (v6e-16 card authorisation p1, final check `SHAPE_NOT_VALID`); A's live replay (6 Dec 02:37).
- Cause: OCR read the card number's "11" as "H". The model read all sixteen digits (checksum passes), but the page's words were no card, so the item was dropped `SHAPE_NOT_VALID`. 0190's misread lift needs the kind's own label on the page and the same length.
- Fix (0243): an "H" where the model read "11", everything else the same, is the one misread (`VisionFindings.twoDigitsReadAsOneLetter`). The page's label stands **after** the value and is misread ("(Credit Carch #)"), so the lift still finds no own label: that half is C's generic label work (0244, design chat 02:36). Both are needed for v6e-16.
- Proof: report 0243 (`Task0243TwoDigitsReadAsOneLetterTest` 3, 2 red without the change).


### LV-305

**0242 cleared a shifted box on its own cover only when the model re-read the covered value; it mostly writes a placeholder**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0246). Area: 01 detection (final check).
- Sources: B's round on `d262a151` (QUEUE-B 6 Dec 03:16: v6d-19 and v6-16 still held with 0242 in); A's live replays (03:20-03:24).
- Cause and fix: the final check's model gave no characters, or "XXXX-XX-XX", for the covered date of birth, so 0242's guard 4 (its characters are the covered value) refused it. Characters without a digit are a placeholder, no value: guard 4 passes, guard 5 is run on the covered finding's own value (design chat 03:38), and guards 1-3 (same-kind cover, own label, no digit in the box but field codes) still decide. It holds less, so it counts only after a full round (0 leaks, 14 of 14 traps).
- Proof: report 0246 (`Task0246PlaceholderOwnCoverTest` 6, 2 red without the change; two cases of `Task0242OwnCoverTest` changed on purpose).


### LV-306

**A letterhead's "City, FL 12345" read as "City, PL 12345" made the ZIP code a licence number (misread-only label "PL")**

- Severity: medium (over-redaction where licence numbers are on; not seen in B's rounds, where that case had them off). Status: FIXED (0247). Area: 01 detection (own-label rule).
- Sources: A's live replay of v6e-05's timeshare purchase p1 with licence numbers on (6 Dec 03:11): the final check held the ZIP code `LEFT_READABLE`; design chat 03:38 (P5 approved).
- Cause and fix: "pl" is a misread-only licence label (0178), allowed before a value on its row. After a word ending in a comma, before a ZIP-shaped value (5 digits or 5-4), it is an address's state: no licence label (`OwnLabelRule.addressState`). A card's "PL 123456789", and a real "DL", still label a licence. It covers less, so it counts only after a full round.
- Proof: report 0247 (`Task0247AddressStateNoLicenceLabelTest` 2, 1 red without the change).

### LV-308

**The final check held a page whose answer looped on its own covered value, written "XXXX" (v6-18, READ_IN_PART every round)**

- Severity: medium (Review rate: one case held in every round since 5 Dec 14:18; no leak). Status: FIXED (0249), pending the full proof. Area: 05 redaction (final check), 04 vision.
- Sources: C's look at B's round logs and a live replay of v6-18's credit authorisation p1 (6 Dec 04:00): before keeping, the model listed the covered credit score as "XXXX", one box on its cover, 77 times to the 4096 limit; asked again, nothing more. Design chat: proposal P-C1 (QUEUE-C 04:00).
- Cause and fix: 0190 holds every page whose answer looped (v6d-09: a handwritten code stayed readable). The adapter now names the looped items when each is a placeholder and the second asking was read in full; the final check reads such a page in full only where each looped item lies over half or more of its own kind's cover and is on its own cover by 0242's guards with 0246's placeholder rule, and every other item of the answer touches a cover (design chat 04:42). Any other loop: as before.
- Proof: report 0249 (`Task0249PlaceholderLoopTest` 12, red without each condition; 3 `VisionModelAdapterTest` cases).

### LV-309

**A passport number the model reported as an ID was typed a licence with passport numbers off; the MRZ row's start read inside one word was "nowhere"**

- Severity: medium (over-redaction: the held passport number was covered when accepted; Review holds). Status: FIXED (0240). Area: 01 detection (final check).
- Sources: B's rounds (v6e-30's passport number covered as a licence; `ITEMS_NOT_PLACED` on v6e-30); A's replays (6 Dec 01:44, 03:06, 04:50); design chat 04:42 (P1 approved).
- Cause and fix: the model does not tell a licence from a passport (one kind, GOVERNMENT_ID), so with passport numbers off the final check typed the item a licence and held it. It is a passport number when the model's label and the page's label for the box (left on its row, else the row directly above) both name only a passport, the value has a passport's shape (6 to 9 characters, at most two letters, in front) and no licence word stands on those rows (`VisionFindings.passportByLabel`): off, no hold. And the model's "number + country" of the second machine-readable row stands inside the row OCR reads as one word: with passport numbers off it is found, not nowhere, also when only the other reading has the row (`VisionFindings.mrzSecondLineStartOn`, `SecondCheck.nowhereOn`); 0199 then decides as before. It holds less, so it counts only after a full round.
- Proof: report 0240 (`Task0240PassportTypedByLabelTest` 5, 3 red without the change; `Task0240PassportLabelTest` 3).


### LV-310

**A contract's sale date under "Sales Date" went to a person as a date of birth (the model took "DOB" from another row), and accepted it was covered**

- Severity: medium (over-redaction when accepted). Status: FIXED (0250). Area: 01 detection (final check, vision).
- Sources: B's rounds on `d262a151` and `9cdc31fc` (QUEUE-B 6 Dec 03:25, 04:21: v6e-09's timeshare purchase, `TWO_LABELS_CLAIM`, seen twice); design chat 04:42.
- Cause and fix: the page reads "Sales Date" directly before the value (another label, OTHER_LABEL); the final check's model labels it "DOB", so 0229 (b) sent it to a person. 0235 (2) did not apply: that reading did not show "DOB" exactly on another row. Another date's label read exactly, directly before the value on its own row, with no date-of-birth label word on that row, now makes a date of birth's claim no claim (`OwnLabelRule.namedOtherDateBefore`). It covers less, so it counts only after a full round.
- Proof: report 0250 (`Task0250SaleDateNoBirthClaimTest` 3, 1 red without the change).

### LV-311

**A strong SSN after "Social Socurity #" went to a person: 0236's near miss knew only "social security number" (v6e-05)**

- Severity: low (Review rate; no leak). Status: FIXED (0251). Area: 01 detection (own-label rule).
- Sources: A's live replay of v6e-05's timeshare purchase p1 (6 Dec 03:11, request to C 03:12); B's round 093016 (still STRONG_SHAPE_NO_LABEL); design chat 05:42 (P-C2 yes).
- Cause and fix: 0244's generic one-letter-off rule leaves SSN and ITIN to 0236, whose near miss was "social security number" only. "social security" now counts too, as the end of the words before the value or of the caption above; a strong dashed shape is still needed.
- Proof: report 0251 (`Task0251SsnCaptionNearMissTest` 5, 2 red without the change).

### LV-312

**The final check held a page "items not placed" when its model wrote a covered score as "Model FICO 8" (v6e-20)**

- Severity: low (Review rate; no leak). Status: FIXED (0252), pending the full proof. Area: 05 redaction (final check).
- Sources: A's live replay of v6e-20's credit authorisation (6 Dec 03:09, P4); design chat 05:42 (P4 yes, C takes it).
- Cause and fix: the model's characters for the covered score held no score and stood nowhere on the page, on the cover of a value they do not share a run with, so the page was held ITEMS_NOT_PLACED. A credit-score item without a three-digit run is now an item without characters, decided as those are.
- Proof: report 0252 (`Task0252ScorelessCharactersTest` 4, 1 red without the change).

### LV-313

**0252 held a readable "FICO 8" in a Model column as a credit score (v6d-23)**

- Severity: low (Review rate; no leak). Status: FIXED (0253; design chat 07:40 P-C3 yes), pending the full proof. Area: 05 redaction (final check).
- Sources: B's final run on `462977a5` (v6d-23 `03-credit-auth` p1 held); C's live replay 6 Dec 07:16.
- Cause and fix: the final check's model gave a CREDIT_SCORE item labelled "Model" with characters "FICO 8". 0252 erased characters without a three-digit run before every decision, so `VisionFindings.noScoreEither` could not drop it and the box, empty of OCR words, was held `CHARACTERS_UNSURE`. 0252 now applies only to the "nowhere" test (`SecondCheck.nowhereOn`).
- Proof: report 0253 (`Task0253ScorelessOnlyNowhereTest` 3, 1 red on 0252's code).


### LV-315

**0246 left two covered dates of birth held: a box measured without its margin, and a card label OCR glued to its field code**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0254). Area: 01 detection (final check).
- Sources: B's rounds (v6-16 and v6d-19 final-check CHARACTERS_UNSURE with 0246 in); A's replays on `6570e43f` (6 Dec 05:51); design chat 07:40 (P6, P7 approved).
- Cause and fix: v6-16's second applicant: the model's box over the cover held 23 % of it, under guard 1's 25 %; the final check reads boxes with a margin (`VisionFindings.widened`), with which it holds 46 %. Guards 1 and 3 now read the widened box (guard 3 can only hold more there). v6d-19: the model's two-row box takes in the label OCR read as one word "3D0B" (field code "3" glued to "DOB" read "d0b"); guard 3 took its digits for a value. A field code glued to the kind's own label is now a label (`OcrLabelBinding.digitBesideFieldCodesIn(page, box, type)`); another kind's label or any other digit: held. It holds less, so it counts only after a full round.
- Proof: report 0254 (`Task0254OwnCoverWidenedTest` 4, 2 red without the change).


### LV-316

**A later part of a passport's MRZ row 2, read by the model as an ID, stood "nowhere" (v6e-05)**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0255). Area: 01 detection (final check).
- Sources: B's final run (`105713`: v6e-05's passport ITEMS_NOT_PLACED); A's replay (6 Dec 03:0x); design chat 07:40 (P8 approved).
- Cause and fix: the model reported the row's later part (check digit, sex, expiry: 9 characters) as an ID; OCR reads that part as one word with fillers, so the model's characters were only its start and stood "nowhere", the box partly on the row's covered date of birth (another value's cover): `ITEMS_NOT_PLACED`. With passport numbers off, an ID item's characters (at least six) that start one word of a passport's MRZ row 2, under its first row, are found (`VisionFindings.mrzSecondRowWordStartOn`, in `SecondCheck.nowhereOn`), as 0240 does for the row's start; the rules after decide as before. It holds less, so it counts only after a full round.
- Proof: report 0255 (`Task0255MrzRowWordFoundTest` 2, 1 red without the change).

### LV-317

**The case-field check held a case whose contract number OCR read with a colon between its groups (owner's test, F1)**

- Sources: the owner's test 6 Dec 10:00 (v6e-02 upgrade page, a scan: "Contract number doesn't match"); design chat 11:30 (F1) and 11:33 (value first); A's one-page reading, AI off, CPU docTR (11:5x).
- Cause and fix: OCR read every digit of the new contract number, printed in groups of four, but put a colon after the second group. The value-first match joined pieces only across spaces, dashes, dots and slashes, so it failed; the own place under "Contract No." was then the traded-in contract's number (the first own place read decided at once), so DIFFERENT. Now any separator joins a value in the field check (`LooseValues.placesAcrossAnySeparator`), every own place is read before deciding with a DIFFERENT one winning, and a qualified label (Traded-In, Previous, ...) counts only when the document has no plain one: `dom/casefield/check/CaseFieldDocumentCheck.java`, `dom/casefield/check/LooseValues.java`.
- Also (owner 11:33 step 2; design chat 12:27): a value of the same length 1 or 2 characters off anywhere is Close when no own place decides; how a Close is treated is a fixed rule (owner 13:45, Q1 = A; the setting of 12:47 is removed): a Close of any field passes only when another field matches on the same document or a typed document of the case matches it (design chat 14:38; before, a Close of a field other than the Primary passed unconfirmed).
- Proof: report 0257 (`Task0257FieldCheckValueFirstTest` 16; 3 red on the old code, 2 more red without Close anywhere; `CaseFieldDocumentCheckTest.aMemberNumberCloseWithNothingToConfirmItHolds` replaces the test that expected an unconfirmed Close to pass).


### LV-318

**A covered SSN last four reported by the final check's model as "XXXX" over its label was held (v6e-05's upgrade page)**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0260). Area: 01 detection (final check).
- Sources: B's evening round on `test/r10-evening` (v6e-05 final-check CHARACTERS_UNSURE, 2 items); A's replay on `57056166` (6 Dec 17:07); A 03:10 (P3), design chat 04:42 (P3 yes).
- Cause and fix: the last four were covered in Find. The final check's model reported them as "XXXX", its box over the label "Social Security No. on file, last 4 digits:" and the cover; OCR read the cover as an unsure word, so CHARACTERS_UNSURE. R2 (a label beside a cover is that covered value's label) was not tried, because "XXXX" counted as characters, and would have said no to "No.", "on file" and the "4" of "last 4 digits". Now characters with no digit are none for R2 and R7 (as 0246 reads a placeholder), and R2 takes a label's phrase words (number word, "on file", "last N digits") as no value. It holds less, so it counts only after a full round.
- Proof: report 0260 (`Task0260PlaceholderOwnLabelTest` 7, 2 red on the old code); replayed twice on the page: no hold, the last four covered.


### LV-319

**The tail of a passport's second MRZ row, reported as an ID, was held with passport numbers off (v6e-05's passport)**

- Severity: low (Review, no leak, no over-redaction). Status: FIXED (0261). Area: 01 detection (final check).
- Sources: B's evening round on `test/r10-evening` (v6e-05 final-check CHARACTERS_UNSURE); A's replay on `57056166` (6 Dec 17:07); A 17:20 (P11).
- Cause and fix: the final check's model reported the row's part after the date of birth (check digit, sex, expiry, check digit) as an ID. 0255 finds it on the platform reading, where it is one long word, but that word's centre lies outside the model's box, so the box held no words and the licence standing in for the ID (passport numbers off) was held CHARACTERS_UNSURE. With passport numbers off that exact part is no value (`VisionFindings.mrzSecondRowTail`). It holds less, so it counts only after a full round.
- Proof: report 0261 (`Task0261MrzRowTailTest` 2, 1 red on the old code).

### LV-320

**The owner's test ran with the reading service not running, every page read the standard way, and nothing said so (owner's test 6 Dec 17:12)**

- Sources: the owner's test 6 Dec 17:12-18:07 (120 `READING_FALLBACK` with `CONNECT_FAILED`, 17:39-17:40); B's cause 18:0x (the service was a background job of a session that restarted); owner 18:13 (start it, show UP/DOWN, fail fast) and 18:15 (alert, auto-recovery, reporting).
- Fix: the local start script starts the service when it is not running and stops it only when it started it; the app logs UP or a loud DOWN at start; a refused connection is not retried and marks the service down, pages then fall back at once, its health is asked every 30 s and it is used again by itself; the status check `service-reading` and the critical condition "Python reader down" (told after 2 minutes, then Recovered).
- Part 2 (owner 18:43, 18:46: internal only): which reading read each document (`documents.reading`, `reading_fallback_pages`) and the fallback page readings per entity and day (`reading_fallback_days`, migration 107), logged `DOCUMENT_READING`; no customer screen shows them. Support > Status shows the outage in plain words (what it means, what to do).
- Proof: report 0263 (`Task0263ReadingServiceDownTest` 5, `Task0263ReadingServiceCheckTest` 3, `OwnCheckNoticesTest` 2).

### LV-321

**A held vision item's box reached a label or another value, so confirming it covered them (v7x 739905100172 p1 loan number; D2 v7x 739905100430 p1 label)**

- Severity: medium (over-redaction after a person confirms; no leak). Status: FIXED (0265). Area: 01 detection (final check).
- Sources: B's score of the owner's 17:12 run (18:27: the loan number 60 % covered by the held SSN's vision box); design chat 18:42 (1); A's replay 19:04 (430, standard reading: the label "SSN;" inside the held box); design chat 19:12 (yes, with the placeholder guard).
- Cause and fix: the final check held the item with the model's own box, which may start left of the label or run on over a neighbouring value; confirmed, the whole box is covered. The held box is now cut back at its left and right edges past label words and, for an item with real characters, past confidently read words that share nothing with them (`OcrLabelBinding.heldBoxCut`, `SecondCheck.heldBox`); never into the value, never smaller than it (fail closed).
- Proof: report 0265 (`Task0265HeldBoxCutTest` 4, 2 red on the old code).

### LV-331

**A passport zone's number, with passport numbers off, covered as a driver's licence by the final check (v6e-06 `-01-passport` p1, Lambda rounds 20261213-233456 and 20261214-010954)**

- Severity: high (wrong cover of a must-not value when accepted as proposed; no leak). Status: FIXED behind a switch (0390, `zone-row-guard`, off until B's bar). Area: 01 detection (final check).
- Sources: B 21:44 (Lambda round 2); A's 0390 read-only finding 22:05 and proposal; design chat 22:37 (build now, lone fix).
- Cause and fix: `MrzZone.knownLines` marked the number field as covered even when nothing covered it, so 0323 could not explain an item reading the row's start, and the hold then depended on the digits under the vision box (0199/0366). With the switch on, the field is marked only where a confirmed finding reaches it.
- Proof: report 0390 (`Task0390ZoneNumberFieldTest` 2, `Task0390ZoneRowGuardTest` 4; 2 red without the fix).

### LV-323

**The labeller dropped a date of birth under its own "Date of Birth": the next column's header far right on its row ("Mobile") was read as a label after it; and the drop said no reason (ts1w-02 points contract, b1 rerun 215952)**

- Severity: high (a leak as proposed: the value let go). Status: FIXED behind a switch (0368), off until its trial. Area: 01 detection (own-label rule).
- Sources: A's read of the b1 rerun (QUEUE-A 13 Dec 17:33, the trace of round 215952), the design chat's tasks 0367/0368 (17:45), plan accepted 18:45.
- Cause: `OwnLabelRule.afterOnRow` takes the first label word right of the value on its row, however far. "Mobile" stands 0.39 page widths right as the header of the phone below; it became the value's other label, nearer than "Date of Birth" on the line above, and `decide` dropped the weak-shape date. `Outcome.drop()` carried no reason, so the trace showed `reason=null`.
- Fix: (1) behind `securedoc.detection.near-label-after.enabled`, a label after the value counts only within 3 of the value's heights past its right edge (`OwnLabelRule.farRight`). (2) every drop names a `DropReason` (fourth component of `Outcome`; a drop without one is refused).
- Proof: report 0368 (`Task0368NearLabelAfterTest` 4, the main one red without the fix; PoC on 643 cases in `queue/docs/gap-poc/result.md`).


### LV-324

**A CVV under its own "Security code" on a two-column card form was dropped: the left column's "Expiration", far left on its row, was read as its label (fs1w-34, NA-0046)**

- Severity: high (a locked value delivered readable as proposed, with default settings). Status: FIXED behind a switch (0387), off until its trial. Area: 01 detection (own-label rule).
- Sources: B's rerun 13 Dec 20:31 (round 20261214-012543, manager's vision ON), A's cause 20:36, the design chat's task 0387 (20:40).
- Cause: `OwnLabelRule.sameRowBefore` takes the first label phrase left of the value on its row, however far. "Expiration" (another kind's label) stands about 0.4 page widths left; it claimed the CVV (`DROP OTHER_LABEL`) on the rules' and the vision path, and the final check skips a page a person checks.
- Fix: behind `securedoc.detection.near-label-before.enabled`, such a label more than 3 of the value's heights left (0368's `farRight`) yields to the value's own label right above it.
- Proof: report 0387 (`Task0387CvvFarLeftLabelTest` 5, LINE_ABOVE only after C's second look, the main one red without the fix; PoC on 644 cases in `queue/docs/near-before-poc/result.md`).


### LV-325

**A bank account number on the line after its label word, in running text wrapped before the value, was dropped (fs1w 175145: a payoff letter, two customer letters; NA-0047)**

- Severity: high (delivered readable as proposed; the payoff letter's also before review). Status: FIXED behind a switch (0387 part 2), off until its trial. Area: 01 detection (own-label rule).
- Sources: A's read of B's fs1w round 175145 (QUEUE-A 13 Dec 20:40-20:45), the design chat's 0387 scope (20:58).
- Cause: `OwnLabelRule.evidence` reads the value's row before and after, straight above and below it; a label ending the line above, far right of a value that starts its line, is never read (`DROP NO_LABEL`).
- Fix: behind `securedoc.detection.wrapped-label.enabled`, a value starting its line takes its own kind's label ending the line right above it.
- Proof: report 0387 (`Task0387WrappedLabelTest` 5, the main one red without the fix; replay 0 of 644 changed, `queue/docs/near-before-poc/result.md`).


### LV-337

**A foreign ID card's zone not confirmed because OCR misread a check digit or dropped a filler, so the number stayed whole inside a zone word (ts1w-08/21/36/46 stopped by the check of the redacted copy; 0395 group B)**

- Severity: medium (the case stops fail-closed, LV-RED-005; nothing delivered). Status: FIXED behind a switch (0398, `securedoc.detection.mrz-zone-repair.enabled`, default off). Area: 01 detection (rules) and the checks.
- Sources: A's 0395 result (group B, 14 Dec 00:46); design chat 14 Dec 02:00 (0398, lone leak fix); round 20261214-051656 (5 stops of this kind); B's fs1w-10 (round 20261214-041043).
- Cause and fix: the zone check (0291, OCR-tolerant 0302) confirms a zone only when every check digit passes. OCR read the number's check digit 0 as the letter O (ts1w-08), or dropped one filler of the run before line 2's last check digit (ts1w-21/36/46), so no zone was found. The number's copy then stayed inside a zone word, and the check of the redacted copy stopped the case. The repair reads a letter at a check digit's place as the digit it looks like, puts dropped fillers back before a line's last check digit, and pads a TD2/TD3 first line's dropped end fillers. Every check digit must still pass. One setting is read at startup into `MrzZone.repair`, so detection and both checks read a zone alike. With the zone confirmed, a printed date of birth the rules dropped (an unknown caption) is covered when it is exactly the zone's checked date, read day first or month first, with "/", ".", "-" or a space. The stop had hidden two such dates: ts1w-21's "dd mm yyyy", and a control card's "dd/mm/yyyy" with the day 12 or less, which was read month first.
- Not fixed: ts1w-58 (a digit of the number misread: no zone, still a stop) and fs1w-10 (the zone's fillers read as capital letters: no rule can confirm it; NA-0049).
- Proof: report 0398 (`Task0398ZoneRepairTest` 7, 3 red on the old code; `Task0398ZoneRepairDetectionTest` 3, 2 red without the printed-date link; page replays of the 5 cases and 14 control pages).

### LV-339

**A watched-folder file was read from its folder several times at intake: for the gate, for the checksum and for the stored copy, with database work between them**

- Severity: low (a file changed in the drop folder in that window would have been stored under a checksum not its own, and unscanned; the drop folder is IT's own, and a file is taken only once it has settled). Status: FIXED (R28-C2 part 5). Area: 02 intake.
- Sources: A's look on R28-C2 part 1 (19 Dec 17:03, note 1); design chat 17:11 (part 5). Older than R28-C2: the scan was a separate read before it too.
- Fix: the intake gate reads a folder file once, into a sealed work copy (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/intake/accept/IntakeAcceptGate.java:259-281`), and the PDF check, the antivirus, the checksum and the stored original read only the copy (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/UploadDocumentService.java:191-216`, `UploadDocumentService.java:270-281`). A resumed drop's file is copied the same way at the upload. Every other source already arrived as a sealed copy.
- Proof: `UploadDocumentPdfCheckTest.aFolderFileChangedOnDiskAfterIntakeIsStoredExactlyAsScanned`, `IntakeAcceptGateTest.aFolderFileIsReadFromItsFolderOnceAndEverythingAfterReadsItsCopy`, `WatchedFolderBatchTest` (copies made and deleted), `SealedWorkCopyAdapterTest`.

### LV-338

**A state disclosure prints a card number or SSN twice. The platform's reading left the margin copy out, so only one copy was covered and the check of the redacted copy stopped the case (0395 group A: ts1w-02, -13, -19, -20, -31, -37, -39, -53, -58, -59 in round 030002)**

- Severity: medium (the case stops fail-closed, LV-RED-005; nothing delivered). Status: FIXED behind a switch (0395, `securedoc.redaction.same-page-copies.enabled`, default off). Area: 01 detection (redaction step).
- Sources: A's 0395 result (14 Dec 00:46); design chat 14 Dec 02:00 (2: PoC yes; the check stays the last word).
- Cause and fix: detection reads with the platform's (python) reading, which drops the margin line; the check reads the burned page with the standard reading and finds the copy. Before the burn, the covered pages are now read again with the standard reading. A run of its words equal to a value covered on the page (in reading order across lines, as the check finds a value) gets a cover, one per line it crosses. The check runs after, unchanged.
- In the candidate profile the b1 fixes (sideways text, near copy) already take group A from 10 stops to 1 (ts1w-13 in 051656).
- Proof: report 0395 group A (`Task0395SamePageCopiesTest`; replays of the 10 disclosures off/on).
### LV-332

**SSN-shaped business references held for a person and, as proposed, covered as SSNs (ts1w-25 "Confirmation No." and "Customer service reference"; ts1w-02, ts1w-33 "Statement reference")**

- Severity: medium (wrong covers as proposed, Review items; no leak). Status: FIX READY behind the existing switch `other-label-beats-shape` (0313 (a), never trialled) + one language-pack phrase (0392). Area: 01 detection (own-label rule, business holds).
- Sources: b1 round 20261214-000103 (worker report: 2 SSN look-alikes on ts1w-25); design chat 22:37 (0392).
- Cause and fix: a strong SSN shape under another label is held for a person (OTHER_LABEL_CLAIMS); the stand-in reviewer covers it. 0313 (a) lets such a hold go when the label right beside it is a business identifier; "statement reference" was missing from the pack.
- Proof: `queue/docs/0392-poc/result.md` (14 of 14 look-alike holds let go, the 1 true SSN hold stays, covers unchanged); `Task0392StatementReferenceTest` (2, 1 red without the phrase).


### LV-327

**A card printed again sideways in the margin, read there with one digit wrong, stopped the case at the output check in every round (ts1w-13, LV-RED-005)**

- Severity: high (a case stopped every round; batch 1's blocker; no leak: the output check stops it). Status: FIXED behind a switch (0380), off until its trial. Area: 01 detection (copies of a found value).
- Sources: the near-card PoC (`queue/docs/0348-poc/nearcard-result.md`), A's 0389 (`queue/docs/0389-ts1w13.md`), the design chat 13 Dec 21:36.
- Cause: the detection reading read the margin copy with one digit wrong and a colon, so the exact-copy rule (0298) never matched it; the output check's own reading read it right and found the card's digits in the output.
- Fix: behind `securedoc.detection.near-card-copy.enabled`, a run of digits on the page with a proven card's digit count and exactly one digit different is that card, covered with it (`NearCardCopies`).
- Proof: report 0380 (`NearCardCopiesTest` 9, `NearCardCopiesDetectionTest` 2, the switch-on one red without the call).

### LV-328

**A card number under its own card label whose check digit fails (one misread digit, or an issuer the rules don't know) went to a person, or was not read at all (spec PAN-ADR-002 and ADR-005; 0381 PAN-0 audit (c))**

- Severity: medium (Review cost and an unread card when the issuer is unknown; the output check stops a delivered copy). Status: FIXED behind a switch (0382), off until its trial. Area: 01 detection (own-label rule, the rules' reader).
- Sources: A's PAN-0 audit (`queue/docs/0381-pan-audit.md`, row (c)), the design chat 13 Dec 20:04 and 21:20.
- Cause: the card shape needs a passing check digit; under its own label a failing one is SHAPE_NOT_VALID (a person), and the rules' reader skipped a failing run with no known issuer.
- Fix: behind `securedoc.detection.labelled-card-fails-luhn.enabled`, such a run of 13-19 digits under its own card label is covered as read (`OwnLabelRule.cardUnderItsLabel`), and the reader reads it when a card label is on the page.
- Proof: report 0382 (tests since renamed `CardUnderItsLabelThatFailsItsCheckTest`, `LabelledCardThatFailsItsCheckTest`).
- **Check 1 §8.5 (owner 15 Dec 11:30, the card rule): the switch is gone and the rule is built in, narrowed.** The reader always reads a failing run when a card label is on the page. Under its own card label, the run is covered as read only with damage (a character inside it that is no digit: `OwnLabelRule.damagedCardRun`). A clean all-digit run of 13-19 digits that fails the check (17 and 18 included) goes to a person. This is the opposite of the switch for both kinds of run.
### LV-329

**A partial date of birth under its own label ("Date of birth: May 1985", "XX/XX/1985", a year) was not read, or went to a person (spec DOB-ADR-002)**

- Severity: low today (0 cases on ts1w, fs1w and v6*; dob1 holds 3). Status: FIXED behind a switch (0378), off; not for a round before Wednesday (design chat 21:25). Area: 01 detection (own-label rule, the rules' reader).
- Sources: A's PoC `queue/docs/0378-poc/result.md`, the design chat 13 Dec 20:40, 21:43 (pkg/DOB-1).
- Cause: the date-of-birth shape needs a whole calendar date; the reader proposes whole dates only.
- Fix: behind `securedoc.detection.partial-date-of-birth.enabled`, a partial date under its own date-of-birth label is covered as read (`OwnLabelRule.partialDateUnderItsLabel`), and the reader proposes such runs.
- Proof: report 0378 (`Task0378PartialDateOfBirthTest`).

### LV-330

**A date of birth under a clear label that OCR could not read, boxed at its own words or ink, always went to a person (spec DOB-ADR-003)**

- Severity: low (Review cost, never a leak: the item is boxed and held). Status: FIXED behind a switch (0377), off; not for a round before Wednesday (design chat 21:25). Area: 01 detection (the OCR field guard).
- Sources: A's PoC `queue/docs/0377-poc/result.md` (2 of 2 measured boxes hold the true value whole, 0 touch a must-not), the design chat 13 Dec 21:43 (pkg/DOB-1).
- Cause: every field-guard item is placed for a person, whatever its place proves.
- Fix: behind `securedoc.detection.unreadable-date-of-birth.enabled`, a date-of-birth item placed by `UNREADABLE_AFTER_LABEL` is covered at that box (`SensitiveDataDetectionService.unreadableDateOfBirthCovered`).
- Proof: report 0377 (`Task0377UnreadableDateOfBirthTest`).

### LV-334

**A cover's glyph margin reaching over a tenth of the value on the next row (ts1w-39 Oregon licence: the date of birth's cover over the document discriminator, 3 of 4 b1 scorecards)**

- Severity: medium (wrong cover; no leak). Status: FIXED behind a switch (0394, `cover-margin-trim`, off; pkg/DOB-1). Area: 01 detection (finding boxes).
- Sources: A's 0393 PoC (`queue/docs/0393-poc/result.md`, the Oregon DD's path); B 22:54 (the scorer's line is a tenth of the area, on purpose); design chat 22:57 (add to pkg/DOB-1, own switch).
- Cause and fix: OCR's word boxes were taller than the card's row pitch, and the cover adds a 0.002 margin all round; the margin's top and bottom now stop at a word of another row across the value's width, never inside the value's own words.
- Proof: report 0394 (`Task0394CoverMarginTrimTest` 3); replay `queue/docs/0394-poc` (94 of 890 covers trimmed, 0 true values less covered).


### LV-336

**A signing date covered as a date of birth under a control notice's sentence "no Social Security number, date of birth or bank information appears on this page" (ts1w rescission notices, 4 of the 6 signing-date wrong covers in round 18's overnight 60)**

- Severity: medium (wrong cover as proposed; no leak). Status: 3 of 4 reached by the existing `date-of-birth-place` switch (0325 (a), on in the candidate profile as 0363); the 4th FIXED behind a switch (0396, `near-miss-prose`, off; pkg/DOB-1). Area: 01 detection (own-label rule).
- Sources: B's overnight 60 (030002, 00:17); design chat 00:42 (2); A's replays (python reading, AI off).
- Cause and fix:
  - The rule took the sentence's "date of birth" as a column header (COLUMN_HEADER) over the purchaser's signing date. 0325 (a) already drops a label inside running text.
  - On a scan, OCR read it "datc of birth". That is a near miss (0229), so the date went to a person, and as proposed it was covered.
  - With the switch on, a near-miss or one-letter-off label in running text in the row above is no label of a value that another label claims (here the date's own "Date" caption). A value with no other label keeps its person.
  - date-role (0313 (b)) changes none of the 4.
- Proof: report 0396 (`Task0396NearMissProseTest` 5, 2 red checks); replay of the 4 notices, signing dates no longer covered; 14 documents with true dates of birth, decisions identical off and on.
