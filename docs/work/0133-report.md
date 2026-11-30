# Report 0133: Benchmark: the 24-contract set in the owner round, with consistency

Date: 2026-11-29 / 2026-11-30
Branch: `feature/0133-benchmark-real-v3` (from integration `336cdc2`)
Outcome: DONE for round 5 (option, baseline, round-5 run). One more run follows after A's `feature/0130-owner-answers` is in `next` (owner, 2026-11-30); its result is added here.

## What was done
- `test-tools/owner-run/owner-run.mjs --set real-v3`: drops the 24 folders of `test-pdfs\watched-drops-real-v3` with their own manifests (contract numbers printed in the documents) and scores them against `watched-drops-real-v3-expected.json`. Without `--set` (or `--set run2`) the round is unchanged.
- New scorecard lines and sections (set real-v3 only): **Cases to Review** (target at most 2 of 24), **Controls flagged** (should be 0), **In Review with nothing in the Review queue** (should be 0), the target line, **Controls flagged** per control document, and **Consistency per document type** (per type and kind: automatic vs to a person, "mixed" listed).
- `--rewrite <run folder>`: writes a round's scorecards again from its saved JSON (no app, no database), for when a scorecard rule is corrected after a round. Used once (below).
- Owner 2026-11-30 (question 1 below, "yes"): for real-v3 the tool switches **bank routing number, bank account number and driver's license number** on for the round's entity, through the sensitive-data policy API before any drop, and checks they are on (`switchKindsOn`). The round stops if they are not.
- README section "The 24-contract set (task 0133)". A and C told in `QUEUE.md` and `QUEUE-C.md`.
- The expected file has no page numbers, so a value counts on any page of its file. The PDFs are not edited.

