# Report 0147: detection false alarms from the owner's v4 test (D13, D14, D15, D16, D18)

Date: 2026-11-30
Branch: `feature/0147-false-alarms`, from `next` at `8b4da725`; `next` (with 0144) merged in before the proof.
Outcome: **DONE**. Queue B runs real-v3 and v4 after it is in `next`.

## Plan check (in QUEUE-A.md)
I found the causes before changing code, in two ways:
- A read-only query of the owner's own run in the development database: each finding's kind, score, detector and box. No values were read.
- Tesseract readings of the v4 pages (300 dpi, page modes 3, 4, 6 and 11), plus the autopay form's text layer as PDFBox reads it.

All five false alarms came from the **rule readers**, not from the AI or vision:

| Defect | Detector in the owner's run | Cause |
|---|---|---|
| D13 "EXP 03/17/2031" as date of birth, 34% | `local-rule-based` DATE_OF_BIRTH, 0.60 lowered to 0.34 by OCR word confidence; also 0.90 in one reading | The "birth label right before a damaged date" branch took a real future date, because "DOB" was close on its line. In the label-per-line reading, the labelled DOB reader took the expiry date, as it had no future-date check. |
| D14 member number as account, 61% | `local-pattern-kinds` BANK_ACCOUNT, 0.70 lowered to 0.61 | Unlabelled account by shape (task 0103). OCR read "148936221 30" (split, one digit off), so the case's value never matched the exact span (task 0130). |
| D15 contract number as account, 70% | `local-pattern-kinds` BANK_ACCOUNT, 0.70 | The same. OCR split the title's number, "61 0098955906"; the flagged span "0098955906" is not the case value exactly. |
| D16 bank numbers on an ID copy | as D14/D15 | Task 0103 takes an 8-17 digit number as an account by its shape alone, on any page. |
| D18 "555-0123" boxed on the autopay form, 0.85 | `local-pattern-kinds` BANK_ACCOUNT, 0.85 | "Account Owner" counted as an account label for "(876) 555-0123" below it. The phone shape check knew only 555-555-5555. |

The boxes the owner's run drew on the ID copy were exactly `148936221` and `0098955906`.

## What changed
1. **D13, a date of birth is never a future date, nor one an expiry or issue word owns.**
   - Rules:
     - the labelled DOB reader skips both;
     - the damaged-date branch skips a real date, a future year, and a date an expiry or issue word owns;
     - "ISS" is added to the other-date words.
   - Vision:
     - `ValueShapes` gives NONE for a future year (OCR letters read as digits);
     - `VisionFindings` drops a date-of-birth box that holds a future date or has EXP/ISS/Expires/Issued/Valid beside it, however unclearly it was read.
   - AI: the plausibility check's other-date words now include exp, expires, expiry, expiration, iss, issued and valid until.
2. **D14, D15: a case's own value is never an ID-like finding (account, routing, licence, passport, SSN), on every path.**
   - New `CaseValuePlaces` matches loosely:
     - letters and digits only;
     - spaces, line breaks and - . / between pieces ignored, so OCR pieces are joined;
     - from 6 characters, one OCR look-alike or one other character may differ;
     - never inside a longer number.
   - It is used:
     - on the rules and AI paths (a finding that overlaps such a place is dropped; this replaces the exact-span match);
     - on the vision path (the words in the box);
     - in the final check (its text search, and its vision reading of picture pages; wired with the same case values, and a Sensitive field is still never opened).
3. **D16, a bank account or routing number needs bank words on its page.**
   - Bank words: account, routing, ABA, RTN, transit, checking, savings, bank, credit union, deposit, ACH, IBAN, SWIFT, cuenta, ruta, banco, "pay to the order", cheque or check no., MICR symbols. A check line counts as bank context itself.
   - Where it applies: rules, AI, vision (check-line items kept; no page words means the item is kept, fail closed) and the final check.
   - This replaces task 0103's unlabelled account and routing numbers on pages with no bank words.
4. **D18, a phone number is never a bank number.**
   - A phone counts when a phone label stands before the value, when a bracketed area code does, or when the value has a phone shape (also 555-0123). This applies on the rules and AI paths.
   - "Account Owner/Holder/Name/Type/Information" and "Name on Account" are no longer account-number labels.
   - Phones stay unredacted (V2).

## Tests
Each defect test uses the real text of the v4 pages: the Tesseract readings and the autopay text layer are kept in `backend/securedoc-infrastructure/src/test/resources/v4-ocr/`.
- New `Task0147FalseAlarmsRulesTest` (rules):
  - D13: the expiry date in all four OCR readings, the card's row on one line, and Expires/Expiration/Valid until/Issued;
  - D16: both ID copies in four readings, the defect file's text, a line-split reading, and the reading the owner's boxes match;
  - D18: the autopay form and four phone forms;
  - **controls:** the real date of birth beside the expiry date (0.90 or more), the autopay form's routing 075849209 and account 93170012131, a labelled account on a bank page.
