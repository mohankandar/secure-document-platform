# Report 0225b: a word for a black bar is not a value

Date: 2026-12-05
Branch: `feature/0225b-bar-words` from `next` `12824429`. Built and tested in worktree `lv-c-base`.
Source: A's replay of the 6 cases still sent to Review by ITEMS_NOT_PLACED (QUEUE-A 18:49): all 50 held items were `ON_ANOTHER_COVER`, and the model's text was a word it writes for a black bar, with no real digit. No task file; asked in QUEUE-C 18:58 (C takes A's proposal (1'')).

## Plan check
The cause is in 0225's `VisionFindings.ownCharactersNowhere`: it counted a digit after `characters()` maps the lookalike letters O, I and L to 0 and 1, so "BLOCKED OUT" read as a value standing nowhere on the page, on a cover of another value, and its page was held. No schema change, no frozen area, no dependency.

## Change
- `VisionFindings.ownCharactersNowhere`: only a text the model wrote with at least one real digit is a value for 0225's checks (detection and the final check use the same method). A bar word now goes on to the checks after 0225 (on a cover: the covered value; elsewhere: decided on the page's words as before 0225). A text with real digits is unchanged, so a real value on another value's cover is still held (0225 (c)).

## Tests
- `Task0225FinalCheckPlacesByCharactersTest` +3: a bar word on a cover is not held as "not placed" (three words); the same word off a cover is decided on the words, never "not placed"; a real value on another value's cover is still held. The first fails without the change (checked by taking the line out once, then putting it back); the other two pass both ways and guard the rest.
- `mvn -o -B -q -Pdev-build test -pl securedoc-application -am -Dtest='com.securedoc.platform.application.**.*Test' -Dsurefire.failIfNoSpecifiedTests=false`: **926 run, 0 failed**. No existing test changed.
- Not run: a replay or `--quick` (the slot is B's overnight benchmark); A's 6-page replay or the next `--quick` will show the Review effect.

**Maps:** `01-detection/04-ocr-vision.md` (0225 entry), `REGISTER.md` (LV-296 follow-up). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
