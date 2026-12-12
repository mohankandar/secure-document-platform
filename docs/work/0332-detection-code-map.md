# 0332: detection code map (read-only survey)

Read on `merge/round14` `9a2d331b`, 2026-12-11. No code changed.

Checkout read: `C:\dev\lexavault\lv-b-merge-r14`. Line counts are `wc -l` on that checkout. Paths are relative to `backend/` unless they start with `reading-service/` (the Python reading service at the repository root).

Short prefixes used below:

| Prefix | Path |
|---|---|
| `A/` | `securedoc-application/src/main/java/com/securedoc/platform/application/` |
| `I/` | `securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/` |
| `AI/` | `securedoc-ai/src/main/java/com/securedoc/platform/ai/analysis/` |
| `D/` | `securedoc-domain/src/main/java/com/securedoc/platform/domain/` |
| `CFG` | `securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java` (2256 lines) |
| `SDDS` | `A/detection/service/SensitiveDataDetectionService.java` |
| `VF` | `A/detection/service/VisionFindings.java` |
| `LRB` | `I/detection/LocalRuleBasedDetectionAdapter.java` |
| `OPT` | `I/detection/OptInPatternDetector.java` |
| `DRS` | `A/redaction/service/DocumentRedactionService.java` |
| `FPC` | `A/secondcheck/FinalPatternCheck.java` |

Test counts: "classes / tests" = test files / `@Test` plus `@ParameterizedTest` annotations (counted with grep; parameterized cases not expanded). Many detection tests live in `securedoc-api/src/test` (integration through the real wiring), and the `securedoc-ai` module has no `src/test` of its own: its tests are in `securedoc-api/src/test/java/com/securedoc/platform/ai/analysis` (9 files, 61 tests).

## 1. Summary table

| Role | Today's packages (main) | Size (lines) | Tests | Smallest move |
|---|---|---|---|---|
| Page preparer | `I/ocr` (PageStraightener, quarter turn inside TesseractOcrAdapter), `I/extraction` (TurnedText, PdfPageImageAdapter), `A/detection/ownlabel/TurnedLine`, `A/port/out/PageTurn`; Python `reading-service/image_cleanup.py` (off) | ~800 pure preparer, plus parts of TesseractOcrAdapter (826) and PdfPageImageAdapter (217) | PageStraightenerTest 5, TurnedTextTest 8, Task0324TurnedLabelTest 5, PageRouting0164Test 7, VisionBoxes0164Test 4; Python test_image_cleanup 14 | Infrastructure only: move `PageStraightener` (from `ocr`) and `TurnedText` (from `extraction`) to a new `I/preparer`; 2 classes, 4 main files name them |
| Assistant: docTR reader | Python `reading-service/reading_service.py`; `I/ocr/ReadingService*`; `A/reading` | 571 py + 528 Java + 155 | Task0218, Task0263, Task0270, ReadingServiceComparison, ReadingEngineValueComparison; Python 29 | Leave `A/reading` (2 classes); optional `I/ocr/readingservice` sub-package for the 3 ReadingService classes |
| Assistant: Tesseract reader | `I/ocr/TesseractOcrAdapter`, `I/extraction/*` (Hybrid, PdfBox, ScanTextLayer, HiddenNativeText, PdfFormFieldText), `A/extraction/service/TextExtractionService` | ~3,000 | infra ocr 9/38, infra extraction 10/48, api infrastructure/ocr + extraction ~10 files | No move; it is already `I/ocr` + `I/extraction` |
| Assistant: labeller | **Not in this checkout.** Only a setting name in a log line and an empty evidence slot | 0 | 0 | Nothing to move (see section 3.3) |
| Assistant: checkers | Spread: `OwnLabelRule` (luhn, aba, issuable, date), `ValueShapes`, `MrzZone`, `DateRole`, `ProofChecks`, `BankContext`, `MicrLine`, `LRB.validate`, `OPT` static checks, `SensitiveCandidatePlausibilityPolicy` | ~1,500 in own classes, plus ~250 inside OwnLabelRule/LRB/OPT | MrzZoneTest, Task0317ProofChecksTest, Task0291MrzCheckTest, Task0313DateRoleRulesTest, SCPP test, many TaskNNNN tests | Move `ValueShapes`, `BankContext`, `MicrLine` to `A/detection/ownlabel` beside `MrzZone`/`DateRole`, or all of them to `detection/roles/checkers`; 5 to 7 classes (see 4.4) |
| Assistant: label/sentence reader | `A/detection/ownlabel` (20 classes), `I/detection` (OwnLabelRuleReader, LRB, OPT), `OcrLabelBinding`, `OcrSensitiveFieldSafetyPolicy` | ownlabel 3,672; infra detection 3,111 (of which ~1,230 dead); OcrLabelBinding 901; OCRG 744 | app ownlabel 19/153, infra detection 23/153, plus service tests | Rename `ownlabel` to the role folder as one package (20 classes, 35 main + 38 test files name it); no split |
| Assistant: text AI | `AI/` (13 classes), `SCPP`, `DocumentContext`, `KnownNames`, `EmptyAnswerCheck`, `ValuePlaces` | AI/ 3,339; app side ~980 | api ai/analysis 9/61, api policy 26/157 (most are AI + rules) | Move the 5 app-side AI helpers to `detection/roles/textai`; 4 of them are package-private (need `public`) |
| Assistant: Docling layout | `reading-service/page_regions.py`, `I/regions/ReadingServicePageRegions`, `A/port/out/PageRegionsPort` (off) | 136 py + 145 + 56 | ReadingServicePageRegionsTest (api), test_page_regions 7 | None needed; 1 adapter, already its own package |
| Suspect-list writer | No single class. `SDDS.findOnPages` + merge statics, `VF.merge`, `PageBatchFindings.merge`, `FindingPlacements`, `FindingLocationMapper`, `SDDS.createFindings` | SDDS 2,223 (about 900 of it is the list), PageBatchFindings 285, FindingPlacements 132, FindingLocationMapper 363 | service 51/352 (shared), PageBatchesEqualWholeDocumentTest, Task0179ReadersAgreeTest | None now; name SDDS as the writer. First real move would be extracting the merge statics (that is a split, not a move) |
| Clerk (vision AI) | `AI/VisionModelAdapter`, `A/vision/VisionPageReader`, `I/extraction/PageRouter` + `PdfPageImageAdapter`, `SecondCheck.readItems` | 784 + 120 + 604 + 217 | VisionModelAdapterTest 36, PageRouterTest 5, PageRouting0164Test 7, VisionFindingsTest + 34 service files name VF | Move `A/vision` (1 class) into `detection/roles/clerk`; 3 main + 4 test files |
| Manager | `A/secondcheck` (4 classes), `DRS`, `I/redaction` (burn, verification, whole-file check, cleaner) | secondcheck 2,045; DRS 1,033; infra redaction ~1,350 | app secondcheck 32/188, api application/redaction 8/59, api infrastructure/redaction 11/57, api secondcheck 2/14 | Rename `A/secondcheck` to the manager folder; 4 classes, 7 main + 42 test files name it |
| Contract memory | `A/detection/samevalue/SameValueCopies` (0298), `CaseBusinessNumbers`, `CaseRepeats`, `BusinessLabelHolds` (0313/0318), `CaseOwnValues`, `CaseValuePlaces` | 150 + 120 + 111 + 109 + 25 + 35 = 550 | SameValueCopiesTest 9, SameValueCopiesDetectionTest 2, Task0313*, Task0318CaseRepeatsTest | Move the 4 case-memory classes into `detection/samevalue` (rename it `casememory`); `BusinessLabelHolds` needs `public` |
| Layout memory | None. Nearest: label-spelling counts in the log (`LabelsNotRecognised`, `LabelSpelling`, task 0168) | 95 | Task0168LabelSpellingsTest | Nothing to move. 0305 is a design file on an unmerged branch |

