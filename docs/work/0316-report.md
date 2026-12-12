# 0316 report: one Review stop per case (LV-077)

Asked by: the owner, 9 Dec 2026 15:47, through the design chat (QUEUE-A 15:50), from B's read-only check 0314 (`docs/work/0314-check.md`, item 4). Priority order: 0 leaks and 0 over-redaction are never traded; then less system review and more speed.

## The problem

The final check runs before a case's first Review stop, on a trial file (task 0119). After the review it runs again on the finished file. Picture pages no person looked at are read again there, by OCR and the vision model. Vision answers vary, so a page read clean before the review can be held after it, and the case stops a second time. In A's Lambda ts1w run, 5 of 51 Review cases stopped twice.

## What changed

Behind a new switch, `securedoc.redaction.before-review-reading.enabled` (default **off** until the ts1w proof; STARTUP_SETTINGS `beforeReviewReading=on|off`):

- **Before review** (`DocumentRedactionService.keepCleanPages`): the pages the final check read again on the trial file and found clean are stored, each with a SHA-256 of its page image (as the vision reading sees it). A page counts as clean only when:
  - no reader of the final check held anything on it (rules, OCR rules, the other reading, vision), counted before any held item is set aside for a waiting finding (`FinalPatternCheck.Result.readClean`);
  - the second check held nothing there either;
  - it has no box.
- **After review** (`unchangedCleanPages`): a stored page counts as checked, and so is not read again, only when the finished file has **no burned box** on it and its page image has **the same fingerprint**.
- **Fail closed:** a missing, blank or different record means the page is read again. A failure to store or read the records only means the pages are read again.
- **What stays:**
  - every page with a burned box is read again;
  - every page's text is searched in the finished file;
  - the second vision read of every other page (owner 15:47: no 7 % skip);
  - the second check.
- **Same image:** under a test licence the finished file carries a mark. With the switch on, the trial file is marked the same way, so an unchanged page has the same image in both. The trial file is never kept.
- **Storage:** new table `before_review_page_readings` (changelog **116**, expand only; number posted in QUEUE-A 15:48). It holds page numbers and image fingerprints only, never page text or a value. It is replaced whole per document and erased with the case's files (`StoredFileErasure`).

**Still open in LV-077:**
- A page that had a hold before review, or that changed, is still read again and can still stop the case a second time.
- The `||` that skips the second check when the final check holds pages is unchanged.
- A page taken as checked this way also counts in the audit's `checkedByAPersonBefore=` count (the final check has one set of pages "not to read again").

## Tests

| Test | What |
|---|---|
| `Task0316OneReviewStopTest` (8) | The double-stop case stops once: page 2 is read clean before review and its answer after review would be unusable. On: kept after one review, page 2 not read again, every page's text still searched. Off: the second stop happens as before (LV-077 reproduced). A missing record, a different fingerprint and a blank record: page 2 is read again and goes to a person. A page with a box before review is not stored and is read. A stored page that has a box after the review is read. Under a test licence, the marked finished file matches its marked trial. Real PDFBox redaction and page drawing. |
| `BeforeReviewReadingsPostgresTest` (2) | Migration 116 and the store on PostgreSQL made by the schema step: replaced whole, per document and per entity; the table holds page numbers and fingerprints only. |
| `EraseReplayDrillPostgresTest.theDrill` (extended) | The erased case's page readings are gone, come back with a restore and are erased again by the replay; a live case keeps its own. |
| `OperationsLogLinesTest.task0316_*` (1) | `beforeReviewReading=off` by default, `on` when set. |
| `ReviewedPageStaysTest` (6, unchanged) | Still passes. |

## Commands run

From `backend`, `MAVEN_OPTS=-XX:ActiveProcessorCount=2`, beside A's 0295 proof on the laptop:
- `mvn -o -q -Pdev-build compile -pl securedoc-api -am`: success.
- `mvn -o -q -Pdev-build test -pl securedoc-api -am -Dtest='Task0316OneReviewStopTest,ReviewedPageStaysTest' -Dsurefire.failIfNoSpecifiedTests=false`: one error at first, from the test itself. It ran the finished-file step twice in one test, and the first run had already sent a page to a person. It was split into two tests; no code change. Then 0 failed.
- On a throwaway container (`lexavault-0316-pg`, postgres:16, port 55416, removed afterwards) with `LEXAVAULT_TEST_PG_URL/USER/PASSWORD`: `mvn -o -q -Pdev-build test -pl securedoc-api -am -Dtest='BeforeReviewReadingsPostgresTest,EraseReplayDrillPostgresTest,Task0316OneReviewStopTest,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`: 2, 1, 8 and 15 tests, 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 7,375 references, 0 broken (308 references moved with the code).
- Full verify: `mvn -o -Pdev-build verify`: **BUILD SUCCESS, 0 failed** (domain 212, application 1173, scan bridge 149, infrastructure 440, API 1430; Postgres-only tests skipped there, run above).
- **Data dictionary: not regenerated.** `scripts\Update-LexaVault-DataDictionary.ps1` is refused by this session's permission check (the same as for 0313; asked of the owner in OWNER-QUESTIONS 13:51). Until it runs, CI's `DataDictionaryPostgresTest` fails on the new table.

## Proof (pending)

On the laptop after the 0295 proof (ts1w, both positions of the switch): leaks 0, must-not 0, fewer cases that stop twice, Review not up. The default is chosen from that.

## Maps

- `01-detection/05-redaction.md`: steps 3 and 4.9.
- `REGISTER.md`: LV-077 part fixed.
- `07-case-processing-flow.md`: decision 1.
- `07-retention.md`: what is erased.
- `12-database.md`: changelog 116.
- `11-operations.md`: the setting.

No other product's name or behaviour in code. One schema change, expand only (changelog 116, approved by the owner 15:47). No new dependency.
