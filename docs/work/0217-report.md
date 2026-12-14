# Report 0217: CVV in the final check's vision (A's 0216 leak path)

Date: 2026-12-04
Branch: `feature/0217-final-check-cvv`, from `next` `730343f7`, with A's `REPLAY_MISS` hook cherry-picked (`3accd359`, since merged into `next` with 0216). Built and tested in worktree `lv-c-base`.
Outcome: **done**. REGISTER LV-292.

## Plan check
QUEUE-C 4 Dec 18:21 (design chat 18:15). No schema change, no dependency change, no frozen area. Built exactly as C wrote at 18:11; nothing else in the prompt changes.

## Change
- **Prompt `second-check-vision-v3`** (`backend/securedoc-ai/src/main/resources/second-check-vision-v3.txt`) = v2 plus one type line, as detection's v5 words it: "CVV: a card's security code, 3 or 4 digits, printed or written after CVV, CVC or Security Code". `VisionModelAdapter.SECOND_CHECK_VERSION` is v3; the v2 file stays.
- **`SecondCheck`:** a CVV item has the code `CVV` (`CODES`) and the shape 3 or 4 digits (`plausible`; was `CVV -> false`, "not asked by the second check (0195)"). CVV is a locked kind, always enabled. The item is judged by `VisionFindings.decideModelBox` like every kind: on a cover, no hold; characters unread or of another length, a person.

## Traps (A's 0216 set, `REPLAY_MISS`, live, K9, BEFORE_KEEPING; A's runner in `queue\0216-traps`, my worktree)

| trap | 0216 (A, twice) | 0217 run 1 / run 2 |
|---|---|---|
| **733367657253-02 card-auth, CVV** | **kept / kept** (no net) | **held by vision / held by vision** |
| 463633326710-04 credit-auth, DOB | rules | rules / rules |
| 463633326710-04 credit-auth, score | vision | vision / vision |
| 463972612519-02 URLA, 2 accounts | held 2, rules | held 3 (rules 2 + vision 1) / same |
| 464715447455-03 passport, DOB | rules | rules / rules |
| 465109821653-05 bank statement, routing | rules | rules / rules |
| 610099717670 purchase agreement, DOB | rules | rules / rules |
| 733367657253-01 ts-purchase, DOB | rules + vision | rules + vision / same |
| 739744724706-04 handwritten, licence | vision | vision / vision |
| 610087916827 id-copy, DOB | OCR rules | OCR rules / OCR rules |
| 588811154786-02 credit-auth, SSN | rules + vision | rules + vision / same |
| 737719443871-01 ts-purchase, SSN | vision | vision / vision |
| 584947863492-02 W-2, SSN | vision | vision / vision |
| 736519420825-02 photo-id, licence + DOB | OCR rules | OCR rules / OCR rules |

**All 14 held, twice.** The URLA page is held once more than in 0216 (one more vision hold): more held, never less.

## Proof
**Unit tests:** `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,Task019*Test,Task018*Test,Task020*Test,Task021*Test,PageReplayTool*,DetectorVersionLengthTest' -Dsurefire.failIfNoSpecifiedTests=false`: application 867, infrastructure 18 / 2 skipped, API 338 / 34 skipped, 0 failed.
- New `Task0217FinalCheckCvvTest` 5, built like the trap ("Security Code" read, its boxed value not): a CVV the model reads where OCR read nothing is held as CVV; one OCR also read is held; one already under a cover is not held again; unread, 2-digit and 5-digit characters still go to a person; the shape is 3 or 4 digits. With `SecondCheck`'s change taken out for one run, 4 of the 5 fail (the cover control passes on both).
- **Tests changed (named):**
  - `VisionModelAdapterTest.theSecondChecksPromptsAreTheMeasuredOnes`: v2 is now pinned by name (same hash `6c89a5162613`); the current version v3 is pinned (`e1c41504766a`) and must equal v2 plus the CVV line exactly; the model's recorded prompt name is v3.
  - `SecondCheckRedactionTest.everyKindFitsTheColumn`: the page check's kinds now include `CVV` (`SSN,DOB,CARD,ACCOUNT,ROUTING,ID,FACE,CVV,UNREAD`), and the bound is the column's real width, `DetectorSource.MAX_VERSION_LENGTH` (120 since task 0150; the test still had 0083's 50, which every kind plus SCORE now passes at 53). A longer list would be cut with a mark, never fail (0150).
- No test removed or weakened.

**Maps:** `01-detection/05-redaction.md` (0217 in the final check's vision paragraph), `01-detection/04-ocr-vision.md` (prompt files), REGISTER LV-292 and counts. `python docs/architecture/maps/check-refs.py .`: 0 broken.
**Pre-merge:** origin/next `e7b9718d` merged in (`649b57d6`). `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0217m-pg`, removed): BUILD SUCCESS, domain 176, application 867, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed. No frontend or schema change.

No other product's name or behaviour in code.
