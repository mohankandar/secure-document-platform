# Report 0184: vision items carry the characters and label words the model read

Date: 2026-12-03
Branch: `feature/0184-vision-chars`, from `next` `b3b1bf19`, with `fix/0181-replay-ai-settings` merged in (the replay tool's live AI settings and the final check's own vision; it goes to `next` on its own).
Outcome: **DONE on the branch**, waiting for its pre-merge under the slot. `next` `49cd837c` (with 0179) merged in.

## Plan check (QUEUE-C 11:40) and answer
- A vision item was kind + box only. The prompt (v2) forbade writing out any value, so a value only the vision model read (a handwritten date, a card value OCR missed) could only be judged on the OCR words in its box. With none, or with no label OCR read, it went to a person.
- **Design chat 12:05 answered A (lift only):** the model's own words may lift an item to covered (its own label plus a valid shape, and OCR's characters in the box don't contradict it). They never drop one. Drops stay as today, from OCR's words in the box.

## Change
- **Prompt `vision-prompt-v3`** (v2 kept): per item, `label` (the words beside or just above it) and `text` (the characters exactly as printed, X or * included; none for signatures and faces), both optional in the answer shape. `PROMPT_VERSION` becomes v3 (recorded on each vision finding's model).
- **`VisionPageResult.Item`** gets `text` and `labelWords`, nullable, at most 60 characters each, blank → none. Kept in memory, in the vision job's file and in the development trace. Never in a log (the item's `toString` holds no value), never in the database.
- **Decision** (`VisionFindings.decide(…, item)`): the page's words decide first, exactly as before. Only `LABEL_NOT_RECOGNISED` and `CHARACTERS_UNSURE` can be lifted (`lifted`):
  - the model's label words + characters go through the same own-label rule as text (`OwnLabelRule.evaluateProposal`);
  - own label and valid shape → covered, with those label words;
  - not lifted: another kind's label or a rule-out ("4a ISS", "5 DD"), an unknown label, no valid shape, a check-line item, a signature or face, or characters that differ from OCR's digits in the box (separators ignored, O→0, I/L→1).
