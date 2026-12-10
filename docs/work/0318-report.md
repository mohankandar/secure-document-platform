# 0318 report: one evidence record per candidate (recorded and shown, no decision changes)

Asked by the design chat on 9 Dec at 16:15 (b). Design: `docs/work/0318-design.md` (storage A, the server writes the sentence, layout from 0295 when it lands). Branch `feature/0318-evidence-record`, on top of 0317.

## What changed

Behind `securedoc.detection.evidence-record.enabled` (default **off**; STARTUP_SETTINGS shows `evidenceRecord=on|off`):
- **The record type** `CandidateEvidence` (domain): shape, proof, words for, words against, layout, reading and its quality, labeller (empty), repeats in the case, AI answer, outcome. A compact versioned text (`e1;shape=…;proof=…`). Reading it back refuses any unknown field or version. It holds no value and no page text.
- **Filled on every path that makes a finding:** text rules and the list's finder, the AI, vision, form fields, unplaced AI answers, the case gate (repeats, from 0313's fingerprints through `CaseBusinessNumbers`), and the page checks and values left behind (`EvidenceOf.placed`, at the three save points). Page batches carry it at the end of their line, as earlier fields. A signal the code cannot fill is recorded as unknown, never guessed.
- **Stored** in `findings.evidence` (changelog 120, one nullable column, expand only; erased with the finding as today). Old findings stay empty, which reads as "not recorded".
- **The reason sentence** comes from one place (`EvidenceWords`), for example "covered because: SSN label, valid SSN, same number proven on page 3". The redaction record gets `evidence` (the codes) and `because` (the sentence). Review (`FocusedReviewController`) gets `evidence` and `because` for C's screen.
- **Off:** nothing is recorded and nothing new is shown; Review and the record are as today.

No cover, keep or person decision changes in either position. Scoring from the record is 0319.

## Tests

New or changed: `Task0318CandidateEvidenceTest` (4), `Task0318EvidenceWordsTest` (3), `Task0318PageBatchEvidenceTest` (2), `Task0318EvidenceDetectionTest` (5, both positions, the same findings and decisions), `SecondCheckRedactionTest` (+1, a page for a person carries its record only with the switch on), `RedactionRecordServiceTest` (+2), `FocusedReviewControllerSerializationTest` (+2), `Task0318EvidencePostgresTest` (1, the column is written and read back on a real Postgres).

## Proof

Planned in the design: ts1w and v6d/v6/v6e, both positions, the same leaks, wrongly covered values and Review items, with every finding carrying a record when on. **Not run yet:** the laptop held the 0295 proof and the round-13 ts1h run today; this proof runs after the owner's 20:50-22:00 window. Its result will be added here.

## Round 13

0318 joins A's round-13 stack (`merge/a-round13` = `next` `e44dea55` + 0298 + 0313 + 0316 + 0317 + 0318 + C's data dictionary).
- Merging `next` interleaved methods in the rule adapter and the settings line and its tests; the merge fixes were rewritten by hand (`d21c1c70`, `9e8dcbac`, `1bed1f4d`), and the one test method the merge left open was closed (`6cc300f1`).
- **A test expectation changed:** `Task0317LabelTablesTest` pinned 354 label rows; with `next` it finds 358, the four captions task 0302 added in code. The pinned table now holds them (`5b36054f`). The test itself is unchanged.
- In the stack, `EvidenceOf` became public (`placed`) and the redaction bean takes both 0316's `withBeforeReviewReadings` and 0318's `withEvidenceRecord`.
- The stack verified offline (`52a65da6`): domain 233, application 1,247, scan bridge 149, infrastructure 498, API 1,508, 0 failed (Postgres tests skipped there; B runs them on `merge/round13`).

## Commands run

From `backend`, `MAVEN_OPTS=-XX:ActiveProcessorCount=2`, offline, quiet mode (only failures print; none did):
- `mvn -o -q -pl securedoc-api -am test -Dsurefire.failIfNoSpecifiedTests=false -Dtest='Task0318*,DetectionScoring0130Test,AiPagesForAPersonDetectionTest,PageBatch*'`: 0 failed.
- `mvn -o -q -pl securedoc-api -am test -Dsurefire.failIfNoSpecifiedTests=false -Dtest='Task0318*,Task0317*,RedactionRecord*,FocusedReview*,StagedPipelinePostgresTest,JpaFindingRepository*'` (with a throwaway test database): 0 failed.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dsurefire.failIfNoSpecifiedTests=false -Dtest='SecondCheckRedactionTest,Task0318*Test,RedactionRecordServiceTest,SearchableRedactionServiceTest'`: 0 failed.
- The round-13 stack: `mvn -o -B -Pdev-build clean verify`: BUILD SUCCESS, counts above.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps

`01-detection/03-orchestration.md` (the record per candidate), `01-detection/05-redaction.md` (page checks carry their record), `12-database.md` (`findings.evidence`, changelog 120), `11-operations.md` (the settings line), `05-review.md` (Review's `evidence` and `because`).

No other product's name or behaviour in code. No new dependency.
