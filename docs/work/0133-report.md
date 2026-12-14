# Report 0133: Benchmark: the 24-contract set in the owner round, with consistency

Date: 2026-11-29 / 2026-11-30
Branch: `feature/0133-benchmark-real-v3` (from integration `336cdc2`)
Outcome: **DONE.** Round-5 target met on `next` with 0130 (and A's follow-up), 0131 and 0132: **0 leaks, 2 of 24 cases to Review**.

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

## Round-5 run on `next`, round `20261130-144819`

`node test-tools/owner-run/owner-run.mjs --set real-v3` on `next` `ae63bf83`, with the backend jar **built from that commit** (09:47; `mvn -q -Pdev-build -DskipTests -Dmaven.repo.local=C:/dev/lexavault/m2-queue-B package`, exit 0). The product in it: 0130 **with A's follow-up `feature/0130-owner-answers`** (9xx off the never-issued list; an issued-range SSN under a business label goes to a person), 0131 and 0132. Routing, account and licence numbers switched on. Each case took 186-375 s. The throwaway database and the app were removed by the tool at the end.

**An earlier run is not round 5.** Round `20261130-141910` ran the jar left in this worktree from 2026-11-29 22:15, i.e. the baseline's product code (`336cdc2`), although its scorecard names `6d18ada7`. owner-run starts whatever jar is in `backend/securedoc-api/target`. That run is therefore **the baseline again with the three kinds switched on**, and it is used below as the "before" for part (b). owner-run now stops when the jar is older than the last backend commit (`jarIsCurrent`, commit `50554621`; tested: a jar dated 2026-11-29 22:15 is refused before anything starts).

The owner decided (07:48) not to rerun the 03:22 baseline: the three kinds were **off** in it. So the comparison is split.

Totals as the tool prints them (both parts together):

| | Baseline `20261130-032217` (3 kinds off) | Old-jar run `20261130-141910` (baseline code, 3 kinds on) | **Round 5 `20261130-144819`** |
|---|---|---|---|
| Leaks before review | 0 | 0 | **0** |
| Leaks as proposed | 1 | 1 (the same) | **0** |
| **Cases to Review** (target at most 2) | 9 of 24 | 11 of 24 | **2 of 24 (met)** |
| Automatic | 15 of 24 | 13 of 24 | **22 of 24** |
| Controls flagged (should be 0) | 0 | 1 | 1 |
| Mixed type/kind pairs | 3 | 4 | **none** |
| In Review with nothing in the Review queue | 3 | 0 | 0 |
| Findings (to a person) | 133 (9) | 184 (23) | 173 (1) |
| Unread pages | 6 | 7 | 1 |
| Extra redaction, before review / as proposed (words) | 138 / 214 | 222 / 337 | 338 / 340 |

### (a) Like for like: the 22 other cases, the six kinds on in every round

Cases in Review for a reason of the six kinds (an item of those kinds, a page to check, or the case field check): **baseline 9 of 22 → round 5 2 of 22.**

| Case | Drop | Baseline | Round 5 |
|---|---|---|---|
| 610047090557 | real-02 | DATE_OF_BIRTH low confidence; page to check (GROUP_INCOMPLETE) | automatic |
| 610087916827 | real-05 | DATE_OF_BIRTH low confidence; page to check (GROUP_INCOMPLETE) | **in Review:** page to check on its ID copy (final-check) |
| 610070497478 | real-08 | SSN low confidence | automatic |
| 610050686137 | real-10 | in Review, nothing in the queue | automatic |
| 610088226205 | real-13 | in Review, nothing in the queue | automatic |
| 610050223890 | real-16 | in Review, nothing in the queue | **in Review:** case field check, `contract_number` LOOKS_ALIKE (all findings automatic) |
| 610034683803 | real-18 | DATE_OF_BIRTH low confidence; page to check (GROUP_INCOMPLETE) | automatic |
| 610076137036 | real-21 | page to check (final-check) | automatic |
| 610099717670 | real-24 | DATE_OF_BIRTH low confidence | automatic |

The other 13 cases were automatic in both. The two left are the ones C's 0131 report names: real-05's final-check page check (likely the member number, no longer a finding, read again by the final check, which does not apply the case's own field values) and real-16's case field check (the scanned footer reads "Contract No. 61005¢").

**Leaks (six kinds, 22 cases):** none before review, in either round. As proposed, the baseline's one leak (**610076137036, `-id-copy.pdf` p1, DATE_OF_BIRTH**) is **gone** in round 5. No new one.

**Consistency (six kinds):** the baseline's 3 mixed pairs (ID copy / DATE_OF_BIRTH; scanned purchase agreement / DATE_OF_BIRTH and / SSN) are **gone**. ID copy DATE_OF_BIRTH 7 in 6 files, scanned agreement DATE_OF_BIRTH 5 in 3 and SSN 6 in 3, all automatic.

### (b) New: the three kinds switched on, and A's two cases

"Before" = the old-jar run (`20261130-141910`, baseline code with the kinds on); "after" = round 5.

| Case | Drop | Before | Round 5 |
|---|---|---|---|
| 610006060422 (A) | real-04 | in Review: DRIVERS_LICENSE_NUMBER low confidence (credit application) | **automatic** |
| 610001573194 (A) | real-20 | in Review: DRIVERS_LICENSE_NUMBER low confidence (credit application) | **automatic** |
| 610047090557 | real-02 | 2 BANK_ACCOUNT_NUMBER + 1 BANK_ROUTING_NUMBER on the ID copy, low confidence | none (no bank item on the ID copy) |
| 610087916827 | real-05 | 2 BANK_ACCOUNT_NUMBER + 1 BANK_ROUTING_NUMBER on the ID copy, low confidence | none |
| 610076137036 | real-21 | 1 BANK_ACCOUNT_NUMBER on the ID copy, low confidence | none |

- **A's two cases finish without Review** (A's expectation met). The credit application licence numbers are now automatic in all 9 files (before: 7 automatic, these 2 to a person, "mixed").
- The invented bank numbers on ID copies are gone (before: 5 account and 2 routing items in 3 ID copies).
- Per kind in round 5: autopay enrollment BANK_ACCOUNT_NUMBER 20 in 12 files, BANK_ROUTING_NUMBER 8 in 8; ID copy DRIVERS_LICENSE_NUMBER 6 in 6; credit application DRIVERS_LICENSE_NUMBER 9 in 9. All automatic, none to a person.
- **Leaks, new kinds and A's two cases: none**, before review and as proposed, in both runs.
- **Controls flagged: 1, in both runs (not fixed):** `610080506262-autopay-enrollment.pdf` (real-03) p1, the **masked card, last 4 only** control is found (automatically) as **BANK_ACCOUNT_NUMBER**. It should be no finding. Only seen with bank account numbers switched on. For the design chat / A: a masked card ("XXXX…1234") is not an account number.

**Extra redaction rose** with the three kinds on (138 → 222 words before review with the baseline code, 338 in round 5). Most is on autopay enrollments (10-22 words per file) and credit applications. Not part of this task's target; it is the next thing to look at in the scorecard ("Per file").

Full scorecards: `test-tools/owner-run/results/20261130-144819-before-review.md` and `-as-proposed.md` (round 5), `20261130-141910-*` (old-jar run, kept as the "before" for part (b), its header naming the wrong commit). The per-case split was worked out from each round's saved `score-*.json` (finding kinds and reasons per case).

## Tests
Test tool only; no product code and no product tests changed. Proof is the runs above.

## Files changed
- `test-tools/owner-run/owner-run.mjs`, `test-tools/owner-run/README.md`
- `test-tools/owner-run/results/20261130-032217-before-review.md`, `-as-proposed.md` (baseline)
- `test-tools/owner-run/results/20261130-141910-*.md` (old-jar run) and `20261130-144819-*.md` (round 5)
- the jar-age guard in `owner-run.mjs` (`jarIsCurrent`) and a line in its README
- maps 03, 14, 15, CLEANUP, REGISTER (owner-run rows; LV-178 FIXED)
- `docs/work/0133-task.md`, `docs/work/0133-report.md`

## Commits
- `99217f0` test(0133): owner-run --set real-v3: the 24-contract set, controls flagged, consistency per document type
- `45617f0` the corrected Cases-to-Review rule, `--rewrite`, the baseline scorecards and this report
- `357e810` the three kinds switched on for real-v3 (owner); maps
- `5f4ddc1` the old-jar run's scorecards (first reported as round 5, corrected here)
- `5055462` owner-run stops when the backend jar is older than the last backend commit
- (this commit) the round-5 scorecards and this report

## Not done, and why
- Not fixed here (detection or other areas, not this task): the masked-card control found as a bank account (real-03); real-05's final-check page check; real-16's case field check on a scanned footer; the rise in extra redaction with the three kinds on.

## Questions for the owner
1. *(Answered 2026-11-30: yes, switch them on; done.)* **Three kinds of the set were off for the round's entity:** the scorecard header says the kinds on are CREDIT_CARD_NUMBER, CREDIT_SCORE, CVV, DATE_OF_BIRTH, PIN and SSN. Bank routing number, bank account number and driver's license number are expected in this set but are **off**, so they are not counted as leaks, and none were found. Should the round switch those three on for real-v3 (an install step in the tool), so "0 leaks" covers them too? I have not changed it.
2. *(No longer seen: in round 5 none waits without a reason.)* **3 cases waited in Review with nothing in the Review queue** (real-10, real-13, real-16; real-10 and real-13 each had a page to check without a place). A person opening Review would not see why these cases wait. This is for A/C's detection work or a separate task; I have not looked into the cause (the round's database is removed at the end).

## Suggested next step
Round-5 PR (`next` to the integration branch); the owner merges it. Then, for the design chat: the masked-card control, real-05 and real-16, and the extra redaction on autopay enrollments.

No other product's name or behaviour in code.
