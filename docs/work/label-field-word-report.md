# A field's caption is no number's label (w10, ts1w-13)

Order: design chat 14 Dec 13:58 (T19 answered: "label-field-word: yes, build it").

## Cause

ts1w-13's credit application (rounds 20261214-173538, -180745, -183320, the same rows in all three): "H… (DL #)", then
"HI (DL State)", then "(…) …-…… (Home Phone)". The rules took the phone's last seven digits as a licence candidate.
Its own label was the "DL" of "(DL State)", in the line above, so the phone was covered as a licence. Spent-label had
nothing to do with it: that row holds no number. The 12:10 spent-label replay had searched any row within three of the
value and matched the "(DL #)" row instead (a method error, corrected; label replays now use the rule's own label place).

## Change

Switch `securedoc.detection.label-field-word.enabled` (default off; STARTUP_SETTINGS `labelFieldWord=`). With it on,
`OwnLabelRule.hitsIn` skips a label phrase whose next word in its cell is one of `FIELD_WORDS` (state, class, exp,
expires, expiration, expiry, issued, issue, iss, type, restrictions, restriction, restr, endorsements, category): "DL
State" and "Licence Class" are those fields' captions and label no number. A label at the end of its cell, or followed
by anything else, is found as before.

## Proof

- `LabelFieldWordTest` (application, 5), the page's boxes with made-up values: off, the state caption labels the phone
  piece and covers it, as before; on, the phone piece has no own label and is not covered (nothing further up takes
  over); on, the true licence keeps its "(DL #)" label and is covered; on, "Licence Class" labels no number;
  `FIELD_WORDS` holds no number word.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=LabelFieldWordTest,TaskC3DetectionSettingsTest,OwnLabelRule*Test,Task0325*Test,HyphenLabel*Test,CardContext*Test,*OwnLabel*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 75, infrastructure 14, API 2, 0 failures. `TaskC3DetectionSettingsTest` counts 39 settings. Full suite on
  GitHub's CI.
- Replay (every recorded round 12-14 Dec and the Lambda chain, 2,834 page traces; each cover's label read at the rule's
  own place): the switch changes **12 covers, all the key's must-not phone** (this page, detection and final check, in
  every round that holds it), **0 true values**.

No other product's name or behaviour in code.
