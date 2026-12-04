# Report 0195: vision Review causes and unplaced values

Date: 2026-12-03
Branch: `feature/0195-vision-review-causes`, from `next` `1dba4202`; `next` `9c1b8007` (A's 0194) merged in. 0194 moves a box with **no** word onto the model's characters a row away (`placedOnOwnCharacters`); 0195 then moves a box holding other words onto the characters on its own row (`placedByOwnCharacters`). Both run, in that order. Built and tested in worktree `lv-c-base` (owner).
Outcome: **done**; pre-merge in the slot (see Proof).

## Plan check and answers
- Plan check in QUEUE-C (C1–C4, question on CVV). Design chat 23:48: C1–C3 approved; C4 (a), prompt v5 with CVV; also v6d-18 (marching items) and real-10 (unknown types) from B's 0193.
- Not mine: the passports' MRZ lines as licences (B's 0193, 6 of the 8 "alone" cases), v6-19 `-04` box one row low and v6-22 photo-ID date (A's 0194).
- No schema change, no dependency change, no frozen area.

## Change

### C1: the lift compares the value words, in reading order
- **Cause:** `OcrLabelBinding.textIn` orders a box's words by height first. A sloping row came out scrambled (v6b-19's W-2 SSN), and a box that also held its label ("DL 7084-55-0283", real-13) never equalled the model's characters, so 0184's lift did not apply.
- **Fix:** `OcrLabelBinding.inReadingOrder` / `valueIn`: the words with a digit, row by row, left to right. Under 0190's misread rule the same characters beside a stray mark count too (real-05 "05/07/1973" plus a mark).

### C2: a box beside its value
- **Cause:** v6d-23, v6d-26: the SSN box on "number ending in", the digits right of it (`BOX_WORDS_NOT_KIND`). v6b-26, v6b-16: the DOB box on "C. Thibodeaux, born", the date after it.
- **Fix:** `VisionFindings.placedByOwnCharacters`. A box holding none of the model's characters is moved onto the one run of words on the same row, within one box width, whose characters are exactly the model's (or the digits after "ending in"). Two runs, another row, or the characters already in the box: not moved. Trace step `vision.placedByOwnCharacters`.

