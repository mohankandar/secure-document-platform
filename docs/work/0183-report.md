# Report 0183: Review cost per rule, leaks and over-redaction in every benchmark report

Date: 2026-12-03
Branch: `feature/0183-review-cost`, from `origin/next` `a0e128fb`.
Outcome: **DONE (tooling).** Built and tested on saved rounds; it is used for real in the shared benchmark (v6d + real-v3 + real-v4). No product code.

## Plan check (QUEUE-B 10:33)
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
