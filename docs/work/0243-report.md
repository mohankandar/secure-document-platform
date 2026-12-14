# Report 0243: a card number with "11" read as "H" is a misread (vision lift)

Date: 2026-12-06
Branch: `feature/0241-mrz-month-words` (stacked: 0242 own cover `3899d20f`, 0241 MRZ month words `ec9a6cd8`, the 0242 renumbering `4f7e6ebe`, then this). Not merged (overnight mandate: nothing into `next` tonight).
Asked by: the overnight mandate (Review ≤5%): v6e-16 is one of the cases a final-check hold alone sends to Review (B 02:10, 02:21).

## What changed
- **Cause**, from A's live replay of v6e-16's card authorisation p1 (live Qwen, python reading, 02:37):
  - OCR read the card number with its "11" as one "H"; the rest of the number was read rightly.
  - The vision model read all sixteen digits (the checksum passes).
  - Find dropped the model's item `SHAPE_NOT_VALID`, because the page's words in the box are no card. The final check held it, so a person gets the case. No leak.
  - 0190's misread lift covers such an item only when the page's characters have the **same length** as the model's and differ in one place.
- **Fix**, `VisionFindings.twoDigitsReadAsOneLetter`, from `misreadOf`: an "H" on the page where the model read "11", everything else the same, is that one misread.
  - Any other letter, "H" for other digits, a second difference or a digit that disagrees: not a misread, as before.
  - It is only used by `lifted`, which only turns a person's item into a cover. Nothing is dropped by it.
- **It covers more**; no item is held or covered less.

## Not settled by this alone
- The page's label stands **after** the value, in brackets, and OCR misread it ("Card" read as "Carch"). So the lift still finds no own label on the page and leaves the item as before.
- That half is C's generic label work (0244; design chat 02:36: a label within one letter, before or after the value, plus a valid shape). Both are needed for v6e-16.
- I told C in QUEUE-A, so C's tests can include this layout.

## Tests (both ways)
`Task0243TwoDigitsReadAsOneLetterTest` (3, application):
- **Red on the old code, green now:**
  - "6OH" + three groups is the model's card;
  - the lift covers it under its own label on the page.
- **Green both ways:**
  - another letter, H for "12", a digit that disagrees, a digit missing besides, or two such places: no misread;
  - 0190's one-letter misread works as before;
  - no own label on the page: as before.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- New code, `MODS=securedoc-application TESTS=Task0243*,*VisionFindings*,Task0190*,Task0195*`: 27 run, 0 failed.
- The same test with the new branch switched off: 3 run, 2 failed (the two red cases); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 176, application 984, infrastructure 392 (109 DB skipped), API 1266 (171 DB skipped), 0 failed; BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0241`: 7048 references, 0 broken.

**Maps:** `01-detection/04-ocr-vision.md` (0190's misread); REGISTER **LV-304**.

No other product's name or behaviour in code.
