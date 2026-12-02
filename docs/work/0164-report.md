# Report 0164: page routing and vision boxes (D7, D8)

Date: 2026-12-01
Branch: `feature/0164-routing-boxes`, from `origin/next` at `63e9483c` (round 7c)
Outcome: **BUILT AND TESTED; benchmark and merge pending** (see "Benchmark" and "Merge")

## Plan check (also in QUEUE-C.md, 19:40)
Code read at `63e9483c`; map `01-detection/04-ocr-vision.md` checked against it.
- `PageRouter.check`: on a scan only OCR words at confidence ≥ 0.6 explained ink, and any unexplained region of 30 px or more was HANDWRITING unless a word *containing* "sign" or "initial" stood beside it. `MIN_NATIVE_CHARS = 32` was fixed. No route log line.
- `TesseractOcrAdapter`: the page mean left out words scored ≤ 0.
- No deskew or orientation step anywhere (OCR, router, vision image).
- `VisionModelAdapter.item` clamped coordinates to 0..1000.
- `VisionFindings.evidence` kept a box whose words read as a date when the page was routed HANDWRITING (M20).
- The cheque-line finder ran on every read vision page.
- Nothing found that differs from the task. Tesseract on this machine has `osd` installed; CI's `tesseract-ocr` package brings it.

## What was done
1. **Routing measured first.** `RoutingSurvey` (test scope, skipped unless given `-Dsurvey.dir` and `-Dsurvey.out`) routes every page of a folder with the product's router and writes, per page, the route, reasons, OCR mean and each unexplained-ink region's size, the OCR words over it and its writing shape. Before the change, on v6: **HANDWRITING on 53 of 59 non-typed pages** (34 of the 40 scanned typed pages, every ID, passport, check and handwritten page), the audit's number. Most "handwriting" regions lay under typed words OCR had read with confidence below 0.6 (fax, noise, skew); the rest were specks, slanted rules, photo shading, and typed text OCR had skipped.
2. **Routing (D7 / E12)**, `PageRouter`:
   - every OCR word with a letter or digit explains its ink, however unsure OCR was;
   - what is left is HANDWRITING only when it has the shape of writing: letter-sized stroke marks (5-45 px high at 100 dpi, at most 8× as wide as high, 8-70 % inked), two or more or one joined written word, making up half the region's ink. Specks, scan lines, slanted rules, shading, boxes and stamps are not writing. Typed text OCR skipped entirely still counts (marks that couldn't be read: the owner's evidence rule);
   - signatures: whole label words only ("Signature", "Initials", "Sign here", "signed", "DocuSigned"; never "design", "assign", "initially"), "DocuSigned by" also above the signature, and on a digital page any ink inside the PDF's own signature fields (`/FT /Sig`), label or not (`PdfSignatureFields`);
   - the router reads `min-native-characters` (LV-196);
   - one `PAGE_ROUTED page= path= reasons= ocrConfidence= signatures=` line per page (no text).
   - PICTURE (1.5 %) and LOW_OCR_CONFIDENCE (0.85): kept (owner, "keep, and measure").
