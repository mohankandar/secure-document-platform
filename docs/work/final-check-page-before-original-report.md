# The final check reads the page before as the original: report

Queue A, 14 Dec 2026, 10:00 ORDER, working-10 cause 4 (bank accounts LEFT_READABLE). Design chat 11:27: "the final check takes the page-before label's freedom from the original (pre-cover) text, so a label whose value was already covered on p1 is spent and does not cross; an unspent label still crosses as today. Own switch, off." Branch `fix/final-check-page-before-spent`, on `fix/final-check-business-numbers` (`2d03e910`, cause 1; both change the final check).

## The cause

Working 10, check 1 alone (round 20261214-150239): ts1w-13's credit application, page 2. The final check held a number at the top of page 2 as a bank account (LEFT_READABLE, a Review item). The key has no value there. Its label was "Account" at place PREVIOUS_PAGE (task 0167: a label at the foot of the page before may own a page's first number when no value of its kind follows it there). On the finished file, page 1's account number is covered and gone from the text, so its label looks free and crosses to page 2. Detection, reading the original, sees the number after the label, so nothing crosses there.

## The fix

Behind `securedoc.redaction.final-check-page-before-original.enabled` (default off): for each page n > 1 where the final check holds a hit, the rules run again with the **original** page n-1 before it (read on request, with the reading Find used) instead of the finished one. Only page n's results are kept. A label whose value was on the original page is spent; a label with no value after it still crosses, as before. If the original is not given, cannot be read, or is blank, the check behaves as before (it holds).

Only the page before changes, and only for pages that hold a hit. The original page can show a label that a cover hid on the finished page. That can only add a hold.

## Replay on earlier cases

Every final-check hold whose label came from the page before (place PREVIOUS_PAGE) in the 14 traced rounds (12 with page traces): **4 holds, all the same page (ts1w-13 p2) in 4 rounds, all on non-key values.** In the original reading of page 1, the account label is followed by its number, and so is every later label on the page. So the label is spent and the 4 holds go. Detection made 0 previous-page holds. **0 true values lost:** the switch only removes holds whose label came from the page before, and none of those was a true value.

This is a check of the traces, not a live run of the switch; B's run confirms it.

## Tests

New `FinalCheckPageBeforeOriginalTest` (api, 4):
- the ts1w-13 case: off, page 2 held as an account (today, the red check); on with page 1's original, not held;
- an unspent label (no value after it in the original) still crosses;
- the original not given, read as nothing, blank or unreadable: held as before;
- a value under its own label on page 2 is held the same on and off.

`TaskC3DetectionSettingsTest` (16 settings, `finalCheckPageBefore=off`, flipped on), `OperationsLogLinesTest` and `FinalCheckBusinessNumbersTest` pass.

Full suite, `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend): domain 238, application 1363, infrastructure 573 (132 skipped), api 1691 (229 skipped), 0 failures, 0 errors.

## Docs

Map `docs/architecture/maps/01-detection/05-redaction.md`.

No other product's name or behaviour in code.
