# A merged card's box as wide as its words (w10, ts1w-13)

Order: design chat 14 Dec 12:49 (why the AZ card deposit date is still covered); built parked, behind a switch, while
my QUESTION (A recommended) waits for its answer.

## Cause

ts1w-13's AZ disclosure, round 20261214-173538: "Deposit paid by card <card> on <date>." The page has no date-of-birth
finding. The reader placed the card on its own words, which end before "on". The vision model's box for the same card is
about twice as wide and runs over "on <date>". `VisionFindings.union` kept both (the area ratio, about 1.7, is under the
tenfold rule that keeps the tighter box), so the cover took the date in.

## Change

Switch `securedoc.detection.vision-card-box-trim.enabled` (default off; STARTUP_SETTINGS `visionCardBoxTrim=`). With it
on, when a card the reader placed on its words (13 to 19 digits at its text place) merges with a vision box of the same
card, the merged box is cut back to the reader's words plus the usual margin, left and right. Fail closed: the box stays
whole when a word with a digit lies across the new edge, or the words cut away hold more than 11 digits together (so a
card can never be cut). Top and bottom are as before (`inReaderWordsBand`).

## Proof

- `VisionCardBoxTrimTest` (application, 3), the AZ row's lefts with made-up values: off, the box runs over the date as
  before; on, it ends after the card's last word, before "on"; on, a 12-digit number in the cut part keeps the whole box.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=VisionCardBoxTrimTest,ScannedPages0131Test,VisionFindings*Test,TaskC3DetectionSettingsTest,*Merge*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 38, API 2, 0 failures. `TaskC3DetectionSettingsTest` counts 32 settings. Full suite on GitHub's CI.
- Replay (all 14 Dec traces and the Lambda chain, distinct vision card boxes): 49 hold only the card's words, 28 don't
  hold the card's digits whole as OCR words (left as they are), 13 also take in plain words, **7 take in a must-not value
  (6 card deposit/sale/signing dates, 1 card expiry)**, none a true value or a 12+ digit run. So 7 wrong covers freed and
  0 true values lost.

## C's look (14 Dec 13:14): a misread card group

The first version counted real digits only, so a card group OCR misread as letters ("lll1", "S0l2") next to the
reader's 13 or more good digits could be cut away and its ink shown. Now a word made only of digits and OCR's digit
look-alikes (`[0-9OoIl|SB]`, dashes allowed, end punctuation ignored, two or more) counts its look-alikes as digits.
Such a word lying across the new edge, **or beside the card's words on their own row** (a gap of at most two word
heights), keeps the whole box. The second condition is needed because a misread end group lies wholly outside the
new edge: counted as digits it adds only 4 to the cut part, under the 11 limit, so it would still be cut.

- Tests (3 more, `VisionCardBoxTrimTest` 6): a misread last group "S0l2" and a misread first group "4lll" keep the whole
  box; `cardLikeWord` takes "lll1", "S0l2.", "4444-" and not "on", a date with slashes, "Exp" or "I".
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=VisionCardBoxTrimTest,VisionFindings*Test,*VisionMerge*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 41, 0 failures.
- Replay: the guard only keeps a box whole, so it cannot uncover anything. On the 14 Dec OCR rows none of the 36
  four-group cards has a card-like word beside it, so the replay above stands (7 wrong covers freed, 0 true lost).

No other product's name or behaviour in code.
