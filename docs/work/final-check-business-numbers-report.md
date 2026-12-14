# The final check lets business numbers go as detection does: report

Queue A, 14 Dec 2026, 10:00 ORDER, working-10 cause 1. Branch `fix/final-check-business-numbers`, from main `e67ef5f6`.

## The cause

Working 10, check 1 alone (round 20261214-150239): 17 of 21 wrong covers and 18 of 37 Review items were SSN-shaped business references (federal "service reference", points-contract and maintenance-fee "reservation confirmation" / "statement reference"). B pinned it from the trace (queue B 10:30):

- Detection let them go: own-label rule `OTHER_LABEL_CLAIMS`, then `BusinessLabelHolds` (other-label-beats-shape on) dropped them.
- The final check runs the same rule reader on the finished file and held them again (`finalCheck.held`, `OTHER_LABEL_CLAIMS`). The business-number test was not applied there. As proposed, the hold was accepted and the value covered as an SSN.

## The fix

With `securedoc.detection.other-label-beats-shape.enabled` on, `FinalPatternCheck.search` lets go of the hits that `BusinessLabelHolds.businessNumbers` names, for every reader (stored text, OCR, the other reading). The same test as detection, so it fails closed the same way: an own SSN label beside the value, or the same digits held elsewhere on the pages read, still hold. Off: as before. `BusinessLabelHolds` and `businessNumbers` are now public; `ManagerConfig` passes the setting (`withOtherLabelBeatsShape`). Log `FINAL_CHECK_BUSINESS_NUMBERS_LET_GO count=`, trace `finalCheck.dropped.businessNumber` (no values).

No new setting: it follows the switch that already lets these values go in detection.

## Replay

Round 150239's traces: 17 final-check `OTHER_LABEL_CLAIMS` holds, all 17 on pages where detection had dropped the value as a business number (`dropped.businessNumber`). The fix lets a value go only by detection's own test; a true SSN is not let go unless detection's test already lets it go. The check on the 10 is B's next run.

## Tests

New `FinalCheckBusinessNumbersTest` (api, 3), with the real rule reader and the real final check: a "Service Reference" on the row and a "Reservation Confirmation No." caption let go when on and held when off (the off case is today's behaviour, so the test is red without the fix); an own SSN label and the same digits held as an SSN elsewhere still hold; "Reference" alone (not in the pack) still holds.

Targeted: `FinalCheckBusinessNumbersTest` 3, `FinalCheck0165Test` 12, `Task0313*` 47, `Task0180WideNetTest` 15, `FinalPatternCheckVisionTest` 9, `TaskC3DetectionSettingsTest` 2: 0 failures.

Full suite, `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend): domain 238, application 1363, infrastructure 573 (132 skipped), api 1685 (229 skipped), 0 failures, 0 errors.

## Docs

Map `docs/architecture/maps/01-detection/05-redaction.md` (final pattern check).

No other product's name or behaviour in code.
