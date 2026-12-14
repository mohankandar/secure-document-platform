# Report 0162: one own-label and shape rule, and the rule readers on it

Date: 2026-12-01
Branch: `feature/0162-own-label-rule`, from `origin/next` `63e9483c` (round 7c).
Outcome: **DONE.** The benchmark found three gaps. All three are fixed. The re-run (below, added 2026-12-02) confirms two; the sloping-scan fix held on 1 of the 4 credit authorisations in the app. Merged into `next` under the merge slot.

## Plan check (QUEUE-B, 19:45)
- The places were confirmed at `63e9483c`. The plan was written in QUEUE-B.
- **One difference from the task:** the rule readers received page text only. `PageInput` now also carries the page's word spans (a 2-argument constructor is kept), so the evaluator works on one page-words model, built from word boxes or from plain text.
- **Interface pushed first:** `898adcfa`, named in QUEUE-B and QUEUE-A (20:05). A codes 0163 against it.

## What changed
1. **One evaluator** (application, package `detection.ownlabel`, pure, no I/O, no values in `toString`):
   - `OwnLabelRule.shapeOf(kind, text, today)` gives STRONG, VALID, MASKED or NONE.
   - `.evidence(kind, shape, page, place, charactersUnsure)` gives the own label, the other label, the shape and whether characters were guessed.
   - `.decide(evidence)` gives COVER, PERSON (reason code and label words) or DROP.
   - `.evaluate(kind, page, place, today)` does all three in one call.
   - `PageWords` is built `fromPageText` (word boxes) or `fromText` (one text line is one row). A value's place is `ValuePlace.ofText` or `.ofBox`. `PageRows.sameRow` is the one row definition, used by the OCR row rebuild and `OcrLabelBinding` too.
2. **The decision (D1, D3, D10):**

   | Own label | Shape | Other label | Outcome |
   |---|---|---|---|
   | yes | valid or strong | - | COVER |
   | yes | not valid | - | PERSON `SHAPE_NOT_VALID` |
   | yes | valid, characters guessed | - | PERSON `CHARACTERS_UNSURE` |
   | yes | any | yes | PERSON `TWO_LABELS_CLAIM` |
   | no | strong | yes | PERSON `OTHER_LABEL_CLAIMS` |
   | no | strong | no | PERSON `STRONG_SHAPE_NO_LABEL` |
   | no | weak or none | any | DROP |
   | any | masked | any | DROP |

   **Strong shapes:**
   - an issuable 3-2-4 SSN (not 123-45-6789 or 078-05-1120);
   - a card number with a Luhn check digit and an issuer prefix;
   - a routing number with a valid ABA check digit.

   A labelled SSN is covered whatever its range (D10).
3. **Own label by position (D4), never by character distance.** The places the evaluator checks:
   - before the value on its row, with only filler between. The row is followed word by word, so a sloping scan line stays one row.
   - in brackets right after the value ("12-3456789 (EIN)"; kept from the earlier tested behaviour, as said in the plan).
   - the caption directly above, when the value starts its cell.
   - the column header further up (by order on plain text, by horizontal overlap with boxes, allowing for skew).
   - an ID card's field code ("3 DOB", "4d DLN"; "4a ISS" and "4b EXP" are other dates).

   **Label phrases:** one table of whole phrases per kind (`KindLabels`): "credit score", not "score"; "account number", not "Account Owner"; "License number" alone is not a licence label (0047). One phrase can name several kinds: an ITIN label is own for SSN and ITIN. A card with a strong shape takes an account label as its own (DET-14). There is one list of labels of something else (Ref, Trans, Confirmation, Trace, DD, ISS, EXP, Parcel, VIN, Loan, Member, Policy, Order, Invoice, Contract, Phone, Zip, Address, Account Owner/Holder/Name/Type, signing and statement dates, Amount, Total and others).
