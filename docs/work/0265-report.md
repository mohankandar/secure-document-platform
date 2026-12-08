# Report 0265: a held vision item's box leaves out labels and other values

Date: 2026-12-06
Branch: `feature/0265-held-box-cut`, on `feature/0261-mrz-row-tail` `27c782d2` (from `test/r10-evening` `57056166`). Not merged (the owner merges).
Asked by: design chat 6 Dec 18:42 (1) (B's 18:27 score: on v7x `739905100172-01` p1 the held SSN's vision box hid 60 % of the loan number when the owner confirmed it; "a held item's box must never reach another value's words"); A's proposal 19:09 (D2 reproduced on v7x `739905100430-01` p1); **design chat 19:12: yes**, with the guard for placeholder items.

## Cause
- **The box:** the final check holds a vision item with the model's own box. When a person confirms the hold, that whole box is covered.
- **What the model's box can reach:**
  - **D2, `739905100430` p1** (A's replay, standard reading): the held SSN (`SHAPE_NOT_VALID`, an unreadable scribble) has a box that starts left of its label, so the label "SSN;" lies inside it.
  - **`739905100172` p1** (the owner's run, standard reading): the held SSN's box ran on over the loan number on its row.
  - A replay of 172 did not hold this time (vision answers vary between runs), so its test copies the layout B scored.

## What changed
- The box a held vision item waits with is cut back (`OcrLabelBinding.heldBoxCut`, used by `SecondCheck.heldBox` where `readItems` adds the hold).
- **What moves:** only the left and right edges. The height stays, so nothing is cut into the value's row band.
- **How the edges move:** the words on the box's rows that reach into it are taken from each edge inward. The edge moves past each word while it is:
  - a **label word** of the kind (or a field number right before one), at any confidence; or
  - only when the item's characters hold a digit: a word read **at least 0.8 sure** that shares **no run of 3 characters** with them (look-alikes folded: O/0, I/L/1, S/5, B/8, Z/2). That is another value, such as a loan number.
- **Guards (fail closed):**
  - The cut stops at the first other word and never cuts into it.
  - A word without a letter or digit (a scribble) is never cut.
  - A **placeholder item** (no digit: XXXX, empty) is cut only past label words, since what the value is can't be told (design chat 19:12).
  - When every word would go, or no width would be left, the model's box stays unchanged and is still held.
  - A label glued to the value, a value read in look-alikes, and a word read unsure are never cut.
- **Unchanged:** what is held and why. Only the box changes; the debug trace `vision.heldBoxCut` gives the edges only.
- **Covers less outside the value**, so it counts only after a proof round. Not in tonight's 21:30 tip unless proven by then (design chat 19:12).

## Tests (both ways)
`Task0265HeldBoxCutTest` (application, 4; places as in the replays, synthetic values):

| Test | On the old code | Now |
|---|---|---|
| D2: the label inside a held box is left out (430's layout, the finished page's words) | **red**: the box from 0.114, over the label | green |
| a loan number beside a held, unsure SSN is left out; the value stays whole (172's case) | **red**: the box to 0.610, over the loan number | green |
| a placeholder item: kept whole beside a loan number; only a label is cut | new method | green |
| never past the value: glued label, look-alikes, nothing but a label, an unsure word, a field number with its name | new method | green |

## Commands run
- From the scratchpad, below-normal priority (`lowtest.cmd`):
  - `MODS=securedoc-application TESTS=Task0265*,Task0261*,Task0260*,Task0205*,Task0212*`: the first run failed only on the D2 test (my synthetic page wasn't held, because I had used "~~" where the replay's finished page reads "~/4"). Fixed in the test, then `TESTS=Task0265*`: 4 run, 0 failed.
  - Old behaviour (the held box set back to the model's box in `SecondCheck`), `TESTS=Task0265*`: 4 run, **2 failed** (the two red cases above); restored afterwards.
- In the gap B gave (21:16–21:21), `MODS=securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 193, application 1081, infrastructure 395 (109 DB skipped), API 1281 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-r10e`: 7100 references, 0 broken.

**Maps:** `01-detection/05-redaction.md`; REGISTER **LV-320**.

No other product's name or behaviour in code.
