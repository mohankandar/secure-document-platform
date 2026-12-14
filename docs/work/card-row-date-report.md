# A date of birth the AI alone proposed, on a card row: report

Queue A, 14 Dec 2026, 10:00 ORDER, working-10 cause 3 (design chat 10:44: "dates covered as other kinds … extend 0396's role check to card rows"). Branch `fix/card-row-date`, on `fix/card-context-words` (`3fec5cfc`; it uses that branch's `card-context` pack list).

## The cause

Working 10, check 1 alone (round 20261214-150239): on two state disclosures (MI, NV) the text AI proposed the card deposit date as a date of birth, with no context. The date is printed beside the signature and on the card row ("Deposit paid by card … on mm/dd/yyyy"). No birth label owns it, so it went to a person (`LABEL_NOT_RECOGNISED`) and, as proposed, was covered.

A first idea, "drop an AI date of birth with no birth word anywhere", was refused by the replay: 18 true dates of birth are among such proposals.

## The fix

Behind `securedoc.detection.card-row-date.enabled` (default off): a date the AI calls a date of birth is rejected (`CARD_ROW_DATE`) when a copy of it on the page stands on a row holding a card word (language pack `card-context`), and no copy stands on a row, or under a row, that names a birth label (the pack's DATE_OF_BIRTH labels). A copy right under a birth row keeps the date as before (fail closed). Rules' findings are not touched; only the AI's proposal.

## Replay on earlier cases

Every AI-alone date-of-birth proposal in the 14 traced rounds on this machine (9 Lambda rounds of 14 Dec, 5 local; 2929 pages), scored against the keys:

- the rule drops **12 must-not values, 0 true dates of birth**;
- 12 true dates of birth and 5 must-not values are unchanged.

## Tests

- New `CardRowDatesTest` (application, 4): the card row, a birth label on the row or the row above, no card word, the value not on the page.
- New `CardRowDateDetectionTest` (api, 3), the service with a stub AI server: on, the deposit date is no date of birth and the birth date stays; off, as before; a copy right under the birth row keeps the date. The first version of the fixture put the signature row right under the "born" sentence, so the test failed as the rule meant it to; I added a neutral line to the fixture and kept that case as the third test.
- `TaskC3DetectionSettingsTest` (17 settings, `cardRowDate=off`, flipped on) and `OperationsLogLinesTest` pass.

Full suite, `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend): domain 238, application 1367, infrastructure 577 (132 skipped), api 1685 (229 skipped), 0 failures, 0 errors.

## Docs

Map `docs/architecture/maps/01-detection/01-rules.md`.

No other product's name or behaviour in code.