## 2. Page preparer

### 2.1 Classes

| Class | Lines | What it does | Module |
|---|---|---|---|
| `I/ocr/PageStraightener.java` | 148 | Deskew -8..+8 degrees by projection of ink edges (task 0164); `straighten()` at :141 | infrastructure |
| `I/ocr/TesseractOcrAdapter.java` | 826 | OCR, and also `quarterTurn()` (:187, :218, Tesseract OSD) and calls `PageStraightener` before reading (:108-:151) | infrastructure |
| `I/extraction/PdfPageImageAdapter.java` | 217 | Renders a page for the vision model; turns it by a quarter turn only (header, task 0164); also holds `abaValid` (:129) | infrastructure |
| `I/extraction/TurnedText.java` | 211 | Reads turned native PDF glyphs as words (task 0300); switch `securedoc.reading.turned-text.enabled` default **on** (`I/extraction/PdfBoxTextExtractionAdapter.java:45`) | infrastructure |
| `A/detection/ownlabel/TurnedLine.java` | 114 | Sets a turned text line upright for the label search (task 0324); package-private, used by `OwnLabelRule` | application |
| `A/port/out/PageTurn.java` | 81 | Maps boxes read on a turned image back to the page | application port |
| `reading-service/image_cleanup.py` | 249 | perspective, deskew, contrast, watermark, despeckle (task 0266). Asked only with `cleanup=on`: `securedoc.reading.python.clean-up`, default **false** (`I/ocr/ReadingServiceProperties.java:20`) | Python |

Image routing (which pages go to the clerk) is `I/extraction/PageRouter.java` (604). It is listed under the clerk (section 6), but it also computes ink regions used by the field guard (`I/extraction/FieldInk.java`, 58).

### 2.2 Tests
`PageStraightenerTest` (5), `OcrPageMean0164Test` (1), `PageRouting0164Test` (7), `VisionBoxes0164Test` (4), `TurnedTextTest` (8), `Task0324TurnedLabelTest` (5), `Task0266ReadingCleanUpSwitchTest` (3), all in `securedoc-infrastructure/src/test`; `TurnedTextVerificationTest` (api); Python `test_image_cleanup.py` (14). `DeskewSurvey.java` (93) is a measurement tool, not a test (not matched by `*Test`).

### 2.3 Duplication, dead, switched off
- **Two deskews.** Java `PageStraightener` (always on for OCR and vision images) and Python `image_cleanup.py` deskew (off). Same range (0.3 to 8 degrees, `PageStraightener.java:19-22`, `image_cleanup.py:27-29`), two implementations.
- **Two "turned text" paths, different inputs.** `TurnedText` reads turned glyphs of a native PDF; `TurnedLine` sets OCR/reader word boxes of a turned line upright. Not a true duplicate, but the names are close.
- **0328 turned-line copies** (`securedoc.redaction.turned-line-copies.enabled`, default false) is **not on this branch**: commit `e54f6559` is only on `feature/0328-turned-line-reading` (adds `TesseractTurnedLines`, 170 lines, `TurnedLinesPort`).
- Python clean-up is switched off by default (above).

### 2.4 Quality notes
- `TesseractOcrAdapter` mixes three jobs: orientation (quarter turn), the Tesseract run and TSV parsing (:323-:686), and the client for the reading service (`client()` :70, `readByService` :295). The preparer part is about 100 lines inside it.
- `PdfPageImageAdapter` holds an ABA routing check (`abaValid`, :129), a checker in a renderer.

### 2.5 Smallest move
Infrastructure only: create `I/preparer` and move `PageStraightener` and `TurnedText` there. 2 classes; main files that name them: `TesseractOcrAdapter`, `PdfPageImageAdapter`, `PdfBoxTextExtractionAdapter`, `PdfBoxRedactionVerificationAdapter`; 4 test files. Leave `TurnedLine` in `ownlabel` (package-private, used by `OwnLabelRule`). Leave the quarter turn inside `TesseractOcrAdapter` (moving it is a split).

## 3. Assistants

### 3.1 docTR reader (Python reading service)

