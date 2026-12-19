# D-038: each reader's own doubtful line, and a stripe net for the standard reader

## Why
Batch 5's standard-reader gate held 130 pages (16.6%) as READING_DOUBTFUL. The python reader holds 11. The 0.90 line was set on the python reader (docTR). The standard reader (Tesseract) grades on its own scale: on the working corpus its median OCR page reads at 0.915.

Design chat, 19 Dec 08:04:
- (i) yes: the reader that actually read a page decides its line.
- Keep 0.90 for both readers for now.
- First build a stripe net for the standard reader (words read against the page's ink). The standard reader's line drops to 0.60 after that net is gated, in the same batch.

## Facts (counts only; made-up pages and the working corpus, never held back)
- **Made-up striped form (proof of concept, the app's reader and rendering):**
  - Light stripes read whole.
  - Two strengths keep some words (12 and 60) but lose every value. Their mean is 0.795 and 0.843, above a 0.60 line. Their unexplained-ink share is 0.98 and 0.67.
  - Five strengths read no words at all. They route NOT_READABLE, so the vision step's page check, or VISION_OFF, already holds them.
  - The made-up negatives (a form, with a logo, with a photo box, with a signature) keep their values. Their share is at most 0.32.
- **Working corpus:** a standard line of 0.60 holds 31 OCR pages, 26 of them the same as the python reader's 31 at 0.90.

## What changed
- **The page reading carries its reader:** `PageText.reader` and `OcrPageOutput.reader`.
  - The standard reader, or the reading service. Null for a text layer.
  - A reading from the service is credited to it (`TesseractOcrAdapter.readByService`).
  - Every rebuild of a page keeps the reader: hidden text layer, form fields, sideways text.
  - The old constructors stay and credit the standard reader.
- **Doubtful line per reader:** `DoubtfulReadings.lineFor`. Both 0.90 for now (`DOUBTFUL_BELOW_SERVICE`, `DOUBTFUL_BELOW_STANDARD`).
- **New net, switch `securedoc.detection.ink-over-words-to-person.enabled` (default off):** `InkOverWords`. A page held whole for a person when all of these hold:
  - it was read by the standard reader;
  - some words were read;
  - unread ink (FieldInk's unexplained-ink regions) is at least half of that ink plus the read words' boxes;
  - or, when the ink was never checked (FieldInk failed, or found over 256 regions), the words read below 0.90 mean confidence (fail closed). A clean page whose ink check failed is not held (C's note, 08:20).
  - The trace records each weighed page's share (`inkOverWords.share`), so the gate shows the working corpus's spread (C's note, 08:20).
  - Cause `READING_DOUBTFUL` (the doubtful net's words, no screen change). Detector `ink-over-words-check`.
  - It gives way to any other page check on its page (`PageCheckNets`).
- **The three nets share one step:** `SensitiveDataDetectionService.netForAPerson` (doubtful reading, ink without words, ink over words).
- **Fixed on the way:** a comment D-037 had left above the wrong method (`pageForAPerson`) is back in place. Its task number was replaced by the rule.

## Tests
- `InkOverWordsTest` 8:
  - unread ink over the words → held whole;
  - the line is half the ink;
  - a signature beside a read form passes;
  - ink never checked → held when its words read poorly, not when they read cleanly;
  - only the standard reader's pages;
  - no words read → not this net;
  - gives way to another check on its page;
  - off → nothing.
- `DoubtfulReadingsTest` +1: each page is judged by its reader's line.
- `Task0218ReadingServiceTest`: changed. Its whole-record comparison now credits the service's reading to the service (same words and spans as the command's rows), and it asserts each reading's reader.

No other product's name or behaviour in code.

## Proof
- Clean build. `mvn -o -Pdev-build -pl securedoc-application test`: 1665/0.
- `-pl securedoc-infrastructure,securedoc-api test`: build success, API 1816/0 (237 skipped).
- `VisionDetectionTest`: 10/0 with the new switch on (flipped by sed and back) and 10/0 off. `StartupSettingsLineTest` 2/0. `Task0218ReadingServiceTest` 12/0.
- Maps 0 broken.
