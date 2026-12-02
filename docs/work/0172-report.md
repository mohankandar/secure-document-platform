# Report 0172: part 3's "never dropped" only for a valid shape (D1)

Date: 2026-12-02
Branch: `feature/0172-valid-shape-proposals`, from `origin/next` `9cdf5d7d`.
Outcome: **DONE.** Built, tested, one v6 + v6b round (**0 leaks before review on both**, held), merged into `next` under the merge slot.

## Plan check (QUEUE-A 15:12)
As written. One point from the task could not be built: "OCR and vision disagree on the characters". The vision model gives a kind and a box, no characters, so the OCR words in its box are the only characters to judge.

## Change
`OwnLabelRule.evaluateProposal` (both proposal paths: the AI's values in `SensitiveDataDetectionService.byRule`, vision boxes in `VisionFindings.decide`). Where the rule drops a proposal for want of a label it knows:
- **a valid shape for its kind** (`shapeOf`: a real date, an account's 4-17 digits, and so on) → a person, `LABEL_NOT_RECOGNISED` (as in 0168 part 3);
- **no valid shape** → dropped (D1), unless its characters were read unsurely (`proposalReadUnsurely`: no words at its place, a word under 0.5, or a vision box's words' mean under 0.6) → a person, `CHARACTERS_UNSURE`;
- a STRONG shape with no label stays `STRONG_SHAPE_NO_LABEL`; masked values and weak shapes under another field's label stay dropped;
- every drop is logged: `PROPOSAL_DROPPED path=AI|VISION kind= page= reason=MASKED|OTHER_LABEL|SHAPE_NOT_VALID` (codes only, never a value).

A date in a vision box of another kind is still dropped, also when its characters are unsure (audit bug 7). Everything else of 0168 part 3/3a and E6 is unchanged. The final check (0165) is unchanged (design chat 14:25).

## Tests
- New: `Task0172ValidShapeProposalsTest` (4):
  - valid shape, no label → a person (the photo-ID date of birth, a 10-digit account);
  - a name, "NC 28296" and a word as an SSN → dropped;
  - unsure characters → a person;
  - the AI path the same.
- **Changed back to "dropped"** (0168 part 3 had sent them to a person): `ScannedPages0131Test`, a name under an account box (twice) and "NC 28296" under an account box. A 9- and a 10-digit unlabelled account stay a person (valid shape).

## Proof
- `cd backend; mvn -o -Pdev-build clean install` with a throwaway PostgreSQL (`lv-a-0172-pg`, removed), on `origin/next` `9cdf5d7d` + this change: **BUILD SUCCESS**, 0 failed. Domain 176, application 605, scan bridge 149, infrastructure 332 (2 skipped), API 1208 (8 skipped). This is also the pre-merge test (§14): `next` had not moved.
- `check-refs` 0 broken. No frontend file and no schema change.
- **The round** on `lexavault-0106-pg` (v6 `20261202-203000`, v6b `20261202-205955`), against 0168 part 3's round (v6 `20261202-180322`, v6b `20261202-183304`):

| | v6 | v6b |
|---|---|---|
| Leaks before review | **0** (was 0) | **0** (was 0) |
| Findings to a person | 28 (was 47) | 34 (was 46) |
| Cases to Review | 18 of 30 (was 20) | 17 of 30 (was 18) |
| Must-not covered, before review | 2 (was 0) | 2 (was 1) |
| Must-not covered, as proposed | 10 (was 10) | 13 (was 13) |
| Leaks as proposed | 13 (was 12) | 8 (was 8) |

## Every leak as proposed, and why
Matched by case from the app log (`PROPOSAL_DROPPED`) and the scorecard's findings; codes only.
- **Photo-ID dates of birth: proposed, then dropped by the rule** (v6 9, v6b 8): v6 `735984207712-02`, `737719443871-03`, `587162608935-04`, `581084919197-02`, `589262241288-03`, `469266340407-04`, `466487780767-03`, `469960076450-05`; v6b `736519420825-02`, `734688162053-03`, `589752746184-04`, `584415992889-02`, `584947863492-03`, `461540817921-04`, `466906496876-03`, `462404939072-05`.
  - Nearly all were dropped as **`OTHER_LABEL`**: a weak shape (a date) under the label of something else (task 0163's rule, kept by 0168 part 3 and 0172). The AI's proposal was often dropped the same way.
  - Some vision boxes were dropped as `SHAPE_NOT_VALID`: the box's words were not a date. On `737719443871-03` that is the only drop.
  - **This corrects my 1.4 note** (0168 report): there I said the model did not propose the date on `735984207712-02`. It did, and it was dropped.
  - Likely cause (not yet proven): the card's title "DRIVER LICENSE" is read as a column header above the date, so a licence label claims a date that is no licence number's shape.
  - **Question for the design chat:** should another field's label win only when the value has a valid shape for that field's kind? (A date is never a licence number: `shapeOf` already refuses dates for licences.) That is a rule change for every path, so it is not made here.
- **Not proposed at all** (no finding and no drop): v6 `733747041226-02` CVV; `588811154786-01` and `589262241288-01` EIN; `464718662643-02` EIN.
- **Paystub SSN** (v6 `464718662643-02`): the vision model's SSN boxes there were dropped as `MASKED` (twice) and `SHAPE_NOT_VALID`. The value that leaked was not proposed in a form the rule keeps.

No other product's name or behaviour in code.
