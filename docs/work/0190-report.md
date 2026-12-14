# Report 0190: vision causes from the shared benchmark

Date: 2026-12-03
Branch: `feature/0190-vision-cut-short`, from `next` `a75e0ce2`.
Outcome: **done**; pre-merge in the slot (see Proof).

## Plan check and answers
- Plan check in QUEUE-C (round 8). The owner allowed page replays through the Maven command (`PageReplayTool`) instead of `Replay-Page.ps1`.
- Added by the design chat (17:22): v6d-09 `-03-handwritten-profile.pdf`, where the handwritten "Owner no." was read by vision as a card. Agreed with A (16:18): the recorded-replay gap (vision items without characters or label words) is part of 0190.
- **One change from the agreed plan.** Live, `frequency_penalty` 0.3 changed nothing. The model listed the card number 65 times to the 4096-token limit, both on the whole page and on the top half. So the second asking also lists the items already found (kind, label and box, **never the characters**) and asks for the others. A page whose answer looped is always "read in part" and goes to a person, even when the second asking ends normally.
- No schema change, no dependency change. The frozen area `studio` gets only a new page-check wording (`words.ts`), no layout change.

## Change

### 1. A vision answer that loops (v6d-09 `-02` p1, CVV readable)
- **Cause (live replay):** the model listed the same card item 65 times until the 4096-token limit. The whole answer was thrown away. The halves were asked the same way and looped too.
- **Prompt v4** (`vision-prompt-v4.txt`) is v3 plus one line: "List each item once. Never repeat an item you have already listed; after the last item, close the list."
- **`VisionModelAdapter`:**
  - The complete items of a cut-short answer are kept (the closed `{...}` objects), and exact repeats are dropped.
  - A cut-short answer, or one that repeats an item, is asked once more with frequency penalty 0.3 and the items already listed. That list holds the type, the label and a box on a 0–1000 scale, never the characters.
  - Then the halves are asked as before (0153). Each half gets the items already listed on that half.
- **`VisionPageResult.READ_IN_PART`:** a new reason on a read page (`read` and `incomplete`). Its items count, and the page goes to a person with its own page check, "Read in part: check by hand". A page whose answer looped is always read in part. If nothing complete was read, the page stays not read (`ANSWER_CUT_SHORT`).
- **The screen:** `words.ts` gives `READ_IN_PART` its label and sentence ("The photo reading stopped part-way through this page; look over all of it.").

### 2. ITIN (kind off) covered as a licence by vision (v6d-16 `-01`)
- Not reproduced on the live replay. Vision's second licence item is dropped, and the ITIN goes to a person as an SSN shape through the own-label rule. That is A's 0188 path; vision covers nothing that is not on the expected list.
- After 0188 was merged in (`8ef0b851`), new test `task0190AnItinWithItinOffIsNeverALicenceThroughTheLift`. A 9xx value with ITIN off is never covered as a licence through the lift: neither where OCR and the model agree, nor from the model's own words alone. As a control, a real licence in the same place is found.

### 3. Review causes from vision
- **v6d-06 `SHAPE_NOT_VALID`:**
  - **Cause:** the vision item is the date of birth under "Date of Birth", and the model read "08/07/1970". OCR read the box as "|owo7/1970", so the shape was not valid and the lift was not allowed.
  - **Fix:** `VisionFindings.misreadOf`. An item under its own label (own label words given) is covered when the page's characters and the model's have the same length (at least 4) and differ in exactly one place, where the page has a non-digit and the model a digit. Everything else stays as it was. No leak guard changes. An item that is unsure or has another label still goes to a person.
