# Report 0213: looped and cut-short vision answers, measured

Date: 2026-12-04
Branch: `feature/0213-loop-read-in-halves`, from `next` `94767acb`.
Task: `queue/0213-task.md` (design chat 4 Dec 14:57; measure and conditional build approved 15:43). Outcome: **MEASURED, NOT BUILT**. The approved build depended on the halves ending whole, and on the pages that loop they did not. No product code changed.

## Offline trace (C's 0210 bundles `lv-c-base/.run/debug/g1-pc-*`; counts and shapes only)
- All five page checks (`READ_IN_PART`) come from the final check's vision reading at BEFORE_KEEPING; v6-09's also comes at BEFORE_REVIEW. Detection's own vision of the same pages answered in about 2 s with 3 items each.
- The looping item is always a value already under a black cover. The model lists it 31 to 80 times, with characters empty, X'd or one digit, under its label ("Card Number", "Credit Score").
  - The same box again and again: v6-09 (80), v6b-09 (69), v6b-18 (78).
  - Marching down the page one row at a time: v6d-09 (31), v6-06 (36).
- That ask takes 18 to 41 s. The second ask, with the 0.3 penalty and the items already listed, gives nothing new. The page is read in part by 0190/0195. The halves are never asked: they run only for an answer cut short without a loop.

## Measure
- Tool: `test-tools/vision-probe` with new options `b-top` (0-55 %), `b-bottom` (45-100 %) and `b-band<F>-<T>`. Each is a plain sub-image of the 1400 px page, as the product's halves (`VisionModelAdapter.Half`).
- One difference from the product: the probe does not name the items already listed on each half.
- Pages: the five finished pages from C's bundles, the final check's prompt (`second-check-vision-v2`), 4096 tokens, the image first.

| page | whole x2 | top 0-55 % x2 | bottom 45-100 % x2 |
|---|---|---|---|
| v6-09 `733747041226-02` | cut at 4096, 40 s / same | cut at 4096, 40 s / same | 0 items |
| v6b-09 `735004223064-02` | cut at 4096, 41 s / whole, 11 cards, 6 s | cut at 4096, 40 s / same | 0 items |
| v6-06 `737719443871-01` | whole, 2 items | whole, 2 items | 0 items |
| v6b-18 `585382294439-02` | whole, 5 / 4 items | whole, 4 items | 0 items |
| v6d-09 `733367657253-02` | whole, 8 cards | whole, 8 cards | 0 items |

Narrower bands, once each:
- v6-09: 0-30 % ends whole but lists one card 4 times (a march by 0195, so read in part again); 25-55 % gives 0 items.
- v6b-09: 0-30 % and 25-55 % give 0 items, not even the covered card.
- The SSN the whole page lists on v6-09 is in none of the bands.

## Conclusion
- Every value is in the top half, and the top half loops exactly as the whole page does on the two pages that loop every time.
- The other three did not loop in the probe at all; their loop in the benchmark was the run's variation.
- Narrower tiles end whole but lose items. Reading a page in full on such answers would weaken the check.
- Measured cost of halves: about 40 s more on a page that already took 40 s, with the page still a person's.
- So the approved condition (both halves end whole) is not met. The five page checks stay `READ_IN_PART`: correct, a person looks.
- Not proposed, noted for the design chat: the looping item is always a black cover listed as a value. Telling the final check where its own covers are would change the prompt for every page.

## Change
- `test-tools/vision-probe/vision-probe.mjs` and `ProbeImages.java` (test tool, not product code): `band` and the options above; the prompt option takes any `second-check-vision-*`; each answer row shows `mostAlike` and `perKind`.
- Map: 14-build-ci-tools (the probe's row).
- No product code, no schema, dependency or frontend change. No other product's name or behaviour in code.

## Proof
- `node --check test-tools/vision-probe/vision-probe.mjs`: no error. The probe runs above used the new options; the AI settings came from lv-a's ignored `lexavault-ai.properties` through a scratch wrapper that prints nothing from it.
- No backend change, so no backend build was needed. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.

## Pre-merge
On `18fa5bb3` (this branch with origin/next `42e29a5d`, B's 0209, merged in; no conflict): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0213m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 855, scan bridge 149, infrastructure 365 / 2 skipped, API 1246 / 8 skipped, 0 failed. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
