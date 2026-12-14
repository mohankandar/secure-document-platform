# 0395 report: the stopped cases, group A (a printed copy the platform's reading missed)

**Task.** Design chat 14 Dec 00:42 (1), the 13 stopped cases (read-only result: `queue/docs/0395-stops/result.md`); 02:00 (2): PoC for group A on CPU replay. The check stays the last word, and the root cause is to be looked at. Group B is task 0398.

**Cause (group A, 10 cases).** A state disclosure prints a card number or SSN twice, once in its table and once in a margin note. The platform's (python) reading leaves the margin line out, so detection covers one copy. The check of the redacted copy reads the burned page with the standard reading, finds the other copy (LV-RED-005, WORD_RUN) and stops the case.

**Fix, behind `securedoc.redaction.same-page-copies.enabled` (default off; STARTUP_SETTINGS `samePageCopies`).**
- Before the burn (`moment=FINAL`, and `BEFORE_REVIEW` for the trial file), each page with a covered value is read again with the standard reading.
- `SamePageCopies.covers` adds a cover over each run of its words equal to a value covered on that page. It finds the run as the check finds a value: the page's words in reading order, across lines, compared as `RedactedValues.comparable`, with one cover per line the run crosses and none where half the piece is already covered.
- The check runs after, unchanged.
- Wiring: `DetectionSettings.SAME_PAGE_COPIES` → `ManagerConfig` → `DocumentRedactionService.withSamePageCopies`; replay tool `REPLAY_SAME_PAGE_COPIES`.

**PoC on replay** (python reading, AI off; the 10 disclosures of round 030002):
- **7 of 10 go from a stop to delivered** (ts1w-02, -19, -20, -37, -53, -58, -59), with one cover added each.
- 3 still stop (ts1w-13, -31, -39). These PDFs carry a text layer, so the reading of the original returns that layer, without the copy the check OCRs from the burned image.
- Bar (all 10 delivered): **not met (7/10)**. The check is unchanged, and each added cover is only an exact copy of a value already covered on its page.
- In the candidate profile, only ts1w-13 is left of group A (round 051656).

**Root cause vs this fix.** Fixing the reading (keep the margin lines) is the more general *detection* fix: it also helps a value printed only in a margin, but it costs a second reading per page and makes new findings. This fix is the more general *safety net* for copies: any reading gap, any kind, no new decision. The details and the question to the design chat are in `result.md`.

**Kept last four (owner 14 Dec 07:35: "keep the last four digits, everywhere; covering the second copy misleads customers").** A copy of a value whose cover keeps its last four gets the same cover: everything covered except the same four, which come from the original's cover, never guessed. This holds when the copy lies on one line, is wider than tall and ends in exactly those digits. Otherwise the copy is covered in full (fail closed), and the log line counts it: `SAME_PAGE_COPIES ... keptLastFour= keptNotPlaced= durationMs=`. This replaces `4fb96408`'s "covered in full" (C's look then). Tests:
- `theCopyOfAValueThatKeepsItsLastFourKeepsTheSameFour`, which fails with the rule forced off;
- `aKeptValuesCopyOverSeveralLinesIsCoveredInFullAndCounted`;
- `aCopyOfAValueCoveredInFullKeepsNothing`.

**The copy's own share (C's review 14 Dec 08:33).** The kept share is the four's part of the value as printed (`min(0.5, 4 / printed length)`). A copy printed differently from its original (`123-45-6789` for `123456789`) took the original's 4/9 on an 11-character box, which left "-6789" and part of the "5" visible. The copy now gets its own share from its words joined by single spaces. Test `aCopyPrintedLongerThanItsOriginalGetsItsOwnShare` (red on `9e04bcd3`: 0.444 instead of 4/11). **Test changed:** `theCopyOfAValueThatKeepsItsLastFourKeepsTheSameFour` asserted that the copy held the original's `KeptDigits` object. It now asserts the same four and the share of its own printed form, which is the same value here because the copy is printed alike.

**Tests.** `Task0395SamePageCopiesTest` 10, `TurnedLineCopiesTest` 10, `TaskC3DetectionSettingsTest` 2 (14 settings now), `OperationsLogLinesTest` 24: all pass. Full build: see the commit.

**Map.** `01-detection/05-redaction.md` (flow 4.5b and the settings table). REGISTER LV-338.

No other product's name or behaviour in code.
