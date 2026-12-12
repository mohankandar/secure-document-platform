# 0328: the final check's own turned-line reading, used before the burn (report)

The design chat asked for this on 10 Dec at 09:40: "integrate it", after the T1 proof of concept passed (`queue/docs/turned-poc/result-t1.md`, 35 of 53 stopped documents cleared). It serves R1 and R3, and is stage 1 of Path Review §7a ("see everything").

## The problem

On scanned pages, a copy of a covered value is often printed sideways in the margin: a sentence at 90°. Detection reads the page with docTR, which returns no words at such a line, so no cover is made there. The final check reads the burned page with Tesseract, which does read turned lines. So the document stops with LV-RED-005, a WORD_RUN on the turned copy. ts1w and mig1 have 33 documents of this kind among the 53 that stop.

## What changed

**Switch:** `securedoc.redaction.turned-line-copies.enabled`. It is **off by default**, and its default is to be decided by its proof run. STARTUP_SETTINGS shows `turnedLineCopies=on|off`.

**Where:** the REDACT step, just before the burn. It runs for the finished file and for the trial before review; in the trial it works over the values as proposed. This step already holds every covered value in memory for the final check, and only the values a cover removes. This is why it runs here and not in Find.

1. On each page that has a covered value, `TesseractTurnedLines` (port `TurnedLinesPort`) reads the **original** page the way the final check reads a burned one:
   - render at the burn's 150 DPI, with the same annotations;
   - enlarge 2× bicubic, as the burn does before OCR;
   - read with Tesseract, using the OCR settings (executable, language, page mode, time limit), as TSV.

   The burn's two constants are now package-visible and shared, so the two readings cannot drift apart. A line is turned when its box is at least 2.5 × taller than wide. That ratio was fixed by the proof of concept.
2. `TurnedLineCopies.covers` adds a cover over each run of up to 8 words on a turned line that equals a value covered on that page. Values are compared as the final check compares them (`RedactedValues.comparable`, at least 4 characters). It adds nothing where half the run's box is already under a cover.
3. What it never does:
   - copy an upright cover;
   - cover another value: one digit off is another value;
   - cover a value inside a longer word (the final check still stops on that);
   - decide anything new.
4. The cover is the run's whole box: a turned copy keeps no last four.
5. A reading that fails adds nothing (`TURNED_LINE_COPIES_NOT_READ`, the failure's type only), and the final check stops as before.
6. Log: `TURNED_LINE_COPIES moment=FINAL|BEFORE_REVIEW pagesRead= pagesWithTurnedLines= added= durationMs=`. Counts only, never a value or a word.

The page image and the TSV go to a temporary folder that is deleted after each page, the same way the OCR adapter handles its own reading.

**Disclosed:**
- Turned copies are covered in full (REMOVE_FULLY), even when the kind's style keeps the last four elsewhere.
- No finding is made for an added cover. The step adds covers to the burn and logs their count, like `withCoveredCharacters`. The finding it copies is the proof. A finding of its own would need a new detector source; that is left to stage 2 if wanted.
- The trial before review has no test of its own. It calls the same method as the finished run, which `Task0328TurnedLineCopiesTest` tests.
- The product's OCR adapter deskews the page and retries a quarter turn when confidence is low. This reader does neither, as in the proof of concept.

## Tests

- **`TurnedLineCopiesTest`** (10):
  - the copy is covered over its whole run;
  - a value read as several words is covered as one run;
  - another value is not covered;
  - a value covered only on another page is not covered here;
  - a copy already under a cover gets no second cover;
  - two copies get two covers;
  - a value under 4 characters is never copied;
  - a value inside a longer word is not covered;
  - letters are compared as the final check compares them;
  - no turned lines: nothing added.
- **`TesseractTurnedLinesTest`** (5):
  - TSV grouping and order, with fractions;
  - 2 × tall is not turned;
  - malformed rows are skipped;
  - **a real PDF page with a note printed at 90°**: the note's value is read and the upright lines are not;
  - a page not asked for, or not a PDF: nothing, and no exception.
- **`Task0328TurnedLineCopiesTest`** (4). The product's own burn, OCR and final check, on a page whose SSN is covered upright and printed again up the margin:
  - **switch off: the document stops with LV-RED-005 (`SSN@p1`, WORD_RUN). This is the case 0328 fixes.**
  - switch on: one cover is added in the margin, and the same final check passes;
  - another value on the turned line: nothing is added;
  - a reading that fails: nothing is added, and the final check still stops.
- **`OperationsLogLinesTest.task0328_…`**: the settings line.

## Run

From `backend/`: `mvn -q -Pdev-build -T2 clean verify '-Dtest=!RoutedDeliveryCommentsPostgresTest' -Dsurefire.failIfNoSpecifiedTests=false` (the excluded test is the unguarded 0310 Postgres test; its guard comes with round 14). Exit 0. Domain 235, application 1,275, scan bridge 149, infrastructure 517 (114 skipped), API 1,567 (213 skipped): 0 failed, 0 errors. Map references: `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Not done here

The proof run comes next, on the laptop GPU after the round 14 and 15 proofs:
- the 53 stopped documents again, this time through the product rather than the script;
- v6d, v6, v6e and ts1w, with 0 new leaks and 0 new wrong covers;
- the 15 traps;
- time per page.

The switch's default follows that proof.

No other product's name or behaviour in code.
