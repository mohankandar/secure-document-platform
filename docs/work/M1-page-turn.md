# M1: a page scanned sideways or upside down is read turned upright

## Task

The design chat's yes (13:13) to my measure (13:02): the lost-turn fix, behind a switch. Read the turned image; ask the orientation on every page or on a clear sign such as most boxes tall; Verify gets the same turn. Own made-up pages, C's look, then its corpus gate with time per page.

## Cause (made-up pages, `queue/review/m1-turned-measures`)

- `TesseractOcrAdapter.recognize` asks Tesseract's orientation only when the page reads under the minimum confidence (0.55). Tesseract answers right (180, 90).
- The turned page then goes through `read(input, straighten(turned))`. With no skew found on it, that falls back to reading `input`, the page as given. The turn is lost: confidenceTurned equals confidenceBefore exactly.
- Upside down: Find's reading stays under the minimum, so the case fails closed.
- Quarter turn: docTR reads the sideways page as single letters in tall boxes at 0.83, so Find never asks. Verify (Tesseract, 0.25) asks, but its turn is lost the same way. **The page was delivered with SSN, date of birth and card readable.**

## Change

- **Switch:** `securedoc.ocr.tesseract.page-turn` (`TesseractOcrProperties.pageTurn`), default false. `pageTurn=` is in the startup line, and the replay has `REPLAY_PAGE_TURN`.
- With the switch on:
  - The orientation is also asked when most words read are taller than wide: `mostlyTall`, 12 or more words, more than two thirds tall, compared in pixels.
  - `readTurned` reads the turned image, straightened as well if it is skewed.
- Find and Verify read through this one adapter, so Verify gets the same turn.
- Off: as before.
- **Map:** 04-ocr-vision.

## Tests

- `PageTurnTest` (5), against a stub reading service that records the image sizes it is sent; the orientation is stubbed:
  - the sideways sign: tall words yes; wide words, too few words, fraction-wide boxes and two thirds no;
  - a sideways page read confidently: on, the page and then the page turned are read, and the turned reading is kept;
  - the same page, off: read once, as given;
  - a page under the minimum: on, the turned image is read, not the page as given;
  - an upright page is never turned.
- `OperationsLogLinesTest`: the expected start line gains `pageTurn=off`, and a new test checks both positions (stated).

## Run

- `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure -am install`: exit 0.
- `mvn -o -B -q -Pdev-build -pl securedoc-api test -Dtest='com.securedoc.platform.infrastructure.ocr.*Test,OperationsLogLinesTest,StartupSettingsLineTest,*TurnedLine*Test'`: exit 0.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Replay (docTR reading, rules only), switch off and on. Delivered copy, by eye:

| Page | Off | On |
|---|---|---|
| t2-b quarter turn | delivered, SSN, DOB and card readable | SSN, DOB and card covered in place; Find 0.83 → 1.00, Verify 0.20 → 0.87 |
| t2-a upside down | fails (under the minimum) | delivered, SSN, DOB and card covered; Find 0.55 → 1.00, Verify 0.25 → 0.85 |
| 4 upright pages (payoff letters, ID card, handwritten form) | no orientation asked | no orientation asked |

- Full build: GitHub CI on the tip.

## Measure

The sign costs nothing on upright pages: no orientation call is made. Each turned page costs one orientation call and one more reading. The corpus gate with the switch on is the check, with time per page and any page where the sign fires.

No other product's name or behaviour in code.
