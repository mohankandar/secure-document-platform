# Report 0254: the own-cover guards read the box with its margin, and a card label glued to its field code is a label (P6, P7)

Date: 2026-12-06
Branch: `feature/0254-own-cover-widened`, on C's `d6264afa` (0253 on B's final tip `462977a5`). Not merged (the owner merges).
Asked by: A's proposals P6 and P7 (QUEUE-A 05:5x), approved by the design chat 6 Dec 07:40.

## What changed
- **Cause**, from A's live replays on `6570e43f` (05:51, A's own CPU reading on 8785, B's yes): two dates of birth were still held by the final check with 0246 in (`CHARACTERS_UNSURE`).
  - **v6-16:** two applicants. The second applicant's item has "XXXX-XX-XX" and "D.O.B.", and its box sits a row high over the cover: **23 %** of the cover inside the model's box, under guard 1's 25 %. The final check reads boxes with a margin (`VisionFindings.widened`, as R2/R7 and the box decision do); with it, 46 %.
  - **v6d-19:** guard 1 passes (58 %). The model's two-row box (no characters, "3 DOB") takes in the label, which OCR read as **one word "3D0B"** (field code "3" glued to "DOB", read "d0b"). Guard 3 took its digits for a value.
- **Fix**, `SecondCheck.onItsOwnCover`:
  - **P6:** guards 1 and 3 read the widened box (guard 3 can only hold more there);
  - **P7:** guard 3 uses `OcrLabelBinding.digitBesideFieldCodesIn(page, box, type)`: a field code glued to the kind's **own** label ("3D0B", "4dDLN" for a licence) is a label. Another kind's label glued to a code, or any other digit: held.
- **It holds less**: it counts only after B's full round (v6d + v6 + v6e python, 0 leaks, 14 of 14 traps).

## Tests (both ways)
`Task0254OwnCoverWidenedTest` (4, application; the replays' places, synthetic values):
- **Red on the old code, green now:** v6-16's second applicant ("XXXX-XX-XX" and no characters); v6d-19's box with "3D0B" (and "3DOB").
- **Green both ways:** a readable number in the margin; the covered date readable elsewhere; a box a row higher still; another kind's cover; another kind's label glued to a code ("4dDLN" in a date of birth's box); "3D0B1965"; a number; another date: held.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- New code, `MODS=securedoc-application TESTS=Task0254*,Task0242*,Task0246*,Task0249*,Task0205*,Task0212*,Task0197*`: 62 run, 0 failed.
- Old main code (`OcrLabelBinding`, `SecondCheck` from `d6264afa`), `TESTS=Task0254*`: 4 run, 2 failed (the two red cases); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*` (0254 + 0255): domain 176, application 1061, infrastructure 395 (109 DB skipped), API 1269 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0254`: 7053 references, 0 broken.

**Maps:** `01-detection/05-redaction.md` (the own-cover step); REGISTER **LV-315** (LV-314 left for C).

No other product's name or behaviour in code.
