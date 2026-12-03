# Report 0177: on ID cards, the card's field code is its own label

Date: 2026-12-03
Branch: `feature/0177-id-card-labels`, from `next` `a0e128fb`. Parked for 0181 at `72804f54`, then `next` `5321c5be` (with 0181) merged in.
Outcome: **DONE**, merged into `next` under the slot (see the slot line for the pre-merge test).

## Plan check (QUEUE-C 09:34)
- **Where labels are bound today:** in `OwnLabelRule.evidence`.
  - A field code before a label (`ID_FIELD_CODE`) and the label on the row above (`LINE_ABOVE`) were already handled there.
  - ISS, EXP and DD were already rule-outs.
- **The cause is in the reading, not the label rule.** Tesseract's page-layout reading (`--psm 3`) leaves out the column of field codes beside a card's photo ("4d DLN", "3 DOB", "4b EXP"), so only the values reached the words. That is why all 13 v6d card items had empty label words.
- **Design chat 10:00 answered A:** a second, sparse reading, on pages the router marks as having a picture only. Condition: record the words it adds in 0181's trace.

## Change
- **Reading** (`HybridPdfTextExtractionAdapter`, `OcrPort.recognizeWithSparseText`, `ResilientOcrPort`/`ResilientOcrAdapter`, `TesseractOcrAdapter`):
  - On a page with a picture, Tesseract reads the page again at `--psm 11`.
  - Only sparse words that stand where the first reading has no word are added (they share less than 0.3 of the smaller box).
  - An added word must be no taller than twice the middle word height, and read with at least 0.50 or shaped as a field code.
  - Added words join the same reading-order rebuild, so a code stands before its value.
  - The page confidence stays the first reading's. A failed sparse reading keeps the first (`OCR_SPARSE_READ_FAILED`).
- **Labels** (`KindLabels`, `OwnLabelRule`): a field code glued to its label ("5DD", "4aISs", "3D0B") counts as code + label, with the place `ID_FIELD_CODE`. A full stop read after a value is not part of it ("03/09/1953.").
  - ISS, EXP and DD stay rule-outs and claim their value (0174).
  - Rules, AI and vision proposals and the final check all use the same rule.
- **Trace (design chat condition):** step `ocr.sparseReading` records every word of the sparse reading: text, confidence, box in pixels, and ADDED or the reason it was left out (`FIRST_READING_HAS_A_WORD_THERE`, `TOO_TALL`, `UNSURE`).
- **Maps:** 04-ocr-vision (new 0177 note, line counts), 01-rules (item 10), DETECTION-MAP (D10 row, section 8 step) and REGISTER **LV-271**. The 30 map references to lines this change moved were updated. check-refs: 0 broken.

## Proof
Tests:
- `Task0177IdCardLabelsTest` (application, 10 tests):
  - "3 DOB" before the date: covered.
  - A glued code ("3D0B", "5DD"): still labels its value.
  - A full stop after the date is not part of it.
  - "4d DLN" + licence: covered.
  - ISS/EXP dates and the DD number stay visible, glued or not.
  - A label directly above labels the value; a label above another column does not.
  - A date with no label goes to a person.
  - A number glued to words that are not a label is no field code.
- `SparseRead0177Test` (infrastructure, 7 tests):
  - Codes are added before their values.
  - A word over a first-reading word is not added.
  - Noise (a tall mark, an unsure short word) is not added.
  - With no sparse reading, the page reads as before.
  - Sparse words on their own row stay on their own line.
  - The trace records ADDED and the reasons; with the trace off, nothing is recorded.
- `Task0177IdCardReadingTest` (api, 1 test): a real card through the reader; its field codes label its values.

**Page replay** on the merged code: all 207 OCR pages in v3, v4, v6, v6b and v6d; 60 of them have a picture and get the second reading.
- **Lost:** no covered proposal and no rule find.
- **No over-redaction:** each of the 33 new or changed rule finds was checked against the sets' answer keys (`_index.json`). None is a must-not value.
  - 27 dates of birth (cards, and v6b-06's purchase page) are now covered by their own label.
  - 1 licence (v6d-04) is covered. Its key reads `DJ663496O`; OCR reads it as `DJ6634960`, the same printed value.
  - 2 credit scores and 1 bank account (v6-25 wire instructions) are covered, all must-cover.
  - v6-25 routing and v6b-06 SSN moved from a person to covered.
- **Real card, v6d-04:** the sparse reading added `4d DLN`, `3 DOB`, `4aISs`, `4b EXP`, `15 SEX`, `16 HGT` and `5DD`. Every other word sat on a first-reading word.
- **Time:** 0.34 s more per picture page (median; at most 0.95 s). Other pages are unchanged.

Commands (from `backend`):
- `mvn -o -B -Pdev-build test -pl securedoc-domain,securedoc-application,securedoc-infrastructure` (at park, `72804f54`): 0 failed.
- `mvn -o -B -q -Pdev-build test -pl securedoc-infrastructure -am -Dtest='SparseRead0177Test,Tesseract*Test' -Dsurefire.failIfNoSpecifiedTests=false`, after the merge and the trace step: SparseRead0177Test 7 / 0 failed. A first run failed 1 test because my new test put "4d" on the wrong row (test data, not code). I fixed the test data and the run passed.
- The replay above used a temporary probe test (`PROBE_ALL=1 mvn ... -Dtest=TmpProbe0177Test`), deleted before commit.
- Page replay of v6d-04 with `PageReplayTool` (`REPLAY_FILE=... REPLAY_CASE=c0177-sparse mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=PageReplayTool`): BUILD SUCCESS; licence and DOB CONFIRMED.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Full pre-merge backend clean verify: in the MERGE-SLOT line. No frontend change.

No benchmark in this task (owner 09:31): B's shared benchmark (v6d + v3 + v4) measures it.

## Notes
- The sparse reading runs only on pages the router sees a picture on. Text pages are unchanged.
- Recorded `boxPx` values are pixels of the image that was read (straightened when it was turned).
- No schema change, no dependency change.

No other product's name or behaviour in code.
