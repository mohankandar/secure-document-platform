# Report 0183: Review cost per rule, leaks and over-redaction in every benchmark report

Date: 2026-12-03
Branch: `feature/0183-review-cost`, from `origin/next` `a0e128fb`.
Outcome: **DONE (tooling).** Built and tested on saved rounds; it is used for real in the shared benchmark (v6d + real-v3 + real-v4). No product code.

## Plan check (QUEUE-B 10:12)
As written.

## Change
1. **Leaks and over-redaction, each with the finding at its place.**
   - Leaks: values to cover still readable in a delivered file.
   - Over-redaction: must-not values covered. For real-v3/v4, which have no must-not list, the controls flagged.
   - Each item shows its file, page and kind, and the finding at the value's place (kind, detector, status, reason).
   - When no finding is named, the line says why: "no finding there", or "value not placed by OCR".
   - Scorecards from before this task show "not attributed".
   - The value's place comes from Tesseract word boxes on the original page image (`ocrWords`, `placeOfValue`). The finding is the one whose box overlaps that place, the value's own kind first (`attribute`).
   - Values are matched in memory and never written to a scorecard or report.
2. **Review cost table.** One row per reason code and detector, ranked by the cases it alone sends to Review. Each row shows:
   - the items;
   - the cases it is in;
   - the cases it alone sends to Review (`reviewCost`).

   Field-check holds are listed separately. A hold trap held only by the field check is not counted. Findings now carry `detector_name` (`findingsOf`).
3. **Time.** For each set:
   - first job queued to last job done;
   - FIND and VISION working and waiting time (`pipeline_jobs` and the work lines, as before);
   - new: the most jobs waiting at once and the mean, per stage, from the app's `PIPELINE_STATUS` lines (`pipelineWaits`).
4. **Per round and per benchmark.**
   - Each round's scorecard gets a "Leaks, over-redaction and Review cost" section.
   - New `benchmark-summary.mjs <run folder>…` writes one report across several rounds, per set and in total, against the round-8 targets: 0 leaks, 0 over-redaction, at most 1 case in 100 to Review.
5. **`--set v6d`.**
   - Expected file: `queue\test-sets\watched-drops-v6d-expected.json`.
   - Settings: last four on; EIN, ITIN and passport off.
   - Traps: v6d-02 hold, v6d-15 and v6d-28 pass.

Files:
- `test-tools/owner-run/review-cost.mjs` (new, pure functions), with `review-cost.test.mjs`
- `test-tools/owner-run/benchmark-summary.mjs` (new)
- `owner-run.mjs`
- `README.md`

Map: `14-build-ci-tools.md`.

## Tests
- `node --test test-tools\owner-run\review-cost.test.mjs test-tools\owner-run\measures.test.mjs`: 14 pass, 0 fail.
  - 5 new tests: placing a value on OCR words; naming the finding at a place; Review cost with a hold trap apart; `PIPELINE_STATUS` waits; a benchmark total against the targets, with no value in the report.
- `node --check owner-run.mjs`: ok.
- `benchmark-summary.mjs` on four saved 7c rounds (v6b `20261203-030623`, v6 `20261203-023912`, real-v4 `20261203-021429`, real-v3 `20261203-014726`). It ran, and the report came out as described. Those scorecards are from before this task, so their detectors show "-" and their items show "not attributed". That trial report was deleted.
- Placement on a real page (v6b-19 photo ID, page 1): 5 of 6 values placed; the licence number was not placed, because OCR doesn't read it.
- Not run end to end through the app: that needs the merge slot and is the shared benchmark itself.

No other product's name or behaviour in code.

## Follow-up (B, 3 Dec 14:54): the scorer read a value next to another number as covered
The shared benchmark (`next` `059b70e3`) scored 4 v6d must-not values as wrongly covered with no finding at their place. On the delivered pages, all 4 are still readable:
- **2 state employer ids** (v6d-22 `468439964694-02`, v6d-27 `583332677453-02`, W-2 box 15). OCR read "WI 96584557 16"; the 16 is the next box's number. The scorer took the spaces out before checking that a number doesn't run into other digits, so it read 9658455716. A leak written the same way would have been missed.
- **The VIN** (v6d-18 `585925192779-01`): the delivered page's OCR read its 0 as O.
- **The email** (v6d-30 `466455405554-01`): the delivered page's OCR read "15" as "1b" where the watermark crosses it.

Change: the matching is now `test-tools/owner-run/matching.mjs` (moved from owner-run.mjs; tested by `matching.test.mjs`, 5 tests). A space ends a number; only a digit right before or after the value, or with only marks between, makes it part of a longer number. Spaces, marks and case inside a value still don't matter.

Re-scored from v6d's cached readings (old matching against new, no new reads):
- No expected value changes. No leak is added or taken away.
- 3 must-not results go from wrongly covered to kept: both state ids as proposed, and v6d-22's state id before review.
- Many bank statement references and masked cards followed by an amount go from unknown to kept.

v6d's real over-redaction: **1 before review** (the ITIN covered as SSN) and **5 as proposed**. The VIN and the email are OCR misreads of the delivered copy, which the matching can't settle. I left them as they are and asked the design chat whether the scorer should also ask the vision model on a typed page before saying "wrongly covered" (QUEUE-B 14:54).

Tests: `node --test test-tools\owner-run\matching.test.mjs test-tools\owner-run\measures.test.mjs test-tools\owner-run\review-cost.test.mjs`: 19 passed, 0 failed. `node --check owner-run.mjs` ok. check-refs 0 broken. Map `14-build-ci-tools.md` (the owner-run row).

## Follow-up 2 (B, 3 Dec 15:05): a must-not value OCR misreads on a delivered typed page
Option (b) of my QUESTION to the design chat (QUEUE-B 14:54), done while it is open. On a page read without the vision model (typed), a must-not value about to be scored wrongly covered is also looked for by the scorer's vision model on the delivered page, with the same prompt and settings as its other reads. This applies only when the value was read on the original page, and to must-not values only: a value to cover is never looked for again, so no leak can be hidden.

Checked on v6d's two cases, the as-proposed delivered pages, with the scorer's vision prompt: the vision model reads the VIN (v6d-18 `585925192779-01`) and the email (v6d-30 `466455405554-01`). Both would be kept, so v6d's over-redaction is only the findings that really cover something. Cost: one vision read per such value, rare. `node --check owner-run.mjs` ok; tool tests 19 passed, 0 failed.
