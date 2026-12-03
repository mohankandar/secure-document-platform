# Report 0178: voided checks — the MICR line is the label

Date: 2026-12-03
Branch: `feature/0178-micr-label`, from `next` `a0e128fb`; `next` merged in at `5321c5be` and `3a4ba695`.
Outcome: **DONE.** It goes into `next` under the slot; the slot line gives the pre-merge test.

## Plan check
The full plan check is in QUEUE-A, at the line stamped 10:50, which was written before 10:22. Two things were found from a read-only SELECT on findings and a scratch run of `CheckLineFinder`:

**The rule reader already reads the MICR line.** On every v6d check, `OptInPatternDetector.detectCheckLines` finds the routing and account numbers. Its findings carry no label, though, so the merges overrule them:
- **v6d-14, -17, -28 (`KINDS_DISAGREE`):** the vision model swapped the kinds, and `CheckLineFinder` finds no line in this test font.
- **v6d-08:** the AI's "no label" wins `mergeEvidence`.
- **v6d-03:** "Pl" in "5405 Foxglove Pl" is taken as a licence label over the ZIP code on the row below.

## Change
- **`MicrLine`** (new, application): a value the check line placed carries the label words `MICR` and no reason. `holds` accepts an ABA-valid nine-digit routing number, or an account number of 4 to 17 digits.
- **`OptInPatternDetector`:** check-line routing and account findings now carry `MICR`.
- **`SensitiveDataDetectionService.mergeEvidence`** (now static):
  - a MICR value decides the merged finding's reason and label;
  - an AI reading of another kind that lies inside a MICR value's characters joins it (`intoMicrValues`, log `PROPOSAL_MERGED path=TEXT … into=MICR`).
- **`VisionFindings`:**
  - **Merge:** a box of another kind joins a MICR value when its centre is on the value and at least 60 % of its area lies on it (`micrJoins`). The MICR value keeps its kind, place, box and placement (`union`). A box over both fields stays separate.
  - **`decide`:** a check-line box is covered with `MICR` when its words, read clearly, hold its kind's value. A box whose characters are unsure, a date or a masked value goes the usual way.
- **`KindLabels` / `OwnLabelRule`:** "pl" and "d1" (OCR misreadings of "DL") count only straight after an ID field code (`MISREAD_ONLY`). With 0177 in, a field code glued to its label counts as well.
- **Maps:** 01-rules, 03-orchestration, 04-ocr-vision, and the DETECTION-MAP overview (the overview line goes in with 0180).

## Proof
- **Tests:**
  - `Task0178VoidedCheckTest` (11).
  - `Task0178MicrLineTest` (5; the five v6d check lines as Tesseract reads them).
  - The "Pl" test fails without the change.
  - Application tests after `next` `3a4ba695` was merged in: 636 run, 0 failed.
- **Page replay** (0181 tool, with C's `29b32f3f` applied but not committed):
  - Run on `next` `3a4ba695` with `-Ai live`, then on this code with the answers recorded in that run (`REPLAY_AI=recorded`).
  - The 0178 effect, after 0180 was merged on top; 0180 does not touch detection.
  - Every document's other findings are the same before and after.

| Document | Before (`next`) | After |
|---|---|---|
| v6d-03 check | covered (with working AI answers); final check held the ZIP code as a licence under "Pl" | covered, label `MICR`; nothing held |
| v6d-08 check | covered (with working AI answers) | covered, label `MICR` |
| v6d-14 check | routing and account covered; a second account box `CHARACTERS_UNSURE` | both covered, label `MICR`; the vision box joins the account |
| v6d-17 check | routing `KINDS_DISAGREE`, a routing box `CHARACTERS_UNSURE`; account covered | both covered, label `MICR` |
| v6d-28 check | routing `KINDS_DISAGREE`; account covered | both covered, label `MICR` |
| v6b-03 check | covered | covered, label `MICR` |
| v6b-04 photo ID | licence and DOB covered | same |

v6d-03 and v6d-08 no longer go to Review on `next` once the AI answers properly: in the benchmark they did, because the AI's answer had no label. 0178 still settles both through the MICR label, whatever the AI answers.

- **Leaks and over-redaction:** no covered value was lost, and no new value was covered. The check number and the other numbers on the checks stay visible.

## Not done
- `CheckLineFinder` still finds no line in the v6d test font. I left it as it is: the MICR label now covers both numbers without it.

No other product's name or behaviour in code.
