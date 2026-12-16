# Check 1: one stray mark inside a value run (the design chat's one stray-character rule, 15 Dec 17:56)

## What changed
- New switch `securedoc.detection.stray-mark.enabled`, default **off**. With it on, it replaces `card-stray-dot`, which is then not read. Once the rule is proven, `card-stray-dot` is deleted.
- Cards: `strayDotCards` runs with `STRAY_MARK_RUN` instead of `STRAY_DOT_RUN`.
  - Glued after a group of 4 or more digits and then a space, any of ". : , '" may join the run ("3714: 496353 98431", OCR's colon after an American Express card's first group: #87's true card, and the same on 4 other files).
  - Between two groups of 4 or more digits, only "." or "'" may join, and only for a strong card; never ",", which joins an amount's thousands.
  - Exactly one mark per run.
  - The dot fix's guards are unchanged: 13-19 digits, Luhn, nothing glued after, no finding already there, and the card's own label with no other label.
- SSNs: `strayMarkSsns` takes a 3-2-4 SSN whose one separator was read as ":", "," or "'" ("123-45:6789"). A "." is already in `SSN_SHAPE`. It is taken only under the SSN's own label with no other label, never a 9xx, and never where a finding already is.
- Stricter than the design chat's wording: a joined run needs its kind's own label even when its shape is strong. The measure found no true value that needs the shape alone, and the dot fix's proof kept the label for the same reason.
- Not in this rule:
  - Routing numbers: the measure found no case.
  - #146's date: no label, and a date is not a strong shape; its rescue is on the text AI's path (`fix/check1-dob-stray-mark`).
- Plumbing: `DetectionSettings.STRAY_MARK`, `LocalRuleBasedDetectionAdapter.strayMark`, and the STARTUP_SETTINGS entry `strayMark=`.
- Map: `01-detection/01-rules.md`, a new entry. Every `OwnLabelRuleReader.java:N`, `LocalRuleBasedDetectionAdapter.java:N` and `OperationsLogLines.java:N` reference in the maps moved through the diff (55 references). check-refs: 7565 references, 0 broken.

## Tests
- `CheckOneLabelCausesTest`, the stray-mark section, 5 new tests:
  - a colon or an apostrophe after a card group;
  - every case of the dot fix with the new rule;
  - two marks, a comma between digits, no label;
  - an SSN with a colon for one separator;
  - an SSN's colon shape needs the SSN label, never a 9xx, and never two marks.
- C's look (should): a 6th test, a colon joining a 16-digit rewards number that fails the card check to the next column's 3-digit score. The 19-digit join passes it; under "Store rewards no." it is no card, under a card label the same join is one. The `strayDotCards` comment now says ":" joins with this switch and that only the own label keeps such a join out.
- Stated test change (C's view 19:20): in `theStrayMarkRuleKeepsEveryCaseOfTheDotFix`, "Card number 4111 1111 1111 11.11" now asserts only what this rule owns: no join across the cents. It used to assert no finding at all. After the card rule, the card loop sends the 14-digit run to a person, which is that rule's to pin.
- Stated test change: `TaskC3DetectionSettingsTest` setting count 40 → 41, and its two log-line lists gain `strayMark`.
- Command: `mvn -o -q -Pdev-build test -pl securedoc-infrastructure,securedoc-api -am -Dmaven.install.skip=true -Dtest='CheckOneLabelCausesTest,Task0279SpacedLicenceTest,*Ssn*Test,*Card*Test,TaskC3DetectionSettingsTest,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`. Result: 33 classes, 224 tests, 0 failures. The full backend runs in CI.

## Pointers (not proof; the design chat's marks by eye are the result)
- Trace measure (`queue/docs/check1-map/stray_mark_measure.py`, 5,620 pages):
  - 17 true cards behind a ":" and 19 behind a ".", all under a card label;
  - 2 true SSNs behind a ":" under an SSN label;
  - no must-not value;
  - 1 unlabelled card-like run, not a key value, which the label requirement keeps out.
- Replay (rules reader, all recorded pages; old: next 749a8f2a with `card-stray-dot` on; new: this branch with `stray-mark` on): 5 changes, all true cards going from missed to covered (5 files, among them #87's card on 737705171435-06). H1 0, H2 0. The 2 SSNs of the measure did not change in the replay; the readings it replays may not hold their colon.
- The card-stray-dot PoC's part-2 rewards page (618190564355-04): it is among the replay's pages, but the replayed reading of it has no colon join, so the replay's H2 0 does not cover it. Its one recorded reading with the join (round 20261214-041043) has "Store rewards no." above, no card label; the new test pins that case.

No other product's name or behaviour in code.