3. **OCR page mean** counts every word, 0 for a word scored 0 or −1 (LV-195).
4. **Deskew and orientation (D8)**:
   - `PageStraightener` finds the skew from the page's own rows (edge points where ink starts below light paper, projected from −8° to +8° in 0.1° steps; the sharpest rows win; nothing under 0.3°) and turns the image upright on a white canvas that holds all of it;
   - `PageTurn` puts places read on the turned image back on the page (the box's four corners turned back; the upright box that holds them), so a box never shrinks off what it covered;
   - OCR (`TesseractOcrAdapter.recognize`, so every caller: text step, router, Find, redaction and final checks): upright before Tesseract reads it; an upright page is read from its bytes exactly as before. A page read below `minimum-page-confidence` (0.55) is asked for its orientation (Tesseract `--psm 0`, only a quarter turn it is sure of, confidence ≥ 2), read that way too, and the better reading is kept (`OCR_PAGE_ORIENTATION`);
   - vision image (`PdfPageImageAdapter.render`): quarter turn (Tesseract orientation, confirmed by OCR, see "Vision image") and deskew in one turn; `PageImage` carries the `PageTurn`; `VisionPageReader.onPage` puts the model's boxes back on the page (also in the second check). `VISION_PAGE_STRAIGHTENED` is logged.
5. **Vision boxes outside 0..1000 are refused** (D8, M8, audit bug 6): the item is dropped, the page is incomplete (`ITEM_NOT_PLACED`, a person), `VISION_BOX_OUT_OF_SCALE` is logged. Never clamped.
6. **Check line** (M17): a line-shaped row is taken only when OCR of its strip reads a MICR symbol or nine digits that pass the ABA 3-7-1 check; otherwise `CHECK_LINE_NOT_TAKEN` and the model's own items stay.
7. **Date drop on every vision page** (M20, audit bug 7): a box whose words read as a date is no number of another kind on every vision page, HANDWRITING pages too, and in the final check's `holdsNoValue`.
8. Maps: `01-detection/04-ocr-vision.md` (flow steps 3, 4, 7, 8; the OCR confidence, deskew, HANDWRITING, value-check and check-line rules; settings; clean-up; suspects 9-11), `DETECTION-MAP.md`, `CLEANUP.md` (CL-171), `REGISTER.md` (LV-195 and LV-196 FIXED; new LV-256 to LV-261, all FIXED (0164)). `check-refs.py`: 0 broken.

## Routing measured (survey, no vision model; all 120 pages of each set)
| | v6 before | v6 after | v6b after |
|---|---|---|---|
| pages to vision | 54 | **34** | **33** |
| HANDWRITING, 40 scanned typed pages | 34 | **7** | **4** |
| HANDWRITING, 19 image pages (ID, passport, check, handwritten) | 19 | 15 | 14 |
| image pages to vision | 19 of 19 | 18 of 19 | 18 of 19 |
| typed pages to vision | 0 of 61 | 0 of 61 | 0 of 61 |

- Every ID, passport and check copy still goes to vision (PICTURE, or writing-shaped marks OCR could not read: field codes, the check number).
- **One "handwritten" owner profile in each set goes the fast path** (v6 `…704-04`, v6b `…388-02`): after deskew, OCR reads the generator's handwriting (a handwriting *font*, ComicRelief) at 0.91 and 0.89, so no writing-shaped ink is left unexplained. The other 4 of 6 still go to vision. On the fast path its values are read from OCR text; whether they are covered is for the benchmark to show (asked of B).
- The 7 scanned typed pages still HANDWRITING on v6 hold typed text OCR skipped altogether (a fax heading, a form row, a header): marks that couldn't be read.
- Deskew mattered: before it, 3 of v6's skewed pages had writing-shaped leftovers from text OCR missed on the slant (3 → 2 after), and the photo profile's pages lost their shading regions.

## Vision image: 1400 px against 2000 px (v6b)
`VisionBoxSurvey` (test scope, skipped unless given its `-Dsurvey.*` settings): each of the 32 pages of v6b's 28 photo, skew and image documents read by the vision model three ways. Score: an expected value whose place on the page (its OCR words) has its centre inside a box put back on the page. 55 of the 59 expected values were placed by OCR; 4 photo values could not be (OCR did not read them).

| | values boxed | photo pages (13) | skew pages (4) | ID, passport, check, handwritten (38) | items | not read | seconds a page |
|---|---|---|---|---|---|---|---|
| before 0164 (1400 px, no turn) | 45 of 55 | 4 | 3 | 38 | 76 | 1 | 29.8 |
| upright, 1400 px (first run) | 44 of 55 | 4 | 3 | 37 | 78 | 0 | 15.5 |
| upright, 2000 px | 48 of 55 | 8 | 4 | 36 | 73 | 1 | 49.2 |

- **Found by this run and fixed:** in the first run Tesseract's orientation answer turned **all three upright passport copies upside down** (confidence ≥ 2 each time), which cost one boxed value (the 37 of 38). Now a quarter turn on a vision image needs OCR to confirm it. Upside down: OCR must read the turned image at least 0.10 better (on the passports: 0.89 as they are, 0.39 turned, so no turn). On its side: 60 % or more of the words OCR reads stand upright (Tesseract reads sideways rows almost as well, so confidence can't tell). Re-run on the three passports: no turn, 3 of 3 values boxed in all three ways. Test `VisionBoxes0164Test.aPageOnItsSideIsShownUprightAndAnUprightOneIsNotTurned`.
- **Upright at 1400 px** boxes as many values as before, apart from the passport turn now fixed. It is about twice as fast on photos (no cut-short answers read in halves: 55.5 → 9.1 s a page).
- **2000 px** boxes 4 more photo values (4 → 8 of 13) and the last skew value, and 1 fewer on the image copies (a page not read). It is about 3× slower than 1400 px.
- The pages are made-up test pages, one run each; the model's run-to-run variation is about one value.
- **Kept 1400 px** (the task: "keep the smaller if results are equal"). They are not equal: question 3.
- The v6b skewed photo `734688162053-01` named in the task: 1 of 4 values boxed before, 1 upright at 1400 px, 3 at 2000 px. The deskew turned it by −3.2°.

