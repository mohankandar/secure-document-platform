# Report 0196: the final check's own vision reading gets detection's protections

Date: 2026-12-04
Branch: `feature/0196-final-check-vision`, from `next` `893c4c6c`. Built and tested in worktree `lv-c-base`.
Outcome: **done**; pre-merge in the slot after B's benchmark (see Proof).

## Plan check
QUEUE-C 4 Dec 00:43. No schema change, no dependency change, no frozen area.

## Cause (v6d-18, 0195's replay)
The final check's own prompt (`second-check-vision-v1`, "Do not transcribe anything") gave 93 credit-score boxes **without characters**, marching down two columns of blank space. 0195's rule joins alike items by their characters, so it could not join these. Each box held no word on the finished page (`CHARACTERS_UNSURE`), so each was held: 83.

## Change
1. **Prompt `second-check-vision-v2`:** v1's scan instructions, plus each item's characters (`text`) and label words (`label`), and "List each item once". The shared `VisionModelAdapter` already asks a looping answer once more (0190) and joins alike items with the same characters (0195).
2. **Boxes without characters that march** (in case the model again gives none; seen live on this branch): 6 or more boxes of one kind without characters, at the same left edge and size (to 0.005 of the page), are one item, and the page is `READ_IN_PART`. This covers both prompts. It never applies to signatures or faces (a column of initials is real), and fewer than 6 stay (three bureau scores in a column).
3. **One page check for a looping answer:** the check holds a page read in part as one page check (`Seen.readInPart`), and never asks it again. Before, the check's "ask once more" step for an unusable answer also re-asked such a page, and a clean second answer cleared it. Seen live on v6d-18.
4. **Placement:** each item's box is moved onto the model's own characters in the finished page's words (`VisionFindings.placedOnValue`: 0194's placement for a box with no word, then 0195's for a box on its row). A covered value has no words on the finished page, so a box only moves onto characters still readable.
5. **Never weaker:** a box on blank space whose characters OCR can't find is still held (`CHARACTERS_UNSURE`): OCR may miss a handwritten value the model sees. A covered box is no hit, as before.

## Proof

**Unit tests:** `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,DetectionScoring*Test,LabelFree*Test,OwnLabel*Test,Task019*Test,Task018*Test,Task017*Test' -Dsurefire.failIfNoSpecifiedTests=false`: BUILD SUCCESS, 0 failed. Application 763; API 347 (33 skipped); `VisionModelAdapterTest` 31; `Task0196FinalCheckVisionTest` 4.

**Pre-merge** (merge slot, 4 Dec 01:10), on `2853ecce` (the branch with `next` `c2f83e29`, A's 0194 follow-up, merged in; both add a method to `VisionFindings`, both kept):
- **Backend:** `cd backend; mvn -o -B -Pdev-build clean verify` in `lv-c-base`, with my own throwaway PostgreSQL (`lv-c-0196m-pg`, `LEXAVAULT_TEST_PG_*`, removed afterwards): **BUILD SUCCESS**. Domain 176, application 769, scan bridge 149, infrastructure 355 (2 skipped), API 1243 (8 skipped), 0 failed.
- **Frontend:** no change; not run.

**Live page replays** (`PageReplayTool` through Maven, `REPLAY_AI=live`, v6d kinds or v6b kinds). The final check's vision holds, page 1:

| Page | Before | After |
|---|---|---|
| v6d-18 `585925192779-02` | 0195's run: 93 boxes without characters, 83 held | run 1: the answer marched again, still without characters; 48 items → 3 (`VISION_ITEMS_MARCHED`), read in part. Held 0 because the page was asked again; that is now fixed (item 3, unit test). Run 2 (final code): the model did not loop, held 0 |
| v6b-16 `589479034578-02` | 0195's runs: 50 held (marching scores) | 2 held: the page check and one score (`BOX_WORDS_NOT_KIND`) |
| v6d-06 `735283929103-01` | B's runs: 1–3 held (`CHARACTERS_UNSURE`) | 1 page check (a box out of scale made the answer incomplete) |

**Not proven live:**
- **A real readable value the final check must hold.** A page replay can't leave a detected value uncovered (the rules cover it; recorded answers replay the page's last answer). The unit tests prove it: a readable score beside the model's box is held at the value as `LEFT_READABLE`; a covered one is no hit; a box on blank space is still held.
- **The looping page held as one page check end to end on the live model.** The model did not loop on the run with the final code. Unit test `FinalPatternCheckVisionTest.task0196AnAnswerThatLoopedIsOnePageCheckAndIsNotAskedAgain` proves it.

## Tests removed or changed
- `VisionModelAdapterTest.theSecondChecksPromptsAreTheMeasuredOnes`: v1's hash is now read by name, a v2 hash is added, and the model version is v2.
- New: `VisionModelAdapterTest.boxesWithoutCharactersThatMarchAreOneItemButFewerOrSignaturesStay`, `FinalPatternCheckVisionTest.task0196AnAnswerThatLoopedIsOnePageCheckAndIsNotAskedAgain`, `Task0196FinalCheckVisionTest` (4).

## Maps
- 05-redaction: the final check's re-read paragraph (prompt v2, loops, placement, one page check).
- 04-ocr-vision: items without characters join; the v2 file.
- REGISTER: **LV-278 FIXED** (medium); counts updated. B's LV-277 has its section but no summary row; I left it to B.
- check-refs: 0 broken.

## Independence
No other product's name or behaviour in code.
