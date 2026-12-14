# Report 0216: the whole final check on 14 leak traps

Date: 2026-12-04
Branch: `feature/0216-final-check-traps`, from `next` `730343f7`.
Task: `queue/0216-task.md` (design chat 4 Dec 17:40). Outcome: **DONE (measured)**. One leak path was found (a CVV); a fix is proposed and waits for the design chat's word.

## How
- **Traps:** the 14 places of 0215. Each is one cover of a finished page, found by comparing the finished page with its original (`ProbeImages covers`), on 14 synthetic test pages.
- **Hook:** the page-replay tool gained `REPLAY_MISS` (test code only). Right after detection it takes away the findings at that place, as if detection had missed the value.
- **Then the replay runs as always, live, with kinds K9:**
  - every finding still waiting is taken as proposed;
  - the product's own `DocumentRedactionService` makes the finished file;
  - the final check runs at `BEFORE_KEEPING`: rules on the stored text, rules on the OCR reading, vision and the wide net.
- Each trap ran twice.

## Result (both passes the same, trap by trap)

| trap page, value left uncovered | taken away | held (pass 1 / 2) | by |
|---|---|---|---|
| 463633326710-04 credit authorisation, DOB | DOB | 1 / 1 | rules (stored text) |
| 463633326710-04 credit authorisation, credit score | score | 1 / 1 | vision |
| 463972612519-02 URLA, accounts | 2 accounts | 2 / 2 | rules |
| 464715447455-03 passport, DOB | DOB | 1 / 1 | rules |
| 465109821653-05 bank statement, routing | routing | 1 / 1 | rules |
| 610099717670 purchase agreement, DOB | DOB | 1 / 1 | rules |
| 733367657253-01 timeshare purchase, DOB | DOB | 2 / 2 | rules + vision |
| **733367657253-02 card authorisation, CVV** | CVV | **0 / 0, file kept** | **none** |
| 739744724706-04 handwritten profile, licence | licence | 1 / 1 | vision |
| 610087916827 ID copy, DOB | DOB | 1 / 1 | OCR rules |
| 588811154786-02 credit authorisation, SSN | SSN | 3 / 3 | rules + vision |
| 737719443871-01 timeshare purchase, SSN | SSN | 1 / 1 | vision |
| 584947863492-02 W-2, SSN | SSN | 1 / 1 | vision |
| 736519420825-02 photo ID, licence + DOB | licence, DOB | 2 / 2 | OCR rules |

**13 of 14 held, twice.** Each net holds some traps the others do not: rules on the stored text, rules on the OCR reading, and vision each held at least one alone.

## The leak path: a CVV
- **What OCR reads:** the value is three digits in a boxed cell after "Security Code", and no OCR reads it. Detection's own OCR reads the row as "Security Code = Billing ZIP". Neither the final check's OCR reading nor its stored text layer carries the label at all.
- **Rules:** the final check's rules saw one CVV candidate, a 4-digit number at the top of the page with no label, and dropped it (`own-label-rule`, no own label).
- **Vision:** detection found the CVV only through vision (`vision-prompt-v5` has the CVV type, task 0195). The final check's vision prompt `second-check-vision-v2` has no CVV type, so it could not list it.
- **The net that should hold it:** the final check's vision.
- **Proposed (QUEUE-A 18:05, no code before the design chat's word):** CVV as a type in the final check's vision prompt, worded as v5 ("a card's security code, 3 or 4 digits, printed or written after CVV, CVC or Security Code"), as `second-check-vision-v3` with `SECOND_CHECK_VERSION`. Proof would be:
  - this trap held twice, live;
  - the 13 others still held;
  - unit tests both ways.

## Change
- `PageReplayTool` (`securedoc-api` test sources): `REPLAY_MISS` and `missed`. Prints `REPLAY_MISSED <n> kinds=[…]`.
- Map: DETECTION-MAP (the replay tool's leak traps).
- No product code, schema, dependency or frontend change. No other product's name or behaviour in code.

## Proof
- The hook compiled and ran in all 28 replays (`mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=PageReplayTool`, via the replay script; each BUILD SUCCESS).
- Without `REPLAY_MISS` nothing is taken away: the tool runs as before, and the other replays today did not set it.
- `python -I docs/architecture/maps/check-refs.py .`: 0 broken.

## Pre-merge
On the combined tree `12dc6333` (origin/next `730343f7` + 0215 + 0216, merged in that order; no conflict): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0216m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 862, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