## Tests
New:
- `PageRouting0164Test` (infrastructure): `faxTextureScanLinesBoxesAndTypedWordsReadUnsurelyAreNoHandwriting` (**DET-18**), `writtenWordsOcrCouldNotReadAreHandwriting` (**DET-19**), `aDocuSignPageWithSignaturesAndAnUnlabelledSignatureFieldGoesTheFastPath` (**DET-20**), `signatureLabelsAreWholeWords`, `theRoutersStoredTextNumberIsTheSetting`.
- `PageStraightenerTest` (5): skew found and undone (2.5°, −1.8°, 3.2°); a box goes back to its place on the page; Tesseract's orientation answer read; a skewed scan read upright with its places on the page; a page on its side found (270).
- `VisionBoxes0164Test`: `aPageOnItsSideIsShownUprightAndAnUprightOneIsNotTurned`, `theDateOfBirthsBoxOnASkewedPhotoLandsOnTheDateOnThePage` (**DET-17**: an ID photo turned 3.2°; the "model" boxes the date on the image it is given; the box goes back onto the date's true place on the page), `anUprightPageIsShownAsItIs`, `aCheckLineIsTakenOnlyWithItsMachineReadableEvidence`.
- `OcrPageMean0164Test`.
- `VisionModelAdapterTest.aBoxOutsideTheScaleIsRefusedNeverClampedAndThePageGoesToAPerson`; the 0153 halves tests now name **DET-26**.
- Against the old code (by reading it; the new tests use the new methods, so they do not compile on `63e9483c`): DET-18 fails (typed words at confidence 0.31 did not explain their ink), the DocuSign test fails (no signature-field rule, no label above), the scale test fails (clamped to the edge) and the OCR mean test fails (0.9). The survey's v6 "before" numbers are the old code run on the real pages.

Changed (owner decision M20, said here as the rules ask):
- `ScannedPages0131Test.bankNumbersOverANameOrADateOnALicenceAreDroppedAndUnclearWordsOnAHandwrittenPageKeepThem` → `...DroppedOnEveryVisionPage`: its two "a date OCR is unsure of is kept on a handwritten page" expectations now expect the drop (one for `VisionFindings.of`, one for the final check's `holdsNoValue`).
- `PageRouterTest.unexplainedInkIsFoundAndExplainedInkAndLinesAreNot`: reads the region's box from the new `Ink` record and also checks that the scribble has the shape of writing.

## Commands run and results
- Targeted: `mvn -o -fae -Pdev-build test -Dtest='Vision*,ScannedPages0131Test,SecondCheck*,FinalPattern*,HybridPdf*,TesseractOcr*,ReviewedPageStays*,PageBatchesEqual*,FindingPlacement*,CheckLine*,PageRout*,PageStraight*,OcrPageMean*,LabelFree*,FormFieldValues*,OcrSensitive*'` in `backend/`: **BUILD SUCCESS**, 0 failed (application 59, infrastructure 24 (2 PostgreSQL skipped), API 79 (1 skipped: `SecondCheckSamplesTest`, needs its samples)). The first run had one failure, the 0131 expectation above, before it was changed.
- Survey: `mvn -o -pl securedoc-infrastructure -am test -Dtest=RoutingSurvey -Dsurvey.dir=<set> -Dsurvey.out=<csv>` on v6 (before and after) and v6b (after).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- `mvn -o -pl securedoc-infrastructure -am test -Dtest=VisionBoxes0164Test`: 4 of 4 after the orientation fix (the first run of the new sideways test failed: confidence alone did not confirm a page on its side, 0.930 as it was against 0.932 turned; fixed by the upright-word check).
- Survey: `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=VisionBoxSurvey -Dsurvey.set=<v6b> -Dsurvey.expected=<v6b expected> -Dsurvey.ai=<lexavault-ai.properties> -Dsurvey.out=<csv>` (and `-Dsurvey.only=passport` for the re-run).
- PENDING: the full pre-merge test (backend `clean verify` with a throwaway PostgreSQL, frontend `test:standalone`), under the merge slot.

## Benchmark
PENDING: asked of B in QUEUE-B (21:10): v3, v4, v6, v6b, v7 on this branch: leaks, pages to vision, time per case, to Review.

## Files changed
- `backend/securedoc-infrastructure/.../extraction/PageRouter.java`, new `PdfSignatureFields.java`, `PdfPageImageAdapter.java`
- `backend/securedoc-infrastructure/.../ocr/TesseractOcrAdapter.java`, new `PageStraightener.java`
- `backend/securedoc-application/.../port/out/PageImagePort.java`, new `PageTurn.java`; `vision/VisionPageReader.java`; `secondcheck/SecondCheck.java`; `detection/service/VisionFindings.java`, `SensitiveDataDetectionService.java` (one call)
- `backend/securedoc-ai/.../analysis/VisionModelAdapter.java`
- tests as above; `RoutingSurvey.java`, `VisionBoxSurvey.java` (measurements, skipped in a normal build)
- maps as above; this report

## No other product's name or behaviour in code
No other product's name or behaviour in code.

## Not done, and why
- Nothing of the task's "Do" list is left in code. The image-size measurement and the benchmark are pending (above).

## Questions for the owner
1. The generator's "handwriting" is a font OCR reads well once the page is upright; two of the six handwritten profiles now go the fast path and their values are read from OCR text (benchmark to confirm they are covered). Real handwriting reads far worse and still goes to vision. **Recommended:** keep the rule (evidence: the page was read clearly), and add a real handwritten sample to the next test set.
2. Typed text OCR skipped altogether (a fax heading, a form row) still sends a scanned page to vision as "writing": 7 of v6's 40 scanned typed pages. **Recommended:** keep (marks that couldn't be read are evidence); the route log line shows them.
3. **Vision image size.** 2000 px boxed 48 of 55 values against 44-45 at 1400 px, mostly on phone photos (8 of 13 against 4), at about 3× the time per vision page (49 s against 15.5 s on this machine). **Recommended:** keep 1400 px now. Decide after the benchmark's time per case, or try 2000 px for photo-routed pages only, as a separate task.
