# Report 0249: a loop of placeholders on their own covers is read in full

Date: 2026-12-06
Branch: `feature/0249-placeholder-loop`, from B's tip `2a4b433b` (= C's 0245 `6f057a71` + A's 0246/0247 `23e695bf`), as the design chat asked. Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight).
Source: B 03:16 (v6-18 READ_IN_PART, the one Review cause of that case); C's look at the round logs and a live replay; design chat 6 Dec 04:42: P-C1 yes, plus half the cover's area, no digit anywhere in the looped text, an added item off a cover held.

## Cause
- v6-18's credit authorisation p1 was held `READ_IN_PART` in 8 rounds since 5 Dec 14:18, every time the same page (other pages at most once).
- Replay on `6f057a71` (live Qwen, C's own CPU reading service on 8775): Find reads the page in full. Before review the final check's answer lists the covered score twice and passes. Before keeping, its answer lists the SSN once, then **the same item 77 times: CREDIT_SCORE, characters `XXXX`, one box** on our own score cover, until the 4096-token limit. Asked again (0190: penalty 0.3, "do not list these again") it answers `{"items": []}`, complete.
- 0190's rule (a page whose answer looped is never read in full: v6d-09's handwritten code stayed readable) then makes it one page check.

## Change (holds less: full proof needed)
- `VisionPageResult` carries `looped`: for a page read in part, the items its answer repeated, named only when every one is a placeholder (characters given, no digit), none marched, and the second asking was read in full (not cut short, no repeat, no march, nothing it could not place). Otherwise empty, as before. Only a page read in part may name them.
- `VisionModelAdapter`: each answer keeps the items it listed again (`Answer.repeated`); `onlyPlaceholdersLooped`; log `VISION_LOOPED_ON_PLACEHOLDER page= items=` (counts only). The page is still `READ_IN_PART`.
- `SecondCheck.readItems`: such a page is read in full only when **every** looped item has no digit anywhere in its characters, its box lies over **at least half the area** of a full cover of its own kind (`LOOPED_COVER_SHARE` 0.5; v6-18's box: 52 %), and it is on its own cover by 0242's five guards with 0246's placeholder rule (`onItsOwnCover`); and **every other item** of the answer, the second asking's included, overlaps a full cover (`loopedOnOwnCovers`; the finished page's words known, the kind switched on). Then there is no `READ_IN_PART` page check, each item is still decided as before, and 0205's allowance for items without characters on a looped page (`onlyTheLoop`) no longer applies. Anything else: one page check `READ_IN_PART`, as before. Debug trace `vision.loopOnOwnCovers`.
- `VisionPageReader.onPage` turns the looped items back onto the page with the rest.
- Detection's own vision reading is unchanged (a looped page there is still read in part).

## Tests
- `Task0249PlaceholderLoopTest` (12): v6-18's loop on its own cover → no page check. Still one page check `READ_IN_PART` for: no looped items named; a looped item off its cover; characters with a digit, or none; another kind's cover or a cover without its value; the covered value readable elsewhere; one of two looped items off its cover; the kind switched off; a looped box over less than half its cover (37 %, which 0242's guards alone take; at 52 % read in full); a second asking that adds a readable item off any cover (an added item on a cover: read in full). A cleared loop holds an item without characters (both ways). Only a page read in part names looped items.
  - Red without each part (code put back after each): the rule off: 2 failed (`v618APlaceholderLoopOnItsOwnCoverIsReadInFull`, `aClearedLoopNoLongerLetsAnItemWithoutCharactersGo`); the loop flag kept after clearing: 1 failed (`aClearedLoopNoLongerLetsAnItemWithoutCharactersGo`); a quarter of the cover instead of half: 1 failed (`aLoopedBoxOverLessThanHalfItsCoverIsStillOnePageCheck`); items off a cover allowed: 1 failed (`aSecondAskingThatAddsAReadableItemIsStillOnePageCheck`).
- `VisionModelAdapterTest` (+3): a placeholder loop names the looped item; a value loop, a placeholder with a value, a second asking that repeats, can't place an item, or is cut short name none; a placeholder repeated in a complete answer is read as before.
- Unchanged and green: `Task0196FinalCheckVisionTest` 4, `Task0205FinalCheckTest` 17, `Task0210PageCheckCauseTest` 6, `Task0242OwnCoverTest` 8, `Task0242OwnCoverReadTest` 3, `Task0246PlaceholderOwnCoverTest` 6, `FinalPatternCheckVisionTest` 8, `VisionFindingsTest` 15, `VisionModelAdapterTest` 36 (33 before + 3).
- Full module run (`mvn -o -B -Pdev-build test -pl securedoc-api -am`, below-normal priority): domain 176, application 1032, infrastructure 393 (107 skipped: database tests without a Postgres), API 1266 (168 skipped), 0 failed.

**Maps:** `01-detection/05-redaction.md` (0249 line before 0210), `01-detection/04-ocr-vision.md` (0190 line), `REGISTER.md` LV-308. `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
