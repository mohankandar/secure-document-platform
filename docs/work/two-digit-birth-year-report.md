# A birth date's 2-digit year read into the future (w10, ts1w-05)

Order: design chat 14 Dec 12:08, item (4), "right shape, check fails": ts1w-05's handwritten credit application, its
date of birth held SHAPE_NOT_VALID (round 20261214-162642).

## Cause

The value was read right (it equals the key) and is written with a 2-digit year of 30 or less. `OwnLabelRule.date` and
`ValueShapes` turn such a year into 20xx (a fixed pivot at 30), so this birth date fell in the future, its shape was
NONE, and it went to a person. The person is 97. The infrastructure detector pivots on today's year instead
(`LocalRuleBasedDetectionAdapter.numericDate`), so the paths disagreed.

## Change

Switch `securedoc.detection.two-digit-birth-year.enabled` (default off; STARTUP_SETTINGS `twoDigitBirthYear=`). With it
on, `ValueShapes.birthCentury` moves a date of birth whose 2-digit year reads into the future to the century before.
Both shape tests use it (`ValueShapes.dateOfBirth`, `OwnLabelRule.shapeOf`). A 4-digit year, a 2-digit year in the past,
and every other kind are unchanged; the 120-year bound still applies.

## Proof

- `TwoDigitBirthYearTest` (application, 3): off as before (NONE, PERSON); on, VALID in both shape tests and COVER under
  its label; a 4-digit future year stays NONE, past 2-digit years stay VALID.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=TwoDigitBirthYearTest,TaskC3DetectionSettingsTest,OwnLabelRule*Test,ValueShapes*Test,*DateOfBirth*Test,Task0147*Test,SensitiveCandidatePlausibilityPolicyTest,CardRowDate*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 95, infrastructure 7, API 10, 0 failures. `TaskC3DetectionSettingsTest` counts 32 settings. Full suite on
  GitHub's CI (STANDING-RULES §5).
- Replay over every trace (local rounds and the Lambda chain): every DATE_OF_BIRTH value with a 2-digit year that reads
  into the future (AI proposal, rejected AI finding, finding, rules decision; 11 of each) is one of 5 distinct true
  values of the key; none is a must-not value. So 0 new wrong covers and 0 true values lost; those 5 can now be covered.

No other product's name or behaviour in code.
