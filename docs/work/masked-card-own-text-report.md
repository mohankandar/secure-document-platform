# A masked card read by the model, its box elsewhere (w10, ts1w-48)

Order: design chat 14 Dec 12:08, item (4), "right shape, check fails": ts1w-48's WV disclosure, a card held
SHAPE_NOT_VALID by vision (round 20261214-162642).

## Cause

The vision model read the already-masked card on the page (XXXX-XXXX-XXXX and four digits: a must-not value that stays
as it is), but its box landed on the sideways note's deposit date and authorisation code. `VisionFindings.decide`
judged the words in the box as a card, found no card's shape there, and sent the item to a person. The model's own
reading, a masked card, was not used.

## Change

Switch `securedoc.detection.masked-card-own-text.enabled` (default off; STARTUP_SETTINGS `maskedCardOwnText=`). With it
on, a vision card item whose own reading has a masked shape (`OwnLabelRule.shapeOf` MASKED: at most 4 digits shown, the
rest masked) is dropped (`MASKED_OWN_TEXT`) when the words in its box hold no valid card. When they do hold a valid
card, the decision is as before. Not for a check line, and not for SSNs (a masked SSN has its own last-four policy, task
0176). The text path still reads every number on the page.

## C's look (12:32): one guard

`OwnLabelRule.card` has no damaged shape, so a real card with one digit misread under the box would read as NONE and be
dropped. The drop now also needs the words in the box to hold no run of 13 to 19 digits (spaces and dashes allowed);
such a run stays held, as before. Test `onACardLengthRunFailingItsCheckStaysHeld`. Replay again: none of the 10 freed
holds has such a run in its box, so all 10 stay freed.

## Proof

- `MaskedCardOwnTextTest` (application, 3): off, the masked card over a date and code is held SHAPE_NOT_VALID, as
  before; on, it is dropped; on, a masked reading over a valid card number keeps its cover.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=MaskedCardOwnTextTest,TaskC3DetectionSettingsTest,VisionFindings*Test,Task02*Test,Task01*Vision*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  domain 16, application 326, infrastructure 62 (1 skipped, as before), API 71, 0 failures. `TaskC3DetectionSettingsTest`
  counts 32 settings. Full suite on GitHub's CI (STANDING-RULES §5).
- Replay over every trace (local rounds and the Lambda chain), every vision item whose own reading is masked: cards,
  25 already dropped and 10 held (8 SHAPE_NOT_VALID with the box on other digits, the WV one, 1 CHARACTERS_UNSURE). None
  of the 10 has a true key value under its box, so 0 true values lost and 0 new wrong covers; the 10 holds are freed.
  SSNs with a masked own reading (36 covered by the last-four policy, 3 held) are not touched.

No other product's name or behaviour in code.
