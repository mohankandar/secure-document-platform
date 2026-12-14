# Report 0203: scorer by place, and round-8 tidy-ups (8d)

Date: 2026-12-04
Branch: `feature/0203-scorer-and-8d`, from `next` `78786b3b`.
Outcome: **DONE**, to merge into `next` after the pre-merge test.

## Plan check (§12.2)
From `0203-task.md` (design chat 4 Dec 08:47), two items:
1. The scorer judges over-redaction by whether a delivered cover overlaps the value's place on the page, not by whether OCR can read the value on the delivered page. It must never hide a real over-redaction. Re-score the `643c210a` rounds offline and say what changes.
2. 8d: `fix/mask-ssn-last-four-comment`, and the Scan Bridge report line.

What 8d meant was found in the queue:
- `fix/mask-ssn-last-four-comment` was merged into `next` on 3 Dec (`3ca36487`).
- The Scan Bridge line is the owner-approved follow-up of 1 Dec 10:00 (0154, question 2): "No Scan Bridge ever registered: the summary and the report leave the scan line out, not 'scans not known'."

## Item 1: the scorer judges a must-not value by its place (`test-tools/owner-run`)

**What changed**
- `owner-run.mjs` `scoreV6Page`: a must-not value is judged by its place on the original page when it has one.
  - It counts as **wrongly covered** when a delivered cover (a redacted finding's box) lies over at least `COVER_SHARE` (0.1) of its place, whatever OCR or vision read on the delivered copy.
  - Otherwise it counts as **kept**.
  - A value with no place keeps the old reading test.
  - Task 0199's MRZ rule becomes the general case.
- `review-cost.mjs` `placeNear` finds the place in Tesseract's words on the original page, trying in turn:
  - the value's share of the one word that holds it (`placeInWord`, fixed-width type, fillers counted);
  - the run of words that holds it (`placeOfValue`);
  - for values of 7 or more letters and digits, the one run that holds it with one character read wrong, dropped or added. A stamp across a phone made OCR read "(663)" for "(563)" (v6d-06), and "§55" for "555", where condensing drops the "§" (v6-06). Two such places on a page give no place, and the reading test stays.
- Why 0.1: a cover's edge grazing the next row (0199's v6b-29, 4% of the EIN's height) leaves a value a person still reads in full. A tenth of the place hides at least part of a character. That is the only way this scorer can miss an over-redaction, and it is stated here.

**Re-scored offline**
- Inputs: the `643c210a` rounds' stored findings and verdicts, the expected files, and Tesseract on the rounds' original page images (the rounds' own cache, filled where missing). Values are never printed.
- Rounds: v6d `20261204-111120`, v6 `20261204-122344`, v6b `20261204-124856`. real-v3 and real-v4 have no must-not values of this kind (controls only: 0).

| Set | Before review (wrongly covered / unknown) | As proposed (wrongly covered / unknown) |
|---|---|---|
| v6d | 1 / 1 → **0 / 0** | 3 / 1 → **2 / 0** |
| v6 | 0 / 1 → 0 / 0 | 4 / 2 → **4 / 0** |
| v6b | 0 / 1 → 0 / 0 | 1 / 1 → 1 / 0 |
| **Total** | **1 → 0** | **8 → 7** |

What changed:
- **v6d-06 phone** (`735283929103-01`): wrongly covered → **kept**. No cover there; the stamp across it misled the readers. That was the only over-redaction before review.
- **The 4 "unknown" values** (notary commission numbers, which no reader read on either copy) → **kept**: no cover over their place.
- **v6-06 phone** (`737719443871-01`, as proposed) **stays wrongly covered, and it is real.** A final-check CREDIT_CARD_NUMBER box covers it. On the delivered page image only "(" still shows. My 08:13 queue note called it the stamp artifact; that was wrong, and is corrected in QUEUE-B.

What is left (all 7, as proposed only): final-check boxes accepted as proposed.
- W-2 "state employer id" ×3 (licence): v6d-12, v6-22, v6b-12.
- Passport MRZ number ×2 (licence): v6d-08, v6-24. The 0199 follow-up `fix/0199-mrz-place` handles these and is in `next`.
- Paystub masked account (account): v6-26.
- Phone (card): v6-06.

All except the passports are C's area (0201).

## Item 2: 8d

**`fix/mask-ssn-last-four-comment`**
- Already in `next` since 3 Dec (`3ca36487`, report `round8-mask-ssn-last-four-comment-report.md`).
- Checked: `next` contains the branch, and `docs/data/DATA-DICTIONARY.md` still holds the comment's wording for `mask_ssn_last_four`. Nothing left to do.

**The Scan Bridge report line** (owner 1 Dec 10:00)
- `ScanAttentionPort.anyScanner` (default true) and `ScannerAttentionReports.anyScanner`: the entity has a scanner source, enabled or not. Connections that can't be read count as true, so the line says "not known" as before.
- `OperationalReportSnapshot.Processing` and the API's `OperationalReportsResponse.Processing` carry `scanBridge`. `JpaOperationsReadAdapter` sets it.
- The frontend report line `reportRules.waitingForItLine` leaves the scan part out when `scanBridge` is false.
- A bridge that is set up and silent still shows "scans not known". Unchanged:
  - The daily summary sends no scan count when it is unknown, so it never said "not known".
  - The CSV writes scan rows only when the count is known.
- Text only on the report screen (`studio/reports`, a frozen area): the owner approved this change on 1 Dec. No layout change.

## Tests
- `ScannerAttentionReportsTest` (+3, 11 in all):
  - no scanner source, or only another kind of source: no scanner;
  - a scanner source, disabled and silent: a scanner (still "not known");
  - another entity's scanner is not this one's;
  - the port's default is a scanner.
- `reportRules.test.ts` "task 0154" (+3 cases): no scanner source gives no scan part; a scanner gives "scans not known" as before.
- `review-cost.test.mjs` (+1 test, 7 in all): placed with one character wrong (v6d-06) or dropped (v6-06). No place for two edits, for a short value, or for two places on a page. A cover over a twentieth of the place does not count; one over half does.
- Existing tests changed: none. The snapshot keeps its old constructors (`scanBridge` true), so no caller changed.

## Commands and results
- `node --test test-tools/owner-run/{matching,measures,review-cost}.test.mjs` (each file): 5, 9, 7 passed, 0 failed. `node --check test-tools/owner-run/owner-run.mjs`: ok.
- `mvn -B -o -Pdev-build install -DskipTests` (domain, application, infrastructure, api): BUILD SUCCESS. `-Dtest=ScannerAttentionReportsTest`: 11, 0 failed.
- `cd frontend/securedoc-ui; npm ci --prefer-offline` (the worktree had no `node_modules`; the locked versions, nothing added), `npm run build`: ok.
- `npm run test:standalone` with `LV_E2E_PORT_BASE=15275`: all passed (counts in the pre-merge line below).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Pre-merge on `b892ecfc` (the branch with origin/next `ac98115a` merged in, which had not moved): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 811, scan bridge 149, infrastructure 355 / 2 skipped, API 1246 / 8 skipped, 0 failed (`lv-b-0203m-pg` removed). `npm run build`: ok. The merge changed no frontend file, so the `test:standalone` run on the branch stands: auth 10, vocabulary 291, ui-framework 8, oidc-signin 242, tablet 110, a11y 456, all passed. check-refs: 0 broken. No schema change.

Maps: `11-operations.md` (Waiting for IT: `scanBridge`), `13b-frontend-admin.md` (the line). `test-tools/owner-run/README.md` (judged by place).

No other product's name or behaviour in code.
