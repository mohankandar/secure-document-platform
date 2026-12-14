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
- **The Review target is now 10%** (owner 4 Dec 17:37, design chat 17:40: at most 13 of 138, was 1 in 100): `REVIEW_SHARE_PERCENT` in `review-cost.mjs`. The report's target line says so, before review and as proposed.
- **New `test-tools/owner-run/speed.mjs`:** a round's speed from its run folder, used for `docs/work/round8-speed-report.md`.
  - For each kind of logged work, the summed time and the wall-clock time within the round.
  - The share of the round during which an AI call was going on.
  - A case's time from taken to settled.

## Tests
- `review-cost.test.mjs`, new test "a set reported apart…": the totals and target line count the other set only; the apart set has its own table row and section; the summed Review cost has the counted set only. It fails on the old `review-cost.mjs` (checked by restoring it) and passes now.
- `review-cost.test.mjs`: 138 cases with 13 to Review meet the target, and 14 do not. This fails with the old 1-in-100 rule (checked by setting it back) and passes now.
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
- Pre-merge on `2dc11aac` (origin/next `a53df445` merged in, which had not moved): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 862, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed (`lv-b-bench-pg` removed). No backend, frontend or schema change on this branch.

Maps: `14-build-ci-tools.md` (the `--apart` option; new row for `speed.mjs`).

No other product's name or behaviour in code.

## Follow-up: the Review target is 12% (owner 4 Dec 20:11)
Branch `feature/b-review-target-12`. The owner moved the target to 12% (at most 16 of 138; the design chat's 20:14 note); 0 leaks and 0 over-redaction stay absolute.
- `REVIEW_SHARE_PERCENT = 12` in `review-cost.mjs`; comments and the README say so.
- Test: 138 cases with 16 to Review meet the target, and 17 do not. It fails with 10% (checked by setting it back) and passes now.
- `node --test test-tools/owner-run/*.test.mjs`: 24 pass, 0 fail.
- Pre-merge on `7d459ee3` (origin/next `5a64d1f2` merged in, which had not moved): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 867, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed (`lv-b-t12-pg` removed).
- First use: the shared benchmark on `next` `9afdc301` (QUEUE-B 22:04), summary `benchmark-20261205-030210.md`: leaks 0, over-redaction 2 as proposed (v6-05), to Review 12 of 138 (at most 16).
