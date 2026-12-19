# M1 slant net: a page with slanted text goes to a person

## Task

The design chat's order (13:46): build (b), the slant net. Start at 15° and keep the 15° card. No signature exclusion. Behind a switch; the corpus gate counts the extra holds. Add one comb-field page to the made-up set.

## Change

- **The sign (reading side, `SlantedText`):** made on the OCR render, beside the unexplained-ink check, only while the switch is on. A word box is looked at when it is at least 1.6 times the page's usual word height, the median of words with 3+ characters that are wider than tall. The ink inside the box (grey < 140, at least 50 pixels) must run along an axis 15° to 75° from level and be at least 2 times longer than wide. Each such box becomes a `SLANTED_TEXT` page region (a new `VisualRegionType`; every reader of regions filters by type). Geometry only.
- **The hold (detection side, `SlantedPages`, `slantedPagesForAPerson`):** each page with a `SLANTED_TEXT` region gets one page check for a person (`UNREAD_PAGE`, detector `slanted-text-check`, reason `SLANTED_TEXT_TO_PERSON`), unless the page already has one. It never covers anything. Log `SLANTED_PAGES_TO_PERSON document= pages=`; trace `slantedPage.held`.
- **Switch:** `securedoc.detection.slanted-text-to-person.enabled`, default false (`DetectionSettings.SLANTED_TEXT_TO_PERSON`), wired `withSlantedTextToPerson`. `slantedTextToPerson=` is in the startup line. General cause (§4c): text not read in its direction. This net holds the page where the reading cannot follow a slant; the page turn fixes whole turned pages.
- **Review words:** `ReviewReasonWords.PAGE_CHECK` and the UI's `words.ts` give the reason its own words ("Slanted text: check by hand"). Without them, the page would say it "could not be read".
- **Maps:** 01-detection 03-orchestration (step 13) and 04-ocr-vision.

## Tests

- `SlantedTextTest` (5), drawn pages:
  - a number at 30° and one at 16° are slanted;
  - a big level heading, a number at 8° and level body text are not.
- `SlantedPagesTest` (3):
  - only the page with a slanted region gets a page check, with its reason and detector;
  - a page that already has a page check gets no second one.
- `StartupSettingsLineTest`: the number of settings goes from 44 to 45 (a new setting, stated). `ReviewReasonsTest` covers the new words.
- `words.test.ts`: the new code has its own label, why and sentence.

## Run

- `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure -am install -Dtest=SlantedPagesTest,SlantedTextTest`: 3 and 5 of 5 passed.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest=StartupSettingsLineTest,OperationsLogLinesTest,IdPagesToPersonDetectionTest`: 2, 25 and 2 passed.
- `mvn ... -pl securedoc-application -am install -Dtest=ReviewReasonsTest,SlantedPagesTest`: 5 and 3 passed.
- `npm run test:standalone` (frontend touched): every suite passed (auth 19, vocabulary 370, ui-framework 8, oidc-signin 279, tablet 110, a11y 532).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Replay of 37 made-up pages, switch off and on (rules only, docTR reading, local measure branch with one replay line for the switch). Only the page check differs; no cover changes.
  - **Held with the switch on (11):**
    - the 9 slanted-value pages (account 60°, card 15°, written DOB 30°, script SSN 40°, SSN 75°, stamped SSN 20°, stamped SSN 45°, card 30°, written SSN 45°);
    - the PAID stamp at 30° and the signature at 18°, both with no value (no signature exclusion, as ordered).
  - **Not held (26):**
    - 18 upright made-up pages;
    - the 2 comb-field pages;
    - big heading, date stamp at 12°, logo lines, signature at 8°;
    - the quarter-turned page;
    - the upside-down page, which stops either way: page turn is off in this run.
  - Off: no page held for slanted text.
  - The covers are the same off and on: the boxes match on all 37 pages.
- Full build: GitHub CI on the tip.

## Readings and the gate (review should)

- The slanted-text regions are made while the page is read, and only with the switch on.
- No saved readings exist to go stale: the replay tool, the replay gate and the reading service keep no reading cache. Every replay reads each page afresh, so a gate run with the switch on gets the regions.
- The replay tool's saved OCR readings (B6, not yet in next) keep only the OCR program's words, keyed by the page image's bytes. The slanted-text regions are made after OCR, in `HybridPdfTextExtractionAdapter`, from those words and the page image. So with saved readings too, a run with the switch on makes the regions.
- Any cache of the whole reading, regions included, must hold this switch in its key (§4b, "settings").
- Only pages read by OCR get the check. A born-digital PDF whose text layer holds rotated text is not looked at. That is the case for scans only, which is what this net is for.

## Measure

The corpus gate with the switch on counts the extra holds (stamps and signatures at a slant included).

No other product's name or behaviour in code.
