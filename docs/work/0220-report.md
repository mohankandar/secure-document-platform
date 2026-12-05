# Report 0220: v6-05 contract and owner numbers held as CARD by the final check

Date: 2026-12-04
Branch: `feature/0220-card-no-hit`, from `next` `9afdc301`. Built and tested in worktree `lv-c-base`.
Outcome: **done for the card reading**; the same number read as an ID is still a person's call (design chat's pick pending). REGISTER LV-293.

## Plan check
QUEUE-C 4 Dec 22:11 (design chat), task file `queue/0220-task.md`. No schema change, no dependency change, no frozen area.

## Step 1: prompt v2 or v3 (B's option (a))
v6-05 `732253320587-02-handwritten-profile.pdf` p1, live replay through PageReplayTool, BEFORE_KEEPING:

| prompt | runs | held at BEFORE_KEEPING |
|---|---|---|
| `second-check-vision-v3` (`next`) | 6 | 2 CARD in 4 runs; 1 CARD + 1 ID in 2 runs |
| `second-check-vision-v2` | 3 | 2 CARD in all 3 |

**0217's CVV line is not the cause**; the prompt stays. v2 was the version constant changed locally and reverted, never committed. The first v2 batch silently ran v3: `VisionModelAdapter.SECOND_CHECK_VERSION` is a compile-time constant inlined into `ApplicationServiceConfig`, which Maven's incremental build did not recompile. The rerun recompiled it, and its trace has no CVV line in the final check's prompt. Those first 3 runs are counted above as v3.

What the model reads: "Contract #:" 12 digits and "Owner no. (if known):" 11 digits, neither passing Luhn. OCR reads no words in either box (handwriting), so `VisionFindings.decideModelBox` sends both to a person as `CHARACTERS_UNSURE`.

## Change
`SecondCheck.cardWithoutACardShape` (called in `readItems` after R4): a `CREDIT_CARD_NUMBER` item from the final check's vision is no hit where:
- its own characters hold a digit;
- neither those characters nor the finished page's words in its box (with its margin) hold a card shape (`SecondCheck.cardShape`: 13 to 19 digits in one run, spaces or dashes allowed, passing Luhn; any 13 to 19 digits in a row inside a longer run count).

Held as before: blank characters (a card that OCR can't read and the model couldn't spell out), the page's words unknown, a check-line item, any other kind, or a card shape in either reading. Debug trace: `vision.cardNoHit` (the box only).

**Fail-closed reading:** the task wording would also drop a card item with blank characters; I kept that held (QUEUE-C 22:18).

**Not covered:** in 2 of 6 v3 runs the model calls the 11-digit owner number `GOVERNMENT_ID`. An 11-digit ID is a plausible shape, so this rule leaves it to a person. Options (i), (ii) and (iii) are posted for the design chat (QUEUE-C 22:18).

## Proof
**Live (BEFORE_KEEPING, K9 kinds):**
- v6-05 page, 3 runs: **held 0** each time; the rule fired in all 3 (`vision.cardNoHit`); the ID reading did not come up.
- A's 14 leak traps once (`REPLAY_MISS`, A's runner): **all 14 held**, by the same readers as in 0217 (the CVV trap by vision; the URLA page held 3).

**Unit tests:** `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,Task019*Test,Task018*Test,Task020*Test,Task021*Test,Task022*Test,PageReplayTool*,DetectorVersionLengthTest' -Dsurefire.failIfNoSpecifiedTests=false`: application 874, infrastructure 18 / 2 skipped, API 338 / 34 skipped, 0 failed.
- New `Task0220CardNoHitTest` 7:
  - 12, 11 and 14 digits and a 16-digit non-Luhn number are no hit;
  - a card shape in the model's characters (spaced, dashed, glued in 17 digits) is held;
  - a card shape in the page's words in the box is held;
  - blank or digitless characters are held;
  - the page's words unknown and non-card kinds are left to the existing checks;
  - an 11-digit ID item is still held (changed by 0221 to: the card rule says no to an ID item; the ID reading is 0221's);
  - the shape itself.
- With the rule switched off for one run, the no-hit test fails; the 6 "still held" tests pass both ways, as they should.
- No test removed or changed.

**Maps:** `01-detection/05-redaction.md` (0220 in the final check's vision paragraph), REGISTER LV-293 and counts (high 30, total 266). `python docs/architecture/maps/check-refs.py .`: 0 broken.
**Pre-merge (0220 + 0221 together):** origin/next `75043970` merged in (`22e5ba91`). `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0220m-pg`, removed): BUILD SUCCESS, domain 176, application 881, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed. No frontend or schema change.

No other product's name or behaviour in code.
