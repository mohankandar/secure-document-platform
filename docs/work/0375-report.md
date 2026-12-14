# 0375 report: an ID page's barcodes covered whole (pkg/ID-1, item 2)

**Task.** BACKLOG pkg/ID-1, audit G1 (0374): locate every barcode on an ID page, propose the whole region with its quiet zone, and hold when it can't be placed. Unblocked by B17 (id1w with 4 'ID barcode' key values, `c49491c5`).

**PoC** (`queue/docs/0375-poc/result.md`; `Poc.java` decodes, `Det.java` runs ZXing's PDF417 detector only), id1w, 29 cases, 56 pages:
- Decoding at 3300 px finds 4/4 keyed PDF417s and nothing else.
- At lower sizes, decoding loses the scanned id1w-08 and reads plain text as UPC_E, CODABAR and EAN_13.
- The **PDF417 detector** places 4/4 at every size tried, the code that no longer decodes included. One stray at 1650 px had only 4 points and a box off the page.
- So: 2D formats only, a PDF417 placed by its detector, the page drawn at 3300 px (the size 0379's final check decodes at).
- Found for B: id1w-08's key box looks wrong. The code is at (0.2604, 0.4347, 0.4031, 0.0852), like the other three.

**Replay of the built adapter** (`PdfIdBarcodeAdapter.regions` on every page of the three sets, not only ID pages):
- id1w 56 pages: 4 whole, 0 part. Each region holds its key box.
- ts1w 628 pages and fs1w 332 pages: 0 whole, 0 part.
- Before the noise rule, the detector's 6 tiny part hits (about 0.012 by 0.005 of the page, on statement pages) would have gone to a person wherever such a page had an ID finding. A part hit under 0.05 wide or 0.01 tall is now dropped. A whole symbol is always kept.
- Paint check: the 4 regions painted black, the page drawn at 1650, 3300 and 6600 px, and decoded again: nothing decodes.

**Fix, behind `securedoc.detection.id-barcode-cover.enabled` (default off).**
- Part 1 (`4903ed1b`): `IdBarcodePort` and `PdfIdBarcodeAdapter`, which draws the asked pages at 3300 px. `IdBarcodeRegions` places a PDF417 by its start and stop patterns, and QR, Data Matrix and Aztec by decoding. A quiet zone is added: 0.15 of a PDF417's height, 0.25 of a square code's side, at least 0.005 of the page. A region with an edge missing, or past the page's edge, is `whole=false`. A code's text is never returned, kept or logged.
- Part 2: `IdBarcodeFindings`, called from `SensitiveDataDetectionService.complete` before the per-finding loop:
  - ID pages are pages with a licence, national ID or passport number finding, any status (0379's rule).
  - Each whole region becomes a finding of the page's ID kind with its box, auto-confirmed. It is always removed fully, even where the entity keeps a licence number's last four.
  - A part region goes to a person (`ID_BARCODE_NOT_WHOLE`).
  - A page that can't be looked at goes to a person whole (`ID_BARCODE_NOT_CHECKED`).
  - Barcodes on other pages are never looked for.
- Wiring: `DetectionSettings.ID_BARCODE_COVER`, `AssistantConfig` → `withIdBarcodes(port or null)`, startup `idBarcodeCover`.
- Stored names for now: path PAGE_CHECK and reader PAGE_CHECK, which already exist and already carry box-drawn findings (`FocusedReviewService`'s page boxes). The detector is `id-barcode` with the format as its version, so no schema, comment or frontend change.

**Tests.**
- `Task0375IdBarcodeRegionsTest` (7, made-up codes from ZXing's own writers):
  - a PDF417 placed whole with its quiet zone;
  - one with a band wiped (no longer decodes) still placed whole;
  - a QR placed;
  - text and a Code 128 not taken;
  - a box past the page's edge not whole;
  - a tiny part hit (the size of the ts1w/fs1w strays) is noise, a large part hit and a tiny whole one are kept;
  - the adapter looks only at the asked pages and refuses a missing one.
  - Red: with CODE_128 allowed, the text test fails.
- `Task0375IdBarcodeCoverDetectionTest` (5, the detection service with a fake finder):
  - on: the licence page's barcode is covered and confirmed, removed fully while the printed number keeps its last four. Red without the style line: KEEP_LAST_FOUR.
  - a part region: a person, with its box;
  - the finder fails: the licence page is held whole;
  - no ID finding: never looked at;
  - off: nothing looked at.
- `TaskC3DetectionSettingsTest`: 16 settings, `idBarcodeCover`.

**Commands** (single classes; the overnight 60 runs):
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0375*,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`: 7 + 5 + 2 passed.
- Full build: after the overnight.
- `check-refs.py`: 0 broken.

**Bar (B, pkg/ID-1):** the 4 id1w barcodes covered, and the delivered page no longer decodes them; 0 covers on non-ID pages; 0 new leaks or wrong covers on b1/fs1w.

**Open.**
- The stored names (QUESTION to the design chat, 23:14). If it chooses new names (DetectionPath/Reader BARCODE), a follow-up changes `IdBarcodeFindings.PATH` / `READER`, adds the enum values, a remark changeSet and the data dictionary, and one frontend word.
- Not covered: a 1D barcode on an ID (some older cards). A barcode the detector can't place at all (no start or stop pattern found) is not held. A code on a page with no ID-kind finding is never looked at. That is the same limit as 0379.
- C's 0376 does the removal check on the delivered page.

**Map.** `01-detection/03-orchestration.md` step 8 (0375), `04-ocr-vision.md` step 9 (part 1). REGISTER LV-335. Trial-switches row.

No other product's name or behaviour in code.
