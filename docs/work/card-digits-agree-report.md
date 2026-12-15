# A held vision card whose two readings agree (w10, ts1w-25)

Order: NOW.md (14 Dec 12:36), A task 5, (7): ts1w-25's card on the ID and payment page held CHARACTERS_UNSURE (round
20261214-170208).

## Cause

The page is a fax. OCR read every digit of the card right, but glued the groups to the words beside them (12 digits
and a word, then 4 digits and a word). The model read the card with one digit wrong. Neither reading alone settles the
card, so it went to a person.

## Change

Switch `securedoc.detection.card-digits-agree.enabled` (default off; STARTUP_SETTINGS `cardDigitsAgree=`). With it on,
a vision card held CHARACTERS_UNSURE or SHAPE_NOT_VALID is covered with no person when the digits in its box, in order,
are 13 to 19 digits with a valid check digit, and the model's own reading has as many digits, at most one of them
different. Any other hold reason (no label, another label), and check lines, are unchanged.

## Proof

- `CardDigitsAgreeTest` (application, 4): off, held as before; on, one digit apart and the check passing are covered
  with no person; on, two digits apart stay held; on, box digits failing the check stay held.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=CardDigitsAgreeTest,VisionFindings*Test,TaskC3DetectionSettingsTest,Task0211ScoreOneDigitApartTest" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 24, API 2, 0 failures. `TaskC3DetectionSettingsTest` counts 32 settings. Full suite on GitHub's CI
  (STANDING-RULES §5).
- Replay over every trace, every vision card item where the box's digits are 13 to 19 with a valid check digit and the
  model's reading is at most one digit apart: 67 items, **every one a true card of the key** (35 already covered, 21
  held for no label (untouched), 7 held CHARACTERS_UNSURE and 3 held SHAPE_NOT_VALID (these 10 are covered with no
  person), 1 dropped). No must-not value meets the test. So 0 new wrong covers and 0 true values lost.

No other product's name or behaviour in code.