## Commands run and results
- Backend jar: `mvn -q -Pdev-build -DskipTests -Dmaven.repo.local=C:/dev/lexavault/m2-queue-B package` (queue B's own Maven folder, rule 11; product code unchanged from `336cdc2`): exit 0.
- `node --check test-tools/owner-run/owner-run.mjs`: ok. `--set bogus`: refuses with the known sets.
- `node test-tools/owner-run/owner-run.mjs --set real-v3 --only real-01 --no-accept`: ok (0 leaks, 0 controls flagged).
- `node test-tools/owner-run/owner-run.mjs --only drop-13 --no-accept` (run2, unchanged path): ok, same lines as before, no new sections.
- **Baseline:** `node test-tools/owner-run/owner-run.mjs --set real-v3` on `99217f0` (product = integration `336cdc2`, before 0130/0131): round `20261130-032217`, about 70 minutes, both scorecards written; throwaway database removed at the end.
- My first "Cases to Review" rule counted only cases with a finding sent to a person or a held case field check: 6. Three cases were in Review with nothing in the Review queue, so the rule now counts every case still in Review. `--rewrite` on the round folder gave the corrected scorecards below (no new run).

## Baseline scorecard (before 0130/0131), round `20261130-032217`

| | Before review | As proposed (stand-in reviewer accepts everything) |
|---|---|---|
| Leaks | **0** | **1** (`610076137036-id-copy.pdf` p1 DATE_OF_BIRTH, read by OCR and vision) |
| Extra redaction (words) | 138 | 214 |
| Automatic | 15 of 24 (63%) | 15 of 24 |
| **Cases to Review** (target at most 2) | **9 of 24** (not met) | 0 |
| Controls flagged | 0 | 0 |
| In Review with nothing in the Review queue | 3: real-10, real-13, real-16 | 0 |
| Findings | 133 (to a person 9, without a place 6) | 133 |
| Unread pages | 6 | 6 |

The task expected about 11 of 24 to Review; the baseline is 9.

**Consistency (before review): 3 mixed** type/kind pairs:
- ID copy / DATE_OF_BIRTH: automatic in 2 files, to a person in 3.
- Purchase agreement (signed, scanned) / DATE_OF_BIRTH: automatic 3 files, to a person 1.
- Purchase agreement (signed, scanned) / SSN: automatic 2 files, to a person 1.

Everything on text pages (purchase agreement, promissory note, credit application, autopay) was automatic every time. The mixed ones are all image pages (ID copies, scanned agreements).

Full scorecards: `test-tools/owner-run/results/20261130-032217-before-review.md` and `-as-proposed.md` (kinds, pages, counts only; no values).

## Round-5 run on `next`, round `20261130-141910`

`node test-tools/owner-run/owner-run.mjs --set real-v3` on `6d18ada7` (= `next` with **0130, 0131 and 0132**, plus the three kinds switched on); each case took 257-375 s; throwaway database removed at the end. Owner decision (07:48): the baseline was **not** run again, so the baseline had routing, account and licence **off**; there is no before/after for those three kinds. The comparison is therefore split in two.

**Not measured here:** A's follow-up `feature/0130-owner-answers` (the 9xx/ITIN leak fix and the business-label SSN change) was not in `next` at this run. A further run after it merges is added below.

Totals as the tool prints them (both parts mixed, for reference only):

| | Baseline `20261130-032217` (3 kinds off) | Round 5 `20261130-141910` (3 kinds on) |
|---|---|---|
| Leaks before review | 0 | 0 |
| Leaks as proposed | 1 | 1 (the same one) |
| Cases to Review (target at most 2) | 9 of 24 | 11 of 24 |
| Controls flagged | 0 | 1 |
| In Review with nothing in the Review queue | 3 | **0** |
| Findings (to a person) | 133 (9) | 184 (23) |
| Extra redaction, before review / as proposed (words) | 138 / 214 | 222 / 337 |

### (a) Like for like: the 22 other cases, the six kinds on in both rounds

Cases in Review for a reason of the six kinds (an item of those kinds, a page to check, or the field check): **baseline 9 of 22, round 5 9 of 22, the same 9 cases**: real-02, -05, -08, -10, -13, -16, -18, -21, -24.
- real-10, real-13 and real-16 were in Review in the baseline with **nothing in the Review queue**; in round 5 each shows its reason (real-10: DATE_OF_BIRTH low confidence + a page to check; real-13: a page to check; real-16: SSN low confidence). So question 2 below no longer happens on this set.
- The other six have the same items as before: DATE_OF_BIRTH or SSN at low confidence, and pages to check (GROUP_INCOMPLETE on ID copies, final-check). real-02 has one more page to check (final-check).
- Consistency, six kinds: the same 3 mixed pairs as the baseline (ID copy / DATE_OF_BIRTH; scanned purchase agreement / DATE_OF_BIRTH and / SSN), all image pages.

**Leaks (six kinds, 22 cases):** before review none in either round. As proposed, the same leak in both: **610076137036 (real-21), `610076137036-id-copy.pdf` p1, DATE_OF_BIRTH** (read by text layer, OCR and vision). A stand-in reviewer who accepts everything lets it through; a person reviewing that ID copy (it is in Review for a page check) would have to cover it.

### (b) New: the three kinds switched on, and A's two cases

| Case | Drop | Items to a person, new kinds | Other items to a person | Status |
|---|---|---|---|---|
| 610006060422 (A) | real-04-lindqvist | DRIVERS_LICENSE_NUMBER, low confidence, 1 | none | in Review |
| 610001573194 (A) | real-20-lindqvist | DRIVERS_LICENSE_NUMBER, low confidence, 1 | none | in Review |
| 610047090557 | real-02-marchetti | BANK_ACCOUNT_NUMBER 2, BANK_ROUTING_NUMBER 1 (low confidence) | as in (a) | in Review anyway |
| 610087916827 | real-05-ramirez | BANK_ACCOUNT_NUMBER 2, BANK_ROUTING_NUMBER 1 (low confidence) | as in (a) | in Review anyway |
| 610076137036 | real-21-halvorsen | BANK_ACCOUNT_NUMBER 1 (low confidence) | as in (a) | in Review anyway |

- **A's two cases still go to Review**, each on one driver's licence number at low confidence on the credit application (A expected no Review; in the baseline the licence kind was off, so they were automatic then). This is the "Credit application / DRIVERS_LICENSE_NUMBER" mixed pair: 7 credit applications automatic, these 2 to a person.
- The bank items sent to a person are all on **ID copies** (5 account, 2 routing items in 3 files). An ID copy carries no bank number; these look like the vision model's invented bank numbers (map 01 OCR/vision D10).
- No other case went to Review because of a new kind alone. Automatic everywhere else: autopay enrollment (account 20 in 12 files, routing 8 in 8), ID copy licence (6 in 6), credit application licence (7 in 7).
- **Controls flagged: 1**, a new kind: `610080506262-autopay-enrollment.pdf` (real-03) p1, the masked card (last 4 only) control was found as **BANK_ACCOUNT_NUMBER** (automatic). It is a control that must not be a finding.
- **Leaks (new kinds, and anything on A's two cases): none**, before review and as proposed.

So the target (at most 2 of 24 to Review) is not met: 11 = the 9 old ones + A's 2.

Full scorecards: `test-tools/owner-run/results/20261130-141910-before-review.md` and `-as-proposed.md`. The split above was worked out from the round's saved `score-*.json` (finding kinds and reasons per case).

### Round 5 with A's `feature/0130-owner-answers`

Not run yet: waits until A has merged it into `next`, and runs only when the benchmark slot is free and nothing else is running (owner, 2026-11-30).

## Tests
Test tool only; no product code and no product tests changed. Proof is the runs above.

## Files changed
- `test-tools/owner-run/owner-run.mjs`, `test-tools/owner-run/README.md`
- `test-tools/owner-run/results/20261130-032217-before-review.md`, `-as-proposed.md` (baseline)
- `test-tools/owner-run/results/20261130-141910-before-review.md`, `-as-proposed.md` (round 5)
- maps 03, 14, 15, CLEANUP, REGISTER (owner-run rows; LV-178 FIXED)
- `docs/work/0133-task.md`, `docs/work/0133-report.md`

## Commits
- `99217f0` test(0133): owner-run --set real-v3: the 24-contract set, controls flagged, consistency per document type
- `45617f0` the corrected Cases-to-Review rule, `--rewrite`, the baseline scorecards and this report
- `357e810` the three kinds switched on for real-v3 (owner); maps
- (this commit) the round-5 scorecards and this report

## Not done, and why
- The run with A's `feature/0130-owner-answers`: waits for it to be in `next` (owner).
- Not fixed here (detection work, not this task): A's two cases still to Review on a licence number; bank items on ID copies; the masked-card control found as a bank account; the as-proposed DATE_OF_BIRTH leak on 610076137036's ID copy.

## Questions for the owner
1. *(Answered 2026-11-30: yes, switch them on; done.)* **Three kinds of the set were off for the round's entity:** the scorecard header says the kinds on are CREDIT_CARD_NUMBER, CREDIT_SCORE, CVV, DATE_OF_BIRTH, PIN and SSN. Bank routing number, bank account number and driver's license number are expected in this set but are **off**, so they are not counted as leaks, and none were found. Should the round switch those three on for real-v3 (an install step in the tool), so "0 leaks" covers them too? I have not changed it.
2. *(No longer seen in round 5: all three show their reason.)* **3 cases waited in Review with nothing in the Review queue** (real-10, real-13, real-16; real-10 and real-13 each had a page to check without a place). A person opening Review would not see why these cases wait. This is for A/C's detection work or a separate task; I have not looked into the cause (the round's database is removed at the end).

## Suggested next step
Run once more after A's `feature/0130-owner-answers` is in `next`, then the round-5 PR (the owner merges it).

No other product's name or behaviour in code.
