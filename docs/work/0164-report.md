# Report 0164: page routing and vision boxes (D7, D8)

Date: 2026-12-01 / 2026-12-02
Branch: `feature/0164-routing-boxes`, from `origin/next` at `63e9483c` (round 7c); `origin/next` merged in before the merge into `next` (see "Merge")
Outcome: **DONE.** The benchmark found leaks from the first version and from the deskewed vision image; all three causes fixed (the last by the owner's option (a), 2 Dec 08:07). Final: 0 leaks before review on v6, v6b, real-v3, real-v4; the 3 sloping credit scores covered again. Merged into `next` under the slot (see "Merge").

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
1. **Routing measured first.** `RoutingSurvey` (test scope, skipped unless given `-Dsurvey.dir` and `-Dsurvey.out`) routes every page of a folder with the product's router and writes, per page, the route, reasons, OCR mean, each unexplained-ink region's size and shape, and the words OCR read under 0.5. Before the change, on v6: **HANDWRITING on 53 of 59 non-typed pages**, the audit's number.
2. **Routing (D7 / E12)**, `PageRouter`:
   - every OCR word with a letter or digit explains its ink, however unsure OCR was;
   - **a word OCR scored under 0.5 sends the page to vision as LOW_OCR_CONFIDENCE** (`UNREAD_WORD`; words inside a signature's ink apart): it may be a value OCR garbled. Added after the benchmark (below);
   - what is left is HANDWRITING only when it has the shape of writing: two or more letter-sized stroke marks (5-45 px high at 100 dpi, at most 8× as wide as high, 8-70 % inked), or one joined written word, **whatever other ink touches them** (the first version also asked them to be half the region's ink; removed after the benchmark). Specks, scan lines, slanted rules, shading, boxes and stamps are not writing;
   - signatures: whole label words only ("Signature", "Initials", "Sign here", "signed", "DocuSigned"; never "design", "assign", "initially"), "DocuSigned by" also above the signature, and on a digital page any ink inside the PDF's own signature fields (`/FT /Sig`), label or not (`PdfSignatureFields`);
   - the router reads `min-native-characters` (LV-196);
   - one `PAGE_ROUTED page= path= reasons= ocrConfidence= signatures=` line per page (no text);
   - PICTURE (1.5 %) and LOW_OCR_CONFIDENCE (0.85): kept (owner, "keep, and measure").
3. **OCR page mean** counts every word, 0 for a word scored 0 or −1 (LV-195).
4. **Deskew and orientation (D8)**:
   - `PageStraightener` finds the skew from the page's own rows (edge points where ink starts below light paper, projected from −8° to +8° in 0.1° steps; the sharpest rows win; nothing under 0.3°) and turns the image upright on a white canvas that holds all of it;
   - `PageTurn` puts places read on the turned image back on the page (the box's four corners turned back; the upright box that holds them), so a box never shrinks off what it covered;
   - OCR (`TesseractOcrAdapter.recognize`, so every caller: text step, router, Find, redaction and final checks): upright before Tesseract reads it; an upright page is read from its bytes exactly as before. A page read below `minimum-page-confidence` (0.55) is asked for its orientation (Tesseract `--psm 0`, only a quarter turn it is sure of, confidence ≥ 2), read that way too, and the better reading is kept (`OCR_PAGE_ORIENTATION`);
   - vision image (`PdfPageImageAdapter.render`): **a quarter turn only** (Tesseract orientation, confirmed by OCR, see "Vision image"), **never the deskew** (owner 2 Dec 08:07, option (a); see "Benchmark", cause 3); `PageImage` carries the `PageTurn`; `VisionPageReader.onPage` puts the model's boxes back on the page (also in the second check). `VISION_PAGE_TURNED` is logged.
   - **Measured** (`DeskewSurvey`, test scope; every scanned and image page of v6 and v6b, OCR as is and upright): expected values found in the OCR text **105 → 111 of 125 on v6, 98 → 110 of 122 on v6b**. On 4 pages with small turns (0.6°-1.6°) the upright reading lost a value; no measure the product has (more words, more confident characters, higher mean, a larger minimum turn) picks the better reading reliably (best 73 of 76 against 72 for "always upright"), so the deskew stays as it is and the routing catches what OCR misses.
5. **Vision boxes outside 0..1000 are refused** (D8, M8, audit bug 6): the item is dropped, the page is incomplete (`ITEM_NOT_PLACED`, a person), `VISION_BOX_OUT_OF_SCALE` is logged. Never clamped.
6. **Check line** (M17): a line-shaped row is taken only when OCR of its strip reads a MICR symbol or nine digits that pass the ABA 3-7-1 check; otherwise `CHECK_LINE_NOT_TAKEN` and the model's own items stay.
7. **Date drop on every vision page** (M20, audit bug 7): a box whose words read as a date is no number of another kind on every vision page, HANDWRITING pages too. 0163 made the same change in its own-label `decide` (merged first); at the merge 0163's version is kept, and the final check uses it through 0165's `decideModelBox`.
8. **owner-run `--set v6b`** (same layout and traps as v6; expected file then read from `queue\test-sets`; B's 0166 builds on it).
9. Maps: `01-detection/04-ocr-vision.md` (flow steps 3, 4, 7, 8; the OCR confidence, deskew, HANDWRITING, LOW_OCR_CONFIDENCE, value-check and check-line rules; settings; clean-up; suspects 9-11; PageRouter line references brought up to date), `DETECTION-MAP.md`, `CLEANUP.md` (CL-171), `15-leftovers.md`, `REGISTER.md` (LV-195 and LV-196 FIXED; new LV-256 to LV-261, all FIXED (0164)). `check-refs.py`: 0 broken.

## Routing measured (survey, no vision model; all 120 pages of each set)
| | v6 before 0164 | v6 first version | **v6 final** | **v6b final** |
|---|---|---|---|---|
| pages to vision | 54 | 34 | **53** | **54** |
| scanned typed pages to vision (of 40) | 35 | 15 | **34** | **35** |
| HANDWRITING on scanned typed pages | 34 | 7 | **15** | **11** |
| image pages to vision (of 19) | 19 | 18 | **19** | **19** |
| typed pages to vision (of 61) | 0 | 0 | **0** | **0** |

- **The routing gain of the first version is gone on these sets.** It came from pages where OCR had *not* really read the page: a value garbled into another word, or not read at all. The benchmark found those values delivered readable (below). With both fixes, a scanned page goes the fast path only when OCR read every word on it at 0.5 or more and left no letter-sized marks unread; on v6 and v6b that is 6 and 5 of 40 scanned typed pages.
- What D7 still changes: HANDWRITING now means marks that look like writing (15 of 40 scanned typed pages on v6, against 34), the reasons say why a page went (LOW_OCR_CONFIDENCE for words OCR could not read), signatures by whole words and signature fields, and the route is logged per page.
- All six "handwritten" owner profiles go to vision again (the first version sent two the fast path).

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
- **Kept 1400 px** (the task: "keep the smaller if results are equal"). They are not equal: question 2.
- The v6b skewed photo `734688162053-01` named in the task: 1 of 4 values boxed before, 1 upright at 1400 px, 3 at 2000 px. The deskew turned it by −3.2°.
- In the benchmark's delivered files the covers on skewed pages sit on their values (checked by eye on v6 `465903253765-02` and v6b `585382294439-02`).

## Benchmark
Owner-run, models from `lexavault-ai.properties`; jars from whole-reactor `package` builds of the branch (no install into `~/.m2`). Scorecards in lv-c `test-tools/owner-run/results/` (not committed). Baselines: B's 0157 rounds on `ba17ea2e` (= `63e9483c` without 0156, which only changes the field check) for v6, real-v3, real-v4; v7 `20261201-182728`; v6b on `63e9483c` itself (round `20261202-044938`, C, from a separate worktree).

### First pass (`0e8dc59a`, the first version): new leaks found
| set | leaks before review | leaks as proposed | to Review | vision pages | first queued to last done |
|---|---|---|---|---|---|
| v6b before 0164 | 0 | 14 | 23 of 30 | 52 | 331 s |
| v6b first version | **3** | 9 | 20 of 30 | 33 | 313 s |
| v6 before 0164 | 0 | 6 | 25 of 30 | 54 | 405 s |
| v6 first version | **1** | 12 | 23 of 30 | 34 | 330 s |
| real-v3 before / first version | 0 / 0 | 0 / **1** | 1 / 1 of 24 | 15 / 7 | 274 / 265 s |
| real-v4 before / first version | 0 / 0 | 0 / **1** | 1 / 1 of 24 | 15 / 7 | 272 / 257 s |
| v7 before / first version | 0 / 0 | 0 / 0 | 6 / 6 of 14 | 0 / 0 | 30 / 28 s |

- The v6 expected file grew from 222 to 235 values with 0156 (labelled last-four SSNs); counting only values both files hold, v6 as proposed went 6 → 9.
- **Cause 1, a value OCR garbled:** v6 `465903253765-02` (skewed URLA): the borrower's date of birth read as "Loess" at confidence 0.00; v6 `464718662643-03` and v6b `589752746184-02` (W-2 faxes): the SSN read as 468-009-1917 (0.00) and 777-867-0933 (0.22); v6b `589479034578-02`: a DOB read as "24 1976" (0.00); real-v3/v4 signed scans: SSNs at 0.20-0.47. The first version let such a word explain its ink, so the page went the fast path. Fixed: `323e0655` (a word under 0.5 sends the page to vision).
- **Cause 2, a value OCR read no word of:** v6b `585382294439-02` (photo copy, turned 0.6°): the credit score "789" in a table cell, read at 0.96 without the turn and not at all upright; its digits were 19 of 220 px of their region (table rules), so the "half the region's ink" condition said "no writing". Fixed: `7ca78982` (the condition is removed).
- The covers themselves were right: on the delivered URLA every cover sits on its value; the DOB was simply never found.
- v7 is unchanged (14 of 14 field-check cases as expected; no scanned pages).

### Rerun (`7ca78982`, both OCR fixes): a third cause found
| set | leaks before review | leaks as proposed | to Review | vision pages | first queued to last done |
|---|---|---|---|---|---|
| v6 | 0 | 11 | 23 of 30 | 53 | 347 s |
| v6b | 0 | 7 | 23 of 30 | 54 | 334 s |
| real-v3 | 0 | 0 | 0 of 24 | 15 | 282 s |
| real-v4 | 0 | 0 | 0 of 24 | 15 | 252 s |

- The first pass's new leaks are gone. v6's baseline was scored before the corrected v6 file (labelled last fours were then must-not): value by value, all 5 v6 SSN leaks were uncovered in the baseline too.
- **Cause 3, the deskewed vision image:** on 3 sloping credit authorisations (v6 `586267437476-02`, `588811154786-02`, v6b `589297433583-02`) the score's vision box sat one table row high (on the Bureau row), on pages turned either way; before 0164 the score was covered. Measured (`VisionBoxSurvey` with item boxes, the 7 sloping credit authorisations of v6 and v6b, each read three ways): the mapping back is right (on `462173231118-03`, turned −3.1°, the box lands on the value's OCR place); the model itself put the box 0.02-0.03 of the page higher on the straightened image (a row; the box is 0.012 high). Scores boxed: unturned 1400 px 5, straightened 1400 px 3, straightened 2000 px 10.
- Owner 2 Dec 08:07, **option (a)**: OCR keeps the deskew (its measured gain), the vision model gets the page unturned (quarter turns kept), at 1400 px (`34b9a63d`). Not chosen: (b) straightened at 2000 px (about 3× the vision time a page), (c) row-high boxes widened (more extra redaction).

### Final (`34b9a63d`, option (a))
| set | leaks before review | leaks as proposed | to Review | vision pages | first queued to last done |
|---|---|---|---|---|---|
| v6 | **0** | 10 (6 before 0164 on the old file; 11 on `7ca78982`) | 22 of 30 (25) | 53 (54) | 511 s (405) |
| v6b | **0** | 4 (14 before 0164) | 23 of 30 (23) | 54 (52) | 331 s (331) |

- **The 3 credit scores are covered again**, and their dates of birth (missed before 0164) stay covered: v6 `586267437476-02` and `588811154786-02` covered DOB and score; v6b `589297433583-02` covered DOB, score and SSN last four. No credit-score leak on either set.
- Left as proposed: SSN last fours on sloping credit authorisations and paystubs (the shape of A's 0168, which reads them on `next`; the same values were uncovered before 0164) and two credit authorisations whose text model answered nothing (`semanticRaw=0`, in windows where the AI server also failed B's requests; each page went to a person as UNREAD_PAGE, hence 0 before review).
- v6's time: the AI server was slower in this window (vision 16.8 s a page against 9.4 s on the `7ca78982` run of the same pages); v6b, run right after, took 331 s as before 0164.
- real-v3 and real-v4 were not run again: option (a) changes only the vision image of a skewed page, and on the `7ca78982` run neither set had a leak.

## Merge
Prepared in a separate worktree (lv-c-base, branch `merge-0164`), so the benchmark's jars and branch stayed as built.
- `origin/next` `a3d0e8da` (0162, 0163, 0165): `VisionFindings` and `ScannedPages0131Test` take next's version (0163 made the same M20 change; 0165's `decideModelBox` replaces `holdsNoValue`); `SensitiveDataDetectionService` takes next's call; the maps keep both sides' text, REGISTER sections in id order, citations re-pointed.
- `origin/next` `e96c5569` (0166, 0167, 0170): `owner-run.mjs` and its README take next's version (0166 already holds `--set v6b`, with the corrected v6b file in `sets\`).
- `origin/next` `01f42f9d` (A's 0168): `TesseractOcrAdapter` merged without a conflict and **keeps both**: 0168's row rebuild (`buildVisualLines` by Tesseract's own lines, `rowGap`, `Piece`) and 0164's deskew, `onPage`, orientation and page mean. In `04-ocr-vision.md` the row-rebuild entry is 0168's text, the page-mean and deskew entries 0164's; every `TesseractOcrAdapter` citation re-pointed to the merged file (and two older bare ones, `:55-62` and `:147-152`, corrected). `CLEANUP.md`: 0168's text.
- On the merge: see "Commands run and results" (pre-merge test). check-refs 0 broken.

## Tests
New:
- `PageRouting0164Test` (infrastructure): `faxTextureScanLinesBoxesAndTypedWordsReadUnsurelyAreNoHandwriting` (**DET-18**), `writtenWordsOcrCouldNotReadAreHandwriting` (**DET-19**), `aDocuSignPageWithSignaturesAndAnUnlabelledSignatureFieldGoesTheFastPath` (**DET-20**), `signatureLabelsAreWholeWords`, `theRoutersStoredTextNumberIsTheSetting`, `aWordOcrCouldNotReadSendsTheScanToVision` (benchmark cause 1), `digitsOcrReadNoWordOfSendTheScanToVisionWhateverInkTouchesThem` (cause 2; fails with the old condition, run both ways).
- `PageStraightenerTest` (5): skew found and undone (2.5°, −1.8°, 3.2°); a box goes back to its place on the page; Tesseract's orientation answer read; a skewed scan read upright with its places on the page; a page on its side found (270).
- `VisionBoxes0164Test`: `aPageOnItsSideIsShownUprightAndAnUprightOneIsNotTurned`, `aSkewedPhotoIsShownAsItIsAndTheDateOfBirthsBoxLandsOnTheDate` (**DET-17**: an ID photo turned 3.2°; since option (a) the model is shown it unturned; the "model" boxes the date on the image it is given and the box holds the date's true place on the page), `anUprightPageIsShownAsItIs`, `aCheckLineIsTakenOnlyWithItsMachineReadableEvidence`.
- `OcrPageMean0164Test`.
- `VisionModelAdapterTest.aBoxOutsideTheScaleIsRefusedNeverClampedAndThePageGoesToAPerson`; the 0153 halves tests now name **DET-26**.
- Against the old code (by reading it; the new tests use the new methods, so they do not compile on `63e9483c`): DET-18 fails (specks, lines and unsure words left unexplained were handwriting), the DocuSign test fails (no signature-field rule, no label above), the scale test fails (clamped to the edge) and the OCR mean test fails (0.9).

Changed (said here as the rules ask):
- `ScannedPages0131Test` (owner decision M20): the "a date OCR is unsure of is kept on a handwritten page" expectations now expect the drop. At the merge next's version of this test is kept (0163 changed the same expectations).
- `PageRouterTest.unexplainedInkIsFoundAndExplainedInkAndLinesAreNot`: reads the region's box from the new `Ink` record and also checks that the scribble has the shape of writing.
- `PageRouting0164Test` DET-18: its typed rows are read at 0.55 (were 0.31): under the old 0.6, over the new 0.5, so the test still shows unsure typed words explaining their ink without being "unread".
- `VisionBoxes0164Test` DET-17 (option (a)): it asserted that the skewed photo is shown upright; it now asserts the opposite (shown as it is) and that the date's box still holds the date.

## Commands run and results
- Targeted: `mvn -o -fae -Pdev-build test -Dtest='Vision*,ScannedPages0131Test,SecondCheck*,FinalPattern*,HybridPdf*,TesseractOcr*,ReviewedPageStays*,PageBatchesEqual*,FindingPlacement*,CheckLine*,PageRout*,PageStraight*,OcrPageMean*,LabelFree*,FormFieldValues*,OcrSensitive*'` in `backend/`: **BUILD SUCCESS**, 0 failed (application 59, infrastructure 24 (2 PostgreSQL skipped), API 79 (1 skipped: `SecondCheckSamplesTest`, needs its samples)). The first run had one failure, the 0131 expectation above, before it was changed.
- After each benchmark fix: `mvn -o -Pdev-build test -pl securedoc-infrastructure -am`: domain 176, application 533, infrastructure 301 (107 PostgreSQL skipped), 0 failed.
- On the merge: the same command: domain 176, application 579, infrastructure 312 (107 skipped), 0 failed; `mvn -o -q -Pdev-build test-compile` (whole reactor) passed.
- Surveys: `RoutingSurvey` (`-Dsurvey.dir`, `-Dsurvey.out`) on v6 and v6b, before, first version, and final; `DeskewSurvey` (`-Dsurvey.set`, `-Dsurvey.expected`, `-Dsurvey.out`) on v6 and v6b; `VisionBoxSurvey` (`-Dsurvey.set`, `-Dsurvey.expected`, `-Dsurvey.ai`, `-Dsurvey.out`, `-Dsurvey.only=passport` for the re-run).
- `mvn -o -pl securedoc-infrastructure -am test -Dtest=VisionBoxes0164Test`: 4 of 4 after the orientation fix (the first run of the new sideways test failed: confidence alone did not confirm a page on its side, 0.930 as it was against 0.932 turned; fixed by the upright-word check).
- Benchmark: `node test-tools\owner-run\owner-run.mjs --set <v6b|v6|real-v3|real-v4|v7>` on lv-c's jar; the v6b baseline the same from a worktree at `63e9483c`.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Option (a) (`34b9a63d`): `mvn -o -Pdev-build clean package` in `backend/` (whole reactor): BUILD SUCCESS, domain 176, application 533, scan bridge 149, infrastructure 302 (107 skipped), API 1165 (160 skipped), 0 failed; owner-run `--set v6` and `--set v6b` on its jar.
- `VisionBoxSurvey` with `-Dsurvey.items` and `-Dsurvey.only=credit-auth` on v6 and v6b (cause 3).
- **Pre-merge test** (merge slot, on `ceb51a78` = `34b9a63d` + origin/next `01f42f9d`): backend `mvn -o -Pdev-build clean verify` (whole reactor) with the PostgreSQL tests against a throwaway container (`lv-c-0164m-pg`, removed after): **BUILD SUCCESS**, domain 176, application 590, scan bridge 149, infrastructure 322 (2 skipped), API 1190 (8 skipped), 0 failed. Frontend `LV_E2E_PORT_BASE=15375 npm run test:standalone`: auth 10, vocabulary 294, ui-framework 8, oidc-signin 237, tablet 110 (WebKit), a11y 456, **0 failed**. `check-refs.py`: 0 broken.

## Files changed
- `backend/securedoc-infrastructure/.../extraction/PageRouter.java`, new `PdfSignatureFields.java`, `PdfPageImageAdapter.java`
- `backend/securedoc-infrastructure/.../ocr/TesseractOcrAdapter.java`, new `PageStraightener.java`
- `backend/securedoc-application/.../port/out/PageImagePort.java`, new `PageTurn.java`; `vision/VisionPageReader.java`; `secondcheck/SecondCheck.java`
- `backend/securedoc-ai/.../analysis/VisionModelAdapter.java`
- tests as above; `RoutingSurvey.java`, `DeskewSurvey.java`, `VisionBoxSurvey.java` (measurements, skipped in a normal build)
- `test-tools/owner-run/owner-run.mjs`, `README.md` (`--set v6b`; at the merge `next`'s version is kept: 0166 moved the v6b file into `sets\`)
- maps as above; this report

## No other product's name or behaviour in code
No other product's name or behaviour in code.

## Not done, and why
- Nothing of the task's "Do" list is left in code. The task expected "far fewer than 54" pages to vision on v6: the first version did that (34) and leaked; the final version sends 53 (question 1).

## Questions for the owner
1. **Routing gain against leaks.** Sending fewer scanned pages to vision (D7) leaked values on v6, v6b, real-v3 and real-v4: on most scanned pages OCR garbles or skips something, and on the fast path nothing else looks. With the two fixes, v6 sends 53 pages to vision (54 before 0164). **Recommended:** keep the fail-closed rules (0 leaks first); fewer vision pages then needs better OCR (a second OCR pass, or the deskew chosen per page), as a separate task with these sets as its measure.
2. **Vision image size: answered.** Owner 2 Dec 08:07: 1400 px, unturned (option (a)). 2000 px stays an option for photo pages only, as a separate task.

## Follow-up: PR #78 CI, `PageRouting0164Test` 3 of 7 red on the Linux runner (3 Dec)
Branch `fix/0164-ci-tesseract`, from `next` `7ae30bac`, brought up to `93548142`. B's note: QUEUE-C, 2 Dec 23:19 and 23:25.

**Cause, confirmed.** I ran the test in a throwaway Ubuntu 24.04 container (`maven:3.9-eclipse-temurin-21`) with the runner's apt Tesseract (5.3.4, `tesseract-ocr-eng` 4.1.0). The same 3 tests failed with the same reasons as on the runner.
- **Not Tesseract.** These tests hand the router the OCR result (`routeScan(image, read)`, so `recognized != null`), so Tesseract never runs in them.
- **The font.** The test draws its typed rows in Java's logical `Font.SERIF`:
  - On Windows that is Times New Roman, and the row is 467 px wide.
  - On Ubuntu it is DejaVu Serif, and the row is 591 px wide (from x 100 to 691).
- **What follows.** The test's made-up OCR boxes were a fixed 560 px, ending at x 655. On Linux the last 36 px of every typed row lay outside every word box. To the router that was ink no word explains, with the shape of writing, so it read as handwriting.

**Which fix, and why.** Pinning CI to the installer's Tesseract would not help. The installer ships no Tesseract: INSTALL.md asks for "Tesseract OCR 5 with its English language data", and on Ubuntu that is apt's 5.3.4, as on the runner. Customers run whatever Tesseract 5 they install, and this test never runs Tesseract anyway. The product is unchanged:
- In the product, word boxes come from Tesseract reading the actual image, so they follow the actual glyphs.
- The handwriting decision never reads a font.

The fault was the test's fixture: its OCR boxes did not sit where its own text was drawn.

**Change (test fixture only).** `rows()` now places each OCR word box by measuring the drawn row in the same font (`FontMetrics`), with a 5 px margin, as Tesseract places a word. The page images and every expected route and reason are unchanged. Nothing is loosened: a page with handwriting or with unread digits still goes to vision on both systems (the positive cases pass on both).

**A second failure, found by running the whole backend as CI does (product fix, LV-268).** CI had skipped the API module after this failure. In the container it ran, and one more test failed on Tesseract 5.3.4: `Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson`. Unlike the routing tests, this one does run Tesseract.
- **What 5.3.4 did.** It read the same text as 5.4.0 on the label line, but boxed the word "Passport" from 0.119 to 0.336 of the page width, over "No." and into the number.
- **Why the number was lost.** The own-label rule walks a row word by word and took a word only when its centre lay left of its neighbour's left edge. So it stopped at "No.", never saw "Passport No.", and the labelled passport number was not found. Only its MRZ copy (sent to a person) stayed.
- **Why this is the product's fault.** A customer on Ubuntu's apt Tesseract would miss a labelled value on such a page.
- **Fix.** `OwnLabelRule.rowLeftOf` and `rowRightOf` order a row's words by their left edges, so a stretched box hides no word. Same row and the value's own words left out, as before.
- **Test.** `Task0169CopiesTest.aLabelWithAStretchedBoxStillLabelsItsValue` gives the rules the exact words and places Tesseract 5.3.4 produced (taken from the container run). It runs the same on any machine, fails on the old rule (the labelled number missing) and passes with the fix.
- **Paperwork.** REGISTER LV-268 and map `01-detection/01-rules.md`.

**Which fix, overall.** The decision is made the same on both versions. CI is **not** pinned, because the installer ships no Tesseract and customers run whichever Tesseract 5 they install (on Ubuntu, apt's 5.3.4). The CI runner's apt Tesseract is a version customers really run, so it stays as it is.

**Also in this commit.** REGISTER had a stray copy of three count rows (medium, low, total) at the end of its summary table, left by an earlier merge. I removed the copy; the counts table at the top is the one that counts. Map `01-rules.md`'s short `:N-M` citations into `OwnLabelRule.java` in the "Own label by position" item were already out of date before this change (later tasks moved the code). My addition cites full paths. The old ones are left for whoever next changes that item, and check-refs does not check them.

**Proof.** See "CI follow-up: commands run" below.

### CI follow-up: commands run
- **Linux, as CI runs it.** Throwaway container `maven:3.9-eclipse-temurin-21` (Ubuntu 24.04) with apt `tesseract-ocr` (5.3.4, eng data 4.1.0) and `fonts-dejavu-core`. A copy of the branch's tree, run as `mvn -o -B verify` (the production build) against my own throwaway PostgreSQL 16 on a private network.
  - Before the fix: `PageRouting0164Test` 3 of 7 failed, as on the runner.
  - With the routing-test fix only: infrastructure passed, and API failed 1 (`Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson`, LV-268).
  - With both fixes: **BUILD SUCCESS**, 0 failed. Domain 176, application 609, scan bridge 149, infrastructure 336 (2 skipped), API 1208 (3 skipped).
- **Windows (Tesseract 5.4.0).** `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0164ci-pg`): **BUILD SUCCESS**, 0 failed. Domain 176, application 609, scan bridge 149, infrastructure 336 (2 skipped), API 1208 (8 skipped).
- Both runs were on `next` `93548142` + this change. `next` had not moved, so this is also the pre-merge test (§14). No frontend file changed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- **Throwaways removed:** `lv-c-ci-pg`, `lv-c-ci-net`, `lv-c-0164ci-pg`, the scratch tree copy. Nothing protected was touched, and no `lexavault-0106-pg` or AI server was used.
- No dependency changed. No other product's name or behaviour in code.
