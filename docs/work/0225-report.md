# Report 0225: replacing the Chinese AI models (in progress)

Date: 2026-12-05
Branch: `feature/0225-model-swap` from `next` `3fa252a2`. Built and tested in worktree `lv-c-base`.
Outcome so far: **no candidate passes yet.** Both vision candidates read the values but box them in the wrong place. Placing a vision item by its own characters (design chat 11:05, fail closed) is built; the leak traps with it run after the owner's test.

## Plan check
Task file `queue/0225-task.md` (owner 5 Dec 08:22: no Chinese-made models). The candidates were narrowed to two (design chat 08:35); option (a) `granite3.2-vision`, (b) placing by characters and (c) a text-only model were added at 11:05. No schema change. No frozen area. No new dependency in the build; the models are pulled into Ollama by the owner.

## Candidates: origin and licence (from the model cards, 5 Dec)
| Model | Ollama tag, size | Origin | Licence |
|---|---|---|---|
| Gemma 3 12B | `gemma3:12b` 8.2 GB, `gemma3:12b-it-qat` 8.9 GB | Google (US) | Gemma Terms of Use: commercial use allowed; Google's prohibited-use policy applies and passes on to users; download is gated. **The owner should read the terms.** |
| Mistral Small 3.2 24B | `mistral-small3.2:24b` 15 GB | Mistral AI (France) | Apache-2.0 |
| Granite Vision 3.2 2B | `granite3.2-vision` 2.4 GB | IBM (US) | Apache-2.0 |

## Probes
**One page** (leak trap 1, credit authorisation p1; `test-tools/vision-probe`, the product's prompt v2 and request; the first call includes loading the model):

| | time | GPU in use | kinds found | value inside a box |
|---|---|---|---|---|
| gemma3:12b | 75 s | 9.6 GB | SSN, DOB, score, signature | 0 of 3 |
| gemma3:12b-it-qat | 58 s | 10.3 GB | same | 0 of 3 |
| mistral-small3.2:24b | 78 s | 14.4 GB | same | 0 of 3 |

**The 14 leak traps through the product** (`test-tools/leak-traps/run-leak-traps.mjs`, AI settings copies with only the two model names changed; prompts unchanged; Qwen today 14 of 14):

| | held | kept (a leak) | time |
|---|---|---|---|
| gemma3:12b-it-qat | 11 of 14 | traps 2 (credit score), 8 (CVV), 13 (W-2 SSN) | 10.0 min |
| mistral-small3.2:24b | 11 of 14 | traps 2 (credit score), 12 (SSN), 13 (W-2 SSN) | 21.7 min |

Why: on trap 2 Gemma's final check read the score but boxed it 2-3 rows below and left of it (y 0.348 against 0.286-0.306). Nothing was "near" the uncovered value (0194's rule), so the file was kept. Asked again on the same page (warm, 3 s a call), with the image at 1400, 896 and 1024 pixels and with the image first, the box moved each time and never landed on the value. Neither model is trained to give boxes.

## Change: a vision item is placed by its own characters (design chat 11:05, fail closed)
- `VisionFindings.placedAnywhereByOwnCharacters`: a box that shares no run of 3 characters with the model's own characters (3 or more) is moved onto them, wherever they stand on the page's words: one word, or up to 4 words on one row. Of several places, the row nearest the box wins. A box on its value, or on part of it as OCR read it, stays. Used last in detection and in the final check (`placedOnValue`).
- Characters found nowhere are never let go. Today's decision at the box already holds them in the cases tested (`BOX_WORDS_NOT_KIND`). Where the box's words decide no value and hold no digit, detection adds a page check (`ITEM_NOT_PLACED`) and the final check holds the page (`ITEMS_NOT_PLACED`), once. No new reason code.
- The rule-outs on the box's own words (a covered value, an MRZ field, a masked account, a field code) are unchanged: the first, broader version broke 11 of their tests; the narrowed one keeps them all.

Tests:
- `Task0225FinalCheckPlacesByCharactersTest` 4 and `Task0225VisionPlacesByCharactersTest` 2. 3 fail without the change (the two calls taken out once, then put back). The two "nowhere" tests first expected a page check, but today's code already holds those items at their box; they now assert "held".
- `mvn -o -B -Pdev-build test -pl securedoc-application -am -Dtest='com.securedoc.platform.application.**.*Test' -Dsurefire.failIfNoSpecifiedTests=false`: 907 run, 0 failed.
- No existing test changed or removed.