| File | Lines | Notes |
|---|---|---|
| `reading-service/reading_service.py` | 571 | HTTP service; `--engine tesseract-passthrough|doctr`, default **tesseract-passthrough** (:512-514); docTR words plus a Tesseract sparse reading (`DoctrWithTesseractSparse`, :216) |
| `I/ocr/ReadingServiceClient.java` | 311 | HTTP client; sends `cleanup=on` when set (:209) |
| `I/ocr/ReadingServiceProperties.java` | 45 | `securedoc.reading.python.*` |
| `I/ocr/ReadingServiceRestart.java` | 172 | Restarts a local service that is down (task 0270) |
| `A/reading/ReadingEngine.java` | 22 | `STANDARD` or `PYTHON` |
| `A/reading/ReadingScope.java` | 133 | ThreadLocal of the engine per step; burn check and final check always read STANDARD |

Settings: `securedoc.reading.engine` default **PYTHON** in `securedoc-api/src/main/resources/application.yml:255`, but **STANDARD** as the code default (`CFG:1278`). Which `--engine` the owner's runs pass is set on the service command line (`Start-LexaVault-Local.ps1:169` passes extra arguments); not determined here.

Tests: `Task0218ReadingServiceTest`, `Task0270PythonReaderOnlyTest`, `ReadingServiceComparisonTest`, `ReadingEngineValueComparisonTest` (api `infrastructure/ocr`), `Task0263ReadingServiceDownTest` (7), `Task0270ReadingServiceRestartTest` (4) (infra), `A/reading` test 1/4; Python `test_reading_service.py` 16, `test_doctr_engine.py` 13.

Notes:
- The Java side does not know which engine the service runs; "docTR" is a service start option only.
- `ReadingEngine` is also used by case-field checks (`A/casefields/check/CaseFieldReadersAgree.java:78-80`, `CaseFieldCheckService.java:491-493`), not only detection.
- `securedoc.reading.standard-fallback` was removed; setting it true refuses the start (`CFG:2224-2225`). Good: no dead switch.

Smallest move: none needed. Optional: `I/ocr/readingservice` for the three `ReadingService*` classes (7 main files name `I/ocr` classes; 27 test files).

### 3.2 Tesseract reader

