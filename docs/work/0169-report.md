# Report 0169: printed copies of a value that were never boxed (v7x's three stops)

Date: 2026-12-02
Branch: `feature/0169-mrz-lastfour-copies`, from `origin/next` at `8b34090a` (round 7c, after 0164)
Outcome: **IN PROGRESS.** Cause found and fixed in detection, with tests; benchmark (v7x, v6b) and merge to follow.

## Plan check (QUEUE-C 08:50 and 11:31)
The task said the value stayed in the redacted copy's **text layer** because the redaction removes text by whole words. That does not happen: a page with a box is turned into a picture, the boxes are painted on it, and its text layer is OCR of that already-blacked-out picture (`PdfBoxBurnFlatRedactionAdapter`; map `01-detection/05-redaction.md`, "Searchable layer from OCR of the already-redacted image"). Text under a box cannot reach the layer, so there is no text-layer removal to change.

B's v7x round (`20261202-102129`, app log, codes only):

| Document | Findings (all boxed) | Values printed on the page | LV-RED-005 found |
|---|---|---|---|
| paystub (typed) | 2 SSN last fours | 3 labelled last fours | `SSN@p1 form=WORD_RUN in=PAGE_TEXT` |
| passport, valid MRZ (scan) | 1 passport number, 1 date of birth | 4 (number and date of birth in the visual zone and again in the MRZ line) | `PASSPORT_NUMBER@p1 form=INSIDE_WORD in=PAGE_TEXT` |
| passport, bad MRZ check digit (scan) | the same | 4 | the same |

So each stop was a **second printed copy that detection never found**, left visible on the picture and read back by OCR. Nothing leaked (the check stopped all three), and removing text from the layer would only hide a value still visible on the page.

## Cause (re-read with the product's own reading: native text, Tesseract for the scans)
1. **Passports.** Tesseract read MRZ line 2 as `A725561213USA6907020F3101012<<<<<<ese<<<<<02`: the "<" filler came out as "ese". 0162's MRZ pattern wanted exactly 44 characters of `[A-Z0-9<]` with nothing else on the line, so the line never matched and neither the MRZ number nor the MRZ date of birth (`690702`) was found. On the second passport OCR also read the number's first letter wrongly ("B" for "E"). In this task's own scan test, OCR also put spaces into the line (`A725561213USA6 907 020F…`).
2. **Paystub.** Lines: `SSN XXX-XX-2022`, `SSN (last four only): 2022`, `Verified by phone: 2022 (last four of SSN)`. The third was dropped: "phone:" before the value is in the "labels of something else" list, and the own-label rule only looked after the value when nothing stood before it, so the bracketed label naming the value was never read.

## What was done
1. **MRZ (`OwnLabelRuleReader.mrz`, `mrzLine`, `MRZ_LINE`).** Each line is matched with its spaces taken out, and offsets are mapped back to the page text. The first 28 characters (number, check digit, nationality, date of birth, check digit, sex, expiry, check digit) must be read as printed. The rest (optional data and the last check digits, mostly filler) may be OCR-damaged: any 14 to 18 characters. Check digits decide as before: a failed one goes to a person (`SHAPE_NOT_VALID`), so the misread "B06921032" goes to a person with its box.
2. **Own label (`OwnLabelRule.evidence`).** When the label before the value is another kind's, a label in brackets right after the value that names the value's kind wins: it names the value, the one before names the field. Only brackets, and only the value's own kind: "Verified by phone: 2022 (extension)" still drops.
3. **LV-RED-005 is unchanged.** It still stops any document with a value left.

What the box covers (task item 2):
- **Typed pages:** only the value's characters (one text place per character).
- **Scans:** the OCR word's box. When OCR reads the MRZ line as one word, a value inside it covers the whole line 2. That is safe and simple, and the task allows it ("the rest of the token may go with it").
- **Last four:** only the four digits; "XXX-XX-" is a mask and stays readable.

## Tests
- `Task0169CopiesTest` (infrastructure, the rule reader on the texts the product read on v7x), 7 tests:
  - DET-09: the paystub's three last fours; a bracket after only wins for its own kind.
  - DET-10: the damaged-filler MRZ; an MRZ line with spaces; a misread number or a bad check digit goes to a person; a broken fixed part is no MRZ.
  - DET-27: "Acct 000123456789" whole.
  - **On the old code 5 of 7 fail.** The 2 that pass, "a broken fixed part is no MRZ" and "Acct" whole, are guards that already held.
- `Task0169PrintedCopiesTest` (api, the whole chain: read, rule reader, a box per value to cover from its text places, burn-in with the OCR text layer, then LV-RED-005), 5 tests:
  - DET-09: the paystub, typed: 3 boxes, safe, no "2022" in the output text, the pay date kept.
  - DET-10: a passport scan with passport on: number and date of birth boxed in both places, safe. With passport off: both dates of birth boxed, the number left readable, safe. The MRZ exactly as OCR read v7x, on a typed page: 4 boxes, safe.
  - DET-27: "Acct 000123456789" covered whole, safe, no part of it in the output text.
  - **On the old code 4 of 5 fail.** The account test passes there too: that shape was not broken.
- Tests changed: none. `Task0162OwnLabelRulesTest` (10) passes unchanged.

## Benchmark
To follow: v7x and v6b on `lexavault-0106-pg` after A's round.

## Maps
- `01-detection/01-rules.md`: MRZ (E7) and own label by position; `OwnLabelRule` and `OwnLabelRuleReader` citations re-pointed.
- `01-detection/05-redaction.md`: Verification (0165 paragraph) and suspect bug 6.
- `REGISTER.md`: LV-267 (claimed in the queues at 11:30), counts.
- `check-refs.py`: 0 broken.

No other product's name or behaviour in code.
