# Report: the shared benchmark's sixth set, and the speed tool (queue B, design chat 4 Dec 17:15)

Date: 2026-12-04
Branch: `feature/b-benchmark-sixth-set`, from `next` `1b78b42d`.
Outcome: **DONE** (test tools and documents only), to merge into `next` under the slot.

## Plan check (§12.2)
The design chat's 17:15 note to B (QUEUE-B):
1. Add `v6d-layered` to the shared benchmark as a sixth set, scored and reported apart. The targets stay on the 138 cases.
2. The benchmark itself waits for C's 0212 and 0214 and for A's 0215 answer; the design chat calls it. Not done here.
3. Meanwhile, offline: speed numbers per set from the benchmark logs (time per case, AI vs OCR vs the rest), with no AI server use.

## Change
- **`benchmark-summary.mjs --apart <run folder>`:** a run folder after `--apart` is a set scored and shown on its own. It gets a "Reported apart (not in the totals or the targets)" table and its own section, and is left out of the totals, the target check and the summed Review cost (`benchmarkMarkdown`, `test-tools/owner-run/review-cost.mjs`). Owner-run already knows the set (`--set v6d-layered`, task 0209). The README now describes the set and the option.
- **New `test-tools/owner-run/speed.mjs`:** a round's speed from its run folder, used for `docs/work/round8-speed-report.md`.
  - For each kind of logged work, the summed time and the wall-clock time within the round.
  - The share of the round during which an AI call was going on.
  - A case's time from taken to settled.

## Tests
- `review-cost.test.mjs`, new test "a set reported apart…": the totals and target line count the other set only; the apart set has its own table row and section; the summed Review cost has the counted set only. It fails on the old `review-cost.mjs` (checked by restoring it) and passes now.
- `speed.test.mjs` (new, 2): the union of intervals; one made-up round. That round checks:
  - a call after the round is left out;
  - the final check is taken out of redaction;
  - overlapping AI calls are counted once on the wall clock;
  - a drop never taken is not a case;
  - the Markdown rows.

## Commands and results
- `node --test test-tools/owner-run/*.test.mjs`: 24 pass, 0 fail.
- `benchmark-summary.mjs` on the five rounds of `benchmark-20261204-181818` with `--apart` and the v6d-layered round `20261204-211208`: same totals as that report (138 cases, leaks 0, over-redaction 1, Review 15), and the layered set in its own table and section. The check output was moved out of the repository.
- `speed.mjs` on the same six run folders: the table in `docs/work/round8-speed-report.md`.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- No backend, frontend or schema change, so no backend build.

Maps: `14-build-ci-tools.md` (the `--apart` option; new row for `speed.mjs`).

No other product's name or behaviour in code.
