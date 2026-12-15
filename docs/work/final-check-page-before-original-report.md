# Spent labels: report

Queue A, 14 Dec 2026, 10:00 ORDER, working-10 cause 4 and the ts1w-13 phone. Design chat 11:27 (cause 4: "the final check takes the page-before label's freedom from the original (pre-cover) text … own switch, off") and 11:52 (1): "Spent labels: BUILD as one fix, own switch `spent-label` (off). A label that already owns a value (same row before/after, or covered on the page before, judged on the ORIGINAL text) is no line-above / caption / previous-page label for another value." Branch `fix/final-check-page-before-spent`, on `fix/final-check-business-numbers` (`2d03e910`, cause 1; both change the final check).

## The causes

Both from working 10, check 1 alone (rounds 20261214-150239 and 155145), on ts1w-13's credit application:

- **Page 2, the "ZIP" (cause 4).** The final check held a number at the top of page 2 as a bank account (LEFT_READABLE, a Review item). The key has no value there. Its label was "Account" at place PREVIOUS_PAGE (task 0167: a label at the foot of the page before may own a page's first number when no value of its kind follows it there). On the finished file, page 1's account number is covered and gone from the text, so its label looks free and crosses to page 2. Detection, reading the original, sees the number after the label, so nothing crosses there.
- **Page 1, the phone.** The "DL" at the end of the licence's row ("A1234567 DL") owns the licence there, which is right. The rule then took the same "DL" as the line-above label of the row below, whose first number is the phone's local part, and covered it as a licence: a wrong cover.

## The fix

One switch, `securedoc.detection.spent-label.enabled` (default off; STARTUP_SETTINGS `spentLabel=`):

- **On a page (rules, detection and final check):** a line-above, caption or column-header label is dropped when it already owns a value of its kind on its own row. That value must be the word right after the label or right before it, with only filler words between ("A1234567 DL", "DL: A1234567"). A number elsewhere in the label's sentence does not spend it. A header row with no value of its kind ("Account" over a two-row table) still labels every row under it. (`OwnLabelRule.withoutSpent`; wired by `AssistantConfig` → `SensitiveDataDetectionService.withSpentLabel`.)
- **Across pages (final check):** for each page n > 1 where the final check holds a hit, the rules run again with the **original** page n-1 before it (read on request, with the reading Find used) instead of the finished one. Only page n's results are kept. A label whose value was on the original page is spent; a label with no value after it still crosses, as before. If the original is not given, cannot be read, or is blank, the check behaves as before (it holds). (`FinalPatternCheck.pageBeforeFromOriginal`; wired by `ManagerConfig`.)

## Replay on earlier cases

The 14 traced rounds (12 with page traces) plus a4's round 162642, scored against the keys:

- **Across pages:** every final-check hold whose label came from the page before. **4 holds, all the same page (ts1w-13 p2) in 4 rounds, all on non-key values.** In the original reading of page 1, the account label is followed by its number, and so is every later label on the page. So the label is spent and the 4 holds go. Detection made 0 previous-page holds.
- **On a page:** every cover or hold whose own label is at a line-above, caption or column-header place and whose label's row has a number right before or after the label. **Only the ts1w-13 phone (5 rounds, a non-key value) is freed. 0 true values affected.**
- A first, broader version (any value of the label's kind on its row) would have lost a true SSN in round 041043. In that email printout, "The claim number you gave me was <9 digits>. My SSN is" ends a line and the SSN starts the next one. That case is now a test.

These are checks of the traces, not live runs of the switch; B's run confirms them.

## Tests

- New `SpentLabelTest` (api, 3):
  - the ts1w-13 phone: off, covered as a licence; on, not;
  - the design chat's bar: one "Account" header over a two-row table still covers both rows;
  - a number of the label's kind elsewhere in its sentence does not spend it (the SSN is kept).
- New `FinalCheckPageBeforeOriginalTest` (api, 4):
  - the ts1w-13 page-2 case: off, held as an account (the red check); on, with page 1's original, not held;
  - an unspent label still crosses;
  - the original not given, read as nothing, blank or unreadable: held as before;
  - a value under its own label on page 2 is held the same on and off.
- `TaskC3DetectionSettingsTest` (16 settings, `spentLabel=off`, flipped on), `OperationsLogLinesTest`, `FinalCheckBusinessNumbersTest`, `Task0167*`, `Task0325*` and `Task0313*` pass.

Full suite on the first commit (`50ddf2e9`, cross-page part only), `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend): domain 238, application 1363, infrastructure 573 (132 skipped), api 1691 (229 skipped), 0 failures, 0 errors. That suite ran while B's GPU run was going, before I re-read STANDING-RULES §5. For this commit: targeted tests locally, and the full suite on GitHub CI, as §5 asks while a GPU run is on.

## Docs

Map `docs/architecture/maps/01-detection/05-redaction.md` (across pages) and `01-rules.md` (on a page).

No other product's name or behaviour in code.
