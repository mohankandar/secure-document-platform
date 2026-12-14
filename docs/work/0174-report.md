# Report 0174: another field's label claims a value only when the value fits that field's kind

Date: 2026-12-02
Branch: `feature/0174-other-label-fits-kind`, from `origin/next` `4619107e`.
Outcome: **DONE.** Built, tested, one v6 + v6b round (**0 leaks before review on both**, held), merged into `next` under the merge slot.

## Plan check (QUEUE-A 18:50)
As written. The rule lives in one place, `OwnLabelRule.evidence`, which the rule readers, the AI path, the vision path and the final check all use. The masked-account fix was added on the design chat's answer (QUEUE-A 19:03).

## Change
1. **Another field's label** (`OwnLabelRule.evidence`, `claims`, `fitsKind`): a label of another sensitive kind is the value's other label only when the value fits that kind:
   - a kind with a shape check: a valid, strong or masked shape (`shapeOf`);
   - a date of birth: any calendar date;
   - a kind with no shape check: always.

   If the value doesn't fit, the label is left out for that value. The value is then judged on its own label or, as a proposal, as in 0172 (a valid shape → a person, `LABEL_NOT_RECOGNISED`).
   - Rule-out labels (no kind: Ref, Loan #, ISS, phone, an address line; E2) still claim whatever they label.
   - Two labels that both fit stay `TWO_LABELS_CLAIM`.
   - The text clean-up used by `shapeOf` moved into a shared `clean` method (no change in behaviour).
2. **A masked account is never an account finding** (design chat 19:03; `OwnLabelRuleReader.accounts`, `MASK_BEFORE`). The reader no longer takes the digits right after a run of mask characters (*, x, bullet, #; a space or dash between allowed). It used to take the last four in "Checking ****NNNN" as an account under "Checking" and cover them automatically. A single star (a footnote mark) is no mask. SSN last fours are unchanged.

Map: `01-detection/01-rules.md` (both rules); line references re-pointed in `REGISTER.md`.

## Tests
- New `Task0174OtherLabelFitsKindTest` (4 tests). 2 of them fail without the change.
  - The photo-ID shape: title "DRIVER LICENSE", "3 DOB" not read, the date below → a person, `LABEL_NOT_RECOGNISED`. The rules alone still drop it (D3).
  - A licence number under "DL #" is still a licence, and 9 digits under "DL #" are still claimed from an SSN proposal.
  - "Loan #" over 10 digits and "ISS" over a date still claim the value; "phone: NNNNNNNNN (SSN)" is still `TWO_LABELS_CLAIM`.
  - "SSN Account" over 9 digits is still `TWO_LABELS_CLAIM`; "DOB SSN" over a date is covered by DOB.
- New `Task0174MaskedAccountTest` (3 tests). The first fails without the fix.
  - Masked accounts in five spellings give no account finding.
  - A full account number under its label is still covered.
  - An SSN's last four are still found.
- No existing test was changed.

## Proof
- `cd backend; mvn -o -Pdev-build clean install`, against a throwaway PostgreSQL (`lv-a-0174-pg`, removed), on `origin/next` `4619107e` + both commits:
  - **BUILD SUCCESS**, 0 failed: domain 176, application 609, scan bridge 149, infrastructure 335 (2 skipped), API 1208 (8 skipped).
  - This is also the pre-merge test (§14): `next` had not moved.
- `check-refs`: 0 broken. No frontend change and no schema change.
- **The round** ran on `lexavault-0106-pg`: v6 `20261203-002104`, v6b `20261203-005050`. It is compared with the 0172 round (v6 `20261202-203000`, v6b `20261202-205955`):

| | v6 | v6b |
|---|---|---|
| Leaks before review | **0** (was 0) | **0** (was 0) |
| Findings to a person | 35 (was 28) | 41 (was 34) |
| Cases to Review | 18 of 30 (was 18) | 17 of 30 (was 17) |
| Must-not covered, before review | **0** (was 2) | 1 (was 2), the email, see below |
| Must-not covered, as proposed | 7 (was 10) | 9 (was 13) |
| Leaks as proposed | **6** (was 13) | **1** (was 8) |
| Photo-ID dates of birth leaked as proposed | 1 of 8 (was 8) | 1 of 8 (was 8) |

- Date-of-birth proposals dropped as `OTHER_LABEL`: v6 12 → 0, v6b 14 → 2.
- Masked accounts covered as proposed: v6 4 → 1, v6b 4 → 0.

## The 0172 round's 2 + 2 must-not values covered before review
- **Masked accounts on 3 paystubs** (v6 `588085146156-04`, `584130093536-02`; v6b `587488150734-04`).
  - Rule: the account reader. It took the last four after "****" as an account under "Checking" and covered them automatically.
  - Not new in 0172: in earlier rounds these cases were held in Review, so they were not delivered before review.
  - **0174 fixes it:** all three are kept in this round.
- **The v6b URLA email** (`461182199453-01`): a scorer artefact, not a cover.
  - No finding is on it. The page is delivered as an image because other values on it are covered, and the scorer's OCR misreads that email on both the original and the delivered page. Only the original's text layer reads it as written.
  - The same in every v6b round today, this one included. 0174 does not change it.

## What is still open
- **Leaks as proposed:**
  - **v6 `737719443871-03`, photo-ID date of birth.** The vision boxes were dropped as `SHAPE_NOT_VALID`: the OCR words in the box were not read as a date. A likely cause (not proven): the field code read as part of the label word ("3DOB"). This was the only cause on this file in the 0172 round as well.
  - **v6b `584947863492-03`, photo-ID date of birth.** The AI and vision proposals are still dropped as `OTHER_LABEL`, so the label that claims the date fits its own kind for what OCR read. That reading is not logged, so the cause is not proven.
  - **Not proposed at all** (unchanged from 0172): v6 `733747041226-02` CVV, `588811154786-01` and `589262241288-01` EIN, and on the scanned paystub `464718662643-02` the EIN and the SSN (its vision SSN boxes dropped as `MASKED`).
- **The scanned paystub `464718662643-02`:** its masked account is still covered by the account rule, which leaves 1 masked account covered as proposed on v6. The app's OCR of this scan did not read the mask as two or more mask characters; the scorer's OCR reads "**NNNN". That reading is not logged.
- **"Document discriminator"** (6 and 7) and one VIN (v6b) covered as proposed are unchanged from 0172.

No other product's name or behaviour in code.
