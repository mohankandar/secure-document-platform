# M1: the merge keeps a rule's cover over an AI-only hold

## Task

Design chat 14:51, point (b): the owner's 17 Dec rule is that an AI may add a cover or a reason to look, but never take a cover away alone. In the D-016/D-017 gate, on 733305846057-06, the rules covered a date of birth (machine-readable zone agreement), and the AI proposed the same date under a label the pack does not know. The merge took the AI's hold, so a person could release the value on the AI's word. The ask: a switch, default off; when rules cover a place, an AI hold at the same place adds its reason, never replaces the cover.

## Change

- `SensitiveDataDetectionService.mergeEvidence` tracks per entry whether a rule read it (a merged entry keeps either side's).
- With the switch on, when one side is a rule's cover (no reason) and the other is the AI's alone with a reason to look, the merged finding keeps the cover (`ruleCoverOverAiHold`). The AI's reason goes to the trace (`merge.keepsCover`).
- Unchanged: a rule's own hold still wins over an AI cover, and two AI readings with a hold stay a hold.
- **Switch:** `securedoc.detection.merge-keeps-cover.enabled`, default false (`DetectionSettings.MERGE_KEEPS_COVER`), wired `withMergeKeepsCover`; `mergeKeepsCover=` is in the startup line. General cause (§4c): one reader alone must not lower another's cover.
- **Map:** 01-detection 03-orchestration, step 5.

## Tests

- `MergeKeepsCoverTest` (4), on 733305846057-06's pattern (rule cover labelled by the zone, AI hold "label not recognised" at the same place):
  - off: the AI's hold replaces the cover (as before);
  - on: the cover stays;
  - on: a rule's hold still wins over an AI cover;
  - on: two AI readings with a hold stay a hold.
- `StartupSettingsLineTest`: the number of settings goes from 44 to 45 (a new setting, stated).

## Run

- `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure test`: exit 0; application 1583 and infrastructure 717 tests, 0 failures.
- `mvn ... -pl securedoc-api test -Dtest=StartupSettingsLineTest,OperationsLogLinesTest`: 2 and 25 passed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Full build: GitHub CI on the tip.

## Review should (C, design chat): the AI's overrule is seen

- A value-free log line once per document when any cover was kept: `MERGE_KEPT_COVER document=<id> count=<places> kinds=[...]`. `mergeEvidence` collects each kept rule cover (`keptCovers`); a place merged again later counts once.
- The finding's evidence record (when `evidence-record` is on) says the AI **disagreed** on a finding that stands where a cover was kept (`CandidateEvidence.Ai.DISAGREED`, the slot that already exists; no new field, no schema change). Before, it said AGREED, because the AI had read the value. The AI's own reason code has no slot in the evidence record. It stays in the development trace (`merge.keepsCover`).
- Note 1 (C): the joined entry spans both sides (min start, max end), with the rule's reason. Where the AI's span is wider, the kept cover is widened by the AI's part: more is covered, which an AI may add, but it is not exactly the rule's cover.
- Tests: `MergeKeepsCoverTest` 7 (3 new: the kept cover is listed; nothing is listed when off or where a rule holds; the overlap test for marking a finding).
- Run (16:20): `mvn -o -q -Pdev-build -pl securedoc-application -am install -DskipTests` exit 0; `mvn -o -q -Pdev-build -pl securedoc-application test` 1573 tests, 0 failures. (The run above says application 1583. That figure doesn't match this branch's base. This run's own count is 1573, the 3 new tests included.)
- No test drives the whole detect flow to the log line or the evidence mark; both are one call each on the listed places.

## Measure

The follow-up rules gate, with the column-header label. 733305846057-06 is the page to look at: its date of birth should be covered again.

No other product's name or behaviour in code.