### C3: rows that are no number
- real-21, real-05: an ID card's NAME row as a licence. Dropped when **both readers** say no number: no digit in the page's words in the box and none in the model's characters (`noNumberEither`). Not for DOB, signature or face.
- real-13 (and real-05's round): the ADDR row as a licence, read unsurely. Dropped when both name the same label of something else: the model's label is the box's first word, and the own-label rule drops the item on the model's words **and** on the page's words after the label (`otherLabelEither`). "Addr" added to the other-label list. A strong shape under another label still goes to a person (`OTHER_LABEL_CLAIMS`, the leak guard, kept; tested with a valid SSN under "ADDR").

### C4: CVV in vision
- **Cause:** OCR reads the "Security Code" cell as "=" (v6-09, v6d-09) and the vision prompt had no CVV type.
- **Fix:** prompt **v5** = v4 plus "CVV: a card's security code, 3 or 4 digits, printed or written after CVV, CVC or Security Code" (`vision-prompt-v5.txt`); `VisionPageResult.Kind.CVV` → `EntityType.CVV` (a locked kind). Judged like every item: own label and valid shape → covered; never dropped by vision alone. The second check's own prompt is unchanged and does not ask CVV.

### v6d-18 and real-10 (from B's 0193)
- **v6d-18:** the model listed one credit score 46 times, one row lower each time, and ended normally; 0190's exact-repeat check missed it. Now 3 or more items of one kind with the same characters and label are one item (the first); the page is asked once more and is `READ_IN_PART`. Two alike stay two.
- **real-10:** types the model invents for an ID card's other fields (NAME, ADDR, EXP, CLASS, …; a fixed list) are skipped, not unplaced. Any other unknown type still makes the page incomplete (fail closed).

## Proof

**Unit tests:**
- `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,DetectionScoring*Test,LabelFree*Test,OwnLabel*Test' -Dsurefire.failIfNoSpecifiedTests=false`: BUILD SUCCESS, 0 failed (before C4).
- `... -Dtest='VisionModelAdapterTest,Task0195VisionPlacesTest,*Vision*Test,SecondCheck*Test,DetectorVersion*Test'`: BUILD SUCCESS, 0 failed. `VisionModelAdapterTest` 30, `Task0195VisionPlacesTest` 9.

**Pre-merge** (merge slot, 4 Dec 00:02), on `582f0e50` (the branch with `next` `9c1b8007` merged in):
- **Backend:** `cd backend; mvn -o -B -Pdev-build clean verify` in `lv-c-base`, with my own throwaway PostgreSQL (`lv-c-0195m-pg`, `LEXAVAULT_TEST_PG_*`, removed afterwards): **BUILD SUCCESS**. Domain 176, application 743, scan bridge 149, infrastructure 353 (2 skipped), API 1242 (8 skipped), 0 failed.
- **Frontend:** no change; not run.

**Live page replays** (`PageReplayTool` through Maven, `REPLAY_AI=live`, the set's kinds). Before = `next` `1dba4202`; after = this branch. Vision items for a person on page 1:

| Page | Before | After |
|---|---|---|
| v6b-19 `584947863492-02` | SSN `CHARACTERS_UNSURE` | covered (lift) |
| v6b-26 `465109821653-04` | DOB `CHARACTERS_UNSURE` | DOB moved onto the date, covered; SSN moved onto the last four, merges into the text cover |
| real-05 `610030764974-id-copy` | DOB `SHAPE_NOT_VALID` | 0 (DL and DOB covered) |
| real-13 `610091726450-id-copy` | 2 (NAME, ADDR rows) | 0 (both dropped; DL covered by the lift) |
| real-21 `610076137036-id-copy` | NAME `BOX_WORDS_NOT_KIND` | 0 (NAME and ADDR rows dropped) |
| v6d-23 `463972612519-03`, v6d-26 `463633326710-04` | SSN `BOX_WORDS_NOT_KIND` | moved onto the digits, merges into the text cover |
| v6-09 `733747041226-02` | CVV not placed (no finding) | CVV covered by vision ("Security Code", "807") |
| v6d-09 `733367657253-02` | CVV not placed | CVV covered by vision ("784") |
| v6d-18 `585925192779-02` | B's run: 46 marching scores | this run the model did not march (3 items, score covered) |
| real-10 `610036776845-id-copy` | B's run: unknown types, `ITEM_NOT_PLACED` | this run the model gave no such types; DL and DOB covered |

**Left, and why:**
- v6b-16 `589479034578-02`: the DOB stays with a person. OCR read "24,1976," at confidence 0.0, and the model gave no label: truly uncertain.
- v6d-18 and real-10: the model did not repeat B's answers on these runs, so the marching and skip rules are proven by unit tests only.
- v6d-18, after: the final check's vision reading (the second check's own prompt, unchanged, no characters) listed one credit score 93 times. It held 83 places, so the case goes to a person (fail closed). B's run had none there; it is the model, not this change. My rule needs the same characters, so it does not join them. **Open:** a marching run without characters in the final check.
- Text-path AI items (real-10 DL `SHAPE_NOT_VALID`, real-10 and real-21 DOB `LABEL_NOT_RECOGNISED`) are B's 0193.

## Tests removed or changed
- `VisionModelAdapterTest`: `thePromptIsV4` checks only the v4 file now; new `thePromptIsV5`, `aCvvItemIsItsOwnKind`, `anItemThatMarchesDownThePageIsOneItemAndThePageIsReadInPart`, `anIdCardsOtherFieldsAreSkippedButAnUnknownTypeStaysUnplaced`; `kindsAndBoxes…` expects v5.
- New `Task0195VisionPlacesTest` (9).
- **My own first expectations were wrong, and the cases were corrected (not the code):** the "twice" case's window; the C3 control expected `BOX_WORDS_NOT_KIND` (now a direct `noNumberEither` check); a C1 control expected `CHARACTERS_UNSURE` (got `LABEL_NOT_RECOGNISED`: now "a person"); "123-45-6789" is no valid SSN (now 412-56-7890); "CVV off" can't happen (CVV is locked), so that check became the "=" cell going to a person; the NAME + "D123" control is now dropped by `otherLabelEither`, as the text path's own-label rule would, so it checks `noNumberEither` alone.
- **Code changed after the first test run:** the last-four suffix is tried first when its prefix words are in the box.

## Maps
- 04-ocr-vision: prompt v5, kinds, CVV mapping, the 0195 paragraph (C1–C4), marching items, skipped types.
- 01-rules: "Addr" in the other-label list. DETECTION-MAP: trace step `vision.placedByOwnCharacters`.
- REGISTER: **LV-276 FIXED** (high); counts updated, with A's LV-275 (medium, FIXED), which `next` had not counted. The counts table was already behind the summary rows before this task (259 rows, 255 counted); I did not recount it.
- check-refs: 0 broken.

## Independence
No other product's name or behaviour in code.