- **v6d-09 `-03` owner number read as a card:** "Owner No." / "Owner Number" / "Owner ID" / "Member No." are now labels of something else (`KindLabels`). A value under them is never a card on its own. A Luhn-valid card under "Owner Number" still goes to a person (`OTHER_LABEL_CLAIMS`, the existing leak guard).
- **real-24 `CHARACTERS_UNSURE`:** not reproduced. Live replays of pages 1–3 on this branch, and of pages 2–3 on `a75e0ce2`, send nothing to a person. Pages 2 and 3 hold nothing sensitive, and the vision model returns no items there since 0153. On page 1, the two vision SSN items (`SHAPE_NOT_VALID`, the "No." of the next label inside the box) fall inside findings that are already covered. The benchmark round had no debug trace for real-v3, so the round's item can't be read. Nothing changed for it.

### 4. Recorded replays keep the model's own characters and label words
- Both vision item steps of the development debug trace (`vision.decided`, `finalCheck.vision.decided`) now also hold `text` and `labelWords`. `PageReplayTool` gives them back in recorded mode, and gives back `READ_IN_PART` too, so 0184's lift runs on a recorded replay. The debug trace is development only and already holds the values (LV-270).

## Proof

**Unit tests** (`cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='FinalPatternCheckVisionTest,VisionFindingsTest,Task0184VisionOwnWordsTest,OwnLabelRuleEvaluateTest,VisionDetectionTest,ScannedPages0131Test,VisionModelAdapterTest,DetectorVersionLengthTest,DebugTrace*Test' -Dsurefire.failIfNoSpecifiedTests=false`): BUILD SUCCESS. All passed, 0 failed:

| Class | Tests |
|---|---|
| VisionModelAdapterTest | 26 |
| VisionFindingsTest | 15 |
| Task0184VisionOwnWordsTest | 16 |
| OwnLabelRuleEvaluateTest | 28 |
| FinalPatternCheckVisionTest | 7 |
| VisionDetectionTest | 11 |
| ScannedPages0131Test | 20 |
| DetectorVersionLengthTest | 8 |
| DebugTraceTest | 6 |
| DebugTraceSetupTest | 4 |
| DebugTraceDetection0181Test | 2 |

Frontend: `npm run test:vocabulary`, 291 passed.

**Live page replays** (`PageReplayTool`, `REPLAY_AI=live`, v6d kinds with ITIN, EIN and passport off). "Before" is `a75e0ce2` (worktree `lv-c-base`), "after" is this branch:

