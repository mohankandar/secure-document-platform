## 3. Detection orchestration, merging, confidence decision and review routing

Commit `336cdc2`. All paths are relative to `/tmp/sdp`. Short names used below:

| Short name | Full path |
|---|---|
| SDDS | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java` |
| PBF | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/PageBatchFindings.java` |
| VF | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/VisionFindings.java` (read for the merge; owned by the vision reader) |
| FP | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/FindingPlacements.java` |
| FLM | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/FindingLocationMapper.java` |
| VP | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/ValuePlaces.java` |
| FECP | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/FindingEvidenceConfidencePolicy.java` |
| SPS | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/StagedProcessingService.java` |
| TPPS | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/processing/service/TriggerPackageProcessingService.java` |
| PWC | `backend/securedoc-worker/src/main/java/com/securedoc/platform/worker/processing/ProcessingWorkCoordinator.java` |
| FRS | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FindingReviewService.java` |
| FocRS | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/review/service/FocusedReviewService.java` (read only the parts the page-check controller calls) |
| Finding | `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/finding/Finding.java` |
| FPl | `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/finding/FindingPlacement.java` |
| TRP | `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/business/TenantRedactionPolicy.java` |
| Cfg | `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/ApplicationServiceConfig.java` |

### What this area does (plain English)

- A case is processed as jobs: TEXT (read the pages), FIND (look for sensitive values), VISION (a picture model reads hard pages), then REDACT.
- FIND runs two text readers on each page: the AI model first, then the pattern rules. Their results are joined when they cover the same characters. When they agree, the score goes up a little.
- Extra checks then run: the OCR field guard, "ITIN beats SSN", and "AI alone goes to a person". Names known from the case are looked for too.
- After that the picture-based results are added: the signature detector, the vision model, and page checks. They are merged with the text findings by where their boxes sit on the page.
- Then one rule decides each finding. It is redacted automatically (CONFIRMED) only when all of these hold: the entity's review mode is "uncertain only", the kind is not always-reviewed (names), the score is at least the entity's threshold (0.80 by default), and the finding has a box. Anything else stays DETECTED, and a DETECTED finding sends the whole case to Review.
- A person in Review confirms or dismisses each item, or checks an unreadable page by hand. The redaction step later sets confirmed findings to REDACTED.
- Nothing here removes the case's own field values (contract number, member number) from the findings. Owner point 6 is not done. **0130:** done: `SDDS:626-689` after the rules and AI merge (`:537`), values wired `Cfg:990-1002`; vision is 0131. **0147 (D14, D15):** the values are matched loosely, as OCR reads them (`CaseValuePlaces`: letters and digits only, spaces, line breaks, - . / between pieces ignored, so "61 0098955906" and "148936221 30" each count as one value; one OCR look-alike or one other character off allowed from 6 characters; shorter values exact only; never inside a longer number), on every path, ITIN included since 0163 (audit bug 4; `SDDS:626-633`): rules and AI (`SDDS:641-673`), vision (`VF:137-162`, values passed in `SDDS:337, 400, 447-448`), and the final check (`FinalPatternCheck.java:402-406`, values wired `Cfg:1068-1081`). A Sensitive field's value is still never opened. **0147 (D16):** a bank account or routing number needs bank words on its page on every path (`BankContext`).

### Flow (numbered steps: what calls what, in order)

The live product path is staged only. `TPPS` no longer calls detection itself (search `git grep -n "detect" TPPS`: only `hasDetectedFindings`). `SPS.execute` → `plan` (`SPS:238-240`, task 0121).

1. **Case start**: `SPS.start` queues one TEXT job per document (`SPS:281-291`). Big documents get one job per page batch (`SPS:318-327`, task 0049).
2. **TEXT job** (`SPS:610-625`): reads the text (`startAndRead`, `SPS:678-697`). Then `queueFind` (`SPS:330-346`):
   - asks `detectSensitiveData.pagesForVision` (`SDDS:279-284`). This returns nothing when vision is off for the entity (`policy.vision().enabled()`).
   - queues the FIND job(s). If any page needs vision, the search becomes a single batch (`SPS:336-339`) so that text and vision results are gathered together.
   - queues one VISION job per routed page (`SPS:341-345`).
3. **FIND job** (`SPS:700-713`): for a whole document it calls `SDDS.execute` → `doDetection` (`SDDS:231-243`, `365-382`). For a batch it calls `SDDS.detectBatch` (`SDDS:250-271`), which saves candidates to a FINDINGS_BATCH file and decides nothing. Before a batch, `prepareFind` → `SDDS.prepareBatch` builds the document's known-names context outside the transaction (`SPS:520-534`, `SDDS:224-228`, task 0065).
4. **VISION job** (`SPS:716-726`): the page is read before the transaction starts (`SPS:540-556`). `SDDS.saveVisionPage` saves a VISION_PAGE file (`SDDS:293-299`).
5. **Gathering**: the last FIND or VISION job of the document (`lastOfItsStage` under the case-gate lock, `SPS:655-670`) calls `SDDS.completeFromBatches` (`SPS:728-733`, `SDDS:307-353`). That method:
   - checks that every page is covered (`SDDS:355-362`).
   - loads the batch files and the vision files (`SDDS:316-325`).
   - compares the policy stamp. If the stamp changed (enabled kinds, maskSsnLastFour, or the context setting; `SDDS:370-378`), it searches the whole document again (`SDDS:328-332`).
   - otherwise merges the batch results with `PageBatchFindings.merge` (`PBF:141-167`), then runs `withVision` and `complete` (`SDDS:336-338`).
6. **Inside one text search, `findOnPages` (`SDDS:529-624`). The readers run in this order:**
   1. Page text with positions. Text from the PDF itself or from OCR, via `extractReadable` when vision is wired, as it is in production (`SDDS:1339-1360`; wiring at `Cfg:980-990`).
   2. **AI model** (`semanticAnalysisPort.analyze`). Asked for the enabled kinds that are also in `RedactionCatalog.askedOfAi()` (`SDDS:542-561`, task 0103). It is skipped when no page has text. **0139:** an answer of the wrong shape (after the connector's retries) or no AI set up no longer fails the document: the rule findings stay, the known-names pass is skipped, and every text page gets a page-to-check item (`UNREAD_PAGE`, detector `ai-page-check`, reason `AI_ANSWER_NOT_USABLE` or `AI_NOT_CONFIGURED`) for a person (`SDDS:553-560`, `586-590`, `988-1007`). An outage is still thrown and waits. Test: `AiPagesForAPersonDetectionTest` (new, not yet committed).
   3. **Pattern rules** (`deterministicDetectionPort.detect`) (`SDDS:562-564`). The two calls run one after the other, not in parallel. The class comment says "in parallel" (`SDDS:86`).
   4. **AI results checked against the page** (`resolveSemanticDiscoveries`, `SDDS:873-974`). Each value is placed in the real page text. It gets a format check (`deterministicValidationPort.validate`, `SDDS:910`) and a plausibility check (`SDDS:912-920`). An implausible value is dropped and only logged. The confidence is capped (`FECP:202-209`). A "hold" from the plausibility check caps it at 0.75 (`SDDS:925`).
   5. **Merge AI + rules** (`mergeEvidence`, `SDDS:1165-1205`).
   6. **OCR field guard** (`OcrSensitiveFieldSafetyPolicy.evaluate`). Values it locates are merged in the same way (`SDDS:572-574`).
   7. **ITIN beats SSN** (`SDDS:575`, `1156-1187`, task 0047).
   7a. **The case's own values and bank context** (`notTheCasesOwnValues`, called at `SDDS:576`, body `SDDS:641-673`; task 0130, **0147**). An ID-like finding (account, routing, licence, passport, SSN) that overlaps one of the case's own non-sensitive field values, found loosely in the page text (`CaseValuePlaces`; **0156:** its matching is `LooseValues` in the domain, shared with the case-field check, unchanged), is dropped. **0147:** an account or routing finding on a page with no bank words (`BankContext.present`), or one that is phone-like (`BankContext.phoneLike`), is dropped too. Counts only are logged (`SDDS:670`).
   8. **AI alone goes to a person** (`SDDS:578-580`, `603-623`, task 0103).
   9. **Known names** (`SDDS:582-587`, `680-715`, task 0065).
   10. **Findings are made** (`createFindings`, `SDDS:1281-1337`). Each gets a box from the text positions (`FLM:31-79`). On OCR pages the score is lowered to the OCR word confidence (`SDDS:1308-1322`). The placement record is set (`FP:248-253`). **0131 (item 4):** not for a value bound to its own label in a valid format (`OcrLabelBinding.find` per OCR page, `SDDS:1311-1322`): its score is kept; unlabelled values are still lowered. Test: `ScannedCardDetection0131Test`.
   11. AI values that could not be placed on the page become unlocated findings (`SDDS:590`, `966-986`). OCR guard signals become review findings (`SDDS:591`, `1009-1027`).
7. **Picture-based readers, `withVision` (`SDDS:419-458`).** For each page route (`routesOf`, `SDDS:478-505`; a page without a route is routed now, and one the checks say nothing about is a hard page, `SDDS:495-499`):
   - FAST_SIGNATURE pages: signature boxes (`VF:68-78`).
   - routed pages: the vision result (from the job, or read now, `SDDS:434-435`). Then `VisionFindings.of` (`SDDS:447-448`, `VF:81-122`). **0147:** its result goes through `VisionFindings.notOwnNorWithoutBank` (`VF:137-162`): an account or routing item on a page with no bank words is dropped (a check-line item is kept: it is bank context itself; no page words known: nothing dropped), and an ID-like item whose box holds one of the case's own values (matched loosely) is dropped. The case's values come from `ownValuesOf` (`SDDS:676-689`), passed in at `SDDS:337, 400`. A page OCR could not read gets an UNREAD_PAGE "TEXT_NOT_READABLE" check (`SDDS:439-441`, task 0100). A page the model could not read gets an UNREAD_PAGE with the reason (`SDDS:442-444`, `VF:116-117`). **0163 (D5):** `groupIncomplete` (task 0103, GROUP_INCOMPLETE) is removed; no page check is made for an SSN without a date of birth or the other way round. **0163 (audit bug 3):** an item whose kind stands in for the model's own kind the entity turned off (SSN→ITIN, government ID→passport) is placed for a person with `KIND_UNSURE` (`VF:103-110`, `VF:252-255`).
   - then `VisionFindings.merge(text, others)` (`SDDS:451`, `VF:295-311`). Each merged candidate becomes a `Finding` (`SDDS:452-455`).
8. **Decision, `complete` (`SDDS:739-831`)**, per finding:
   - a missing placement gets a fallback (`SDDS:749`, `FP:312-325`, task 0105).
   - the style is set. Anything the vision path touched is REMOVE_FULLY (`SDDS:752-754`, task 0064).
   - **auto-confirm test** (`SDDS:769-776`).
   - each finding is auto-confirmed when `autoConfirms` allows it (`SDDS:763-767`, called at `SDDS:786-788`): review mode UNCERTAIN_ONLY, not a name, score ≥ the entity's threshold, a box, and **0163 (audit bug 2):** no placement reason asking for a person (`MODEL_BOX_IMPLAUSIBLE`, `KINDS_DISAGREE`, `KIND_UNSURE`, `UNREADABLE_AFTER_LABEL`, …). Test: `AutoConfirm0163Test`.
   - **0163 items 2-3 (D1, D2):** the score is not compared with the threshold any more; "no reason on the placement" is the rule's COVER. A rule reader's reason arrives on `DetectedEntity.reasonCode` (0162); an AI value is decided at its place by `byRule` (`SDDS:1006-1014`), a vision box by `VF.decide` (`VF:184-210`); `createFindings` puts the decision on the placement (`SDDS:1351`); in a merge the reader that asks for a person wins (`SDDS:1219`). Tests: `AutoConfirm0163Test.theRulesDecisionDecidesNotTheScore`, `DetectionScoring0130Test`.
   - everything is saved (`SDDS:791`). The document moves to REDACTING whatever the result (`SDDS:804-805`). Events and an audit record are written (`SDDS:804-826`).
9. **Case gate** (`SPS:822-897`). After every job, if no document is still UPLOADED, EXTRACTING or DETECTING:
   - if any finding is DETECTED (`TPPS:164-168`, `SPS:860-861`), REDACT is first run on every document (a trial run for documents with open items, task 0119, `SPS:909-927`, `740-747`). Then `completeStagedPackageIfReady` moves the case PROCESSING → PENDING_REVIEW (`TPPS:203-213`).
   - otherwise each REDACTING document gets its REDACT job (`SPS:871-892`).
10. **Review**: the UI uses `/api/v1/review-items/*` (FocusedReviewController / `FocRS`; client calls at `frontend/securedoc-ui/src/api/client.ts:914,929,936`, used in `src/studio/Review.tsx`).
    - Confirm needs a box (`FocRS:210-213`).
    - An UNREAD_PAGE can only be decided by "page checked" (`FocRS:198-201`, `245-283`, via `ReviewPageCheckController:156-177`). Each box drawn becomes a CONFIRMED finding (confidence 1.0). The page item is DISMISSED.
    - When nothing is left DETECTED, the case resumes (`FocRS:289-`). Then `SPS.continueAfterReview` queues REDACT (`SPS:373-392`).
11. **REDACTED**: `DocumentRedactionService.java:536-538` calls `finding.markRedacted` on every CONFIRMED finding after the redacted file is stored.

Status changes (search `git grep -n "markRedacted(\|\.confirm(\|\.override(" -- 'backend/*/src/main/*'`):
- DETECTED is set when a finding is created (`Finding:57`).
- CONFIRMED is set automatically at `SDDS:787`, or by a person at `FocRS:213`, `FocRS:277` (drawn box), `FRS:65` and `ManualFallbackService.java:209`.
- DISMISSED is set at `FocRS:214` and `FocRS:282`, and by `FRS:84`.
- REDACTED is set at `DocumentRedactionService.java:537`.
- OVERRIDDEN is set only by `ManualFallbackService.java:236`.

### Rules and decisions

- **Auto-confirm (the 0.80 comparison).** A finding is redacted with no person only when all of these hold: review mode is UNCERTAIN_ONLY, the kind is not always-reviewed, score ≥ the entity's `autoRedactThreshold`, and there is a box. Code: `SDDS:769-776` (the compare is `finding.confidence().value() >= tenantPolicy.autoRedactThreshold()` at `SDDS:760`). The default 0.80 comes from `TRP:141`. Admins may set 0.50-0.99 (`BusinessAdminConfigurationService.java:49-50,254`). Presets: Balanced 0.80, Light 0.70 (`PolicyPreset.java:24-25`). Label: IN USE (every FIND). Test: `LabelFreeDetectionHardSetTest.everyFindingIsAboveOrBelowTheThresholdAsItsStatusSays`; `OptInPatternKindsDetectionTest.switchedOnFindingsHaveBoxesAndFollowTheConfidenceRule` and `.reviewEverythingModeSendsTheNewKindsToAPersonToo`.
- **Placement does not decide routing.** The placement "reason" (`forPerson(... reason)`, `FPl:354-356`) is recorded only. The decision above never reads `placement()`. Search: `git grep -n "placement()" -- 'backend/*/src/main/*'` finds only merges, persistence, and `DocumentRedactionService.java:196,845` (`placedBy`). So "goes to a person" in placement comments is true only because of score or missing box. Label: DOES NOTHING for routing (kept for queries). See Suspect S1.
- **Always reviewed kinds (names).** Kinds with `DetectionMethod.AI` are never auto-confirmed (`SDDS:772`, `RedactionCatalog.java:69,97-99`). Task 0072. Label: IN USE. Test: `OptInPatternKindsDetectionTest.aNameIsFoundInEveryPlaceAndAlwaysGoesToAPerson`.
- **AI is a second reader for every enabled kind.** The AI is asked for the enabled kinds that are in `askedOfAi` (`SDDS:540-546`). Task 0103 (replaces 0043). Label: IN USE. Test: no direct unit test found.
- **Agreement merge, text readers (AI + rules + OCR guard).** Same page, same kind, overlapping character range: one finding. The span is the union. The score is the higher one, +0.05 if the detector names differ. The name becomes "a+b", version "merged-v1" (`SDDS:1165-1205`, `1090-1107`). **0163 (audit bug 1, 0160 O21):** two readings by the same reader keep that reader's version, the own-label one first (`SDDS:1216`, `SDDS:1232-1236`), so `;label=OWN` survives and the AI-alone cap does not fall on a labelled value. Test: `DetectionScoring0130Test.twoReadingsOfOneLabelledValueByTheSameAiKeepItsOwnLabel`. Label: IN USE. Test: no unit test of `mergeEvidence` found (search `git grep -n "merged-v1\|AGREEMENT" -- 'backend/*/src/test/*'`: none). Covered indirectly by `LabelFreeDetectionHardSetTest`.
- **AI alone goes to a person.** A value only the AI found (not a name) is capped at 0.75, below 0.80, so it goes to Review (`SDDS:95-96`, `603-623`). It is decided by exact detector name, so a merged "ai+rules" finding is not capped. Task 0103. Label: IN USE. Test: no direct test found (search `AI_ALONE|aiAlone` in tests: none). **0130:** except a value marked `;label=OWN` (`SDDS:946-951`), which keeps at least 0.80.
- **AI score caps.** The model's own number is capped at 0.90. Format supports it: +0.05, max 0.95. Format contradicts it: max 0.50. Not applicable: max 0.85 (`FECP:197-209`). The plausibility "hold" caps at 0.75 (`SDDS:924-925`, task 0103). An implausible AI value is dropped and only logged (`SDDS:914-920`). Label: IN USE. Test: `SensitiveCandidatePlausibilityPolicyTest` (other reader's area).
- **AI value placement.** First the unique exact match with its context, then a unique exact match (`SDDS:1120-1135`). Then every place, or an OCR-tolerant match of at least 4 characters (`VP:128-169`, task 0105 step 2b). A value found nowhere becomes an unlocated finding for a person (`SDDS:952-967`, `966-986`). Names are placed at every whole-word place (`SDDS:938-949`, task 0072). Label: IN USE. Test: `FindingPlacementSteps0105Test` (twice-placed value, OCR confusions, no match inside longer numbers).
- **SSN guards on AI results.** A mention with no 9 digits is ignored (`SDDS:887-891`). A last-four SSN only counts when the context says SSN and `maskSsnLastFour` is on (`SDDS:886,868-870`, `860-869`). Label: IN USE. Test: `NoRedactedValueSavedTest.theLastFourAreStillFoundOutsideIdsAndTimes` (partial).
- **OCR word confidence lowers the score.** On an OCR page the score is the lower of the reader's score and the average OCR word confidence under the value (`SDDS:1307-1322`, `FLM:85-99`). Label: IN USE. Test: no direct test found.
- **ITIN beats SSN.** An SSN finding that overlaps an ITIN finding is folded into the ITIN. The span is the union; **0138:** the ITIN keeps the higher of the two confidences, so an unlabelled ITIN-group value the SSN rules cover is not lowered to a person by the fold (`SDDS:1207-1260`). Task 0047. Label: IN USE. Test: `OptInPatternKindsDetectionTest.ssnOrItinOnOneBoxIsOneFindingAndItinWinsWhenBothAreOn`, `.anSsnNextToAnItinStaysAnSsn`, `.a9xxValueIsCoveredLikeAnSsnWithItinOnOrOff` (0138).
- **Batch merge (same page searched by two batches).** Same kind, overlapping character range: one finding. The higher score wins with **no** boost. The box is the union, or none if either has none (`PBF:134-209`). Unlocated findings: the batch with the most of them counts (`PBF:152-159`). Task 0049. Label: IN USE when overlap > 0 (default size 20 / overlap 2, `PageBatchSettings.java:13`; the overlap is set to 0 when one page per AI request, `SPS:160-164`). Test: `PageBatchesEqualWholeDocumentTest.batchesGiveTheTextFindingsAndBoxesOfTheWholeDocument`, `.withOnePagePerAiRequestNoPageIsSentTwiceAndTheFindingsAreTheSame`. See Suspect S4.
- **Vision/text merge by box (D8, D11).** Done in `VF:295-383`: **0131:** same value on one row → one finding whatever the size ratio (see 04).
  - Text candidates come first. Each vision or signature candidate joins the best-scoring earlier candidate.
  - Same kind (or family ITIN~SSN, passport~licence) joins only when the shared area / smaller box ≥ 0.3 **and** the larger box ≤ 10 × the smaller (`VF:55,58,326-327`).
  - A different kind joins only at IoU ≥ 0.5. The text kind is kept and there is no boost (`VF:332`). **0163 (E11, replaces 0160 V38):** the joined finding goes to a person with placement reason `KINDS_DISAGREE` (`VF:390-402`), so it is never auto-confirmed.
  - Names never join another kind (`VF:316`). A candidate without a box never joins (`VF:319`).
  - On a join: the box is the union, the score is max(+0.05 if same kind and from different paths), and the first one's detector is kept (`VF:366-383`). **0163:** the placement is the first one's, except that a placement reason about the place (an implausible box, an unsettled OCR field) gives way to the other reader's own placement; a reason about the kind (`KIND_UNSURE`, `KINDS_DISAGREE`) never does (`VF:390-405`).
  - Label: IN USE. Test: `VisionFindingsTest.theSamePlaceIsOneFindingThatCoversBothBoxes`, `.differentPlacesPagesAndKindsStayTheirOwnFindings`, `.aBoxOverHalfThePageNeverWidensAFindingThatIsRedactedWithoutAPerson`, `.aFindingWithoutAPlaceIsNeverMergedAway`, **0163:** `.aVisionFindingOverACoveredValueOfItsKindMergesIntoIt` (DET-16), `.anotherKindAtTheSamePlaceGoesToAPerson`, `.aReasonForAPersonStaysUnlessTheOtherReaderPlacedTheValue`.
- **Vision-only score is fixed at 0.75.** The model gives no score. Every vision-only finding is 0.75, below 0.80, so it goes to Review (`VF:37-41`). Owner 0040 answer 2. **Task 0163: the number decides nothing; the box is decided by the own-label rule (`VF:184-210`).** Label: IN USE (as a log number). Test: `VisionFindingsTest.onlyTheEntitysKindsAreKeptAndAVisionOnlyFindingWaitsForAPersonAtTheDefaultThreshold`.
- **Vision items are kind + box only.** There is no value, so there is no format check and no check against the label or the OCR text in the box (`VF:81-115`). Owner point 4 is not done. Label: IN USE (gap). Test: none.
- **Group incomplete (SSN with DOB): removed in 0163** (D5, owner 1 Dec 12:53; 0160 V30-V34). It held a page on a guess about what the page should hold (task 0103; 0131 narrowed it with `ssnPlausible`, also removed). Old findings with GROUP_INCOMPLETE stay readable. Test: `VisionDetectionTest.anSsnWithoutADateOfBirthNoLongerHoldsItsPage`. The page check that stays (E6) is the OCR field guard's unsettled field after a strong label, placement reason `UNREADABLE_AFTER_LABEL` (`FindingPlacements.java:45-49`; rows saved before say `OCR_FIELD_UNSURE`). Test: `FindingPlacementSteps0105Test`. **E6 (after 0164):** a truly blank field after a strong label raises nothing; ink no reader could read in it goes to a person as `UNREADABLE_AFTER_LABEL`; without ink evidence the label is held as `LABEL_WITHOUT_VALUE` (`04-ocr-vision.md`, "Blank label value"). Test: `BlankFieldGuardE6Test`, `BlankFieldE6Test`.
- **Page never passes unread.** A routed page the model did not read gets an UNREAD_PAGE (`VF:116-119`, `SDDS:442-444`). A page OCR could not read gets an UNREAD_PAGE even if the model read it (`SDDS:438-441`, task 0100). A page without a route that the checks say nothing about is routed to vision as CHECK_FAILED (`SDDS:495-499`). UNREAD_PAGE has score 0.0 and no box (`VF:224-228`), so it always goes to Review. Label: IN USE. Test: `VisionDetectionTest.whateverKeepsTheModelFromReadingAPageItGoesToAPersonAndNeverPassesUnread`, `.aPageOcrCannotReadGoesToAPersonEvenWhenTheModelReadIt`, `.aDocumentReadBeforeThisTaskIsRoutedWhenItIsSearched`.
- **Vision findings are always removed in full.** No last four kept (`SDDS:751-754`). Task 0064. Label: IN USE. Test: `VisionDetectionTest.theLastFourAreNeverKeptForWhatTheVisionModelFound`.
- **Policy change between batches.** The whole document is searched again under one policy (`SDDS:328-332`). Label: IN USE. Test: `PageBatchesEqualWholeDocumentTest.aPolicyChangedBetweenTheBatchesDecidesForTheWholeDocument`, `VisionDetectionTest.aPolicyChangedMeanwhileAsksTheModelNothingAgain`.
- **Every finding has a placement.** The fallback is built from origin and box (`FP:312-325`, `SDDS:748-749`). Task 0105. Label: IN USE. Test: `PageBatchPlacement0105Test`, `FindingPlacement0105Test`.
- **OCR unsure field placement.** The value's own words, else the field area right of or below the label (max 45% of the page wide, 1.8× the label height), else no place (`FP:266-309`). Task 0105 steps 2b-2d. Label: IN USE. Test: `FindingPlacementSteps0105Test.anUnsureOcrFieldIsPlacedAtItsValueElseBesideItsLabelElseNotAtAll`, `.theFieldAreaIsRightOfTheLabelOrBelowItAtTheRightEdge`.
- **Case goes to Review if any finding is DETECTED.** `TPPS:164-168,203-213`, `SPS:860-868`. Before that, every document's REDACT run happens once so final-check items join the same review (`SPS:903-927`, task 0119). Label: IN USE. Test: `StagedPipelinePostgresTest.aFindingForAPersonSendsTheCaseToReviewAndTheReviewersContinueQueuesRedact`, `.aSecondCheckThatFindsSomethingSendsTheCaseToReviewAndRedactsAgainAfterIt`.
- **Vision jobs and the text search are gathered together.** The last FIND or VISION job gathers (`SPS:667-670,732-737`). Task 0064. Label: IN USE. Test: `StagedPipelinePostgresTest.routedPagesAreTheirOwnJobsAndTheLastSearchOrVisionJobGathersTheDocument`, `VisionDetectionTest.jobsAndTheWholeDocumentGiveTheSameFindingsAndEveryFindingSaysWhereItCameFrom`.
- **Review: confirm needs a box; UNREAD_PAGE only via page check.** `FocRS:198-213,248-286`. Task 0074 / 0105. Label: IN USE. Test: `ReviewPageCheckTest` (case goes on only when both pages are checked; audited; no way around the confirmation; only an UNREAD_PAGE and only while the case waits; a second checker is refused), `UnplacedFindingHoldsTheCaseTest` (redact without a place is refused; a person's place lets the case go on).

### Settings and switches read here

| Setting | Stored | Read here | Effect | Label |
|---|---|---|---|---|
| `autoRedactThreshold` (default 0.80) | `TenantRedactionPolicyEntity.java:19`, default `TRP:141` | `SDDS:760` (decision); `SDDS:821` (audit text only); `FocRS:324` (review reason label only) | score ≥ it, with a box, is auto-confirmed | IN USE |
| `reviewMode` UNCERTAIN_ONLY / REVIEW_ALL | `TRP` | `SDDS:769` | REVIEW_ALL: nothing is auto-confirmed | IN USE |
| `enabledEntityTypes` | `TRP` | `SDDS:532-544, 883, 1171, 1291`; `VF:69,98` | kinds found; kinds asked of the AI | IN USE |
| `maskSsnLastFour` | `TRP` | `SDDS:377, 546, 566, 892` | last-four SSN from the AI kept or dropped; part of the batch stamp | IN USE |
| `styleOf(kind)` | `TRP` | `SDDS:754` | redaction style stored on the finding (not for vision) | IN USE |
| `vision().enabled` (default true) | `VisionSettings.java:13` | `SDDS:281`; `SDDS:289,427` passes the settings to the reader | off: no VISION jobs; routed pages still go to the reader / a person | IN USE |
| `vision().ocrThreshold` (default 0.85) | `VisionSettings.java:13` | `SDDS:489` (routing pages that have no stored route) | which pages go to vision | IN USE |
| `documentContext` + PERSON_NAME enabled | `TRP` | `DocumentContext.java:70-72` via `SDDS:227,251,387` | known-names pass | IN USE (other area) |
| Page batch size/overlap (default 20/2) and several pages per AI request | `PageBatchSettings.java:13` | `SPS:150-165,324,333` | batch jobs; overlap set to 0 with one page per request | IN USE |
| `ProcessingPolicyDefaults.AUTO_REDACT_THRESHOLD = 0.80` | `backend/securedoc-application/src/main/java/com/securedoc/platform/application/policy/ProcessingPolicyDefaults.java` | nowhere (`git grep -n "ProcessingPolicyDefaults\|AUTO_REDACT_THRESHOLD"` finds only its own file, in main and tests) | none | NOT CALLED / DUPLICATE of `TRP:141` | **Removed in 0143.**
| `securedoc.worker.enabled` (false) | `backend/securedoc-api/src/main/resources/application.yml:333-334` | `Cfg:1780` | the ProcessingWorker bean exists only when true | DOES NOTHING in practice (see clean-up) |
| `secondCheck` | `TRP` | not read in detection (only admin, compliance and history) | n/a here | not in this area |

### Connections to the observed defects

- **D3** (masked card "XXXXXXXXXXXX1005" flagged as card by vision at 75%). This area takes every vision item of an enabled kind as a finding, with only a kind and a box (`VF:97-107`). It has no value to check against Luhn or a mask, and nothing compares it with the OCR text inside the box. The fixed 0.75 (`VF:47`) is below 0.80 (`SDDS:760`), so it went to Review, not to automatic redaction. The cause is in the vision reader's prompt/answer (other area). Orchestration has no check that could reject it (owner point 4 missing).
- **D7** ("Servicing Reference 6011…" card at 60%; "Form Reference 123-45-6789" SSN at 70%, twice). Orchestration only routes these. Neither score reaches 0.80, so both stay DETECTED (`SDDS:760`) and go to Review. Possible caps in this area: format contradicts → ≤0.50 (`FECP:206`); AI alone → ≤0.75 (`SDDS:634`); plausibility hold → ≤0.75 (`SDDS:925`). The exact 0.60/0.70 values come from the rule detector or plausibility policy (other areas); unsure which. "Twice" may be one value placed at two places (`VP:136-143`, `SDDS:952-967`) or on two pages. Unsure without the run data. Two candidates of the same kind and the same characters would have merged (`SDDS:1262-1279`), so they had different ranges. Under owner point 2, a value that fails Luhn and has a business label ("Servicing/Form Reference") should be dismissed, not routed. Nothing here uses the label to lower the score to "not sensitive". **Fixed in 0130** in the rule reader and the AI-path check.
- **D8** (credit score 768 twice: vision 0.75 tight box + text 0.50 row-wide box). The 0.50 row-wide box matches the OCR guard's review signal: `REVIEW_SIGNAL_CONFIDENCE = 0.50` (`OcrSensitiveFieldSafetyPolicy.java:42,194-194,213-214`). It is placed at the label's field area, up to 45% of the page wide (`FP:274-279,287-301`). Its text offsets are 0,0. In `VisionFindings.merge` the two are the same kind, but the row box is more than 10× the tight box. `samePlace` returns 0 when `larger > MAX_AREA_RATIO * smaller` (`VF:58,327`), so they stay two findings. The rule was made so that a huge box never widens a finding that is redacted without a person (`VisionFindingsTest.aBoxOverHalfThePageNeverWidens…`). Both are under 0.80, so both go to Review. Had they merged, the result would be 0.75+0.05 = 0.80 (`VF:376-379`), which is auto-confirmed at the default threshold, with a row-wide box.
- **D10** (driver's licence scans):
  1. (Removed in 0163; as found at the time:) `GROUP_INCOMPLETE` came from `VisionFindings.groupIncomplete`, called from `SDDS.withVision`. The SSN and DOB group was "wanted" whenever both kinds were enabled, whatever the document was. A licence shows a DOB and never an SSN, so every licence page the model read gets an UNREAD_PAGE (score 0.0, no box, `VF:224-228`). That is always Review. The reason was stored only as detector version and placement reason "GROUP_INCOMPLETE". The generic screen text is in the UI (other area).
  2. DOB scored 0.00-0.45: on an OCR page the score is the lower of the reader's score and the average OCR word confidence (`SDDS:1308-1322`, `FLM:85-99`). Poor OCR on the card's DOB pulls it below 0.80, down to 0.
  3. Vision bank/routing numbers on a licence: accepted as findings without a document-type or label check (`VF:97-115`). At 0.75 they go to Review. **0147 (D16):** dropped when the page has no bank words (`VF:137-162`).
  4. "Member Number 34393009454" as a bank account at 0.70: the value comes from the rules/OCR reader (other area). Orchestration never removes the case's own field values. `loadDetecting` reads the package only for its status (`SDDS:516-521`). No case-field or identifier data reaches `findOnPages` (search: `git grep -n -i "casefield\|identifier" -- backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection` finds only plausibility-policy SSN labels). Owner point 6 is not done. **0130:** done for exact spans. **0147 (D14, D15):** the v4 test still showed it (member number read "148936221 30", 61%; contract number, 70%): exact-span matching failed on OCR text. Now loose (`CaseValuePlaces`) on every path, and no account or routing number without bank words.
  5. UNREAD_PAGE `final-check` comes from `FinalPatternCheck.java:51` during the REDACT trial run (`SPS:740`). It is not in this area.
- **D11** (co-purchaser SSN/DOB in a table row found only by vision at 0.75). OCR text missed it, so there is no text candidate to merge with. The vision candidate stays alone at the fixed 0.75 (`VF:47`), below 0.80, so it goes to Review. Nothing in this area lifts a vision-only finding: no row label, no OCR text check. Owner point 7 is not done here.
- **D12** (Indiana licence rejected by `OptInPatternDetector.plausibleLicense`): not in this area.
- **Typed values auto-redacted (works)**: AI+rules agreement gives max+0.05 (`SDDS:1188-1192`). The PDF text has a box (`SDDS:1299-1304`). Score ≥ 0.80 → CONFIRMED (`SDDS:771-776`).

### Delete / clean-up candidates

- **`ProcessingPolicyDefaults`**: NOT CALLED. `git grep -n "ProcessingPolicyDefaults\|AUTO_REDACT_THRESHOLD"` (whole repo) finds only `ProcessingPolicyDefaults.java` itself. DUPLICATE of the 0.80 at `TRP:141` (also `TRP:149`). **Removed in 0143.**
- **`ProcessingWorkCoordinator` (+ `ProcessingWorker`)**: NOT CALLED in practice.
  - The worker bean needs `securedoc.worker.enabled=true` (`Cfg:1779-1785`). It is `false` in `application.yml:325-326`, and no other config sets it (`git grep -n "securedoc.worker.enabled"` finds only `Cfg:1780`).
  - `pollAndProcess` has no caller (`git grep -n "pollAndProcess"` finds only `ProcessingWorker.java:28,51` and `docs/work/0022-failure-inventory.md:501`, which calls it a "dead path").
  - No tests (search `git grep -l "ProcessingWorkCoordinator\|ProcessingWorker" -- '*Test*.java'`: none).
  - It is also OUT OF DATE: it calls `execute` inline and redacts only on `requiresRedaction` (`PWC:119-138`), which bypasses the staged gate and the task-0119 review stop.
- **`DetectSensitiveDataResult.requiresRedaction` / `overallDecision` / `findingsByType`**: DOES NOTHING in the live flow. `SPS:704` drops the return value. The only reader is `PWC:123-130` (dead). Search: `git grep -n "DetectSensitiveDataResult\|overallDecision()\|requiresRedaction()" -- 'backend/*/src/main/*'`.
- **`FindingReviewService` + `FindingReviewController` (`/api/v1/findings/{id}/confirm|dismiss|bounding-box`)**:
  - Reachable by API, but no UI screen calls them. `client.ts` defines `confirmFinding`, `dismissFinding` and `updateFindingBoundingBox`, but no file in `frontend/securedoc-ui/src` other than `client.ts` uses them (`grep -rn "confirmFinding\|dismissFinding\|updateFindingBoundingBox" src`). No scripts or test-tools call them. The three client methods were removed in 0143; the endpoints stay.
  - Tests: only `AuthorizationEndpointContractTest:25-27` (capability annotations).
  - DUPLICATE of `FocRS.execute` (`FocRS:180-236`), which the UI uses. It is weaker than that one; see S2.
- **`FindingReviewCommand`**: NOT CALLED. `git grep -n "\bFindingReviewCommand\b"` finds only its own file. **Removed in 0143.**
- **`Finding.updateLocation` (`Finding:220-224`), `Finding.isActionable` (`Finding:276-278`), `EvidenceRecord.hasReason`**: NOT CALLED in main or test (`git grep -n "\.updateLocation(\|\.isActionable(\|\.hasReason("`: no hits outside the domain files).
- **`FindingPlacement.How.GENEROUS_COVER` (`FPl:52`)**: DOES NOTHING. Nothing produces it. `git grep -n "GENEROUS_COVER"` finds only the enum and the column comment in `090-schema-comments.xml:157`.
- **The `SDDS` constructors without checksum/vision (`SDDS:131-165`) and the `vision == null` branches (`SDDS:396-397, 1347-1352`)**: production always wires both (`Cfg:980-990`). These are test-only paths (unsure whether any test still uses them; `git grep "new SensitiveDataDetectionService"` in main finds only `Cfg:980`).
- **Class comment "Deterministic recognizers run in parallel" (`SDDS:86`)**: OUT OF DATE. The calls are sequential (`SDDS:547-564`). **Fixed in 0143.**
- **`DetectSensitiveDataUseCase` javadoc "Reads the EXTRACTED_TEXT artifact, runs deterministic detection rules"** (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/port/in/DetectSensitiveDataUseCase.java:12-16`): OUT OF DATE. It now reads the original PDF's positional text (`SDDS:1339-1360`) and runs the AI too. **Fixed in 0143.**

### Suspect bugs or gaps

- **S1. OCR "unsure field" signals can be auto-redacted at a low threshold.** They are meant to always go to a person ("It still goes to a person", `FP:262-264`; "force Manual Review", `OcrSensitiveFieldSafetyPolicy.java:196-199`). But only their score decides: they are fixed at 0.50 (`OcrSensitiveFieldSafetyPolicy.java:42`), and most get a box (`FP:266-280`). An admin may set the threshold to 0.50 (`BusinessAdminConfigurationService.java:49`), and then `SDDS:760` auto-confirms them. The same happens at the Light preset (0.70) to AI-alone (0.75), plausibility-hold (0.75) and every vision-only finding (0.75). The placement reason is never read for routing.
- **S2. `FindingReviewService.confirm` has none of the Review safeguards.** It does not require a box (compare `FocRS:210-212`), does not refuse UNREAD_PAGE (compare `FocRS:198-201`), does not use the decide-once save (`FocRS:175-177` vs `FRS:66,85`), and does not resume the case. An API caller with a review task could confirm an unlocated finding or a page check through `/api/v1/findings/{id}/confirm` (`FindingReviewController:47-66`).
- **S3. GROUP_INCOMPLETE ignores the document type** (the check was removed in 0163). Every ID card or licence page sends the case to Review (D10). It conflicts with the owner target of at most 1-2 of 24 cases to Review, and with owner point 5 (known ID-card layout). **0131: fixed** (LV-070); **0163: removed**.
- **S4. Box-only text candidates on pages two batches share are not merged.** OCR field-area review signals have text offsets 0,0 and a box. `PBF.Candidate.unlocated()` is false (it has a box). `samePlace` compares character ranges (`PBF:48-52`), and [0,0) never overlaps [0,0). So the same signal from two batches is kept twice. `VisionFindings.merge` only merges `others` into the text list (`VF:295-310`), never text with text. This happens only when the batches share pages (overlap > 0 and several pages per AI request, `SPS:160-164`). It is not covered by `PageBatchesEqualWholeDocumentTest` (that test uses real PDF text and does not prove OCR guard signals; unsure).
- **S5. A merge can push a vision box to auto-redaction.** On a join of the same kind across paths, the score is max+0.05 (`VF:376-379`). A vision 0.75 that joins a text finding at 0.75 to 0.79 reaches 0.80 and is auto-confirmed with the union box. This is intended "agreement between readers" (owner point 1), but the 10× area limit is the only guard against a too-large union.
- **S6. One value, one finding is not met across text and vision.** The 10× area-ratio rule keeps a tight vision box and a row-wide text box of the same value separate (D8, `VF:327`). Text findings without a box never merge with vision at all (`VF:319`). Both go to Review separately, against owner point 3. **0131: fixed for boxed findings** (LV-071).
- **S7. No exclusion of the case's own field values anywhere in the orchestration** (owner point 6; D10 member number). See D10 item 4 for the search. **Fixed in 0130** for the text paths. **0147:** loose matching, and the vision path and final check too (LV-064 note; LV-237, LV-238).
- **S8. Vision-only findings cannot reach automatic redaction at the default threshold, by design** (`VF:47`). On scans where OCR misses a table row (D11), every true value goes to Review. Owner points 4 and 7 (vision sanity, row label lifts the score) have no hook in `withVision` (`SDDS:419-458`). **0131:** a vision value in its own labelled field, checked against the OCR words in its box, gets 0.90 (LV-067).
- **S9. The document is set to REDACTING even when findings remain DETECTED** (`SDDS:804-805`). This is intended per the comment. A DETECTED finding is what holds the case, via `hasDetectedFindings` (`TPPS:164-168`). Noted because `PolicyDecision` (`SDDS:797-799`) is computed but not used by the live flow.

### Files read (every file, with line count)

Main code (read in full unless noted):
- `backend/securedoc-application/src/main/java/com/securedoc/platform/application/detection/service/SensitiveDataDetectionService.java` (1279)
- `.../detection/service/PageBatchFindings.java` (210)
- `.../detection/service/FindingPlacements.java` (116)
- `.../detection/service/FindingLocationMapper.java` (106)
- `.../detection/service/ValuePlaces.java` (79)
- `.../detection/service/VisionFindings.java` (294), for the merge rules
- `.../detection/service/FindingEvidenceConfidencePolicy.java` (25)
- `.../detection/service/DocumentContext.java` (236), lines 1-90 only, to check for case-field use
- `.../detection/service/OcrSensitiveFieldSafetyPolicy.java` (639), constants and lines 155-200 only (review-signal scores)
- `.../detection/command/DetectSensitiveDataCommand.java` (32)
- `.../detection/result/DetectSensitiveDataResult.java` (40)
- `.../port/in/DetectSensitiveDataUseCase.java` (61)
- `.../policy/ProcessingPolicyDefaults.java` (11)
- `.../processing/service/StagedProcessingService.java` (1059), lines 60-938 in full; 938-1059 searched for detection/review (none)
- `.../processing/service/TriggerPackageProcessingService.java` (299), lines 160-220 (review gate)
- `.../review/service/FindingReviewService.java` (148)
- `.../review/service/FocusedReviewService.java`, lines 170-330 (resolve, page check, review reason)
- `.../review/command/*.java`: AssignReviewTaskCommand (27), CompleteReviewTaskCommand (30), ConfirmFindingCommand (36), CreateReviewTaskCommand (27), DismissFindingCommand (36), FindingReviewCommand (36), ResolveReviewItemCommand (40), StartReviewTaskCommand (27), UpdateFindingBoundingBoxCommand (48)
- `backend/securedoc-worker/src/main/java/com/securedoc/platform/worker/processing/ProcessingWorkCoordinator.java` (147)
- `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/FindingReviewController.java` (113)
- `backend/securedoc-api/src/main/java/com/securedoc/platform/api/controller/ReviewPageCheckController.java` (83)
- `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/finding/`: Finding.java (279), FindingLocation.java (93), FindingOrigin.java (69), FindingPlacement.java (108), FindingStatus.java (22), DetectionPath.java (13), DetectorSource.java (33), EvidenceRecord.java (34), AiModel.java (53)
- Spot reads: `TenantRedactionPolicy.java` (defaults, 139-150), `ReviewMode.java`, `RedactionCatalog.java:67-107`, `PolicyPreset.java:24-33`, `BusinessAdminConfigurationService.java:49-50`, `ApplicationServiceConfig.java:966-995,1771-1797`, `application.yml:239-254,318-323`, `DocumentRedactionService.java:521-541`, `frontend/securedoc-ui/src/api/client.ts:908-933,1030-1060`

Tests (class name and what each asserts, read at that level):
- `VisionFindingsTest` (220): box merge rules, area-ratio guard, unlocated never merged, vision-only below threshold, unread pages, group incomplete, file round trip
- `FindingPlacementSteps0105Test` (121): ValuePlaces, field area, unsure-field placement, reader, model box plausibility
- `PageBatchPlacement0105Test` (37): placement survives the batch file
- `FindingPlacement0105Test` (66): a person's placing is recorded only when the box changes
- `ReviewPageCheckTest` (179): page check rules
- `UnplacedFindingHoldsTheCaseTest`: an unplaced finding holds the case
- `VisionDetectionTest` (493): routing, jobs = whole document, last four, signatures, unread pages to a person, policy change, routing threshold
- `PageBatchesEqualWholeDocumentTest` (493): batches equal the whole document, policy change, missing batch
- `StagedPipelinePostgresTest` (1223): jobs, gates, Review routing, vision gathering, claims, outage
- `LabelFreeDetectionHardSetTest` (394): every finding's status matches its score against the threshold; decoys never auto-covered
- `OptInPatternKindsDetectionTest` (503): confidence rule, REVIEW_ALL, ITIN over SSN, names always reviewed
- `NoRedactedValueSavedTest` (520): no value saved anywhere
- `AuthorizationEndpointContractTest`: FindingReviewController capabilities only
- No tests found for `aiAloneGoesToAPerson`, `mergeEvidence`, `FindingReviewService`, `ProcessingWorkCoordinator` or `ProcessingPolicyDefaults`.
