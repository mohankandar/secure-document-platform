# Check 1, box 2, behaviour step: the label rules are built in (report)

Orders: owner decisions 11:30-11:36 (map approved, 4 deletions, the kept-list); design chat 11:37 (order: box 2's behaviour step, proven on the replay) and 12:02 (go). Map: queue `docs/check1-map.md` §3-§6. Branch `feature/check1-box2`, from `feature/check1-phase1` 402cf8c8.

## What changed

Box 2's 18 detection switches are gone. Their behaviour is now always on, as it was in the named baseline (402cf8c8 with the a20 candidate profile plus label-grammar and label-phrase-head on). Nothing else changes behaviour.

- **Built in, one way each** (no setting, no setter, no start-up line entry):
  - the label grammar in the find step, and the phrase head outside it (the final and second checks);
  - the misread "#" or "No" after a label abbreviation ("SSNE", "SSNNO"), and a label word joined by hyphens read as its parts (`PageWords`);
  - the place rules: near-label-after, near-label-before, wrapped-label with its stray-letter and upright-only parts, a date of birth's own place (with header-in-its-own-cell and the vision side's own place), the misread label in running text;
  - spent labels: the find step's spent label, spent only by a value near it; the final check reads the page before as the original;
  - the field word after a label ("DL State"), two marks after a field label ("SSN#:") as one delimiter, and an AI date of birth on a card row.
- **Deleted (owner 11:30):** label-grammar-modifier-aside (row 2) and label-misread-table, with the language packs' `label-misread-*` keys, `KindLabels.misread` and `MisreadTableTest`. The start-up guard `requireCheckOneProfile` goes too: there is no profile left to refuse.
- `DetectionSettings` 58 → 40 settings; `OperationsLogLines`' start-up line loses the 18 names (`TaskC3DetectionSettingsTest` asserts each is absent). **B: the five-set check must stop reading `labelGrammar=`, `labelPhraseHead=` and the other 16 from the start-up line.**
- C's census, stale comments fixed: `SensitiveDataDetectionService`'s auto-confirm comment now says the reason code decides, not the score; the ssn-named-kind-quote field points at `namedKindOutcome`.
- `PageReplayTool` loses `REPLAY_DOB_PLACE` and `REPLAY_NEAR_MISS_PROSE`.
- Maps: `01-detection/01-rules.md` and `05-redaction.md` say "built in" for each rule; `14-build-ci-tools.md` loses the replay setting. check-refs: 0 broken.

## Test changes (stated)

- **Removed, off-only** (they tested the switch off): `HyphenLabelWordsTest.offMobileClaimsItAsBefore`, `LabelFieldWordTest.offTheStateCaptionLabelsThePhoneAsBefore`, `Task0325DateOfBirthPlaceTest.offTheSentencesBornStillHeadsTheColumnAsBefore`, `Task0396NearMissProseTest.offTheSentencesMisreadLabelSendsTheSigningDateToAPerson`, `WrappedLabelStrayLetterTest.offTheStrayLetterStopsWrappedLabelAsBefore`, `WrappedLabelUprightOnlyTest.offTheTurnedCodeTakesSavingsAsBefore`, `FieldLabelDoubleMarkTest.offACoveredSsnAfterTwoMarksStillAsksAPerson`, `CardRowDateDetectionTest.offTheAisDateOfBirthOnTheCardRowGoesToAPersonAsBefore`, `SpentLabelTest`'s off lines, `CheckOnePhaseOneTest`'s misread-table tests and its start-up guard test, and all of `MisreadTableTest`. "Off" lines inside other tests are removed.
- **Comparisons with "switch off" replaced by the real outcome.** Each value below was read on this branch and on 402cf8c8 with the box-2 switches on (a throwaway probe test, deleted after). All 11 agree.
  - `CheckOnePhaseOneTest`: outside the find step "Account Ref." over a number gives nothing; "2047118273 Account Ref." is covered (no grammar there); "SSNE 412-…" is covered. In the find step, "Account number Member number" is covered, "Account  Ref." (two columns) and "Account / Ref" go to a person, and "Account\nRef" gives nothing (the reference right above labels it). Without word places the find step keeps a person (no grammar) and outside it the phrase head frees.
  - `CheckOneLabelCausesTest`: a licence-like value under "Contract No." on a page naming a licence goes to a person (it was "dropped" with the box-2 switches off); "Acct. No. <n>" covers the number beside it; "Routing Account" sends both kinds to a person; "Card Ref" over a passing card goes to a person.
  - Application tests (`Task0387CvvFarLeftLabelTest`, `WrappedLabelStrayLetterTest`, `WrappedLabelUprightOnlyTest`): off==on comparisons became the outcomes (DROP/OTHER_LABEL, COVER "Bank routing", DROP/NO_LABEL, a cover).
