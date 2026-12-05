# Report: the v6e check for the owner's test (score-folder.mjs)

Date: 2026-12-04
Branch: `feature/a-v6e-folder-scorer`, from `next` `9afdc301`.
Asked by: the design chat, 4 Dec 19:32 (QUEUE-A). Test tool only; no product code.

## Expected file check
`C:\dev\lexavault\queue\test-sets\watched-drops-v6e-expected.json` (0182) matches the owner's settings. No gaps found.
- Settings: `mask_ssn_last_four` on; `kinds_off` EIN, ITIN, PASSPORT_NUMBER.
- 105 documents. Every value to cover is a K9 kind: SSN (with labelled last fours), date of birth (with the MRZ date of birth), card, CVV, routing, account, licence, credit score. There are no PIN values.
- EIN, ITIN and passport values are must-not, marked "(kind off)".

## Change
- `test-tools/owner-run/score-folder.mjs` (new) scores a folder of exported files against a v6-format expected file, with no app and no database. README "Score the owner's own exported v6e files".
- `CoverShare.java` (new) measures the share of black pixels in a box of a page picture. It makes one call per page.
- `labels.mjs` and `readings.mjs` were taken out of `owner-run.mjs` so both tools share them; owner-run's behaviour is unchanged.
- Map: `14-build-ci-tools.md`, a new row.
- No other product's name or behaviour in code. No schema, dependency or frontend change.

## Proof
- Unit tests `node --test` for owner-run: matching 5, measures 9, review-cost 8, speed 2. All pass.
- **v6d check against a scored round.** The last-cycle exported copies of round `20261204-155620` (104 PDFs) were scored with `--set v6d --no-vision`.
  - Result: 207 values to cover, 207 covered, 0 missed; 440 must-not, 1 wrongly covered (the passport MRZ line, kind off).
  - The round's own as-proposed scorecard has the same numbers: 207 / 207 / 0, and 440 / 1, the same item.
  - Time: 5 min 41 s, with 20 of the files' readings already cached.

## Not measured
Review, the field-check traps and timing need the app.

## Pre-merge
On `c5ef121c` (contains `next` `9afdc301`): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-v6em-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 867, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
