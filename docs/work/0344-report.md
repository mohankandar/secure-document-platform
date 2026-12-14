# Report 0344: card and routing numbers proven by their checksum (vision's reading)

Status: **built and unit-tested (13 Dec 01:30); the proof is to come.**

## What it does

Behind the switch `securedoc.detection.checksum-run.enabled` (default off; `checksumRun=` in STARTUP_SETTINGS).

- **Where:** at the exact place where the page's words drop a vision card or routing proposal as `SHAPE_NOT_VALID`, meaning the page shows neither an own label nor a valid shape (`VisionFindings.decided`). This is the set the PoC replayed.
- **Kept** when the model's own characters pass the kind's checksum and share a run of at least 4 characters with the page's words in the box:
  - Card: Luhn, 13 to 19 digits.
  - Routing: ABA, 9 digits.
  - The shared run counts O, I and L as 0, 1 and 1, as OCR reads them.
- **Covered** when there is an own label, either in the model's label words or among the box's words. A label after the value in brackets counts ("(Credit Card #)", v6e-16).
- **Asked** when there is no own label: a person decides, with reason `STRONG_SHAPE_NO_LABEL`, which the clerk may settle.
  - The design chat named `READERS_DIFFER_ON_VALUE`. That code does not exist, and adding it means a new Review sentence. The existing code says what is true: the format is right but there is no label.
- **Stays dropped** for anything else: a failed checksum, no shared run, other kinds, or check-line items (which have their own rule, 0178).
- **Already covered:** no new code is needed. `merge` puts the text findings first, and a covered placement wins over a person reason at the same place.

## The PoC that came first (12 Dec, 16:54, passed)

- **Method:** a read-only replay of every vision card or routing `SHAPE_NOT_VALID` drop from B's v6 OFF round and B's ts1w round, with vision asked live. The replay covered 38 documents, plus 22 ts1w documents matched by page count.
- **Result:**
  - Would cover: 2 items (both the v6e-16 card, no must-not).
  - Would ask: 1 item (true).
  - Already covered: 41 items.
  - Stays dropped: 13 items, including the 2 must-nots, which fail their checksum.
- **Bar:** met on every point.
- **Caveats:** vision varies from run to run, and the ts1w file matching is inferred.

## Tests

`Task0344ChecksumRunTest`, 10 tests:
- switch off: dropped as before;
- an own label in the model's label words covers;
- no label: asked;
- 'already covered' through `merge` (the cover wins);
- a failed checksum stays dropped;
- no shared run: the switch changes nothing;
- ABA with a label, and a failed ABA;
- the check line is the same with the switch on or off;
- other kinds untouched;
- run counting (v6e-16's reading counts 11).

`OperationsLogLinesTest.task0344_theSettingsLineNamesTheChecksumRunSwitch`.

**First run: 7 of the 10 then written failed, through the test pages, not the rule.**
- My card and routing rows carried an own label after the value. With a label the page's words give, the page rule sends the item to a person (0190's path) instead of dropping it, so this rule never ran.
- 0344 acts only where the page shows no own label at all (the D1 drop). The test pages now show none; the replayed v6e-16 drop happened that way too.
- I also changed "no shared run" from "dropped" to "the switch changes nothing", the property this rule owns: an earlier rule acts on that value.

**Commands:**
- `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest='Task0344ChecksumRunTest,OperationsLogLinesTest,Task01*Vision*Test,Task02*Vision*Test,Task03*Vision*Test,VisionFindingsTest,Task0190*Test,Task0211*Test,Task0200*Test'`: application 87, API 24, BUILD SUCCESS.
- `mvn -o -Pdev-build -pl securedoc-application -am test`: domain 238, application 1,353, 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**To come:** the never-again case for v6e-16 (expected: covered by the first check with the manager's vision off). It needs round 17's never-again library and a COVERED runner.

## Proof

To come: the standard block with the manager's vision off and on.

No other product's name or behaviour in code.

## Port onto `next` (13 Dec, for round 18)

- `d950a802` did not merge into `next` `831e6c64`: C3 step 2 had moved the wiring out of `ApplicationServiceConfig` into `config/roles/*Config`, and the settings names into `DetectionSettings`.
- Ported by cherry-pick onto a new branch, `feature/0344-checksum-run-next` (no history rewritten):
  - The setting is `DetectionSettings.CHECKSUM_RUN` (`_DEFAULT` false, `_VALUE`).
  - The wiring `.withChecksumRun(checksumRun)` is in `roles/AssistantConfig`, beside `.withDateOfBirthPlace`.
  - The STARTUP_SETTINGS `checksumRun=` follows `dateOfBirthPlace=` in `OperationsLogLines`.
  - `ApplicationServiceConfig` is taken from `next` unchanged.
- Command: `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='Task0344*Test,OperationsLogLines*Test,VisionFindings*Test,*Vision*Test,Task0190*Test' -Dsurefire.failIfNoSpecifiedTests=false`. Result: application 82 tests (11 classes, `Task0344ChecksumRunTest` among them), API 75 (4 classes, `OperationsLogLinesTest` among them); 0 failures. check-refs 0 broken.

## Round 18 verify fix (B, 13 Dec 11:35)

- `TaskC3DetectionSettingsTest` counted 13 settings; the port adds `CHECKSUM_RUN`, so 14. **Test expectation changed on purpose:** the count goes to 14 (with the task in its comment), and the start-line test also checks ` checksumRun=off`.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest=TaskC3DetectionSettingsTest`: 2 tests, 0 failures. The rest of the module was green in B's round 18 verify.

## C's review (13 Dec 10:26), items 7 and 8 (design chat 11:56)

- **Item 7, repeated groups:** a shared run that is only a repeated group of up to 4 characters ("1111", "0000", "1212", "12341234") no longer counts (`VisionFindings.repeatedGroup`). On a page row of "1111"s, a Luhn-valid 4111 card from the model stays dropped.
- **The length stays 4, not 6.** The design chat asked for at least 6 with the bar unchanged, and the two cannot both hold. I re-scored the PoC's recorded items (no model call):
  - **At least 6:** v6e-16's two cards (would cover), one true value (would ask) and one already-covered ts1w card all stay dropped. The real v6e-16 page shares only 4 characters with the model's reading, so the bar fails.
  - **4 with the repeated-group rule:** every PoC outcome is the same as before (cover 2, ask 1, already covered 41, the 2 must-nots dropped), so the bar is still met.
  - The design chat decides (QUEUE-A).
- **The tests move to a made-up non-repeating card** (4539 1488 0343 6467, Luhn-valid). 4111 1111 1111 1111 is kept only for the repeated-group test. **Test expectations changed on purpose:** the card in the existing tests; and in `sharedRunReadsLettersOcrTakesForDigits` "1234 1234" against "4123 4123 4123" counts 4, because one group still counts and only its repeats add nothing.
- **Item 8:** the test `aValueAlreadyCoveredAtItsPlaceStaysCoveredAndIsNotAsked` is renamed to what it proves: `aCoveredAndAnAskedReadingOfOneCardAtOnePlaceMakeOneFindingAndTheCoverWins`.
- **New tests:** `aRunThatIsOnlyARepeatedGroupStaysDropped`, `aSharedRunOfThreeStaysDropped`, and repeated-group checks in `sharedRunReadsLettersOcrTakesForDigits`.
- **Results:** `mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest=Task0344ChecksumRunTest`: 12 tests, 0 failures. The first run had 1 failure: my own new line wrongly expected 0 for "1234 1234", corrected as above. `check-refs`: see the commit.
