# 0358 report: sideways margin text read by Find (trial)

Branch `feature/0358-sideways-text`, from `origin/merge/round18` `1bc97df2`. Asked by the design chat, QUEUE-A 13 Dec 15:00, item (3). The plan and the measured step 1 are in `queue/docs/sideways-find-plan.md`.

## The problem

On ts1w-48 (round 20261213-192415), a card number written sideways in the margin leaked. The reader for turned lines (task 0328) runs only at redaction, and it covers only turned copies of values that are already covered. Find never read the note: the body has the card masked, so no upright value matched it.

## What changed

- **Trial switch `securedoc.detection.sideways-text.enabled`, off by default.**
  - Constants are in `DetectionSettings`, and the startup line shows `sidewaysText=`.
  - The switch is set on the reading adapter itself (`HybridPdfTextExtractionAdapter.sidewaysText`). That way, every process that reads pages reads the same text, including Find's re-reading of page places, so the offsets match.
- **When the switch is on:** after each page is read (stored text or OCR), its turned lines are read with Tesseract. This uses the 0328 reader, through a new `TesseractTurnedLines.turnedLines(PDDocument, page)`.
  - `SidewaysText.with` adds each turned line after the page's text, upright and in reading order, with each word at its own box.
  - A line is skipped when its letters and digits are already in the page's text. This covers the case where the upright reading, or 0300's turned glyphs, already read it.
  - The rule finders and the AI then read the line like any other line. A turned value is still covered only with its own label.
- **The final check's own readings are never changed** (`extractFinished`, `extractByOcr`); `extractTextLayer` is untouched.
- **Each read is logged:** `SIDEWAYS_READ page= lines= added= durationMs=`. A page whose turned lines can't be read keeps its text unchanged.

## Tests

Command (from `backend/`):

```
mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0358SidewaysTextTest,TesseractTurnedLinesTest,HybridPdfExtractPagesTest,TaskC3DetectionSettingsTest,Task0328*,TurnedLineCopiesTest,HiddenNativeText*,*TurnedText*" -Dsurefire.failIfNoSpecifiedTests=false
```

Result: exit 0, 48 tests in 9 classes, all passed:

| Class | Tests |
|---|---|
| Task0358SidewaysTextTest (new) | 3 |
| TesseractTurnedLinesTest | 5 |
| HybridPdfExtractPagesTest | 2 |
| TaskC3DetectionSettingsTest | 2 (count 14 → 15, `sidewaysText=off`) |
| Task0328TurnedLineCopiesTest | 4 |
| TurnedLineCopiesTest | 10 |
| HiddenNativeTextTest | 5 |
| TurnedTextTest | 15 |
| TurnedTextVerificationTest | 2 |

What the new tests check:

- A missed turned line is added with each word's box.
- A line that was already read is not added twice.
- On a scanned page:
  - with the switch off, the margin note's card is not read;
  - with it on, the card is read, and a re-read of the page gives the same text;
  - the final check's OCR reading is unchanged.

Time is about 0.6 s per page in the test. Step 1 measured 1.1 s mean and 2.1 s max per page on ts1w-b1.

Map: `01-detection/04-ocr-vision.md` item 2a''. `check-refs.py`: 0 broken.

## Bar (design chat to confirm; run on ts1w-b1, switch on vs off)

- ts1w-48's margin card is covered.
- Every turned true value in step 1 is covered or sent to a person: cards on 01, 02, 05, 13, 48 and 50; SSNs on 09 and 39.
- 0 new wrong covers: the 6 auth codes on the notes and the masked card stay visible.
- 0 new leaks, and Review is not up.
- Added time per page is stated (≤ +2 s mean).

## Notes

- **The switch reads every page.** The ink test that would read only pages with ink outside the upright words is a separate PROPOSAL (QUEUE-A 15:29).
- **Find's re-reading of page places reads the turned lines a second time** (deterministic, same text). That doubles the added time on pages with findings.
- **Merge order:** the settings count in TaskC3 is 15 here. 0356 (spaced dates) and the 0336 port also take it to 15, so each one merged after the first adds one more.
- No other product's name or behaviour in code.

## C's second look (13 Dec 15:47)

- **(1) The skip now checks place.** A turned line is not added only when the page's text holds its letters and digits **at the line's own place** (spans over the line's box). The same value printed upright elsewhere no longer stops the margin copy from being added, so Find covers both copies. New test: `theSameValuePrintedUprightElsewhereStillAddsTheMarginCopy`.
- **(2) Confidence.** Turned words still get confidence 1.0. `TurnedLinesPort.Word` has no confidence field, and adding one changes 0328's port, so it waits for the design chat's word. Nothing in Find uses span confidence to cover or keep a value.
- **(3) The final check.** It reads our finished file with this switch off, exactly as before, so it never sees a sideways value left uncovered. Covering margin copies of covered values is 0328's job (`securedoc.redaction.turned-line-copies.enabled`).
- **Command:** `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0358SidewaysTextTest,HybridPdfExtractPagesTest,TesseractTurnedLinesTest,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`. Exit 0: 13 tests in 4 classes, 0 failed.
