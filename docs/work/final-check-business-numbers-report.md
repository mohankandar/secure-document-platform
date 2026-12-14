# The final check lets business numbers go as detection does: report

Queue A, 14 Dec 2026, 10:00 ORDER, working-10 cause 1. Branch `fix/final-check-business-numbers`, from main `e67ef5f6`.

## The cause

Working 10, check 1 alone (round 20261214-150239): 17 of 21 wrong covers and 18 of 37 Review items were SSN-shaped business references (federal "service reference", points-contract and maintenance-fee "reservation confirmation" / "statement reference"). B pinned it from the trace (queue B 10:30):

- Detection let them go: own-label rule `OTHER_LABEL_CLAIMS`, then `BusinessLabelHolds` (other-label-beats-shape on) dropped them.
- The final check runs the same rule reader on the finished file and held them again (`finalCheck.held`, `OTHER_LABEL_CLAIMS`). The business-number test was not applied there. As proposed, the hold was accepted and the value covered as an SSN.

## The fix

With `securedoc.detection.other-label-beats-shape.enabled` on, `FinalPatternCheck.search` lets go of the hits that `BusinessLabelHolds.businessNumbers` names, for every reader (stored text, OCR, the other reading). The same test as detection, so it fails closed the same way: an own SSN label beside the value, or the same digits held elsewhere on the pages read, still hold. Off: as before. `BusinessLabelHolds` and `businessNumbers` are now public; `ManagerConfig` passes the setting (`withOtherLabelBeatsShape`). Log `FINAL_CHECK_BUSINESS_NUMBERS_LET_GO count=`, trace `finalCheck.dropped.businessNumber` (no values).

No new setting: it follows the switch that already lets these values go in detection.

**C's look (10:44), built:** detection's guard 5 (the same digits are an SSN finding elsewhere in the document) could not work in the final check, because every covered SSN is gone from the finished text. A true SSN covered on page 1 whose copy on page 3 sits beside "Account Reference" and whose cover missed would have been let go. Now a business-number hit is let go only when its digits are **not** among the digits of the document's SSN and ITIN findings from detection, of any status, read from the original (`DocumentRedactionService.ssnDigits`). The redaction service gives them to the final check per run as a lazy supplier (`FinalPatternCheck.run(..., detectedSsnDigits)`), read only when a business hit is there. Fail closed: no digits given (any other caller), a finding with no text value (a box only) or a read failure, and the hit is held as before (log `FINAL_CHECK_BUSINESS_NUMBERS_HELD reason=SSN_DIGITS_UNKNOWN`). On round 150239, none of the 19 documents with a business drop has a box-only SSN finding. With keys, the case gate dismisses business findings, and the final check already skips dismissed values.

## Replay

Round 150239's traces: 17 final-check `OTHER_LABEL_CLAIMS` holds, all 17 on pages where detection had dropped the value as a business number (`dropped.businessNumber`). The fix lets a value go only by detection's own test; a true SSN is not let go unless detection's test already lets it go. The check on the 10 is B's next run.

## Tests

New `FinalCheckBusinessNumbersTest` (api, 5), with the real rule reader and the real final check: a "Service Reference" on the row and a "Reservation Confirmation No." caption let go when on and held when off (the off case is today's behaviour, so the test is red without the fix); an own SSN label and the same digits held as an SSN elsewhere still hold; "Reference" alone (not in the pack) still holds; C's page-1/page-3 case is held; no digits, unreadable digits or a failed read, held.

Targeted: `FinalCheckBusinessNumbersTest` 5, `ReviewedPageStaysTest` 6, `Task0316OneReviewStopTest` 9, `LockedItemsNeverDeliveredTest` 8, `FinalCheck0165Test` 12, `Task0313*` 47, `Task0180WideNetTest` 15, `FinalPatternCheckVisionTest` 9, `TaskC3DetectionSettingsTest` 2: 0 failures.

Full suite, `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend): domain 238, application 1363, infrastructure 573 (132 skipped), api 1687 (229 skipped), 0 failures, 0 errors.

## Docs

Map `docs/architecture/maps/01-detection/05-redaction.md` (final pattern check).

No other product's name or behaviour in code.
