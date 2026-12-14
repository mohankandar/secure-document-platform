# Report 0250: a sale date under "Sales Date" is no date-of-birth claim

Date: 2026-12-06
Branch: `feature/0250-sale-date-no-birth-claim`, on A's `4766db21` (C's 0249 `0dda1d41` + A's 0240 `8a53ca8e`, on B's `2a4b433b`). Not merged (overnight mandate: nothing into `next` tonight).
Asked by: the design chat, 6 Dec 04:42 (A's order, item 2), from B's rounds (QUEUE-B 03:25, 04:21).

## What changed
- **Cause**, v6e-09's timeshare purchase p1, seen in two of B's rounds:
  - the page's row reads "Sales Date <date> Sales Center …";
  - the final check's vision model labelled that date "DOB" (the buyer table's header, on another row);
  - the page's rule drops it for the other label ("Date", OTHER_LABEL), so 0229 (b) sent it to a person as TWO_LABELS_CLAIM;
  - accepted, the sale date was covered: over-redaction.
  - 0235 (2), which settles a model label taken from another row, did not apply: that reading did not show "DOB" exactly on another row.
  - A's live replay did not reproduce the hold (the model gave another label on that run); B's log gives the reason and the label "Date".
- **Fix**, `OwnLabelRule.namedOtherDateBefore`, called in `VisionFindings.ownLabelOverAnother` before 0235 (2):
  - when the words directly before the value on its own row are read exactly as another date's label ("Sale(s) Date", "Date of Sale", "Purchase Date", "Date of Purchase", "Contract Date", "Closing Date", "Settlement Date"),
  - and no date-of-birth label word ("DOB", "D.O.B", "birth", "born", …) stands anywhere on that row,
  - a date of birth's claim from the model is no claim: dropped, as before 0229 (b). Debug trace `vision.twoLabels.otherDate`.
- **Unchanged:** a label read only in part ("Date") or misread, and a birth word anywhere on the row: a person decides, as before. Other kinds are not touched.
- **It holds less, and covers less** (`ownLabelOverAnother` also serves Find's vision items): it counts only after B's full round (v6d + v6 + v6e python, 0 leaks, 14 of 14 traps).

## Tests (both ways)
`Task0250SaleDateNoBirthClaimTest` (3, application; the page's row as on v6e-09, synthetic values):
- **Red on the old code, green now:** "Sales Date" and "Sales Date:" before the value, model label "DOB": no claim (old: `TWO_LABELS_CLAIM`, label "Date").
- **Green both ways:** "Date" alone; a "DOB" word on the same row: `TWO_LABELS_CLAIM`, a person decides.
- **The rule's words** (new method, so new code only): "Date of Sale", "Purchase Date", "Contract Date", "Closing Date": another date; "Date of Birth", "DOB Sales Date", "Birth Date", "Sales Date Ref", "Date": not.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- New code, `MODS=securedoc-application TESTS=Task0250*`: 3 run, 0 failed.
- Old main code (`OwnLabelRule`, `VisionFindings` from `4766db21`; the rule's-words test left out, as it calls the new method), `TESTS=Task0250*`: 2 run, 1 failed (the red case); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 176, application 1043, infrastructure 395 (109 DB skipped), API 1269 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0250`: 7053 references, 0 broken.

**Maps:** `01-detection/04-ocr-vision.md` (0229 (b) narrowed); REGISTER **LV-310**.

No other product's name or behaviour in code.
