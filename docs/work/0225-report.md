# Report 0225: replacing the Chinese AI models

Date: 2026-12-05
Branch: `feature/0225-model-swap` from `next` `3fa252a2`. Built and tested in worktree `lv-c-base`.
Outcome: **no candidate replaces the current models on this machine yet.** The change built for them (a vision item placed by its own characters; its box trusted only where the value shows; a "not placed" page check does not finish its page) is kept: with it both gemma3:12b-it-qat and mistral-small3.2:24b hold the 14 leak traps (11 each before). But as text and vision model, Gemma sends 49 of 60 cases to Review with 23 over-redactions as proposed, and Mistral (16 GB) does not fit the 16 GB card and is too slow to finish a quick check. granite3.2-vision keeps a leak trap. Tonight's build stays on today's models (design chat 16:30); a mixed pair (a non-Chinese vision model with another non-Chinese text model) is a round 10 measure.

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

## The quick checks (`--quick --reading python`, v6d + v6, 60 cases; design chat 14:10)
On `e211d7fd` (this branch), the scorer kept on today's vision model (`--scorer-vision-model`, added here: before, a round was scored by its own vision model), the traps with the candidate's settings (`--traps-ai-settings`). B ran the baseline with today's models.

| | today's models (B) | gemma3:12b-it-qat as text and vision | mistral-small3.2:24b as text and vision |
|---|---|---|---|
| Leaks before / as proposed | 0 / 0 | 0 / 0 | not scored |
| Over-redaction before / as proposed | 0 / 0 | 0 / **23** | not scored |
| To Review (target 7) | 16 | **49** | not scored |
| Stopped (FAILED) | 0 | 3 (v6d-26, v6-09, v6-16) | |
| Leak traps | 14 of 14 | 14 of 14 | 14 of 14 (own run) |
| Time | 45 min | 58 min | stopped after 31 min: 68 of 208 documents through detection |
| GPU | 15.9 of 16.3 GB | 9.1 GB + the scorer's 6.6 GB | 16 GB, 15% of it on the CPU |

- Gemma's over-redaction: 20 of 23 are bank statements' transaction references its **text** model calls account numbers; also a loan number as SSN, an HOA account number, and an MRZ passport number as a licence (vision). Its Review: the final check's CHARACTERS_UNSURE (63 items, 28 cases) and ITEMS_NOT_PLACED (41, 26), detection's ITEM_NOT_PLACED (19, 16), its text model's LABEL_NOT_RECOGNISED (16, 10). Report `test-tools/owner-run/results/benchmark-20261205-212436.md` (in the worktree, not committed).
- Mistral: stopped at 16:56 to free the slot (no score was possible by 17:50; the round would have ended about 18:30). About 3 times slower than Gemma here.
- granite3.2-vision (with Gemma as text model): kept leak trap 2 also with (c)+(ii); stopped at trap 5, about 5 min a trap.
- Today's models with this change: Review 16 of 60 (5 on `next` that morning), 10 from ITEMS_NOT_PLACED. A found the main cause, a 0218 bug: under the python reading the covered values were cut from Tesseract's text at docTR's offsets, so the covers carried wrong characters. Fixed in 0228 (A, LV-297), which is built on this branch.

**Proof run:**
- Application tests on `b80e037c`: 915 run, 0 failed (above). Tool tests on `e211d7fd`: `node --test test-tools/owner-run/*.test.mjs test-tools/lib/ai-settings.test.mjs`: 55 pass.
- The full pre-merge (`clean verify`) of this code was A's on 0228 `b3ceaac5` (this branch plus 0228): BUILD SUCCESS, 0 failed (domain 176, application 923, scan bridge 149, infrastructure 370 / 2 skipped, API 1267 / 10 skipped).
- Merged into `next` with 0228 (B, round 9), not on its own.

**Round 10:** a mixed pair (Gemma or Mistral for vision, another non-Chinese text model); a "not placed" item that can't be dismissed with one click in Review (design chat 13:40); both readings at once in the final check ((iii)); a smaller Mistral or a larger card for Mistral.

**Maps:** `01-detection/04-ocr-vision.md` (0225), `01-detection/05-redaction.md` (0119 exception, covers carry characters), `REGISTER.md` LV-296. `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
