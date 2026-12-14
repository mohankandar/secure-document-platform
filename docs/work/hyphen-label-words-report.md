# A label the OCR read as one hyphened word (w10, ts1w-39)

Order: NOW.md (14 Dec 12:36), A task 5, (8): the SSN chain for ts1w-39. The SSN on the faxed points contract went to a
person (round 20261214-173538, `OTHER_LABEL_CLAIMS`, label "Mobile").

## Cause

The SSN sits in a column under the header "Member Social-Security #". The OCR read "Social-Security" as one word, so no
label phrase ("social security") matched the header over the value. The row under the value starts the next field
("Birthdate Mobile"), and "Mobile" stands right under the SSN, inside the caption gap. So the rule took "Mobile" as the
value's caption, a label of another kind, and sent the SSN to a person.

The same line with "Social-Security #:" on the value's own row was already found: only the header-above case missed.

## Change

Switch `securedoc.detection.hyphen-label-words.enabled` (default off; STARTUP_SETTINGS `hyphenLabelWords=`). With it on,
`PageWords` reads a word made only of letters joined by hyphens as its parts, each part with its share of the word's
box and its own offsets in the page text. A word with any digit (every value: "A-12-B", "987-65-4323") is never split.

C's look (12:55) found that splitting every hyphened word broke the pack's own hyphened labels ("d-o-b", "b-date",
"dl-no", "license-number", "pre-screen score": this morning's fs1w fix). So a word is split only when (a) it is not
itself a word of any pack phrase, and (b) its parts hold a label phrase. "co-borrower" and "Mary-Jane" stay one word, so
every other rule (running text, spent labels, filler skips) sees the page's words as before.

## Proof

- `HyphenLabelWordsTest` (application, 4), built on the page's own word boxes with made-up values: off, "Mobile" claims
  the SSN as on the real page; on, "Social-Security #" is the SSN's own label; on, "A-12-B", "co-borrower" and
  "Mary-Jane" stay one word; on, "D-O-B 01/02/1980" and "Pre-screen score 712" stay covered (C's cases).
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=HyphenLabelWordsTest,OwnLabelRule*Test,TaskC3DetectionSettingsTest,*LabelRow*Test,*Caption*Test,*ColumnHeader*Test,*CreditScore*Test,*Dob*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 60, API 4, 0 failures. `TaskC3DetectionSettingsTest` counts 32 settings. Full suite on GitHub's CI
  (STANDING-RULES §5).
- Replay over the OCR words of the last 4 local rounds and the Lambda chain (12 trace roots): only 2 hyphened words
  hold label words. "social-security" (5 readings, all on the ts1w-39 page: the fix) and "Savings-Bankuntil" (1, CO
  state disclosure, running text "held in escrow at Pinnacle Savings-Bankuntil the cancellation period ends", with no
  value of the kind after it and no finding on the page). So 0 new wrong covers and 0 true values lost.

## Not done here

An earlier guess (hold reason: the hyphen in a same-row label) was wrong; the test showed it and the cause above
replaced it.

No other product's name or behaviour in code.
