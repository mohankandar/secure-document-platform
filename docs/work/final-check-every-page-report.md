# Every page read again by the final check after review (owner guardrail, partial-page hold)

Order: owner decision 14 Dec 15:52 (partial-page hold, option A, with the guardrail "after the person clears the page,
the final check runs on the whole document, all pages, before delivery"); C's answer 15:58 (one gap found, fix
proposed); design chat 15:59 and 16:25 ("build it", switch off, A looks).

## What was missing

After review the case goes back through REDACT and the final check runs on the finished file. It searched every page's
stored text, but read again (OCR, and vision where it reads them) only the picture pages **no person finished**
(task 0119): a page where a person decided a value, drew a box or cleared a page check, **the cleared page included**,
was not read again. With `securedoc.redaction.before-review-reading.enabled` on (task 0316; default off, not in any
of today's runs) the pages read clean before review were not read again either.

## Change

Switch `securedoc.redaction.final-check-every-page.enabled`, default off (STARTUP_SETTINGS `finalCheckEveryPage=`).
With it on:

- `FinalPatternCheck.withEveryPage`: at the check before keeping (`Moment.BEFORE_KEEPING`), every picture page is read
  again, the pages a person finished included. They are still passed as finished, so what is found there is named in
  `leftOnCheckedPages` (logged as before) and goes back to a person (task 0131).
- A person's word stands: values they dismissed or kept, the kinds let stand on a page check, and on a page with a
  page check a person cleared (detection's, the second check's or the final check's own) the check's own "could not
  read" (UNREAD). This is task 0225's rule for "not placed" pages: a cleared unreadable page does not loop back only
  because the check cannot read it either. Every value the check reads there still holds. Without the switch those
  pages are not read again at all, so this lets nothing go that was held before.
- `DocumentRedactionService.withFinalCheckEveryPage`: no page is taken as read clean before review (task 0316's reuse is
  skipped), whatever `before-review-reading` says.
- Unchanged: the check before review, and the second check (it still skips the pages a person finished; it is an
  entity's optional check, not the guardrail's final check).

## Proof

- `FinalCheckEveryPageTest` (application, 8, made-up values, one picture page):
  - off, a page a person finished is not read again (as before);
  - on, it is read again by OCR and a value left there goes to a person, named in `leftOnCheckedPages`;
  - on, the check before review is unchanged;
  - on, a cleared unreadable page that the check cannot read either does not come back;
  - the control: the same answer on a page a person finished without clearing a page check comes back as a page check;
  - on, a value the check reads on the cleared page still goes to a person;
  - A's look 16:34: on, a value a person kept visible (dismissed with its box) is not held again when the re-read box
    drifts a little (still sharing at least 0.3 of the smaller box, `SecondCheck.keptByAPerson`); the control, a kept
    value at another place of the page, does not let the one read here go.
- Rerun after A's test: `mvn -o -B -q -T1 -Pdev-build -pl securedoc-application -am test -Dtest=FinalCheckEveryPageTest -Dsurefire.failIfNoSpecifiedTests=false`: 8, 0 failures.
- `Task0316OneReviewStopTest.withEveryPageOnTheCleanPageIsReadAgainEvenWithItsReadingKept` (API): the clean page's
  reading is kept before review, yet with the switch on it is read again after review, and what it finds goes to a
  person: nothing is kept unchecked.
- `TaskC3DetectionSettingsTest`: 44 settings; `finalCheckEveryPage=off` by default, `on` when set.
- Targeted run (queue C, beside B's GPU run, so no full suite):
  `mvn -o -B -q -T1 -Pdev-build -pl securedoc-api -am test "-Dtest=FinalCheckEveryPageTest,Task0316OneReviewStopTest,TaskC3DetectionSettingsTest,Task0225*Test,Task0194*Test,FinalPatternCheckVisionTest,ReviewedPageStaysTest,LockedItemsNeverDeliveredTest,Task0210*Test,FinalCheck0165Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  95 tests, 0 failures (exit 0). Full suite on GitHub's CI (STANDING-RULES §5).

## Cost and what to watch in a run

- One more OCR and vision read for each picture page a person finished (usually 1 to 3 a case), only after review.
- A page a person finished can now come back for a value the check reads there (a second review stop). That is the
  guardrail's intent; B's lists should show how often.
- `before-review-reading` must stay off while the guardrail holds (`queue/docs/trial-switches.md`).

## Map

`docs/architecture/maps/01-detection/05-redaction.md`: "Every page read again after review".

No other product's name or behaviour in code.
