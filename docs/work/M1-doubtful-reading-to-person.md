# A page read with doubtful confidence goes to a person (striped scans)

## Why
The design chat found, on held-back pages, 4 non-ID leaks on vertically striped scans and asked for the general fail-closed step architecture v2 names: a page whose reading is doubtful goes to a person until doubt and area grades exist.

## What the traces show (read-only)
No code or trace step grades stripes. The page-level signals are:
- the vision page check's reasons;
- the reading's mean word confidence per page (`sourceConfidence`, also the route's `ocrConfidence`). It is traced and routes a page to the picture reading, but never sends a page to a person.

The line below is set from made-up pages only. Held-back pages are never calibrated on.

## Made-up evidence
A made-up purchase form was striped as never-again's `striped_card.py` does: ink only in every n-th pixel column, and a scan line dropped every few rows. The local reader (the reading service) read each strength.

| Stripes | Mean confidence | Values read whole |
|---|---|---|
| none | 1.00 | all |
| column 2, gap 9 | 0.97 | all |
| column 3, gap 7 | 0.85 | card number lost |
| column 3, gap 5 | 0.77 | birth date and card number lost |
| column 4 or 5 | 0.51–0.60 | none |
| dark bands (not column drop-out) | 0.93 | SSN, date and card lost |

Values break before the mean drops, so the line is **0.90**. Dark bands that blacken words are not seen by the mean at all; that needs an area grade from the image.

## Change (switch, default off)
`securedoc.detection.doubtful-reading-to-person.enabled` (`doubtfulReadingToPerson=` in the start-up line). A page read by OCR whose mean word confidence is below 0.90 gets one page check for a person, reason `READING_DOUBTFUL`. It skips a page that already has one and covers nothing.

- Code: `DoubtfulReadings`, `SensitiveDataDetectionService.doubtfulReadingsForAPerson`.
- Wiring: `withDoubtfulReadingToPerson`, `AssistantConfig`, `OperationsLogLines`.
- Replay: `ReplaySwitches.FIND`.
- Words: `ReviewReasonWords` and the Case File's `words.ts` ("Poor reading: check by hand").
- Map: `03-orchestration.md`.

## Cost on the working set
Traced working pages (fs1w and ts1w, latest trace of each, 103 OCR pages in 98 documents):

| Line | Pages held | Already a page check |
|---|---|---|
| 0.75 | 8 | 4 |
| 0.85 | 10 | 4 |
| 0.90 | 11 | 4 |

The traced pages lean to flagged ones, so the share over the whole working corpus is lower. That needs a reading pass over all of it, which is not done.

## Tests
- `DoubtfulReadingsTest` (5): 5/0.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1646/0. After the line moved to 0.90: `DoubtfulReadingsTest`, `SlantedPagesTest`, `TracePageChecksTest` and the review reason tests, 17/0.
- securedoc-api: StartupSettingsLineTest, ReplaySwitchesTest, PageReplayTool tests: 18/0.
- Frontend: `npm run test:vocabulary` 370/0; `tsc --noEmit` clean; `npm run test:tablet` 110/0.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.

## Batch 5 fix (B's VisionDetectionTest finding, 19 Dec 04:49)
With the switch on, `VisionDetectionTest` failed 3 tests. A page OCR could not read got two page checks: READING_DOUBTFUL, then the vision step's own. A blank page got READING_DOUBTFUL. Two general rules fix this:
- **A page with no words read is not a doubtful reading.** A blank page passes. A page OCR could not read keeps the vision step's check.
- **One page check per page:** after the vision step's findings are merged in, a READING_DOUBTFUL check gives way to any other page check on its page.

Tests:
- `DoubtfulReadingsTest` 7/0 (+2: a page with no words; gives way on its page and stays on its own).
- `VisionDetectionTest` 10/0 with the switch on (local flip, reverted) and 10/0 off (`mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=VisionDetectionTest`).
- `mvn -o -Pdev-build -pl securedoc-application test` 1648/0.
- Maps 0 broken.

**Known gap, older than this switch (C's note on 656b5b15):** a scanned page where OCR read **nothing** gets its page check only from the vision step. With vision off for the entity, or the page not sent to vision, it gets none. That was so before the doubtful switch as well; rule 1 keeps it so. A net there would be a later item, if the design chat wants one.