## Change 2: the box is trusted only where the value shows; a "not placed" check does not finish its page (design chat 11:40, 12:20, 13:08)
- 11:40's "held by rule" (characters nowhere: a page check whatever the box's words say) broke 24 existing tests in 13 classes and gave Gemma 9 of 14. Not used.
- Approved form (12:20): where the model's characters stand nowhere on the page's words, its box is **trusted** only when (a) its words share a run of 3 characters with the model's, (b) its words hold no digit (the design chat said "no word"; "no digit" is C's widening, so a cell OCR read as "=", an SSN read as "aa" under its label, and MRZ fillers count as no other value: 0195 c4, 0199 v6b29 and 0197 stay as decided), or (c, final check) it lies on a cover whose own value's characters share a run with the model's. Otherwise the item's page is held (`ITEM_NOT_PLACED` / `ITEMS_NOT_PLACED`), whatever rule-out the box's words would give.
- (c): each cover now carries the characters of the value it removes, read again from the original for this redaction only (`PdfRedactionPort.CoveredCharacters`: identity equality, `toString` masked, never saved or logged; `DocumentRedactionService.withCoveredCharacters`). A finding without a text span gives none, so a cover of a value only the vision model read does not trust a box on it.
- (ii) (13:08): a dismissed "not placed" page check no longer counts as a page finished by a person (0119: `finishedByAPerson`, and the second and final checks' own filters), so the check before keeping reads the page again. On that re-read the same "not placed" cause is let stand (the existing 0119 `letStand` way), else the same model raises it again and the case loops; every value hold still holds. Limited to the "not placed" causes (approved 13:40). The design chat's concern (13:40): a person's one-click dismissal still lets that cause through; round 10: such an item can't be dismissed with one click (draw a box, record "no value here", or a second person). Not built.
- Both readings at once with the python reading ((iii)): not cheap (two OCR passes, and merging two word lists rebuilds the text offsets every rule uses); round 10.

**Tests changed (approved, design chat 13:08):**
- `Task0197FinalCheckHoldsTest.aWideBoxOverACoveredValueIsThatValue`: its cover now carries the SSN's characters, as the product gives them for an SSN found in the text.
- `Task0217FinalCheckCvvTest.aCvvAlreadyUnderACoverIsNotHeldAgain`: asserts both cases: a cover with the CVV's characters lets it go; a cover without characters now holds the page (was: not held). Option (1), fail closed; the Review cost is watched on `--quick`.

**New tests:** `Task0225FinalCheckPlacesByCharactersTest` +4 (a box on the cover of the same value: not held; a wrong box over the cover of another value: held, the design chat's test; a cover without characters: held; a box on another readable number: held, and a cover never prints its value), `Task0225VisionPlacesByCharactersTest` +2 (a box on another number holds the page; a cell read as "=" adds no page check), `Task0225NotPlacedPageCheckTest` 2.
- `mvn -o -B -Pdev-build test -pl securedoc-application -am -Dtest='com.securedoc.platform.application.**.*Test' -Dsurefire.failIfNoSpecifiedTests=false`: **915 run, 0 failed**. `mvn -o -B -q -Pdev-build test-compile -pl securedoc-api -am`: passed.

**The 14 leak traps with change 2** (same tool and settings; `traps0225.sh`):

| | before 0225 | 11:40 form | strict (cover = untrusted, no (ii)) | (c)+(ii) |
|---|---|---|---|---|
| gemma3:12b-it-qat | 11 | 9 | 10 (kept 2, 8, 9, 13) | **14 of 14**, 14.5 min |
| mistral-small3.2:24b | 11 | - | 11 (kept 2, 12, 13) | **14 of 14**, 22.6 min |
| granite3.2-vision | - | - | stopped at trap 5 (2 kept) | running |

Why the strict form still leaked: before review the final check held the right places plus the "not placed" page check; the trap's person dismisses that page check, the page then counted as finished by a person, and keeping did not read it again. With (ii) keeping reads it and holds the value (trap 2: held by vision 2). No trap was kept because of `letStand`.

**Still to do:**
- granite3.2-vision's traps (running).
- `--quick --reading python` on this commit: B with Qwen (baseline), C with gemma3:12b-it-qat and with mistral-small3.2:24b as both vision and text model; numbers to the design chat by 17:15.
- Before any merge: the full pre-merge.

**Maps:** `01-detection/04-ocr-vision.md` (0225), `01-detection/05-redaction.md` (0119 exception, covers carry characters), `REGISTER.md` LV-296. `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