- **Older answers and files:** an answer without `text`/`label` decides as before. The vision job file adds the words after the items behind a marker; a file written before 0184 reads as items without words.
- **Trace:** new step `vision.ownWords` (kind, text, label, lifted, the page's reason).
- **Maps:** 04-ocr-vision (0184 note, item entry, prompt and parser), DETECTION-MAP (section 8 step, D10 row), REGISTER **LV-272**; the map references this change moved were updated. check-refs: 0 broken.

## Two things the live replay found (both fixed before this report)
1. **A crash in my lift check:** an item the page's words already covered (no reason) that also carried the model's words threw (`Set.of(…).contains(null)`). The first "after" replay failed on every page with it. Fixed (`onPage.reason() == null` → not lifted) with a new test, `anItemThePagesWordsAlreadyCoverStaysCoveredByThem`.
2. **The first v3 wording moved the boxes on ID cards.** Asked for the label, the model drew each card box around field code + value ("07/27/1966 3DOB", "2019769 4dDLN") on 5 of 6 cards, although the prompt already said "Box only the value". The page's words in the box then no longer matched: 4 card dates of birth went from covered to dropped on the vision path (the text path still covered them), and v6d-27's licence went to a person. Fixed in the prompt: it now says a label such as "3 DOB", "4d DLN" or "SSN" is never inside the box, and the answer form lists `label` and `text` before `box`. Replayed on the 6 cards: tight boxes again, every card licence and date of birth covered on the vision path. The prompt's hash test changed with it.

## Proof
**Tests** (from `backend`; run in a separate worktree at the branch tip with the working changes, so that the editor's Java build could not interfere):
- `mvn -o -B -Pdev-build clean test -pl securedoc-api -am -Dtest='VisionModelAdapterTest,DetectorVersionLengthTest,VisionDetectionTest,Task0184*,VisionFindings*,ScannedPages0131*,Task017*,Task0168*,FinalPatternCheck*,PageReplayToolSettingsTest,DebugTrace*' -Dsurefire.failIfNoSpecifiedTests=false`: BUILD SUCCESS; application 106, AI 3, API 48 tests, 0 failed.
- `Task0184VisionOwnWordsTest` (13, the 13th for step 4 below):
  - no words → as before;
  - its own label "3 DOB" with the same characters → covered;
  - an unknown label → a person;
  - "4a ISS" → never covered, never dropped;
  - characters that disagree with the page's → a person;
  - no OCR words: "Date of birth" with a valid date → covered, an impossible date → a person;
  - "Soc. Sec. #" with a valid SSN → covered, eight digits → a person;
  - a kind the entity turned off → nothing;
  - the page's own cover is kept;
  - `sameCharacters`;
  - the job file round trip, and an older file;
  - `toString` holds no value.
- `VisionModelAdapterTest`: `thePromptIsV3` (hash), `itemsKeepTheCharactersAndLabelWordsTheModelRead`. **Changed expectation:** `kindsAndBoxesAreKeptAndTheModelIsRecorded` now expects `vision-prompt-v3` (the deliberate version change).

**Live page replay** (`PageReplayTool`, `REPLAY_AI=live`, the local models from `lexavault-ai.properties`), 14 files: v6d's six vision-only items (v6d-01, -06 ×2, -09, -17, -19), the 8 v6d photo-ID cards, and one handwritten profile from v6 and from v6b. Before = `next` with the replay fix (`1b9fba21`); after = this branch with the final prompt. Compared item by item against the sets' answer keys (`_index.json`):

| | Before | After |
|---|---|---|
| Expected values covered | 27 of 31 | 30 of 31 |
| Expected values with a person | 4 | 1 (v6b-01 SSN, handwriting the model read as "243-7( 387})-"; with a person in both) |
| Leaks (an expected value neither covered nor with a person) | 0 | **0** |
| Must-not values covered | 0 | **0** |
| Final-check holds | 6 | 2 |

- **From a person to covered (all on the expected lists):** v6b-01 licence (handwritten, OCR read no characters), v6d-01 date of birth (handwritten), v6d-06 labelled last-four SSN ("XXX-XX-1877" under its label), v6d-19 licence.
- **Vision-path covers lost:** none. Card DD numbers, ISS and EXP dates stay dropped or with a person, never covered. One new Review item: v6d-19's DD number, which the model now also boxed, goes to a person (`LABEL_NOT_RECOGNISED`; it is not covered).
- **Answer length:** answers grew from a median of 128 to 254 answer tokens (largest 336, limit 4096). None was cut short and no page was read in halves (`AI_ANSWER_CUT_SHORT` / `VISION_PAGE_READ_IN_HALVES`: 0 before and after). No limit changed.
- Live models vary from run to run: the final check's prompt is unchanged, so its 6 → 2 is partly that.

Other commands: `python docs/architecture/maps/check-refs.py .`: 0 broken. No benchmark in this task. Full pre-merge backend clean verify: in the MERGE-SLOT line. No frontend change.

## Plan step 4: vision as a second reader (0179)
- 0179 is in `next` (`49cd837c`) and merged into this branch. For vision no new hook is needed (B 12:25 agreed I build it; it turned out to exist): a vision item is lifted only when its own label words and characters give its own label and a valid shape **and** its characters equal OCR's digits in the box. Its covered placement then settles a text reading's `CHARACTERS_UNSURE` at the same place through the existing merge rule (0163 E11: a reason about the place gives way to the other reader's own placement; a reason about the kind never does). That is 0179's "two readers agree" with vision as one reader.
- Shown live on v6d-19: the text reading of the licence was `CHARACTERS_UNSURE`; the vision item read the same characters under "4d DLN"; the finding is covered (expected).
- Test: `Task0184VisionOwnWordsTest.aLiftedVisionItemSettlesTheTextReadingsUnsureCharactersAtTheSamePlace` (without the model's words the finding stays with a person).
- The second check's prompt is unchanged (it does not ask for characters).

## Notes
- No schema change, no dependency change. The vision job file stays in the case's processing store and is deleted with the case.

No other product's name or behaviour in code.
