# Report 0163: decide by the rule, not a number (orchestration and vision findings)

Date: 2026-12-01
Branch: `feature/0163-rule-not-number`, from `origin/next` `63e9483c`; B's 0162 evaluator merged in (`898adcfa`, `caeb28fa`).
Outcome: **DONE.** Items 2 to 6 built and tested; merged into `next` after 0162, under the merge slot. Item 9 (benchmark) is for B or an owner-run, together with 0165.

## Plan check (QUEUE-A, 19:14)
The places named in the task were checked at `63e9483c`. Two questions were written, and the work went on with the first answer:
- **Q1.** The vision model's SSN taken as an ITIN, or its government ID taken as a passport, because the entity turned the model's own kind off: **a person decides** (`KIND_UNSURE`), not dropped.
- **Q2.** A strong label with a blank OCR value (no verified blackout) **still goes to a person** (`LABEL_WITHOUT_VALUE`, as before). The page's words can't tell a blank field from ink OCR could not read. This changes once 0164 gives ink-in-the-field evidence. DET-21 asks for "nothing for the blank"; that half is not done.

**Design chat, 19:52 (within the owner's 19:04 decisions): Q1 yes, as built. Q2 yes for now, but it must not stay:** once 0164 gives ink-in-the-field evidence, E6 applies before the 7c PR. Marks after a label that can't be read go to a person (`UNREADABLE_AFTER_LABEL`); a truly blank field gives nothing. That is a follow-up for A after 0164.

## What changed
### Item 2 (D1): the rule decides, not the score
- `SensitiveDataDetectionService.autoConfirms`: covered automatically when review mode is "uncertain only", the kind is not always reviewed (names), there is a box, and **the placement names no reason for a person**. The score is no longer compared with the entity's auto-redact threshold. The threshold stays stored, unused; scores stay numbers in the logs and on the finding.
- The rule's decision rides on the placement: `FindingPlacement` gains `labelWords` and `decided(reason, words)`. A reason the placement already had (an implausible box, an unsettled OCR field) is never overwritten by a COVER.
- **Migration 103** `findings.label_words` (VARCHAR 120, remark in the changelog): the label phrase as printed, never a value. The reason code goes to the existing `person_reason`. Both travel through the page-batch files (a fifth part of the encoded placement; four-part text written before still reads).
- Review API item: `reasonCode` and `labelWords` (`ReviewItemSummary`, `FocusedReviewController.ReviewItemResponse`). The review reason no longer reads the threshold: a placement reason gives `LOW_CONFIDENCE`, as the screen expects until round 8.
- The AI-alone cap (`aiAloneGoesToAPerson`) is removed.
- `ReviewMode` and "names always reviewed" are unchanged.

### Item 3 (D2, E1): AI and vision only propose
- **AI values:** each value placed on the page is decided by `OwnLabelRule.evaluate` at its place (`byRule`). Outcomes:
  - COVER: kept with no reason.
  - PERSON: kept with the reason and the label words.
  - DROP: not saved, counted as `semanticDroppedByRule` in `FINDING_EVIDENCE_SUMMARY`.
- **Merges:** in `mergeEvidence` the reader that sends a value to a person wins (fail closed). `itinWinsOverSsn` keeps the reason.
- **Vision boxes:** `VisionFindings.decide` passes the page's words at the box to the rule.
  - Own label and valid shape: covered.
  - Own label beside the box, but no digit in the box's words: `BOX_WORDS_NOT_KIND`. The box is misplaced and the person draws it (DET-17, the v6b date of birth on a first name). With digits: `SHAPE_NOT_VALID`, a misread value.
  - A person decides (`CHARACTERS_UNSURE`, or `NO_OWN_LABEL` for signature and face) when no page words are known, the box has no words, its words are read unclearly (mean under 0.6), or it is a picture kind.
  - Dropped: neither own label nor valid shape, read clearly; a masked value; 0147's future or issue/expiry date of birth; a box whose words are a date, for any kind but date of birth. That last drop also applies on handwriting pages now (audit bug 7, 0161 M20).
  - A check-line item is never dropped.
- The old score function (`VisionFindings.evidence`) stays only for the final check's `holdsNoValue` (task 0165).

### Item 4 (D5, E6)
- `VisionFindings.groupIncomplete` (GROUP_INCOMPLETE) and `ssnPlausible` (V30 to V34) are removed. Rows stored with GROUP_INCOMPLETE stay readable.
- The page check that stays is the OCR field guard's unsettled field after a strong label. New findings carry the reason `UNREADABLE_AFTER_LABEL`; rows saved before keep `OCR_FIELD_UNSURE`.

### Item 5 (E11)
- A vision finding over a covered value of its kind merges into it, as before.
- Two kinds of different families at one place stay one finding (text kind) and go to a person, `KINDS_DISAGREE` (replaces V38's "text kind wins").
- On a merge, a reason about the place gives way to the other reader's own placement. A reason about the kind (`KIND_UNSURE`, `KINDS_DISAGREE`) never does.

### Item 6: audit bugs (REGISTER LV-252 to LV-255)
1. A same-reader merge keeps that reader's version, so `;label=OWN` survives (0160 O21).
2. A placement that asks for a person is never auto-confirmed (`MODEL_BOX_IMPLAUSIBLE`, 0160 V12).
3. The kind fallback with the model's own kind turned off goes to a person, `KIND_UNSURE` (0160 V14). The text path was checked: it never covers a kind turned off.
4. ITIN was added to the case's-own-value drop, on the vision path and on the text path (0160 V23; `itinWinsOverSsn` runs before that drop on the text path).

### Item 7 (D6)
- One open finding still holds the whole case. Nothing was changed there.

## Tests
New or changed, with scenario ids:
- `AutoConfirm0163Test` (4):
  - a placement for a person is never covered (bug 2);
  - the rule decides, not the score (DET-05, DET-06);
  - names and review-all still hold;
  - the decision survives the batch files.
- `VisionFindingsTest`:
  - `aVisionFindingOverACoveredValueOfItsKindMergesIntoIt` (DET-16);
  - `anotherKindAtTheSamePlaceGoesToAPerson` (E11);
  - `aReasonForAPersonStaysUnlessTheOtherReaderPlacedTheValue`;
  - the other-kind case of `differentPlacesPagesAndKindsStayTheirOwnFindings` now expects `KINDS_DISAGREE`.
- `ScannedPages0131Test`:
  - `aVisionBoxOverALabelledValidValueIsCovered` (DET-05);
  - `aBoxBesideItsLabelThatHoldsNoValueOfItsKindIsForAPersonToDraw` (DET-17);
  - `anUnlabelledValueInAVisionBoxIsDecidedByTheStrengthOfItsShape` (DET-06);
  - `aBoxWithNoWordsGoesToAPerson`;
  - `anItinOverTheCasesOwnValueIsDroppedOnTheVisionPath` (bug 4, DET-13);
  - `aKindTheEntityTurnedOffIsNeverCoveredAsTheKindItCantBeToldFrom` (bug 3, DET-13).
- `VisionDetectionTest.anSsnWithoutADateOfBirthNoLongerHoldsItsPage` (item 4). **Fails on the old code** (page 2 held GROUP_INCOMPLETE).
- `DetectionScoring0130Test`:
  - `twoReadingsOfOneLabelledValueByTheSameAiKeepItsOwnLabel` (bug 1, DET-05). **Fails on the old code.**
  - `anUnlabelledAiValueIsDecidedByTheStrengthOfItsShape` (DET-06).
- `FindingPlacementSteps0105Test`: the unsettled field says `UNREADABLE_AFTER_LABEL` (DET-21).

**Old tests changed for the new rule (said here, as the rules ask):**
- `VisionFindingsTest`: the GROUP_INCOMPLETE test was removed with the check.
- `ScannedPages0131Test`:
  - the D10 GROUP_INCOMPLETE test was removed with the check;
  - `aValidOrDamagedValueInItsOwnLabelledFieldReachesTheThresholdAndAnUnlabelledOneWaits` became `aValueInItsOwnLabelledFieldIsDecidedByTheRule`, which asserts reasons, not scores;
  - `bankContextAndTheCasesOwnValuesOnTheVisionPath`: "Member Number" is now a label of something else, and an unlabelled account is dropped (D3, D4);
  - `bankNumbersOverANameOrADate…`: an unsure date under a routing box is dropped also on a handwriting page (bug 7).
- `DetectionScoring0130Test`:
  - `aLabelOnTheLineAboveStillGoesToAPerson` became `aLabelOnTheLineAboveIsItsOwnLabel` (D4: covered);
  - `aKindWithoutAFormatCheckStillGoesToAPerson` became `aLabelledAccountNumberIsCoveredThoughItHasNoCheckDigit` (D1).
- `LabelFreeDetectionHardSetTest` and `OptInPatternKindsDetectionTest`: "confirmed exactly when the score is at least 0.80" became "confirmed exactly when the placement names no reason".
- `PageBatchesEqualWholeDocumentTest`: the document's only dates of birth are labelled at the foot of the page before.
  - The AI only proposes, and the rule looks for the label on the value's own page (D4), so these dates are no finding. On 0162 alone they went to a person.
  - The test now asserts no finding with and without shared pages. The policy-change case uses SSN instead.
  - Asked as Q3 (QUEUE-A 20:14): should a label at the foot of the previous page count?
  - **Design chat 20:45:** yes, narrowly, in B's task 0167 after 0162. The last label on a page owns the first value of its kind at the top of the next page; a label right after the value on its row, with only filler between, owns it. No change in 0163; this test changes again with 0167.

**Seen on the evaluator while coding (reported to B in QUEUE-B 19:42):**
- **ITIN label read as SSN.** "ITIN" is found as an SSN label, so for kind ITIN it is a label of something else and the value is dropped. That is a leak with SSN off and ITIN on.
- **OCR noise.** The `|` and `_` around 0131's split SSN made its shape fail. **Fixed by B in 0162** (`b4d1c757`): it is covered again, and `ScannedPages0131Test.aValueInItsOwnLabelledFieldIsDecidedByTheRule` says so (changed after the merge of `next` at `45643e66`).
- **Gap on a row.** A label-to-value gap of 0.12 of the page width finds no label.

## Proof
Pre-merge (§14), merge slot taken 22:59. The branch is `origin/next` `45643e66` (0162 merged) + 0163.
- `cd backend; mvn -o -Pdev-build clean verify` with a throwaway PostgreSQL (`lv-a-0163-pg`, own port, removed afterwards):
  - **First run:** 1 failure. `ScannedPages0131Test.aValueInItsOwnLabelledFieldIsDecidedByTheRule` expected a person for 0131's split SSN. B's later 0162 fix (`b4d1c757`, OCR edge marks) covers it again, so the test now expects covered (`70e9a8a1`).
  - **Second run:** domain 176, application 580, scan bridge 149, infrastructure 295 (2 skipped), API 1171 (8 skipped). 1 failure: `DataDictionaryPostgresTest`, because the committed dictionary was not yet regenerated for migration 103.
- Data dictionary: `scripts\Update-LexaVault-DataDictionary.ps1` (123 tables, every column described; `findings.label_words` added), committed `91972df5`. `DataDictionaryPostgresTest` then passes (3 of 3) against the same throwaway database.
- `cd frontend/securedoc-ui; npm run test:standalone`: 0 failed (auth 10, vocabulary 294, ui-framework 8, oidc-signin 237, tablet 110, a11y 456). No frontend change in 0163.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- On the old code: the new service test and the bug-1 test fail (see Tests).

## Not in this task
- DET-21's "nothing for a truly blank field" (Q2): waits for 0164's ink evidence.
- The Review screen's sentence from `reasonCode` and `labelWords`, and the Admin threshold line: round 8 (design chat).
- The final check on the same rule: task 0165.

No other product's name or behaviour in code.
