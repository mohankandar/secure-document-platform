# Check 1: a card run never joins two columns' digits (the design chat's review of run 232219)

## Cause
- On a card-update form, one OCR row holds "Old card ending NNNN" in the left column and the rewards number in the right one. OCR joins a row's fields with one space. The card loop read the old card's last four plus the rewards number's first 12 digits as one 16-digit run. That join passed the check by chance and took the "card" of "Old card" as its label, so it was covered. The design chat marked two wrong covers there: the masked card's last four, and the rewards number's first 12 digits.
- The card rule (`feature/check1-card-rule`) does not change it: a hand replay of round 232219 showed 0 changes on both readings.

## What changed
- New switch `securedoc.detection.card-column-gap.enabled`, default **off**. With it on, `OwnLabelRuleReader.cards` cuts a run where two of its words on one row stand further apart than 4 times the taller word's height (`beforeColumnGap`). The left part is read alone (here 4 digits: no card). The matcher starts again at the right part, which is judged as a run of its own (here the rewards number fails the check: no card).
- Plumbing: `DetectionSettings.CARD_COLUMN_GAP`, `LocalRuleBasedDetectionAdapter.cardColumnGap`, and the STARTUP_SETTINGS entry `cardColumnGap=`.
- Map: `01-detection/01-rules.md` has a new entry. References were moved through the diff; `check-refs.py`: 0 broken.

## Tests
- `CheckOneLabelCausesTest`: the card-update row with real column places (off: the join is a card; on: no card), and ordinary card groups stay one run with the switch on (a 4-4-4-4 card before an expiry, a 4-6-5 Amex).
- Stated test change: `TaskC3DetectionSettingsTest`, setting count 40 → 41; its log-line lists gain `cardColumnGap`.
- Command: `mvn -o -q -Pdev-build test -pl securedoc-infrastructure,securedoc-api -am -Dmaven.install.skip=true '-Dtest=CheckOneLabelCausesTest,TaskC3DetectionSettingsTest,*Card*Test,OwnLabelRule*Test' -Dsurefire.failIfNoSpecifiedTests=false`: 0 failures.

## Pointers (not proof; the design chat's marks by eye are the result)
- Measure (`queue/docs/check1-map/column_gap_measure.py`): every card run the rules reader makes on all recorded pages, with a gap wider than 1.2 heights between two of its words. 49 true cards, each with gaps of at most 1.5 heights. 7 runs hold a must-not: 6 at 26-27 heights (this form's template, 6 files), 1 at 1.9 heights (kept: below the bar).
- C's look (should): only `cards()` cuts at a column gap; the stray-dot run and the stray-mark run match their own patterns. I ran the same measure over the stray-mark branch's reader (`feature/check1-stray-mark`, `stray-mark` on; all recorded pages, 5,775 readings). The card runs crossing a gap are the same 62 as without it (49 true, 7 holding a must-not, 6 not a key value), and the only run with a mark among them is a true card at 1.5 heights or less. No mark join crosses a column gap, so the stray runs are left as they are.
- Replay (rules reader, all recorded pages, 5,958 readings; old: next 749a8f2a; new: this branch with the switch on): 6 changes, each this form's joined run going from cover to none. H1 0, H2 0.

No other product's name or behaviour in code.
