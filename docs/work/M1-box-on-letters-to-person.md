# A held vision box on a label: the page goes to a person too

## Why
On a sealed loan form (fs1n-08), a vision model read a credit score and boxed its label's line, not the value. The trace (read-only, shapes only) shows:
- OCR read the words in the box as two single letters, with no digit;
- the model's digits stand nowhere on the page;
- the box counted as trusted (it holds no digit), so the item was held on the label (CHARACTERS_UNSURE), and accepting it covers the label, not the value;
- Verify's count of the value is 0 both before and after, so it cannot catch this.

## Change (switch, default off)
This is option (b) from the PERMISSION post (02:33), still waiting for the design chat's answer.

`securedoc.detection.box-on-letters-to-person.enabled` (`boxOnLettersToPerson=` in the start-up line). When an item meets all of these, its box stays and its page also goes to a person (`ITEM_NOT_PLACED`):
- it is found and held on its box;
- the model read digits that stand nowhere on the page;
- the words in its box are letters only.

A box on signs ("=") stays as before, since signs may be the value as OCR read it. Nothing is uncovered and no cover grows.

- Code: `VisionFindings.boxOnLettersOnly`, `VisionFindings.boxOnLettersToPerson`.
- Wiring: `withBoxOnLettersToPerson`, `AssistantConfig`, `OperationsLogLines`.
- Replay: `ReplaySwitches.FIND`.
- Map: `04-ocr-vision.md`.

## Tests (made-up page, values made up)
- `BoxOnLettersToPersonTest` (4):
  - a box on two stray letters sends the page to a person;
  - switched off, the item is held on its box with no page check, as before;
  - a box on signs: no page check;
  - a box on the value as read: found, no page check.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1674/0.
- securedoc-api: StartupSettingsLineTest, ReplaySwitchesTest, PageReplayTool tests: 23 run, 0 failed, 1 skipped.
- Maps: `python docs/architecture/maps/check-refs.py .` 0 broken.

## Its own cause (C's should; the design chat said yes to (b) at 03:07 and to the cause at 03:54)
The page check now carries its own cause, `BOX_ON_LETTERS`, not `ITEM_NOT_PLACED`, so the review split can count what this switch adds. A page gets one page check: `ITEM_NOT_PLACED` when it has that too. The new cause is one of `NotPlacedPageCheck.CAUSES`, so a person who dismisses it has not finished the page, the same as for `ITEM_NOT_PLACED`. Review words: "Value not under its box: check by hand".

- `BoxOnLettersToPersonTest`: the page check has its own cause, and there is one page check. `Task0225NotPlacedPageCheckTest`: the new cause is known as not placed.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1674/0.
- Frontend: `npx tsc --noEmit` clean; `test:vocabulary` 370/0; `test:tablet` 110 passed.

## Waits for
The design chat's answer to the PERMISSION; then a gate (how many handwritten pages it adds) and a look.

No held-back or sealed page became a case or a test.

No other product's name or behaviour in code.
