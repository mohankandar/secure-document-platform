# Report 0222: a vision box that cannot be built never stops the document (v6-16)

Date: 2026-12-05
Branch: `feature/0222-vision-box-never-stops`, from `next` `93f2adc1`. Built and tested in worktree `lv-b-0222`.
Outcome: **done**; pre-merge passed. Merged into `next` 5 Dec after PR #79 (design chat 08:20, first of round 9). REGISTER LV-294.

## Plan check
QUEUE-B 5 Dec 00:19 (design chat: option (a) of B's 00:15 question, the first round 9 fix). No schema change, no dependency change, no frozen area (the Review screen already shows an LV code as a page check's cause, with its general "check this page by hand" words).

## Why
In B's v6 re-run of 5 Dec (`20261205-044118`, on `next` `93f2adc1`), v6-16 `bank-cordova` stopped at the vision step with `LV-REV-006` from `FindingLocation.BoundingBox` (a box outside the page or with no size). It failed closed and nothing was delivered, but the case could not be worked. The log has no stack trace.

## Cause
`VisionFindings.ownCharactersNear` (task 0198) joins a row's words in text order and took the box from the first word's left to the last word's right. On a row read twice (task 0099 adds the page's stored text after OCR's), a later word can stand left of an earlier one. The width is then below zero and the box throws. The test reproduces this exact error on `next`: `Width must be > 0.0 and <= 1.0, got: -0.0175`. This is the likely cause of v6-16. Without a stack trace, that is not proven for the case itself.

## Change
- `ownCharactersNear`: the run's box is the union of its words (left-most left to right-most right, top-most top to bottom-most bottom). It only grows.
- **The net**, in `VisionFindings.of`: each item is decided in `fromItem`. An item whose box cannot be built (`LV-REV-006`) is left out and logged `VISION_BOX_NOT_VALID page= kind=` (no value). Its page gets **one** page check for a person (`UNREAD_PAGE`, cause `LV-REV-006`, `VisionFindings.BOX_NOT_VALID` / `boxNotValid`). The page's other items are kept. Any other error still stops the document, as before.
- **Not done, unlike the plan check:** a second net in `SensitiveDataDetectionService.withVision`. The page's other vision steps (agreement, own-value filter) build boxes only from boxes that are already valid (`widened`/`box` keep them on the page; `union` of valid boxes). Once `of` is safe, that catch could not be reached, so no test could cover it. It was removed before the build.

## Proof
**Unit tests:** `Task0222VisionBoxNeverStopsTest`, 4 tests:
- a row read twice gives the run the box over all its words (0.200 to 0.240);
- the same page never stops the document and raises no page check (what the item becomes is decided by the rules as before: here its box's words "2 74" hold no score, so it is dropped as `SHAPE_NOT_VALID`);
- a word read with no height: the page gets one page check `LV-REV-006` with no place, and the page's SSN item is kept;
- a page with good boxes raises no check.

**Red on `next` `93f2adc1`:** the same test (with the constant written as its value `"LV-REV-006"`) gives **2 errors**: `Width ... got: -0.0175` and `Height ... got: 0.0` (`CodedArgumentException`). The other two pass on `next` too: they guard against a change in behaviour.

**Commands:**
- `cd backend; mvn -B -o -Pdev-build -pl securedoc-application test -Dtest='Task0222*'`: 4 passed.
- `... -pl securedoc-application -am test -Dtest='Task0222*,Task0198*,Task0194*,Task0205*,*VisionFindings*'`: the other 56 passed.
- Pre-merge on origin/next `93f2adc1` + 0222: `mvn -B -o -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-b-0222-pg`, removed): BUILD SUCCESS. Domain 176, application 885 (881 + 4), scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped; 0 failed.
- Pre-merge again on origin/next `513fe66e` (PR #79 merged by the owner 08:16; `next` merged into the branch, `e5d2ff4b`): `mvn -B -o -Pdev-build clean verify` with my own throwaway PostgreSQL (`lvb-0222b-pg`, removed): BUILD SUCCESS. Domain 176, application 885, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped; 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps
`01-detection/04-ocr-vision.md` (the 0222 entry; the 0198 entry's line numbers updated), `REGISTER.md` LV-294 (medium, FIXED).

No other product's name or behaviour in code.
