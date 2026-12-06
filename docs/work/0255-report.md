# Report 0255: a later part of a passport's MRZ row 2 is found, not "nowhere" (P8)

Date: 2026-12-06
Branch: `feature/0254-own-cover-widened`, after 0254, on C's `d6264afa`. Not merged (the owner merges).
Asked by: A's proposal P8 (QUEUE-A 07:0x), approved by the design chat 6 Dec 07:40.

## What changed
- **Cause** (v6e-05's passport, `ITEMS_NOT_PLACED` in B's final run `105713`), from A's replay (6 Dec 03:0x):
  - the final check's model reported a **later part** of the passport's second machine-readable row (check digit, sex, expiry: 9 characters) as an ID;
  - OCR read that part as one word of 24 characters with fillers, so the model's characters are only its start and stood "nowhere";
  - its box lies partly on the row's covered date of birth (another value's cover), so the page was held.
  - 0240 found only the row's **start** (number and country); this part was not covered by it (A's correction, 05:0x).
- **Fix**, `VisionFindings.mrzSecondRowWordStartOn`, used in `SecondCheck.nowhereOn`: with passport numbers off, an ID item whose characters (at least six) start **one** word of a passport's MRZ row 2, under its first row ("P<" at the same left edge, as 0199 finds them), is found. The rules after decide as before (0199, 0193/0197, the box decision). In v6e-05's layout none holds it: no hold.
- **It holds less**: it counts only after B's full round.

## Tests (both ways)
`Task0255MrzRowWordFoundTest` (2, through `SecondCheck.readItems`; the replay's places, synthetic values):
- **Red on the old code, green now:** the row's later word's start, its box partly on the covered date of birth: no hold (old: `ITEMS_NOT_PLACED`).
- **Green both ways:** other characters; not the word's start; fewer than six characters; passport numbers on; no first row: `ITEMS_NOT_PLACED`, as before.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`):
- New code, `MODS=securedoc-application TESTS=Task0255*,Task0240*,Task0254*`: 14 run, 0 failed.
- Old main code (`VisionFindings`, `SecondCheck` from `d6264afa`), `TESTS=Task0255*`: 2 run, 1 failed (the red case); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*` (0254 + 0255): domain 176, application 1061, infrastructure 395 (109 DB skipped), API 1269 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0254`: 7053 references, 0 broken.

**Maps:** `01-detection/05-redaction.md` (with 0240's MRZ step); REGISTER **LV-316**.

No other product's name or behaviour in code.
