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

**Still to do:**
- The leak traps with the change, on Gemma QAT and Mistral (after the owner's test).
- `granite3.2-vision`.
- (c) Gemma or Mistral as the text model.
- Before any merge: the full pre-merge, and a `--quick` with Qwen to show the change costs nothing there.

**Maps:** `01-detection/04-ocr-vision.md` (0225). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
