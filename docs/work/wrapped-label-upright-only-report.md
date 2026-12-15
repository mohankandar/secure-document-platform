# A turned value takes no wrapped label (w10, ts1w-13 NV)

Work from my own cause finding (QUEUE-A, 14 Dec after 16:54), not from a task file; posted with the proposal, built behind
a default-off switch while the design chat answers. Branch from `merge/w10-a12-A` (`5c31d8da`).

## Cause

Round 20261214-212528 (a12), ts1w-13 `738956048532-04` p1: the final check covered an authorization code (key must-not)
as a bank account, reason LEFT_READABLE, with the label "Savings".

- The reader was OCR_RULES, i.e. a fresh OCR of the delivered image. The text layer that burn-turned-words writes plays no
  part, so that change cannot free this value.
- That OCR breaks the turned margin note apart and puts its words into a body row. The code keeps a tall box (0.009 wide,
  0.033 tall) and is the leftmost word of its row.
- `OwnLabelRule.wrappedFromLineAbove` (0387 part 2) measures the gap to the line above in the value's heights. For a
  turned word the height is its length, so the row above qualifies, and "Savings", which ends that row at the far right,
  is taken as a label wrapping onto the value.

## Change

New switch `securedoc.detection.wrapped-label-upright-only.enabled` (default off; it acts only with wrapped-label on).

- A value counts as turned when one of its words has 3 or more letters or digits and a box at least 1.5 times taller than
  wide, the same test the burn uses.
- A turned value takes no wrapped label from the line above. Every other label route is unchanged.
- The flag is static, so detection and the final check both follow it.
- The startup line reports it as `wrappedLabelUprightOnly=`.

## Proof

- Replay of every COVER whose own label is LINE_ABOVE, in detection and the final check, on the three ts1w-work10 rounds
  with page traces (195552, 204314, 212528):
  - On a turned value: 1 per round, always this NV must-not, and 0 true values.
  - On an upright value: 25 to 26 true values, 1 to 2 must-nots and 1 unkeyed value. These are untouched by the change.
  - The 13 Dec rounds kept no page traces, so they could not be replayed.
- `WrappedLabelUprightOnlyTest` (application, 4), using the page's own boxes:
  - With the switch off, the NV code is covered with "Savings", as in the round.
  - With the switch on, it is not covered.
  - An upright value starting the same row keeps its wrapped label.
  - The turned test itself: 3 characters, a tall box, a short box and an upright box.
- `TaskC3DetectionSettingsTest`: 44 settings.
- Targeted run, 0 failures (application 65, API 23):
  `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=WrappedLabel*Test,OwnLabelRule*Test,TaskC3DetectionSettingsTest,FinalCheck*Test,Task0387*Test,LabelFieldWord*Test" -Dsurefire.failIfNoSpecifiedTests=false`
- `python docs/architecture/maps/check-refs.py .`: 0 broken. Map `01-detection/01-rules.md` updated.

No other product's name or behaviour in code.
