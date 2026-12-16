# Check 1: W1, a column limit for the wrapped label (BACKLOG W1): built, not recommended

## What changed
- New switch `securedoc.detection.wrapped-label-one-column.enabled`, default **off**. With it on, `OwnLabelRule.wrappedFromLineAbove` (task 0387 part 2) takes the label ending the line above only when that line runs without a cell gap (`cellGap`, 1.2 word heights) from over the value's start to the label (`oneColumn`). A label ending another column's line then labels nothing.
- Plumbing: `DetectionSettings.WRAPPED_LABEL_ONE_COLUMN`, `SensitiveDataDetectionService.withWrappedLabelOneColumn` (set from `AssistantConfig`), and the STARTUP_SETTINGS entry `wrappedLabelOneColumn=`.
- Map: `01-detection/01-rules.md` has a new entry. References were moved through the diff; `check-refs.py`: 0 broken.

## Tests
- New `WrappedLabelOneColumnTest`: on a two-column form, the right column's "checking account" no longer wraps onto the left column's number (switch off: it does), and running text wrapped before its value still labels it.
- Stated test change: `TaskC3DetectionSettingsTest`, setting count 40 → 41; its log-line lists gain `wrappedLabelOneColumn`.
- Command: `mvn -o -q -Pdev-build test -pl securedoc-infrastructure,securedoc-api -am -Dmaven.install.skip=true '-Dtest=WrappedLabel*Test,Task0387*Test,TaskC3DetectionSettingsTest,OwnLabelRule*Test,CheckOneLabelCausesTest' -Dsurefire.failIfNoSpecifiedTests=false`: 0 failures.

## Pointers (not proof)
- Replay (rules reader, all recorded pages, 5,958 readings; old: next 749a8f2a; new: this branch with the switch on): 1 change, H1 1, H2 0.
- Hand check of the change (round 20261214-041043, a wire-instructions form): the routing number under "Receiving bank ABA" is found as a routing number in both, at 0.7. The old reader also covered it as an account at 0.95, from "Beneficiary account" ending the right column's line above. With the switch on, that second cover goes. The value is not released: it stays a person item as a routing number.
- So, on every recorded page, the switch removes no wrong cover and turns one true value from covered into a person item. BACKLOG's reason for W1 (a possible ID-date wrong cover) has no recorded case.

## Recommendation
Do not merge; leave W1 parked until a recorded wrong cover needs it. The branch stays as the record.

No other product's name or behaviour in code.
