# 0314: double vision read and two Review stops (read-only check)

Asked by the owner at 14:07 on 2026-12-09, through the design chat. The code checked is `merge/round12` (`748b80bd`). No code was changed.

The owner's order of priorities: 0 leaks and 0 over-redaction are never traded. After that, less system review and more speed may be traded against each other.

The counts come from A's ts1w run on Lambda (`/tmp/lexavault-0106/20261209-171615/logs/app.log`, 2026-12-09). That run uses next plus 0298, not round 12. Round 12 does not change the vision-read or final-check paths named below. The counts are taken from log lines; no values are shown.

Short names used below:
- `APP` = `backend/securedoc-application/src/main/java/com/securedoc/platform/application`
- `FPC` = `APP/secondcheck/FinalPatternCheck.java`
- `DRS` = `APP/redaction/service/DocumentRedactionService.java`

## 1. Double vision read

**Does the final check read pages again that the finder's vision already read clean? Yes, usually.**

- **The finder's read.** Vision reads only the pages routed to it, from the original file, with the long side at 1400 px. This is `VisionPageReader.read`, `APP/vision/VisionPageReader.java:91-119`. A page is routed to vision when it is unreadable, has a picture region, its text layer and OCR disagree, its OCR confidence is low, or it has handwriting (`PageRouter.java:200-207`).
  - The result is not stored. It lives in a temporary artifact that is deleted once the findings are gathered (`APP/detection/service/SensitiveDataDetectionService.java:300,343-345`).
  - The only trace is the log line `VISION_PAGE_READ ... items=` (`VisionPageReader.java:115-117`).
- **The final check's read.** It runs before review on a trial file (`DRS:271-285`) and before keeping on the real output (`DRS:491-497`).
  - It reads again every picture page: routed to vision, or any page with an OCR confidence (`FPC:173-178`). It also reads every page with under 20 characters of text (`FPC:292-296`).
  - It skips only pages a person finished (`FPC:295`, `DRS:197-217`). It uses nothing from the finder's reads.
- **Is it the same image?** Nearly, on a clean page.
  - A page with no boxes is copied to the output unchanged (`PdfBoxBurnFlatRedactionAdapter.java:123,139-141`), unless it has to be drawn as an image. The final check renders it at the same 1400 px (`SecondCheck.java:399-409`).
  - So on a page the finder read clean, the final check sends vision almost the same picture again.
  - Pages with boxes are burned at 150 DPI and really are different images.

**Counts from the ts1w run:**

| What | Count |
|---|---|
| Finder vision reads | 358 pages (330 documents): 94 clean, 264 with items |
| Final-check vision pages, before review | 13 |
| Final-check vision pages, before keeping | 263 (257 counted once per document) |
| Of those, pages read again in documents with finder-clean pages | at most 47 |
| Of those, pages the finder never sent to vision (OCR-confidence or little-text pages) | 61 |

- About 634 vision calls in all, so a vision-routed page gets about 1.8 calls.
- A finder-clean page gets 2. A page with items gets 2 (its finished image differs). An OCR-only page gets 1, in the final check only.
- Retries (`VISION_ASKED_AGAIN`) are not in these counts.

**Could the final check skip a page the finder's vision read clean, on the same image, without weakening fail-closed? Not without trading leak risk, so I don't recommend it.**

The skip loses one guard: **a second, independent vision read of a handwritten or picture page that no text check can see.**
- The vision model does not give the same answer every time. A's 0298 analysis put 5 of the Review stops down to that.
- On a page with no boxes, the final check's re-read is the only thing that would catch a value the finder's read missed. OCR and text search cannot read handwriting reliably.

What a skip would NOT lose:
- The text and OCR re-read of the finished file (`FPC:273,287,304-309`).
- The output verification: text and objects left, hidden layers, box darkness, annotations, turned text. It fails a document with "Redacted output failed security verification" (`PdfBoxRedactionVerificationAdapter.java:96-127,173,208`; `DRS:464-475`).

A skip would save at most about 47 calls in this run, about 7% of all vision calls. That is speed bought with the one priority the owner does not trade.

**A safe saving.** Pages read clean by the final check **before review** (on the trial file, with no change since) need not be read again before keeping. Each checked document in the ts1w run has its before-review final check (225 runs), but only 13 vision pages were read then. So this saves little now. It would also need the reading stored per page (a schema change, see 4).

## 4. Two Review stops

**The decision of 27 Nov 23:21 ("one review stop per case") is built, except for one known gap.**

- Built in 0119 (`docs/work/0119-task.md:15-21`, `docs/work/0119-report.md:5,22-26`):
  - The final check and the second check run on a trial file before the first stop (`DRS:219-314`, moment `BEFORE_REVIEW`).
  - A page a person finished counts as checked and is not read again (`DRS:197-217`, `FPC:295`).
  - Tests: `ReviewedPageStaysTest` and `StagedPipelinePostgresTest:441`.
- **The gap** (REGISTER LV-077, open, `docs/architecture/maps/REGISTER.md:1040-1046`): after review, picture pages that no person saw are read again before keeping (`DRS:491-497`). If that read holds anything, the case stops a second time (`HELD_FOR_A_PERSON`, then the case gate goes to Review again, `StagedProcessingService.java:930-931,1076-1078`).
- **Count in the ts1w run:** 51 cases went to Review, and **5 of them stopped twice** (two `CASE_FINISHED ... outcome=REVIEW` lines for one case). 44 documents had their before-keeping final check hold pages.
- **What it would take** (no code changed; each change needs the owner's yes):
  1. Store the before-review reading per page, with page, result and an image fingerprint. This is a new table or column through a port like `PageRouteRepository`, so a schema change. Then `DRS` adds pages read clean before review, and unchanged since, to `donePages` (`DRS:491`).
     - This removes the second stop for pages that were already clean. It keeps the read for pages whose image changed when boxes were burned.
     - A box burned onto a page changes its image, so that page is still read. This keeps 0 leaks.
  2. Or decide that a second stop that is about to happen instead goes back to the same reviewer's open session. That is a behaviour decision for the owner.
- Smaller faults seen on the way (both already in REGISTER):
  - `||` at `DRS:494-497` skips the second check when the final check already holds pages.
  - A failure in the trial-file check is swallowed (`DRS:231-236`, LV-078).
- The map entry `docs/architecture/07-case-processing-flow.md:117` still lists the decision under "Decided, not built yet". It is out of date and should be fixed with whatever change follows.

No other product's name or behaviour in code (no code changed).