| File | Lines |
|---|---|
| `I/ocr/TesseractOcrAdapter.java` | 826 |
| `I/ocr/TesseractOcrProperties.java` | 108 |
| `I/extraction/HybridPdfTextExtractionAdapter.java` | 385 (native text or OCR per page; uses `PageRouter`) |
| `I/extraction/PdfBoxTextExtractionAdapter.java` | 303 (native text with glyph positions; uses `TurnedText`) |
| `I/extraction/ScanTextLayer.java` | 121 (a scan's own invisible text layer, task 0209) |
| `I/extraction/HiddenNativeText.java` | 195 (task 0099) |
| `I/extraction/PdfFormFieldText.java` | 236, `PdfSignatureFields.java` 56, `FieldInk.java` 58, `SolidDarkRectangleDetector.java` 155, `CheckLineFinder.java` 211 |
| `A/extraction/service/TextExtractionService.java` | 515 (TEXT job) |
| `A/port/out/TextExtractionPort.java` 279, `OcrPort.java` 98 | ports |

Tests: infra `ocr` 9/38 and `extraction` 10/48; api `infrastructure/extraction` (HybridPdf* 3 files, SolidDarkRectangleDetectorTest), `TesseractOcrAdapterCleanupTest`, `TesseractOcrAdapterSpatialReadingOrderTest`, `SparseRead0177Test` (7).

Notes: three page-reading models exist side by side: `TextExtractionPort.PageText` + spans, `OcrLabelBinding.Word` (`A/detection/service/OcrLabelBinding.java`), and `ownlabel.PageWord`/`PageWords` (49 + 161). Each detection layer converts again.

Smallest move: none; the reader is already `I/ocr` + `I/extraction`.

### 3.3 Labeller (trained label classifier)

- **Not in this checkout.** No class named Labeller in any `src/main`. The shadow labeller (task 0259, `detection/labeller/LabellerShadow.java`) is on `feature/0259-labeller-shadow` and `test/0259-shadow-on-next`; commit `546be3e6` is not an ancestor of `9a2d331b`. Training branches `feature/0226-labeller-*`, `feature/0256*-labeller-train*` exist.
- What is left on this branch:
  - `securedoc.labeller.engine` is only printed on the start line (`securedoc-api/.../observability/OperationsLogLines.java:228`, default `OFF`). Nothing else reads it.
  - `KindsListCheck.FINDERS` includes `"labeller"` (`A/detection/kinds/KindsListCheck.java:15`) and `kinds.properties` names `labeller` as a finder for 7 kinds (`securedoc-domain/src/main/resources/detection/kinds/kinds.properties:29-160`). The start check ("a kind is never quietly not looked for") therefore accepts a finder the code does not hold. **SUSPECT** for the owner: today it does nothing because the list switch is off and `pattern|ai` also apply.
  - `CandidateEvidence` has a `labeller` slot (`D/finding/CandidateEvidence.java:19`, :130), always empty (`EvidenceOf.java:17`).
  - `test-tools/licence-list/licence_list.py` lists the labeller's base model when its record is present (task 0231/0256).

### 3.4 Checkers (SSN shape, Luhn, routing, MRZ check digits, date role)

| Check | Implementations (file:line) |
|---|---|
| Luhn | `A/detection/ownlabel/OwnLabelRule.java:903`; `A/detection/service/ValueShapes.java:223`; `OPT:802` (`isLuhnValid`); `LRB:1188` (`isLuhnValid`, used by `LRB.validate` :332 and by dead code). **4 copies.** |
| ABA routing | `OwnLabelRule.java:919` (`aba`), `:926` (`routingPrefix`); `ValueShapes.java:239`; `OPT:685` (`isAbaValid`), `OPT:208` (`routingPrefix`); `I/extraction/PdfPageImageAdapter.java:129` (`abaValid`). **4 ABA copies, 2 prefix copies.** |
| SSN rules | `OwnLabelRule.java:857` (`issuable`), `:876` (`neverValid`), `:867` (`itinValue`); `ValueShapes.java:109` (`validSsn`); `LRB:261` (`neverIssuedSsn`). **3 copies.** |
| MRZ check digit | `A/detection/ownlabel/MrzZone.java:145` (`checkDigit`, 7-3-1); `I/detection/OwnLabelRuleReader.java:809` (`checkDigit`). **2 copies.** VF also has MRZ line helpers (`VF:1065`, `:1143`, `:1170`, `:1202`). |
| Date role | `A/detection/ownlabel/DateRole.java` (28) + `LanguagePack.DATE_ROLE`; switch `securedoc.detection.date-role.enabled` default **false** (`CFG:1147`). Older date-of-birth vs other-date rules also in `OcrLabelBinding` (`namesAnotherDate`, `otherDateLabelLeftOf`) and `SCPP`. |
| Bank context, MICR | `A/detection/service/BankContext.java` (64), `MicrLine.java` (57); `I/extraction/CheckLineFinder.java` (211); `OPT.detectCheckLines` (OPT:496) |
| Kind proof by name | `A/detection/kinds/ProofChecks.java` (92) + `ProofCheck.java` (30): wraps `ValueShapes` and `MrzZone` by name (task 0317) |
| Plausibility (AI values) | `A/detection/service/SensitiveCandidatePlausibilityPolicy.java` (471), package-private |
| Validator port | `LRB.validate` (LRB:186-260) implements `SensitiveDataValidationPort` (75) |

Tests: `MrzZoneTest`, `Task0291MrzCheckTest`, `Task0327ZoneCheckDefaultTest`, `Task0313DateRoleRulesTest`, `Task0313LanguagePackDateRoleTest`, `Task0313VisionDateRoleTest`, `Task0317ProofChecksTest`, `SensitiveCandidatePlausibilityPolicyTest`, `Task0178MicrLineTest`, `Task0178VoidedCheckTest`, `CreditCardPrecisionTest` (api).

**Switch mismatch (SUSPECT, owner to decide):** the MRZ zone check defaults **on** in detection (`LRB:141` and `:178`, `${securedoc.detection.mrz-check.enabled:true}`, task 0327; start line `OperationsLogLines.java:105`, :124) but **off** for the redaction service (`CFG:1286-1287`, `:false`), which reads the same two settings for task 0323's "zone explains the vision item" in the final check (`DRS:214-228`). With no setting given, detection runs the zone check and the final check does not use the zone lines. `Task0327ZoneCheckDefaultTest` pins only the adapter defaults.

Smallest move: move `ValueShapes`, `BankContext`, `MicrLine` (public, in `detection/service`) next to `MrzZone` and `DateRole`, either into `ownlabel` or a new `detection/roles/checkers` with `ProofChecks`/`ProofCheck`. 5 to 7 classes. `ValueShapes` is named by 4 main files (`ProofChecks`, `OcrLabelBinding`, `VF`, `OPT`) and 2 tests. Deleting the duplicate Luhn/ABA/SSN/check-digit copies is a code change, not a move: listed for the owner in section 9.

### 3.5 Label/sentence reader

| Class | Lines | Role today |
|---|---|---|
| `A/detection/ownlabel/OwnLabelRule.java` | 1,608 | The one own-label rule (task 0162): label search, decision, near misses, and checkers (3.4) |
| `A/detection/ownlabel/*` other 19 classes | 2,064 | `KindLabels` 188 (label table), `LanguagePack` 161 / `LanguagePacks` 132 (5 languages, `securedoc-application/src/main/resources/detection/labels/*.properties`), `PageWords` 161, `BesideWords` 107, `OneReading` 74, `ContextLayer` 401, `MrzZone` 384, `TurnedLine` 114, `DateRole` 28, small records ~210 |
| `I/detection/OwnLabelRuleReader.java` | 835 | Finds candidates by shape and calls `OwnLabelRule`; package-private |
| `LRB` | 1,215 | Entry point (`detect` -> `detectInPage` LRB:393-403: email, phone, MICR lines, then `OwnLabelRuleReader.detect`); validator; **~780 dead lines** |
| `OPT` | 871 | MICR check lines (live) and static checks (live); **~260 dead lines** |
| `I/detection/LockedItemDetector.java` | 190 | **Dead** (CVV/PIN; now in `OwnLabelRuleReader:197-198`, :620) |
| `A/detection/service/OcrLabelBinding.java` | 901 | Row binding of task 0131; now mostly a page-geometry toolkit (`textIn`, `words`, `sameRow`) used ~60 times by `VF` and `SecondCheck` |
| `A/detection/service/OcrSensitiveFieldSafetyPolicy.java` | 744 | OCR field guard (pre-0131), package-private, called once (`SDDS:738`) |
| `A/detection/kinds/ListKindFinder.java` | 129 | Data-only kinds (task 0317); switch `kinds-list.enabled` default **false** (`CFG:1150`) |
| `A/detection/ownlabel/ContextLayer.java` | 401 | Sentence/cell context (task 0295); switch `context-layer.enabled` default **false** (`CFG:1159`) |

Tests: app `ownlabel` 19 classes / 153 tests (`OwnLabelRuleDecideTest`, `OwnLabelRuleEvaluateTest`, `ContextLayerTest`, many TaskNNNN); infra `detection` 23 / 153 (`Task0162OwnLabelRulesTest`, `OptInPatternDetectorTest`, `LockedItemDetectorTest`, `Task0130RuleReadersTest` ...); api `policy` (`LabelFreeDetectionHardSetTest`, `DeterministicContextPrecisionTest`, `DobContextPrecisionTest`, `ContextLayerDetectionTest`).

Dead code (no caller in any `src/main`; checked with grep on method names):
- `LRB`: `detectDatesOfBirth` (:405), `detectSsnsByShape` (:594), `detectDatesByShape` (:673), `detectCardsByShape` (:811), `detectScoresByLabel` (:879), `detectSsns` (:933), `detectCreditCards` (:984), `detectCreditScores` (:1060): each appears only at its definition. The comment at LRB:400-402 says "old detectors no longer called" (task 0162). Roughly LRB:405-1186 plus patterns only they use. CLEANUP `CL-168` still says the two generations "run side by side": **out of date**, neither runs.
- `OPT.detect(String,int,List)` (:173) has no caller; with it the private `detectSplitOrDamaged` (:233), `detectUnlabelled` (:284), `detectRoutingNumbers` (:376), `detectAccountNumbers` (:392), `detectItins` (:410), `detectDriversLicenses` (:434), `detectEins` (:467), `detectLabelled` (:481) and helpers only they use. Only `detectCheckLinesOnly` (:163) and the static checks are called (`LRB:209-252, :399`; `OwnLabelRuleReader:538-675`).
- `LockedItemDetector` (whole class): only `LockedItemDetectorTest` uses it.
- Email and phone detection still run (`LRB:395-396`) though the kinds are not in the catalog (DETECTION-MAP section 5, not re-checked).

Duplication: three generations of label binding run today: `OcrSensitiveFieldSafetyPolicy` (field guard), `OcrLabelBinding` (row binding, also used as `LABEL_BOUND_CONFIDENCE` in `SDDS:907`, `:1990-1991`) and `OwnLabelRule`. Label word lists also in `BusinessIdentifierLabels` (38), `KindLabels`, `LanguagePack`, OPT's own lists (DETECTION-MAP section 5 named four; not recounted).

Quality: `OwnLabelRule` (1,608 lines, 87 methods) holds the rule, the checkers and date parsing. `OcrLabelBinding`'s name no longer says what most callers use it for (box text and rows).

Smallest move: rename the `ownlabel` package to the role folder as one unit (20 classes; 35 main files and 38 test files name `detection.ownlabel`). Infrastructure `I/detection` stays (its classes are package-private and wired by `LRB`). Delete candidates for the owner: the LRB and OPT dead blocks and `LockedItemDetector` (section 9).

### 3.6 Text AI (Qwen text model)

| Class | Lines | Module |
|---|---|---|
| `AI/OpenAiCompatibleSensitiveContentAnalysisAdapter.java` | 681 | ai: the one connector (task 0139) |
| `AI/AiServerPoolSensitiveContentAnalysisAdapter.java` | 566 | ai: pool of servers; only with `securedoc.ai.pool-enabled` (default false; read at `CFG:905`, chosen at `:1000-1020`) |
| `AI/SensitiveContentPromptBuilder.java` | 274 | ai: prompts; `build(AnalysisPolicy)` (:80) has **no caller in main** (only `buildCompact`, `buildNames` are called, `OpenAi...Adapter.java:528`, :532) |
| `AI/SensitiveContentResponseParser.java` | 299 | ai |
| `AI/AiRequestLog` 131, `AiServerRequestLimit` 135, `LearnedServerLimit` 204, `AiServerPin` 52, `LocalModelServer` 25, `JsonNodeValues` 31 | 578 | ai: plumbing |
| `AI/AiNotConfiguredAnalysisAdapter.java` | 21 | ai: no AI set up |
| `AI/LocalHeuristicSensitiveContentAnalysisAdapter.java` | 136 | ai: only for provider `heuristic` (`CFG:1069`); CLEANUP `CL-095` |
| `SDDS.resolveSemanticDiscoveries` (SDDS:1196-1346) | ~150 | app: places AI values in the page text |
| `A/detection/service/SensitiveCandidatePlausibilityPolicy.java` | 471 | app, package-private |
| `A/detection/service/DocumentContext.java` 244, `KnownNames.java` 108 | 352 | app: names pass (task 0065), entity setting |
| `A/detection/service/EmptyAnswerCheck.java` 50, `ValuePlaces.java` 79, `FindingEvidenceConfidencePolicy.java` 25 | 154 | app |

Tests: api `ai/analysis` 9/61 (`VisionModelAdapterTest` 36 of them is the clerk), api `policy` 26/157 (`OpenAiCompatibleAnalysisAdapterTest`, `AiServerPoolTest`, `AiPageRetryTest`, `PromptInjectionDetectionTest`, ...), `DocumentContextTest`, `EmptyAnswerCheckTest`, `SensitiveCandidatePlausibilityPolicyTest`.

Smallest move: move `SCPP`, `DocumentContext`, `KnownNames`, `EmptyAnswerCheck`, `ValuePlaces` to `detection/roles/textai`. 5 classes; `SCPP`, `KnownNames`, `ValuePlaces` are package-private and used by SDDS, so they need `public` (a visibility change). The `AI/` module stays.

### 3.7 Docling layout

- `reading-service/page_regions.py` (136): `POST /v1/regions`, Docling layout + TableFormer, service flag `--regions off|docling`, default **off** (`reading_service.py:524`).
- `I/regions/ReadingServicePageRegions.java` (145), `A/port/out/PageRegionsPort.java` (56).
- Used only by the context layer: `SDDS.withPageRegions` is given a port only when `context-layer.enabled` is on (`CFG:1180`), and `regions=docling` needs an address or the start is refused (`CFG:1108-1114`). Default `reader-lines` (`CFG:1162`) uses no Docling.
- Tests: `ReadingServicePageRegionsTest` (api), `Task0295CellContextTest`, `Task0295SplitValueTest`, `ContextLayerTest`, Python `test_page_regions.py` (7).
- Status: **switched off twice** (layer off, regions reader-lines). No move needed.

## 4. Suspect-list writer

There is **no single class**. What collects candidates into one list today:

| Step | Where |
|---|---|
| AI proposals placed in page text | `SDDS.resolveSemanticDiscoveries` (SDDS:1196-1346) |
| AI + rules merged | `SDDS.findOnPages` (SDDS:685-875) calling `mergeEvidence` (SDDS:1670-1747), `intoMicrValues` (:1748), `readersAgree` (:1778) |
| Field guard merged in | `SDDS:738-740` (`OcrSensitiveFieldSafetyPolicy.evaluate`, then `mergeEvidence` again) |
| Kind fixes on the list | `ninesAreItins` (:1856), `itinWinsOverSsn` (:1902), `notAnotherKindWhereCovered` (:1885), `notTheCasesOwnValues` (:938), `contextConfirmed` (:876, off), `SameValueCopies.add` (:759, off), `BusinessLabelHolds` (:754-775, off) |
| Findings made from the list | `SDDS.createFindings` (:1954-2064), `FindingLocationMapper` (363), `FindingPlacements` (132), `LabelsNotRecognised.markAndLog` (:1075) |
| Page batches merged | `A/detection/service/PageBatchFindings.java` `merge` (:200), 285 lines |
| Vision items merged with text findings | `VF.merge` (VF:1523-1531 onward), called from SDDS `withVision` (:568) |
| Decision | `SDDS.autoConfirms` (:1059); own-label reasons from `OwnLabelRule` |
| Evidence record (off) | `D/finding/CandidateEvidence.java` 181, `A/detection/service/EvidenceOf.java` 130, `A/detection/kinds/EvidenceWords.java` 75; switch `evidence-record.enabled` default **false** (`CFG:1154`) |

Tests: `service` package 51 classes / 352 tests (most touch this list), `PageBatchesEqualWholeDocumentTest` (api), `Task0179ReadersAgreeTest`, `PageBatchPlacement0105Test`, `FindingPlacementSteps0105Test`, `Task0318PageBatchEvidenceTest`, `Task0318EvidenceDetectionTest`.

Quality notes on SDDS (2,223 lines, about 80 methods): 3 public constructors (:134, :152, :171); 16 `with...` setters (:205-:372) for switches; batch and vision entry points (:373-:662); AI placement; merging; finding creation; 9 `build...Counts` log helpers (:2112-:2192); trace helpers. It is the orchestrator, the suspect-list writer and part of the text-AI assistant at once. `VF` (1,789 lines, 90 methods) is both a checker of the clerk's items (`decide`, `decideModelBox`, `boxTrusted`) and part of the list writer (`merge`), and holds MRZ row helpers.

Smallest move: none for now; say in the map that SDDS plus `PageBatchFindings` and `VF.merge` are the writer. Any real "suspect list" class means extracting `mergeEvidence` and its kind-fix statics from SDDS (a split, outside "moves only").

## 5. Clerk (vision AI)

| Class | Lines | What |
|---|---|---|
| `AI/VisionModelAdapter.java` | 784 | Page read (`read` :126); repeated ask on a looping answer (`again` :188); a cut-off answer read in two halves (`inHalves` :238); prompts `vision-prompt-v5` (:60) and `second-check-vision-v3` (:64) |
| `A/vision/VisionPageReader.java` | 120 | Loads the page image and asks the port; adds check lines |
| `A/port/out/VisionModelPort.java` | 16 | port |
| `A/port/out/PageImagePort.java` 46 / `I/extraction/PdfPageImageAdapter.java` 217 | page image |
| `I/extraction/PageRouter.java` | 604 | Decides which pages go to the clerk (picture, handwriting, low OCR confidence, ...) |
| `D/vision/VisionPageResult.java` 126, `PageRoute` | domain |
| `SDDS` `pagesForVision` (:428), `readVisionPage` (:436), `saveVisionPage` (:442), `withVision` (:568) | orchestration |
| `A/secondcheck/SecondCheck.java` `readImage`/`readItems` (:295-:393, about 350 lines with helpers) | the finished-file vision read, also used by `FPC:157` |

Two bean instances of `VisionModelAdapter`: the Find one (`CFG:1240`) and the finished-file one with the second-check prompt (`CFG:1290`, "Not a bean: Find must never get it").

"Focused second looks": not found as a separate feature (no crop or region re-ask in main code). The nearest are `again` and `inHalves` in `VisionModelAdapter`. `FocusedReviewService` (539) is the Review screen's service, not a vision call.

Tests: `VisionModelAdapterTest` (36, api `ai/analysis`), `VisionFindingsTest` and 34 `service` test files that name `VF`, `PageRouterTest` (5), `PageRouting0164Test` (7), `FinalPatternCheckVisionTest`, `Task0196FinalCheckVisionTest`, app `vision` 1/1. `VisionBoxSurvey.java` (184) is a measurement tool.

Quality: `VF` holds the clerk-output checks; `SecondCheck` holds the finished-file clerk calls; both are larger than the clerk itself.

Smallest move: move `A/vision/VisionPageReader` into `detection/roles/clerk`. 1 class; named by `CFG`, `SDDS`, `SecondCheck` and 4 test files. `VisionModelAdapter` stays in `securedoc-ai` (optional sub-package `ai/vision`: 2 main + 20 test files name it). `PageRouter` stays in infrastructure.

## 6. Manager (burn check, final check, second check)

| Class | Lines | What |
|---|---|---|
| `DRS` | 1,033 | REDACT job: targets, burn, verification, final check before review (`checkBeforeReview` :269) and before keeping (`finalCheckAsksForAPerson` :710), second check (:744), covered values read again (`readFoundValues` :775), MRZ zone lines (:821), keep last four (:855), page checks (:1014) |
| `FPC` | 671 | Final check: rule readers on the finished file, own vision read via `SecondCheck.readItems`, other reading (task 0228) |
| `A/secondcheck/SecondCheck.java` | 1,133 | Second check (entity setting, default **off**: `securedoc-infrastructure/src/main/resources/db/changelog/084-second-check.xml:9`) and the shared vision-item rules for finished pages |
| `A/secondcheck/WideNet.java` | 214 | SSN/card shapes near a kind word (task 0180), package-private |
| `A/secondcheck/NotPlacedPageCheck.java` | 27 | |
| `I/redaction/PdfBoxBurnFlatRedactionAdapter.java` | 345 | burn |
| `I/redaction/PdfBoxRedactionVerificationAdapter.java` | 267 | burn check: LV-RED-005 "covered value in output" (:161; code `REDACTION_VALUE_IN_OUTPUT_TEXT`, `A/exception/TechnicalFailureCode.java:57`) |
| `I/redaction/PdfWholeFileCheck.java` 206, `PdfOutputCleaner.java` 335, `PageContent.java` 44 | whole-file check and clean copy |
| `A/port/out/RedactionVerificationPort.java` 215, `PdfRedactionPort.java` 253, `BeforeReviewReadings.java` 22 | ports |

Switches: `securedoc.redaction.before-review-reading.enabled` default **false** (`CFG:1283`, task 0316); MRZ mismatch in 3.4.

Tests: app `secondcheck` 32 classes / 188 tests (FinalCheck*, Task0176..Task0323); api `application/redaction` 8/59 (`SecondCheckRedactionTest`, `Task0228CoveredValuesReadingTest`, `Task0316OneReviewStopTest`, ...); api `infrastructure/redaction` 11/57; api `application/secondcheck` 2/14.

Duplication: `FPC` and `SecondCheck` each have `overlap` (FPC:617, SecondCheck:1039), `keptByAPerson` (FPC:611, SecondCheck:1033), `kindsOf`, `allKindCodes`, `versionFor`, `codes` (FPC:228-:654, SecondCheck:146-:1106). `VisionModelAdapter:307` has a third `overlap`.

Quality: `SecondCheck` is both "the second check" (off) and the vision-item rules the always-on final check depends on (`FPC:157`), so the off feature's class carries live code. `DRS` mixes burn orchestration, value re-reading, MRZ zone lines and both checks.

Smallest move: rename package `A/secondcheck` to the manager folder (4 classes; 7 main files and 42 test files name it). Leave `DRS` in `redaction/service` for now (it is the REDACT job's use case; 1 class, moving it later touches `CFG` and 8 api tests).

## 7. Contract memory (same value across a case, case fingerprints)

| Class | Lines | Task | Switch (default) |
|---|---|---|---|
| `A/detection/samevalue/SameValueCopies.java` | 150 | 0298: other copies of a found value in the document | `same-value.enabled` **false** (`CFG:1156`) |
| `A/detection/service/BusinessLabelHolds.java` | 109 | 0313 (a): business-number holds, package-private | `other-label-beats-shape.enabled` **false** (`CFG:1145`) |
| `A/detection/service/CaseBusinessNumbers.java` | 120 | 0313 (a): lets holds go at the case gate by keyed fingerprint (`StagedProcessingService.java:1104`) | same switch, and keys present (`CFG:1720-1721`) |
| `A/detection/service/CaseRepeats.java` | 111 | 0318: `rep` slot of the evidence record (records only) | `evidence-record.enabled` **false**, keys present (`CFG:1724-1725`) |
| `A/detection/service/CaseOwnValues.java` 25, `CaseValuePlaces.java` 35 | 60 | 0130/0147: the case's own field values are no finding | always on |

Fingerprints: `CFG.valueFingerprints` (:1215) uses the case-field fingerprinter; stored on `Finding` (`D/finding/Finding.java`) and `FindingEntity`.

Tests: `SameValueCopiesTest` (9), `SameValueCopiesDetectionTest` (api, 2), `Task0313BusinessLabelHoldsTest`, `Task0313CaseBusinessNumbersTest` (app, 2 files), `Task0313DetectionServiceTest` (api), `Task0318CaseRepeatsTest`, `CaseValuePlacesTest`.

Note: 0298 works within a document's pages (`SameValueCopies` header), not across the case; 0313/0318 are the only cross-case parts.

Smallest move: put `BusinessLabelHolds`, `CaseBusinessNumbers`, `CaseRepeats` into `detection/samevalue` and rename it `detection/casememory` (or the role folder name). 4 classes; files that name the three: 7 main, 6 test. `BusinessLabelHolds` needs `public` (used by `SDDS` :754-775). `CaseOwnValues`/`CaseValuePlaces` can follow (named in `CFG:1306` and VF, FPC).

## 8. Layout memory

- **None in this checkout.**
- Nearest: `A/detection/service/LabelsNotRecognised.java` (75) and `LabelSpelling.java` (20), task 0168: a log line per entity, kind and label spelling with a count (`LABEL_NOT_RECOGNISED ... count=`). Log only; nothing is read back.
- `AI/LearnedServerLimit.java` (204) "learns" AI server capacity, not layout.
- Task 0305 (learning from Review) is a design file only, on `feature/0305-learning-from-review` (`docs/work/0305-design.md`, 222 lines; commits `fbe33c6b`, `9df437e1`, not on this branch). No code.

## 9. Dead, switched off, abandoned (for the owner to decide)

Dead (no caller in any `src/main`, grep-checked):
| Item | Where | Lines (approx.) |
|---|---|---|
| Eight old rule detectors | `LRB:405-1186` (`detectDatesOfBirth` ... `detectCreditScores`) and patterns only they use | ~780 |
| `OPT.detect` and its private detectors | `OPT:173-495` except `detectCheckLines` (:496) and the statics | ~260 |
| `LockedItemDetector` | `I/detection/LockedItemDetector.java` | 190 |
| `SensitiveContentPromptBuilder.build(AnalysisPolicy)` | `AI/SensitiveContentPromptBuilder.java:80-134` | ~55 |
| `FindingReviewService` + `FindingReviewController` (`/api/v1/findings/...`) | `A/review/service/FindingReviewService.java` (175); no `v1/findings` in `frontend/securedoc-ui/src` | 175 + controller |

Config-dependent (live only with a non-default setting): `LocalHeuristicSensitiveContentAnalysisAdapter` (136, provider `heuristic`), `AiServerPoolSensitiveContentAnalysisAdapter` (566, `ai.pool-enabled`).

Duplicate checker code: Luhn x4, ABA x4, SSN rules x3, MRZ check digit x2, `overlap` x3 and `keptByAPerson` x2 (sections 3.4, 6). Three page-word models (3.2). Three label-binding generations (3.5). Two deskews (2.3).

Switched off by default (detection-related):
| Setting | Default | Read at |
|---|---|---|
| `securedoc.detection.same-value.enabled` (0298) | false | `CFG:1156` |
| `securedoc.detection.other-label-beats-shape.enabled` (0313 a) | false | `CFG:1145` |
| `securedoc.detection.date-role.enabled` (0313 b) | false | `CFG:1147` |
| `securedoc.detection.kinds-list.enabled` (0317) | false | `CFG:185`, `:502`, `:1150` |
| `securedoc.detection.evidence-record.enabled` (0318) | false | `CFG:1154`, `:1281`, `:1683` |
| `securedoc.detection.context-layer.enabled` (0295) | false | `CFG:1159` |
| `securedoc.detection.context-layer.regions` (0295, Docling) | reader-lines | `CFG:1162` |
| `securedoc.redaction.before-review-reading.enabled` (0316) | false | `CFG:1283` |
| `securedoc.detection.mrz-check.enabled` / `.ocr-tolerant.enabled` (0291/0302/0323) | **true** in detection (`LRB:141`, `:178`), **false** in redaction (`CFG:1286-1287`) | mismatch |
| `securedoc.reading.python.clean-up` (0266) | false | `I/ocr/ReadingServiceProperties.java:20` |
| reading service `--engine` (0224) | tesseract-passthrough | `reading_service.py:512-514` |
| reading service `--regions` (0295) | off | `reading_service.py:524` |
| `securedoc.ai.pool-enabled` | false | `CFG:905` |
| Second check (entity setting) | off | `084-second-check.xml:9` |
| `securedoc.labeller.engine` | OFF (log only) | `OperationsLogLines.java:228` |

On by default: `securedoc.reading.turned-text.enabled` (true), `securedoc.detection.own-label.spaced-licence` (true, `LRB:128`), `securedoc.reading.engine` PYTHON in `application.yml:255`.

None of these switches is set in `application.yml` or `application-local.yml` (grep of both files), so the defaults above are what the app runs unless the start script or environment sets them.

Abandoned or parked experiments (not on this branch): labeller (0226/0256/0259 branches), 0305 learning (design only), 0328 turned-line copies (branch only). Measurement tools kept in test trees: `VisionBoxSurvey` (184), `RoutingSurvey` (114), `DeskewSurvey` (93), `PageReplayTool` (664, test scope, used by `test-tools/page-replay`).

CLEANUP.md out of date: `CL-168` ("two generations run side by side") is now "neither runs; both dead" (LRB:400-402).

## 10. Not detection but touches it

- **Wiring and settings:** `CFG` builds SDDS (`CFG:1121-1210`), the vision bean (`:1233-1245`), DRS with FPC and SecondCheck (`:1253-1335`), the staged service's case gate (`:1720-1725`), reading engine checks (`:1735-1748`, `:2217-2240`). 2,256 lines; every detection switch is a `@Value` parameter here. `OperationsLogLines` (`securedoc-api/.../observability/OperationsLogLines.java:95-233`) prints every switch on the start line, with its own copy of each default (which is how the MRZ mismatch shows).
- **Pipeline:** `A/processing/service/StagedProcessingService.java` (1,457): TEXT/FIND/VISION/REDACT jobs, reading per step (`readingFor` :511, :597), the case gate (`businessNumbers.letGo` :1104), debug trace scope.
- **Review layer:** `A/review/result/ReviewItemSummary.java` (127) shows the own-label reason code, label words, reader, kind key and the evidence record's codes and sentence (:33-:43, :79, :117); `A/review/service/FocusedReviewService.java` (539) and `securedoc-api/.../controller/FocusedReviewController.java` (233, names 0295 and 0318); `ReviewPageCheckController` (119) for page checks; `A/review/model/HeldReasons.java` (31). `FindingReviewService` is unused (section 9).
- **Case-field check:** `A/casefields/check/CaseFieldReadersAgree.java` (150), `CaseFieldPageReadings.java` (86) and `CaseFieldCheckService.java` (527) read pages with both engines (`ReadingEngine.PYTHON` and `STANDARD`).
- **Catalog and kinds:** `D/business/RedactionCatalog.java` (161), `D/kinds/KindsList.java` (392) + `kinds.properties`, `D/finding/EntityType.java` (91), `FindingPlacement.java` (163); Business Admin `KindsListController`, `BusinessAdminConfigurationService` (0317, 0322).
- **Debug trace:** `A/debug/DebugTrace.java` (208), called from SDDS, VF, FPC, SecondCheck, TesseractOcrAdapter, VisionModelAdapter.
- **Redaction record and compliance:** `RedactionRecordService`, `ComplianceReportService` read findings and evidence (0318, 0322).

## 11. Open questions for the design chat

1. **MRZ default mismatch.** Detection runs the zone check by default (0327), but the redaction service's zone lines (0323) are off unless set (`CFG:1286-1287`).
   - **Answered** (design chat, 11 Dec 17:12): merge round 14 as it is.
   - A's 0327b (round 15) gives both readers one default, on, with a test that pins them to the same value.
2. **Labeller.** The kinds list names `labeller` as a finder and the start check accepts it, but no labeller code is on this branch. Should `KindsListCheck.FINDERS` drop `labeller` until it lands, or is the shadow branch due to merge?
3. **Role folder shape.** One `detection/roles/<role>` tree in the application module, with infrastructure adapters left where they are (`I/ocr`, `I/extraction`, `I/detection`, `I/redaction`) and `securedoc-ai` unchanged? Or role sub-packages in each module?
4. **Package-private classes.** 9 classes in `detection/service` are package-private and used by SDDS (`BusinessLabelHolds`, `FindingEvidenceConfidencePolicy`, `FindingPlacements`, `KnownNames`, `LabelsNotRecognised`, `OcrSensitiveFieldSafetyPolicy`, `PageBatchFindings`, `SensitiveCandidatePlausibilityPolicy`, `ValuePlaces`); their tests sit in the same package. Moving them out means making them `public`. Allowed under "moves and renames only"?
5. **Suspect-list writer.** Accept "SDDS is the writer" for now, or plan a later split of `mergeEvidence` and the kind-fix statics into their own class?
6. **Manager vs second check.** `SecondCheck` (an off feature) carries the vision rules the always-on final check uses. Rename/move only, or is a later split wanted?
7. **Dead code.** Delete the LRB and OPT dead blocks (~1,040 lines), `LockedItemDetector`, `PromptBuilder.build`, and `FindingReviewService`/controller in a cleanup pass? CL-168 needs its text updated either way.
8. **Duplicate checkers.** Pick one home for Luhn, ABA, SSN rules and the MRZ check digit (candidates: `ValueShapes` or `ProofChecks`)? This is a code change (callers switch), not a move.
9. **Which reading engine is "the" docTR reader** in the owner's runs: the start script passes extra service arguments from settings; confirm `--engine doctr` is used, since the service default is `tesseract-passthrough`.
10. **Layout memory.** Is the 0168 label-spelling log the seed for layout memory, or does 0305's field-level design start fresh?

## What could not be determined
- The exact last line of LRB's dead block and which patterns only the dead methods use: needs a compile with the methods removed (not done; read-only).
- Which `--engine` and switch values the owner's proof runs pass (set by start scripts or environment outside the files read).
- Whether email/phone detection output is still dropped everywhere (taken from DETECTION-MAP section 5, not re-checked).
