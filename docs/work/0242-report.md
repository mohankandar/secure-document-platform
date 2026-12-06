# Report 0242: a vision item on its own cover, shifted or taller (final check)

Numbered 0238 until 6 Dec 02:05: C's licence-box fix took 0238 first (pushed 01:56), so this task is 0242. The branch keeps its name, `feature/0238-final-check-own-cover` (`3899d20f`); the renumbering (names of tests, report and comments only) is on `feature/0241-mrz-month-words`.

Date: 2026-12-06
Branch: `feature/0238-final-check-own-cover`, stacked on C's `feature/0237-cheque-lines` `b5a5a4ed` (0235 + 0236 + 0237). Not merged (overnight mandate: nothing into `next` tonight).
Asked by: the design chat, 6 Dec 01:35: A's cause-6 proposal (QUEUE-A 01:50), approved with two added guards (4 and 5).

## What changed
- **Cause** (live replays, QUEUE-A 01:50): the final check's vision item for a date of birth Find had already covered was held `CHARACTERS_UNSURE`. 0197's `onACoveredValue` needs half the cover inside the box:
  - v6-16: the model's box sat about a row higher than the cover, with a third of the cover inside;
  - v6d-19: the box was two rows tall, taking in the next row's ID-card field code "1".
- **Fix**, `SecondCheck.onItsOwnCover`, called right after `onACoveredValue`. The item is that covered value, not a hold, only when all five hold:
  1. it lies on a full cover of the **same kind**: a quarter of the cover's area inside the box, or the box's row band over half the cover's height. Each cover now carries its finding's kind with its characters (`PdfRedactionPort.CoveredCharacters.kind()`, in memory only, set in `DocumentRedactionService.withCoveredCharacters`);
  2. the model named that kind's own label (`OcrLabelBinding.namesOwnLabel`, taken out of `labelOneRowOff`, which still behaves the same);
  3. the box holds no digit except ID-card field codes such as "1" or "4d" (`OcrLabelBinding.digitBesideFieldCodesIn`);
  4. the model's characters are the covered value: look-alikes are folded and a real digit is required (`VisionFindings.sameValueAs`);
  5. those characters stand nowhere readable on the finished page (`VisionFindings.ownCharactersNowhere`).
- If any one fails, the item is held as before. Never a face or a signature. The debug trace records `vision.onItsOwnCover`.
- **It holds less**, so it counts only after B's full round: v6d + v6 + v6e, python reading, 0 leaks, 14 of 14 traps. If any leak appears, 0242 is reverted at once.

## Expected effect, not yet shown on the sets
- **v6-16** should leave Review, if its other holds go too.
- **v6d-19 stays held.** The model gave no characters for that item, so guard 4 refuses it. This is the design chat's added guard working as asked.

## Tests (both ways)
- `Task0242OwnCoverTest` (8) calls `onItsOwnCover` directly.
  - Taken as the covered value: v6-16's shifted box (also with other separators), and a box whose only digit is the field code "1 RADCLIFFE".
  - Held:
    - a readable date in the box;
    - another kind's cover;
    - a cover without characters;
    - no own label;
    - a different date;
    - "REDACTED";
    - no characters;
    - the same date readable elsewhere on the page;
    - a box that barely touches the cover.
- `Task0242OwnCoverReadTest` (3) runs end to end through `SecondCheck.readItems`.
  - v6-16's shifted box: no hold.
  - A second date of birth, readable on its own label's row inside the box: held.
  - A different date: held.
- **Red run** (the new call switched off, then restored): only `v616TheShiftedBoxOnItsOwnCoverIsNoHold` failed. The two held cases pass on the old code too, so 0242 doesn't change them.
- The first draft of the end-to-end "readable date" case put the date a row above its label. The old final check already lets that date go, with or without 0242, so it proved nothing. The date was moved onto its label's row, where the old code holds it.

## Commands run
From the scratchpad, at below-normal priority (`cmd //c start //belownormal //b //wait lowtest.cmd <backend> <log>`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- `MODS=securedoc-application TESTS=Task0242*`: 11 run, 0 failed.
- The same with the call switched off: 3 run, 1 failed (the v6-16 case, as expected).
- `MODS=securedoc-application,securedoc-infrastructure TESTS=*`: domain 176, application 981, infrastructure 389 (109 DB skipped), 0 failed.
- `MODS=securedoc-api TESTS=*`: API 1266 (171 DB skipped), 0 failed; BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0238`: 7048 references, 0 broken.

**Maps:** `01-detection/05-redaction.md` (covers carry their kind; the new final-check step); REGISTER **LV-302**.

No other product's name or behaviour in code.
