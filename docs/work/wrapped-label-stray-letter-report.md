# One stray letter before a wrapped value (w10, ts1w-02)

Order: design chat 14 Dec 13:58 ("(6) wrapped-label-stray-letter: yes, build it as proposed").

## Cause

ts1w-02's DE disclosure, a dot-matrix scan (rounds 20261214-170208 and the Lambda chain): "... purchaser's Missouri
driver licence DL" ends one line; the next starts "P <licence>", the "P" most likely a misread "#". Wrapped-label (task
0387 part 2) needs nothing left of the value on its row, so the "P" stopped it, the rules had no own label, and the AI's
licence went to a person (LABEL_NOT_RECOGNISED).

## Change

Switch `securedoc.detection.wrapped-label-stray-letter.enabled` (default off; STARTUP_SETTINGS
`wrappedLabelStrayLetter=`; it acts only with `wrapped-label` on). With it on, `OwnLabelRule.nothingOrAStrayLetter`
lets exactly one word left of the value on its row stand when it is a single letter. A mark ("|", "#", ":"), a digit, a
longer word or two words still stop it. Everything else of wrapped-label is unchanged: the label must be of the value's
own kind, end the line right above and start right of the value; the value's shape is tested on its own. The letter is
never part of the value.

## Proof

- `WrappedLabelStrayLetterTest` (application, 5), the pages' boxes with made-up values: off, the "P" stops the label as
  before; on, the licence is covered with "DL"; on, the routing number and the company ID behind a "|" give the same
  outcome as off; only one single letter counts as stray.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=WrappedLabelStrayLetterTest,TaskC3DetectionSettingsTest,OwnLabelRule*Test,*WrappedLabel*Test,Task0387*Test,*OwnLabel*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 61, infrastructure 10, API 2, 0 failures. `TaskC3DetectionSettingsTest` counts 39 settings. Full suite on
  GitHub's CI.
- Replay (every recorded round 12-14 Dec and the Lambda traces, 2,622 page traces): 23 rows start with one non-digit
  character before a value; 3 of them lie under a row ending like a label, and only the DE licence has a letter there.
  So 1 page gains an own label; 0 must-not values and 0 other true values change.

No other product's name or behaviour in code.