- **Changed because a rule is now always on (C to look):**
  - `OwnLabelRuleEvaluateTest.twoLabels` uses "SSN / Ref" (still TWO_LABELS_CLAIM). New `onePhraseIsNamedByItsLastWord`: "SSN Ref" is OTHER_LABEL_CLAIMS, since the phrase head is always on outside the find step.
  - `Task0177IdCardLabelsTest.aLabelAboveAnotherColumnDoesNotLabelTheValue` is now `aValueStartingItsLineTakesItsOwnLabelEndingTheLineAbove` and expects COVER "DOB": wrapped-label takes "DOB" ending the line above. Task 0177's test assumed wrapped-label off. The named baseline has it on, so this is today's behaviour, and 0177's intent (a label above another column does not label the value) is given up on purpose. C's look 12:20 accepted it; the test comment says plainly that the wrapped label has no column limit. A column limit would be a box-2 behaviour change with its own replay line: an open item for the design chat.

## Proof

**Replay** (`queue/docs/check1-map/replay_compare.sh`, the rules reader of two builds on every recorded page, scored with key truth):

- Old: 402cf8c8 (lv-a-p1b) with the named profile set by reflection (24 setters, label-grammar added to the tool's profile). New: this branch (10 setters left; the 14 box-2 ones print ABSENT, as they should).
- **In the find step: 3267 pages, 4325 readings, 0 errors. 0 changes; 0 true values freed (H1); 0 new covers that are not true (H2).** Sanity, old against the recorded a20 rounds: 376 same, 10 different.
- **Outside the find step** (`RC_STEP=outside`, new in the tool: as the final and second checks read): **4325 readings, 0 changes, H1 0, H2 0.** Sanity 378 same, 8 different.
- Only the rules reader replays: the vision path's date-of-birth place and the AI-date-on-a-card-row rule are held by their tests, and by B's five sets._DOB_PLACE` and `REPLAY_NEAR_MISS_PROSE`.

**Tests** (`backend`, offline, dev-build):

- `mvn -o -Pdev-build test -Dmaven.install.skip=true -fae`: domain 238, application 1534, scan bridge 149, infrastructure 646 (132 skipped), all 0 failures. API 1718: **1 failure**, `SpentLabelTest.aLabelOwningAValueOnItsRowLabelsNoOtherRow`, which still asserted the switch-off result. Converted like the others (the off lines are gone, and the on result is kept).
- `mvn -o -Pdev-build -pl securedoc-api -am test -Dmaven.install.skip=true` after the fix and the comment edits: domain 238, application 1534, infrastructure 646, **API 1718 (229 skipped), 0 failures. BUILD SUCCESS.**
- `python docs/architecture/maps/check-refs.py .`: 7591 references, **0 broken**.

## Kept-list

Each never-again case of box 2 (B's `kept-list.md`), and each ⚑ row of the map (§3) that this step builds in, with what holds it. The replay line for every row is the two 0-change compares above (each case listed has a recorded page). The harness runs again in B's five sets.

| Case or ⚑ row | Held by (test) | Replay | Tick |
|---|---|---|---|
| NA-0033 licence before its label (ts1w-33) | harness (B's sets) | recorded, 0 changes | ✓ |
| NA-0035 unlabelled DOB dropped by the labeller (ts1w-02) | harness (B's sets) | recorded, 0 changes | ✓ |
| NA-0046 CVV under "Security code" | `Task0387CvvFarLeftLabelTest` | recorded, 0 changes | ✓ |
| NA-0047 account after a wrapped "account" | `Task0387WrappedLabelTest` | recorded, 0 changes | ✓ |
| NA-0048 account under "Acct #" (fs1w-12) | `Task0368NearLabelAfterTest` (the rule), harness | recorded, 0 changes | ✓ |
| NA-0053 licence read one character off (ts1w-29) | `CheckOneLabelCausesTest.aLicenceReadOneCharacterOffGoesToAPersonNeverCovered` (trial switch stays) | recorded, 0 changes | ✓ |
| ⚑ label-phrase-head (TWO_LABELS wrong covers) | `CheckOneLabelCausesTest.anAccountRefIsAReferenceNotABankAccount`, `CheckOnePhaseOneTest.outsideTheFindStepThePhraseHeadStillFreesAReference`, `OwnLabelRuleEvaluateTest.onePhraseIsNamedByItsLastWord` | 0 changes (outside) | ✓ |
| ⚑ label-hash-misread (5 SSNs) | `CheckOneLabelCausesTest.ssnHashReadAsALetterLabelsTheSsn`, `onlyAVowelFreeLabelAbbreviationIsRead` | 0 changes | ✓ |
| ⚑ hyphen-label-words (1 SSN) | `HyphenLabelWordsTest` | 0 changes | ✓ |
| ⚑ near-label-before (9 lost) | `Task0387CvvFarLeftLabelTest` | 0 changes | ✓ |
| ⚑ near-label-after (8 lost) | `Task0368NearLabelAfterTest` | 0 changes | ✓ |
| ⚑ wrapped-label (2 lost) | `Task0387WrappedLabelTest`, `Task0177IdCardLabelsTest.aValueStartingItsLineTakesItsOwnLabelEndingTheLineAbove` | 0 changes | ✓ |
| ⚑ wrapped-label-stray-letter | `WrappedLabelStrayLetterTest` | 0 changes | ✓ |
| wrapped-label-upright-only (0; holds ts1w-13) | `WrappedLabelUprightOnlyTest` | 0 changes | ✓ |
| ⚑ spent-label-near (2 lost) | `CheckOneLabelCausesTest.aRoutingNumberInTheOtherColumnDoesNotSpendTheAccountLabel` | 0 changes | ✓ |
| spent-label (find step and page before) | `SpentLabelTest`, `FinalCheckPageBeforeOriginalTest` | 0 changes (find step); the page-before part is the final check's, held by its test | ✓ |
| ⚑ label-field-word (2 wrong covers) | `LabelFieldWordTest` | 0 changes | ✓ |
| date-of-birth-place | `Task0325DateOfBirthPlaceTest` | 0 changes | ✓ |
| ⚑ near-miss-prose (1 look-alike) | `Task0396NearMissProseTest` | 0 changes | ✓ |
| field-label-double-mark (not measured) | `FieldLabelDoubleMarkTest` | not on the rules replay (OCR field guard) | ✓ by test |
| card-row-date (not measured) | `CardRowDateDetectionTest`, `CardRowDatesTest` | not on the rules replay (AI path) | ✓ by test |
| label-grammar (core) | `CheckOnePhaseOneTest` | 0 changes (find step) | ✓ |

No row is unticked.

## Not in this step

- The rename and move of box 2 (after B's five sets), the score-place fixes (§8.2), the dead-code deletes (§8.1, `otherLabelWords` already dead), the duplicates (§8.3), the trials (§8.4) and the card rule (§8.5).
- History comments outside the lines this step touches stay for the rename step (C's census: OwnLabelRule 151 lines).

No other product's name or behaviour in code.
