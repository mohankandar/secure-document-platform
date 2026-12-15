# Check 1 phase 1: label grammar and misread table (report)

Orders: design chat 15 Dec 08:05, 08:20 and 08:24 (GO with C's 08:20 must and shoulds). Design: `docs/work/check1-phase1-design.md`; C's reviews 08:04 and 08:20. Branch `feature/check1-phase1`, from `fix/check1-label-causes` 4242be98.

## What changed

Three switches, all off by default. They act **only in the find step**: `OwnLabelRule.inFindStep` is set by `SensitiveDataDetectionService` around its search, its batch search, and its vision and completion steps. Anywhere else, the final check and the second check included, labels are read as before (C's must: a lost flag means today's behaviour).

- **`securedoc.detection.label-grammar.enabled`:** a run of label words is one label named by its head.
  - In `OwnLabelRule.evidence`, an own one-word modifier before a rule-out head is freed only when `headOfRun` holds:
    - a bare one-word modifier;
    - printed as one phrase;
    - word spacing (no cell gap, not far right);
    - the head after the value, or over it on a caption line.
  - `afterOnRow` reads the run on after the value (ts1w-57: "Account Ref." after an invoice number).
  - a17's guards are kept, and `LABEL_PHRASE_HEAD_FREED` stays the log.
  - With it on, `label-phrase-head` is not used in the find step. The final check still uses it, so a profile keeps `label-phrase-head` **on** with `label-grammar` (work10e run 1, B 09:51: with it off, the final check held ts1w-58's look-alike and it was covered).
  - That profile is now refused at start (C's look 10:00, option b): `DetectionSettings.requireCheckOneProfile` throws for `labelGrammar=on labelPhraseHead=off`, called in `AssistantConfig` before the detection service is built. Test: `CheckOnePhaseOneTest.labelGrammarWithoutPhraseHeadIsRefusedAtStart`.
- **`securedoc.detection.label-grammar-modifier-aside.enabled`** (row 2, C's should 1): a rule-out word before an own head is set aside. It works only together with `label-grammar`.
- **`securedoc.detection.label-misread-table.enabled`:** the language pack's `label-misread-short`, `-hash` and `-swap`, in every language (en filled; de, es, nl and pt empty, so the rule is off for them).
  - One change per word.
  - It counts only directly before the value on its row, and never on an exact pack word.
  - It is decided as the exact label.
  - It also passes the proposer's `mayBeLabelled`.
  - With it on, `label-hash-misread` keeps only its glued "NO" split.
  - Log `LABEL_MISREAD`.
- Settings, start-up wiring and the operations log line carry the three switches (`TaskC3DetectionSettingsTest` 55 → 58).
- **C's look 09:10, should taken:** `OwnLabelRule.withCovers` (the final check's scope) turns the find step off for its body and puts it back after, so the phase-1 switches never act in a final check even when one is called inside a find step. Test `theFinalChecksScopeInsideAFindStepReadsAsToday` (both scopes nested).
- Map `01-detection/01-rules.md` has two entries. Line references in the maps are moved for the changed files; check-refs: 0 broken.
- **Not built from the design** (stated): no `label-qualifier`, `label-alternative` or `label-of` pack keys. The build uses today's filler words, `onePhrase` (a slash or a word breaks a run) and whole pack phrases ("date of birth", "last four of ssn"), which already match as one unit. The replay shows no "/" or "of" label changed.

## Proof

| Command (from `backend`) | Result |
|---|---|
| `mvn -Pdev-build -pl securedoc-api -am test -Dmaven.install.skip=true -Dtest=CheckOnePhaseOneTest,CheckOneLabelCausesTest,MisreadTableTest,TaskC3DetectionSettingsTest,Task0317LabelTablesTest,FinalCheckCoversTest` | all pass: CheckOnePhaseOneTest 14, MisreadTableTest 3, CheckOneLabelCausesTest 31, TaskC3 2, Task0317 1, FinalCheckCoversTest 1 |
| `mvn -Pdev-build -pl securedoc-api -am test -Dmaven.install.skip=true` (full) | domain, application and infrastructure pass. API: 1,720 run, **1 failure**: `NoRedactedValueSavedTest.aComplianceReportOfTheseRecordsHoldsNoValue` ("compliance report PDF holds '7531'") |
| `mvn -Pdev-build -pl securedoc-api test -Dtest=NoRedactedValueSavedTest -o` (twice, then once more without -q) | passes, 5/5 each time |
| `mvn -Pdev-build -pl securedoc-api -am test -Dmaven.install.skip=true -Dsurefire.failIfNoSpecifiedTests=false -Dtest=CheckOnePhaseOneTest,CheckOneLabelCausesTest,MisreadTableTest,FinalCheckCoversTest,TaskC3DetectionSettingsTest` (after C's should) | all pass: CheckOnePhaseOneTest 15, CheckOneLabelCausesTest 31, MisreadTableTest 3, FinalCheckCoversTest 1, TaskC3 2 |
| `python docs/architecture/maps/check-refs.py .` | 0 broken |

- The API failure is the known chance case of that test: four digits turning up in a random id or a time inside the report text. It is unrelated to phase 1 (no compliance report code changed) and passed on every rerun. It is stated here rather than hidden.
- **Test fixes during the build, stated:**
  - my first "invalid shape" test used 000-55-7531, which today's exact label covers too, so the test now checks that a misread label is decided **as the exact label**;
  - "DDB 01/15/1980" found nothing until a misread word could pass the proposer's `mayBeLabelled` gate. That was a code fix.
  - "LICH" needed the misread word to complete a pack phrase ("driver's lic"), because "lic" alone is no pack label. That was a code fix (`phraseEndingInMisread`).

## CPU replay (the design's bar, §6.1)

`queue/docs/check1-phase1/` (`export_pages.py`, `Phase1Runner.java`, `score.py`, `run.txt`, `result.md`):
- 2,493 pages of every kept trace.
- **Sanity:** 378 same, 8 different, against the recorded findings of the a20 rounds. The 8 are ID pages, outside the runner's scope.
- **label-grammar: H1-H4 passed.**
  - One change: ts1w-57's must-not invoice number, a wrong cover today, is dropped.
  - 0 true values freed, 0 new covers.
  - The final check's reading is unchanged with every switch on (`nosc` mode: 0 changes).
  - It reproduces every a17 label-phrase-head free.
- **Row 2:** no case in the corpus.
- **label-misread-table: failed its gain.**
  - It gains 3 true covers ("DDB", "OLN", "DI.").
  - It loses 4 true SSN covers to a person: headers such as "Co-Owner SSNE" over the next row, which a17 read anywhere and the table, by C's must, reads only right before the value.
  - It stays off. A changed design would be a new proposal (C and the design chat).

No other product's name or behaviour in code.
