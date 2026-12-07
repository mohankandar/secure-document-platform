# Report 0260: a placeholder on its own label beside the cover (P3)

Date: 2026-12-06
Branch: `feature/0260-placeholder-own-label`, from `test/r10-evening` `57056166` (B's tip for the owner's test; it holds 0232's final-check change). Not merged (the owner merges).
Asked by: design chat 6 Dec 04:42 ("P3 yes", proposal A 03:10); B's evening round (16:40: v6e-05 held by the final check, `CHARACTERS_UNSURE`, 2 items).

## Cause
- **The page:** v6e-05's timeshare upgrade.
- **In Find:** the SSN's last four after the label "Social Security No. on file, last 4 digits:" are found and covered.
- **In the final check:**
  - The vision model reports them as "XXXX". Its box spans the label and the cover.
  - OCR reads the black cover as an unsure word (confidence 0.23, or 0 when glued to "digits:"), so the box decision is `CHARACTERS_UNSURE` and a person decides.
- **Why R2 (0205: a box holding only its kind's label, with a cover starting beside it, is that covered value's label) did not let it go:**
  - It is tried only for an item without characters, and "XXXX" counted as characters.
  - It also refused every word of the label's phrase except "Social Security": "No.", "on", "file,", "last", "4" and "digits:" were each "another word".
- **Replay** (A's slot, `57056166`, docTR reading on A's CPU service): the hold reproduces. The passport's ID hold in the same case is a different cause: proposal P11, not in this task.

## What changed
- **(a)** R2 and R7 (0212) take an item whose characters hold **no digit** ("XXXX", "redacted") as an item without characters (`SecondCheck.withoutDigit`). 0246 already reads a placeholder this way for an item on its own cover.
- **(b)** R2's box may also hold its label's phrase words, none of them a value (`OcrLabelBinding.LABEL_PHRASE_WORDS`, `LAST_COUNT`, `COUNT`):
  - the number word ("No.", "number", "num", "nbr", "#");
  - "on file";
  - the last-four phrase with its count: "last 4 digits", OCR's glued "last4", and a single digit 1 to 9 right after "last".
- **Unchanged (still held):**
  - another word in the box;
  - a digit in the box that is not that count;
  - a readable digit on the row before the next label;
  - characters with a digit;
  - no cover beside the label.
- **Holds less**, so it counts only after a full round (v6d + v6 + v6e python `--fresh-db`, 0 leaks, 14 traps).

## Tests (both ways)
`Task0260PlaceholderOwnLabelTest` (application, 7; made-up layout, white page):

| Test | On the old code | Now |
|---|---|---|
| "XXXX" or "redacted" on the label, beside the cover: no hold | red | green |
| R2 says yes to the label's phrase (also "last4" glued) | red | green |
| a readable digit after the cover: held | green | green |
| a digit in the box that is not the count: held, R2 says "another word" | green | green |
| characters with a digit: held | green | green |
| no cover: held | green | green |
| a name in the box: R2 says "another word" | green | green |

## Commands run
- **Replay before the change** (A's GPU slot, B 16:52): `REPLAY_* ... mvn -o -q -B -Pdev-build test -pl securedoc-api -Dtest=PageReplayTool` on v6e-05's documents 02 (upgrade), 04 (purchase) and 05 (passport), reading `python` on A's CPU docTR service (8785).
  - upgrade: SSN held `CHARACTERS_UNSURE`, before Review and before keeping;
  - passport: ID held before keeping (P11);
  - purchase: no hold.
- **From the scratchpad, below-normal priority** (`lowtest.cmd`):
  - `MODS=securedoc-application TESTS=Task0260*,Task0205*,Task0212*,Task0242*,Task0246*`: the earlier tests all pass (17 + 7 + 3 + 8 + 6); `Task0260` needed two corrections to the test itself, see the note below. Then `Task0260*`: 7 run, 0 failed.
  - **Old main code** (`SecondCheck`, `OcrLabelBinding` stashed), `TESTS=Task0260*`: 7 run, **2 failed** (the red cases above); restored afterwards.
  - Full backend: `MODS=securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 193, application 1082, infrastructure 395 (109 DB skipped), API 1281 (171 DB skipped), 0 failed, BUILD SUCCESS.
- **Replay after the change** (`mvn -o -q -B -Pdev-build install -DskipTests -pl securedoc-application`, then the upgrade document twice): no hold either time, the SSN covered (`REPLAY_KEEPING kept=true held=0`).
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-r10e`: 7100 references, 0 broken.

**Note on the test itself:**
- The first version's "still held" cases passed without the cover's unsure word, because nothing made the item unsure on a clean page. That word is now in the row, as on the real page, so each case starts held.
- In the name-in-the-box case, a rule after R2 lets the item go on this made-up page. That is unchanged by 0260, so the test asserts R2's own answer there.

**Maps:** `01-detection/05-redaction.md` (the final check's vision items); REGISTER **LV-318**.

No other product's name or behaviour in code.