- New `Task0147FalseAlarmsDetectionTest` (AI path, through the detection service with the case's own values wired as in the product):
  - the AI's account and expiry-date alarms on the ID copy are dropped, and its real date of birth stays;
  - the member number (split, one digit off) is not an account even on a bank page, while an account that is not a case value stays;
  - the phone is no account, while the routing and account pair stays.
- New `CaseValuePlacesTest`: the split contract number, the split and one-off member number, a look-alike, other numbers, longer numbers, two characters off, short values.
- New vision tests in `ScannedPages0131Test`: the expiry date as DOB (clear, unclear, "ISS"); a damaged future year; bank context; the case's own value; no words known.
- **On the old code:** `Task0147FalseAlarmsRulesTest` fails 3 of 5 (D13, D16, D18; the 2 that pass are the controls), and `Task0147FalseAlarmsDetectionTest` fails 3 of 3, each on its defect. The rules test reproduces the owner's two boxed values exactly: `[148936221, 0098955906]`. To run them on the old code, the main files were set back by name from the branch base after a commit, then restored from the commit (no `git stash`).
- **Changed:** `OptInPatternDetectorTest$CheckLine.aNumberLineThatIsNotACheckLine`. Task 0103's "a 10-digit number nothing names is held for a person" now holds only on a page with bank words (the owner's D16 rule). With no bank word it is no account; the 0.70 hold is still tested on a page with a bank word.

## Proof
- **Whole backend:** throwaway PostgreSQL `lv-a-0147-pg` (removed afterwards), on the branch with `next` merged in. Command: `cd backend; mvn -Pdev-build -o clean install`. Results:
  - domain 139, application 492, scan bridge 145, infrastructure 277 (2 skipped): 0 failed;
  - API 1107 (8 skipped): 2 failures and 13 errors.
    - The 13 errors were `NoSuchMethodError`s on test inner classes, because I edited files while that run was compiling. They are gone in the rerun.
    - The 2 failures came from the new rule (see "After the review" below).
- **After the review:** `mvn -Pdev-build -o -pl securedoc-application -amd clean install` with the same database: application 492, infrastructure 277 (2 skipped), API 1107 (8 skipped), **0 failed**.
- **Old code:** listed under Tests.
- `python docs/architecture/maps/check-refs.py .`: 6524 references, 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- No frontend change; no two-server proof (rule 9). Real-model behaviour: queue B's real-v3 and v4 runs.

**After the review (found while updating the maps and by the full run), fixed in this task:**
- **A picture page with almost no text.** Bank context counted as present only for unknown text, so a vision page whose OCR text was empty, or a finished page with almost no text, would have dropped a bank item the model boxed (a photo of a check). Now a page with fewer than 40 letters and digits is too little to judge, and nothing is dropped there. Tests: a one-word page in `ScannedPages0131Test`; `SecondCheckRedactionTest.everyKindFitsTheColumn` (the redacted image page keeps its bank items).
- **Old short bank labels.** "Bnk", "Rte", "R/T", "Chk" and "Sav" count as bank words. `LabelFreeDetectionHardSetTest` found that "Bnk Rte 021000021" had lost its routing number.
- **Changed (owner rule):** `LabelFreeDetectionHardSetTest` now lists BANK_ROUTING_NUMBER/NO_LABEL and BANK_ACCOUNT_NUMBER/NO_LABEL as decided limits: a bare number under a case-review heading, on a page with no bank words, is no bank number by D16.
- Two misplaced comments put back in place (`OcrLabelBinding`, `FinalPatternCheck`).

## Maps
- **Maps:**
  - `01-detection/01-rules.md`: date-of-birth rules; account labels; new "Bank context" and "A phone is never a bank number" entries, which replace task 0103's unlabelled account and routing numbers on pages with no bank words.
  - `02-ai-reader.md`: the AI's other-date words; bank context, phone and case values on the AI path.
  - `03-orchestration.md`: a new step 7a.
  - `04-ocr-vision.md`: the vision date-of-birth rule and `notOwnNorWithoutBank`.
  - `05-redaction.md`: the final check's own values and bank context.
  - `DETECTION-MAP.md`: steps, a defect table row for each defect, and suspect 14 (found and fixed here).
- `docs/operations/REDACTION_CATALOG.md`: the date of birth, routing and account rows.
- **REGISTER:**
  - **LV-236** (D13), **LV-237** (D14), **LV-238** (D15), **LV-239** (D16), **LV-240** (D18): all FIXED (0147), medium.
  - 0147 notes on LV-064 (task 0130's case values) and LV-061 (stays OPEN).
  - Counts: +5 medium FIXED. The table already disagreed with the rows before; only this task's +5 is applied.
- Line references: short names (VF:, LRB:, OPT:, FPC:, SC:, SCPP:) are not checked by check-refs, so they were moved by the diff and checked by hand. A few that were already wrong before 0147 were corrected; some bare `(:NNN)` references in 02-ai-reader's plausibility section were already wrong and are left as they were.

## For queue B
A detection change. Please run real-v3 and v4 (expected values in `queue\test-sets\watched-drops-real-v4-expected.json`). The target is 0 leaks, clean controls, and fewer cases to Review than round 5.

Watch for one thing: an account or routing number on a page with no bank words is no longer found. The bank-word list is generous, a check line counts, and vision keeps an item when the page's words are unknown. But if a leak shows up on such a page, its words are what the list needs.

No other product's name or behaviour in code.
