# Report 0209: scans that carry their own searchable layer

Date: 2026-12-04
Branch: `feature/0209-layered-scans`, from `next` `7ac1bae4`; origin/next `4af47a88` (`1023fa1a`) and `94767acb` (`90df3325`) merged in.
Outcome: **DONE**, to merge into `next` after the pre-merge test.

## Plan check (§12.2)
Task 0209 (design chat 13:24, A's 0207 F3): a customer's scan with an OCR layer may double a row at detection, and a doubled row loses labels of several words. Part 1: build a layered v6d and measure detection on it before any code. Part 2: one reading per place in `PageWords` and `OcrLabelBinding.words`; never drop a word whose characters differ.
- Part 1 (QUEUE-B 14:11) found a larger cause than the double reading. The design chat approved option (a) plus the fold (14:57).
- Option (a): a page whose own text is all invisible (render mode 3) over a picture is read with our OCR, and the layer is added only where OCR read nothing. The report must confirm that the final check still searches the file's stored layer on its own.
- Proof: rules-only replays back to the original's findings, then a live `v6d-layered` round, 0/0, under the slot.

## The layered set (part 1)
`test-pdfs\watched-drops-v6d-layered` (104 PDFs), built by `test-tools/layered-scans/LayerScans.java`. Every v6d page with fewer than 20 letters and digits of its own keeps its image and gets Tesseract's invisible text layer at 300 dpi, as ocrmypdf writes it. Same folders and expected file as v6d. The benchmark knows it as set `v6d-layered` (`test-tools/owner-run/owner-run.mjs`).

Before the fix, rules only (no AI), layered against original:
- **Lost 8:** v6d-03 SSN; v6d-09 DOB and SSN; v6d-16 DOB; v6d-18 DOB and SSN; v6d-26 credit score.
- **Gained 3** DOBs; **weakened 2** DOBs (from confirmed to a person).
- **Cause:** a page with 32 or more stored characters is read from that text alone, and our OCR never runs. The sender's layer reads worse than our OCR (v6d-18: "seciat seclicity number" for "Social Security number"), so the labels were gone. A's double reading happens only where the layer is sparse (photo IDs), and there it gained findings.

## Change
- **A sender's scan is read by our OCR.**
  - What counts as one: `ScanTextLayer.onlyInvisibleOverPicture` (`backend/securedoc-infrastructure/.../extraction/ScanTextLayer.java`, new). Every glyph of the page is drawn invisibly, and a picture covers at least half the CropBox. Any visible glyph, no picture, or a picture under half the page means it is not one. A read failure counts as not one, so the page is read as before.
  - `HybridPdfTextExtractionAdapter.extract` sends such a page to OCR as a page without text.
- **The layer is added only where OCR read nothing,** word by word (`HiddenNativeText.onlyWhereOcrReadNothing`). Adding whole lines, as task 0099 does, put the layer's misread label words on top of OCR's and broke the labels; the test went red. Other OCR pages keep task 0099's `HiddenNativeText.with` unchanged.
- **One reading per place:** `OneReading.fold` (`backend/securedoc-application/.../detection/ownlabel/OneReading.java`, new), used by `PageWords.fromPageText` and `OcrLabelBinding.words`.
  - A word is left out when it lies on an earlier word (at least half its width, at least half the smaller height) with the same letters and digits. A shorter word also counts as the same when it matches the earlier word's characters at its place, one place either side: a layer of one word per character.
  - A word read differently is never left out, and a word of punctuation only is never folded. Words come in text order: OCR first, added text after.
- **Our own finished file** is read as before, from its own layer. `SecondCheck` now reads it through the new `TextExtractionPort.extractFinished`. The burn's layer has the same shape, and reading it by OCR again would cost time for nothing.
- **The final check still searches the file's stored layer on its own:** `FinalPatternCheck` calls `extraction.extractTextLayer(...)` (`FinalPatternCheck.java:235`), unchanged. More readings only ever hold more.

## Tests
- `Task0209ScanWithLayerTest` (5, infrastructure):
  - the scan rule: invisible text over a whole-page picture is a scan; visible text, no picture, or a picture under half the page is not;
  - a sender's scan is read by OCR (source OCR), and DOB, SSN and credit score are found under their labels;
  - a good layer over OCR is read once;
  - `extractFinished` reads the layer (`NATIVE_PDF_TEXT`);
  - a typed page is read as before.
- `Task0209OneReadingTest` (4, application): a row read twice is read once; a layer of one word per character over a word is read once; a word read differently at the place is kept; the same word elsewhere is kept.
- Red and green: with the scan rule disabled, 2 of the 5 scan tests fail; on the old `PageWords`, 3 of the 4 fold tests fail. All pass now; the rest are controls and pass both ways.

## Replays (rules only, AI off)
All 104 v6d PDFs, original and layered, on the new code (`lv-b-0209\.run\debug\l09-p<n>`, `l09-m<n>`).
- **Layered against original:** every original finding is found on the layered copy; the 8 lost before are back. One more is found: v6d-01's handwritten profile, date of birth 02/18/1967 (an expected value), read from the layer where OCR missed it.
- **Original, new code against old code:** the same findings (170).

## Live round
Live round `20261204-211208` on set `v6d-layered` (commit `90df3325`, AI server, under my slot). Scorecards: `lv-b-0209\test-tools\owner-run\results\20261204-211208-before-review.md` and `-as-proposed.md` (not committed, as with every round).
- **Before review:** 0 leaks, 0 over-redaction (must-not 0 wrongly covered of 440). Cases to Review: 2 of 30, plus the field-check hold trap (v6d-02, expected): v6d-09 and v6d-19. Values: 182 covered, 25 waiting for a person, 0 missed (hard for OCR: 0 of 49 missed).
- **As proposed:** 0 leaks, 0 must-not covered, 207 of 207 values covered.
- Traps as expected: v6d-02 held (contract number different), v6d-15 and v6d-28 pass.
- Against the last v6d round (`20261204-155620`, `next` `93de3ec7`): there, 3 cases plus the trap went to Review (v6d-08, v6d-09, v6d-19). v6d-08 has not gone to Review since 0206.

## Commands and results
- `mvn -B -o -Pdev-build install` (domain, application, scan bridge, infrastructure; no database): BUILD SUCCESS, domain 176, application 846, scan bridge 149, infrastructure 360 / 107 skipped, 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Pre-merge on `90df3325` (origin/next `94767acb` merged in, which had not moved): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 855, scan bridge 149, infrastructure 365 / 2 skipped, API 1246 / 8 skipped, 0 failed (`lv-b-0209m-pg` removed). No frontend or schema change.

Maps: `01-detection/04-ocr-vision.md` (the sender's scan read by OCR; the file list), `01-detection/01-rules.md` (`PageWords`: one reading per place). REGISTER: **LV-291** (new, high, FIXED by 0209). Merging next also added LV-290's row, which next had not counted, to the counts table: low FIXED +1, high FIXED +1.

No other product's name or behaviour in code.
