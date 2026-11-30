# Report 0133: Benchmark: the 24-contract set in the owner round, with consistency

Date: 2026-11-29 / 2026-11-30
Branch: `feature/0133-benchmark-real-v3` (from integration `336cdc2`)
Outcome: PARTLY DONE: the option and the baseline are done; the round-5 scorecard is run after A's 0130 and C's 0131 are in `next`.

## What was done
- `test-tools/owner-run/owner-run.mjs --set real-v3`: drops the 24 folders of `test-pdfs\watched-drops-real-v3` with their own manifests (contract numbers printed in the documents) and scores them against `watched-drops-real-v3-expected.json`. Without `--set` (or `--set run2`) the round is unchanged.
- New scorecard lines and sections (set real-v3 only): **Cases to Review** (target at most 2 of 24), **Controls flagged** (should be 0), **In Review with nothing in the Review queue** (should be 0), the target line, **Controls flagged** per control document, and **Consistency per document type** (per type and kind: automatic vs to a person, "mixed" listed).
- `--rewrite <run folder>`: writes a round's scorecards again from its saved JSON (no app, no database), for when a scorecard rule is corrected after a round. Used once (below).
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

## Tests
Test tool only; no product code and no product tests changed. Proof is the runs above.

## Files changed
- `test-tools/owner-run/owner-run.mjs`, `test-tools/owner-run/README.md`
- `test-tools/owner-run/results/20261130-032217-before-review.md`, `-as-proposed.md` (baseline)
- `docs/work/0133-task.md`, `docs/work/0133-report.md`

## Commits
- `99217f0` test(0133): owner-run --set real-v3: the 24-contract set, controls flagged, consistency per document type
- (this commit) the corrected Cases-to-Review rule, `--rewrite`, the baseline scorecards and this report

## Not done, and why
- The round-5 scorecard: it runs once A's 0130 and C's 0131 are in `next` (task: "then the round-5 result after they merge"). I add it to this report then.

## Questions for the owner
1. **Three kinds of the set are off for the round's entity:** the scorecard header says the kinds on are CREDIT_CARD_NUMBER, CREDIT_SCORE, CVV, DATE_OF_BIRTH, PIN and SSN. Bank routing number, bank account number and driver's license number are expected in this set but are **off**, so they are not counted as leaks, and none were found. Should the round switch those three on for real-v3 (an install step in the tool), so "0 leaks" covers them too? I have not changed it.
2. **3 cases waited in Review with nothing in the Review queue** (real-10, real-13, real-16; real-10 and real-13 each had a page to check without a place). A person opening Review would not see why these cases wait. This is for A/C's detection work or a separate task; I have not looked into the cause (the round's database is removed at the end).

## Suggested next step
A and C use `--set real-v3` (or `--only` for a quick try) on their branches; B runs the round-5 scorecard after 0130 and 0131 are in `next`.

No other product's name or behaviour in code.