4. **The rule readers on the evaluator:** the new `OwnLabelRuleReader` (infrastructure) finds every kind by its shape only, then takes the evaluator's outcome. `LocalRuleBasedDetectionAdapter` runs email, phone, the MICR check-line fields (`OptInPatternDetector.detectCheckLinesOnly`, kept as the task's item 6 says), then this reader.
   - **Removed:** R11 (unlabelled SSN covered), R45, R86, R87 (unlabelled date, account, licence, passport), R100 (CVV near a card), R41, and every character-distance label window.
   - **Kept but not called:** the old detectors are NOT CALLED and marked CL-189 in CLEANUP.md. They are not deleted (deleting needs the owner's OK).
   - **D5:** the ID-card layout guess in `OcrLabelBinding` is removed; its field-code table stays as labels.
5. **Kinds:**
   - **Date of birth (E3):** in numbers or in words, after a birth label ("born December 9, 1989").
   - **Labelled last four (E4):** "ending in 1234", "last four of SSN", "XXX-XX-1234" (the visible four), under the detector name `own-label-rule-last-four`. The detection service keeps these only when "Treat labeled last-four SSNs as sensitive" is on.
   - **MRZ (E7):** passport line 2. The date of birth (positions 14–19) and the passport number (1–9) are found by their fixed place; a failed check digit gives PERSON `SHAPE_NOT_VALID`.
   - **Split or OCR-damaged values (DET-25):**
     - a value split over two lines after its own label goes to a person as `CHARACTERS_UNSURE`, one finding per line;
     - so does a value with OCR's letters for digits;
     - so does a CVV or PIN with a stray space.
6. **Until 0163:** the detection service still decides by `confidence >= autoRedactThreshold`. The reader therefore writes COVER at 0.95 and PERSON at 0.70. DROP writes nothing. `DetectedEntity` carries `reasonCode` and `labelWords` (both nullable; the 7-argument constructor is kept). A's 0163 switches the service to the outcome.
7. **Reason codes, mapping:** none was renamed. The task's six codes are used as named. Also in the enum, for the orchestration (A, 0163): `UNREADABLE_AFTER_LABEL`, `KINDS_DISAGREE`, `BOX_WORDS_NOT_KIND`, and `KIND_UNSURE` (A asked, 19:20).
8. **Maps:**
   - `01-detection/01-rules.md`: new own-label section, flow step 3 rewritten, line numbers.
   - `04-ocr-vision.md`: the row definition; `OcrLabelBinding` without the layout guess.
   - `DETECTION-MAP.md`: the licence layout guess removed.
   - `CLEANUP.md`: CL-189.
   - `check-refs.py`: 0 broken.

## Tests
- **New:**
  - `OwnLabelRuleDecideTest` (11): every outcome and reason code.
  - `OwnLabelRuleEvaluateTest` (26):
    - labels by position: column header from word boxes with skew and a box place, field codes, D10, DET-11/12/14/15;
    - A's three cases: ITIN label, OCR marks "| _535- 78-1205", no gap limit on a row;
    - a sloping scan line;
    - a routing number with an unused range.
  - `Task0162OwnLabelRulesTest` (10): DET-06 to DET-15, the v6b lines, MRZ, last four, a URLA column header.
- **Changed for the decided rule, said plainly.** Each change carries a "Task 0162" comment in the test:
  - `LockedCardDetectionTest`: the person value is now 0.70 (was 0.60 or 0.75); an unlabelled card goes to a person (was covered).
  - `OptInPatternDetectorTest`:
    - a labelled number with a failed check digit now goes to a person (was nothing);
    - an ABA-valid number under another label goes to a person;
    - unlabelled account, licence and passport numbers are dropped (were sent to a person);
    - an unlabelled SSN goes to a person (was covered at 0.90);
    - one detector name for every kind;
    - no label window.
  - `Task0130RuleReadersTest`, `Task0138ItinAsSsnRulesTest`: an unlabelled SSN goes to a person (was covered).
  - `ScannedPages0131Test`: the ID card whose OCR lost "DL", "DOB" and "EXP" now gives no date of birth (D5; the layout guess is gone).
  - `LabelFreeDetectionHardSetTest`: 0103's premise ("found with no label") is gone. The new targets:
    - variants with their own label are never missed;
    - SSN and card with a clean label are covered without a person;
    - with no label, strong shapes go to a person and weak shapes are never covered.
    - One exception: BANK_ROUTING_NUMBER/NO_LABEL, which the detection service's 0147 bank-context drop still removes. Taking that drop out is 0163's work.
  - `OptInPatternKindsDetectionTest`: a 9xx value with no label is DETECTED (was covered).
  - `PageBatchesEqualWholeDocumentTest`: without shared pages, a date whose label is on the page before is no finding (was held for a person); with shared pages the AI reads it and a person decides.
- **On the old code:** the new tests for the v6b misses (written-out dates, "XXX-XX-####", MRZ dates) and over-covers (transaction references, DD numbers, signing dates) fail on `63e9483c`.

## Proof
- **Backend on the branch** (`41eee833`, `mvn -o -Pdev-build clean package`, PostgreSQL tests skipped): BUILD SUCCESS, 0 failed.

  | Module | Tests | Skipped |
  |---|---|---|
  | Domain | 176 | 0 |
  | Application | 569 | 0 |
  | Scan bridge | 149 | 0 |
  | Infrastructure | 295 | 107 |
  | API | 1164 | 160 |
- **Pre-merge test (merge slot):** the branch `59c26407` is `origin/next` `63e9483c` plus 0162 (`next` had not moved). Merged as `4b229386`.
  - **Backend:** `mvn -o -Pdev-build clean verify` against a throwaway PostgreSQL (`lv-b-0162-pg`): BUILD SUCCESS, 0 failed. Domain 176, application 569, scan bridge 149, infrastructure 295 (2 skipped), API 1168 (8 skipped).
  - **Frontend:** `npm run test:standalone`, all passed: auth 10, vocabulary 294, ui-framework 8 (`tsc --noEmit` clean), oidc-signin 237, tablet 110, a11y 456.
- **Benchmark on `30dbc642`** (owner-run, corrected v6 file 235 / 419). Baselines: v6 `20261201-200729`, real-v3 `20261201-224625`, real-v4 `20261201-215742`, v7 `20261201-182728`.
  - **Leaks before review: 0 in every set.**
  - **As proposed** (the stand-in accepts everything): v6 11 (baseline 14); real-v3, real-v4 and v7 0.
  - **v6:**
    - covered 187, missed 11 (191 / 14), wrongly covered 12 (15);
    - missed by kind: SSN 5 (8), DOB 2 (2), EIN 1 + 2 hard for OCR (same), CVV 1 hard for OCR (same);
    - before review: automatic 9 of 30 (4), findings to a person 35 (69), to Review 17 (23).
  - **real-v3:** to Review 2 of 24 (1). One control flagged: a "Reference Number" with a valid ABA shape went to a person (D3/D10, by decision), not covered.
  - **real-v4:** to Review 4 of 24 (1).
  - **v7:** unchanged (0 of 29 must-not values covered).
- **Found by the benchmark and fixed:**
  - `b4d1c757`: A's notes. `KIND_UNSURE` added, and OCR edge marks are ignored in a shape.
  - `5594d1dd`: the row is followed word by word. A sloping scan line cut "Social Security number ending in ####" and "born <date>" on v6's 4 scanned credit authorisations. With Tesseract word boxes, outside the app, the reader now covers both on all four. **In the app's round it held on 1 of 4** (re-run, below).
  - `41eee833`: routing is strong on its ABA check digit alone, as D3 says. My first version also required a range banks use, so v4's labelled autopay numbers (ranges 15 and 36) went to a person.
- **Re-run (added 2026-12-02, docs only):** done as part of 0167's round (0167 `f91937e1` = 0162's fixes + 0167; v6, real-v4, v7). Scorecards `20261202-052828` (v6), `-055514` (real-v4) and `-062307` (v7), in lv-b-0166 `test-tools/owner-run/results/`.
  - **real-v4:** 0 leaks; to Review 3 of 24 (was 4). The labelled autopay routing number is covered. The rest are the two ID-copy dates of birth (below) and one unread page.
  - **v6, as proposed:** 12 leaks (was 11). **The credit authorisation fix holds in 1 of 4 cases only**: the SSN and date of birth still leak on 3 of them. Run on Tesseract's own words for these scans (300 dpi, outside the app), the rules cover all four, on either slope. So what the app read on those 3 scans differs. That needs a round with its database kept; it is not settled here. The other new leak: 2 licence numbers on a bank application, labelled "Driver Lic. No.", a label missing from the table (fixed in 0167 `b4f12543`). The AI had proposed them in 0162's round and not in this one.
  - **v7:** unchanged (0 leaks, 0 of 29 must-not values covered).
- **Known, by decision or not 0162:**
  - **ID-copy dates of birth (real-v3 1 file, real-v4 2 files).** OCR reads no "DOB" label on these cards, so the date has no own label (D1, D5: the layout guess is gone). The rules drop it, and the AI's proposal goes to a person below 0.80. 0163 will give it `NO_OWN_LABEL`.
  - **3 v6 cases stopped on passport photo IDs** (`REDACTION_VALUE_IN_OUTPUT_TEXT`). The same 3 stopped in the baseline.
  - **1 v6 case stopped on a text-model timeout:** the machine was loaded, and the slowest vision page took 2011 s.
  - **v6b's expected file:** it scored "XXX-XX-####" and "ending in ####" as must-not. Under E4 they are covered with the last-four setting on; the design chat corrected the file (20:12; 227 / 418).
- **check-refs:** 0 broken.

No other product's name or behaviour in code.