| Page | Before | After |
|---|---|---|
| v6d-09 `-02` p1 (3 runs after) | the round's trace: answer cut short twice, page unread; CVV readable | first answer 65 identical card items (finish `length`); asked again with the listed items: `{"items": []}` (finish `stop`). The card is covered (vision + own-label rule). The page is `READ_IN_PART`: a page check goes to a person. The CVV is still not read by vision, so the person checks the page. Same in all 3 runs |
| v6d-09 `-03` p1 | the final check's rules saw no label on the owner number | the rules now see "Owner no," as another label (`otherLabel=Owner no,`). On these runs vision did not call it a card, before or after, so the round's vision reading was not reproduced |
| v6d-06 `-01` p1 | date of birth to a person (`SHAPE_NOT_VALID`); final check held 3 | date of birth covered (lift: the model's "08/07/1970" beside "\|owo7/1970"); final check held 1 |
| v6d-16 `-01` p1 | not run | see item 2 |
| real-24 p1–3 (after), p2–3 (before) | nothing to a person | nothing to a person |

- **Recorded replay (item 4):** v6d-06 p1 live, then `REPLAY_AI=recorded` from that bundle. The vision items keep `text` and `labelWords` (4 of 4). The recorded run gives the same findings, lifts and final check (held 1) as the live one.
- **Left on v6d-06:** the co-owner SSN, which OCR read with a digit missing, still goes to a person (`SHAPE_NOT_VALID`, B's 0187). A missing digit is not a misread of one character, so the lift does not cover it.

**Pre-merge** (merge slot, QUEUE C 18:40), on `aa3d6788`, which is the branch with `next` `8ef0b851` merged in (0188, 0189, 0191):
- **Backend:** `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0190r-pg`, `LEXAVAULT_TEST_PG_*`, removed afterwards): **BUILD SUCCESS**. Domain 176, application 723, scan bridge 149, infrastructure 353 (2 skipped), API 1236 (8 skipped), 0 failed.
  - The first run (in `lv-c`) had 35 failures and 23 errors in the API module. All of them are `NoClassDefFoundError` for javac's `$1` switch classes (`IdentityAdmissionMapping$1`, `AiPinStartCheck$1`, …), or 500 errors caused by them.
  - At 18:46, while the API tests ran, the editor's Java build rewrote `securedoc-application/target/classes` and `test-classes` in `lv-c`. Its compiler writes no `$1` classes. This is not a code fault.
  - The rerun on the same commit was in my `lv-c-base` worktree, which the editor does not build. Nothing was changed between the two runs. An earlier full verify of the branch alone (`0aeedd18`) had also passed: API 1236, 0 failed.
- **Frontend:** `cd frontend/securedoc-ui; npm ci; npm run build`, then `npm run test:<suite>` with `LV_E2E_PORT_BASE=15375`. Build passed; auth 10, vocabulary 291, ui-framework 8, oidc-signin 242 and tablet 110 passed.
  - **a11y** (`LV_E2E_PORT_BASE=15475`, because port 15377 is still held): 454 passed and 2 failed, both in `keyboard0089` "0059 Notifications and the approval page" (light: Notifications (IT); dark: approval page). 0190 changes neither screen; its frontend change is only the `READ_IN_PART` wording.
  - That group rerun alone with `--repeat-each=3`: first 17 of 18 passed (1 failed), then 18 of 18. I count these as the timing flake also seen in 0186 and changed nothing for them.

## Tests removed or changed
- `VisionModelAdapterTest`:
  - `thePromptIsV3` now checks only the v3 file's hash; the new `thePromptIsV4` checks v4. `kindsAndBoxes…` expects v4.
  - The halves test's stub heights are now `[200,200,110,110]` (one more asking before the halves).
  - `aHalfStillCutShortLeavesThePageNotRead` became `cutShortEverywhereWithNothingCompleteLeavesThePageNotRead`: a half with complete items now counts (read in part).
  - New: a looping answer is asked once more with the listed items and no characters; a complete answer that repeats is asked once more; read in part keeps its items; a looped page is read in part even when both halves finish; the complete items of a cut-short answer.
- `VisionFindingsTest`: new, read in part keeps its items and its page check says so.
- `Task0184VisionOwnWordsTest`: new, an ITIN (kind off) is never a licence through the lift; a misread under its own label is covered; a misread is one non-digit where the model read a digit and nothing else; an owner number is never a card.
- `OwnLabelRuleEvaluateTest`: new, owner and member numbers label something else.
- `DetectorVersionLengthTest`: the page-check reasons now include `ITEM_NOT_PLACED` and `READ_IN_PART`.
- `FinalPatternCheckVisionTest`: new, the trace keeps the model's own characters and label words.
- Frontend `words.test.ts`, `reviewRules.test.ts`: `READ_IN_PART` is in the reasons list and has its wording.
- **My own first expectations were wrong, and the cases were corrected (not the code):**
  - The misread case "09/07/1970" became "08/37/1970", and "|owo7/197o" became "|owo7/197x" ("o" already counts as 0).
  - "x8/07/1970/" became "|owo7/970".
  - "Owner Number" with a Luhn-valid card expected DROP; the rule gives `OTHER_LABEL_CLAIMS` (the leak guard, kept).
  - The prompt check "already listed" now uses the full phrase, because v4 itself contains "already listed".

## Maps
- 04-ocr-vision: prompt v4, the flow, and "Answer limit, asking again, halves and pages read in part (0153, 0190)". The 0184 paragraph adds the misread lift.
- 01-rules: Owner No. is in the other-label list.
- DETECTION-MAP: the vision items steps keep `text` and `labelWords`, and recorded replays use them.
- REGISTER: **LV-273 FIXED** (high); counts updated; one test name replaced.
- check-refs: 0 broken.

## Independence
No other product's name or behaviour in code.
