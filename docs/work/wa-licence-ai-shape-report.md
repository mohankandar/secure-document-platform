# The Washington licence in the AI's proposals (w10, ts1w-33)

Order: design chat 14 Dec 12:08, item (4), "right shape, check fails": the Washington licence on ts1w-33's credit
application held SHAPE_NOT_VALID (2 items, round 20261214-162642). It was the only thing keeping that contract in Review.

## Cause

`fix/washington-licence` (d10723eb) taught the reader's path (`ValueShapes`, the plausibility policy, the opt-in
pattern and the own-label reader) the Washington form, and the rules covered the licence under its label twice. The
AI's two proposals of the same licence were judged by `OwnLabelRule.shapeOf`, whose licence test still asked for at
least 4 digits and at most 3 letters. The Washington form has 3 digits and up to 9 letters, so its shape was NONE, the
outcome PERSON with reason SHAPE_NOT_VALID, and the merge kept that person.

## Change

`OwnLabelRule.shapeOf` for DRIVERS_LICENSE_NUMBER: a value of the Washington form (`ValueShapes.washingtonLicence`)
is VALID, so both paths share one shape test. Design chat 12:28: behind a switch, `securedoc.detection.washington-licence.enabled`
(default off; STARTUP_SETTINGS `washingtonLicence=`; set by `SensitiveDataDetectionService.withWashingtonLicence`). It
switches only this shape test; the reader's path from d10723eb is unchanged.

## Proof

- `WashingtonLicenceShapeTest` (application, 4; the switch on, and one test off: as before, NONE and PERSON): both forms are VALID; a word of letters, and a value one letter short
  of the form, stay NONE; under its own label, the licence is covered. Without the change, 2 of the 3 fail. My first
  fixture for the padded form put the `*` in the wrong place (the form pads the last name only) and failed; the fixture
  was corrected, the test was not loosened.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-infrastructure -am test "-Dtest=WashingtonLicence*Test,OwnLabelRule*Test,Task0193OneDigitOffTest,Task0177IdCardLabelsTest,Task0188NoOverRedactionTest,*Licen*Test,SensitiveCandidatePlausibilityPolicyTest" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 92, infrastructure 12, 0 failures. With the switch: `-Dtest=WashingtonLicence*Test,TaskC3DetectionSettingsTest,OwnLabelRule*Test,*Licen*Test` -pl securedoc-api -am:
  application 93, infrastructure 12, API 26, 0 failures (`TaskC3DetectionSettingsTest` counts 32). The full suite runs on GitHub's CI (STANDING-RULES §5: no full Maven
  beside a GPU run).
- Replay over every trace (local rounds and the Lambda chain): every value of the Washington form in a licence step
  (AI proposal, rejected AI finding, finding, own-label proposal, rules decision) is a true value of the key; none is a
  must-not value. One value outside the key has the form, but only as a NATIONAL_ID_NUMBER in the final check, a kind
  this change does not touch. So 0 new wrong covers, and 0 true values lost.

No other product's name or behaviour in code.
