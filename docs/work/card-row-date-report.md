# A date of birth the AI alone proposed, on a card row: report

Queue A, 14 Dec 2026, 10:00 ORDER, working-10 cause 3 (design chat 10:44: "dates covered as other kinds … extend 0396's role check to card rows"). Branch `fix/card-row-date`, on `fix/card-context-words` (`3fec5cfc`; it uses that branch's `card-context` pack list).

## The cause

Working 10, check 1 alone (round 20261214-150239): on two state disclosures (MI, NV) the text AI proposed the card deposit date as a date of birth, with no context. The date is printed beside the signature and on the card row ("Deposit paid by card … on mm/dd/yyyy"). No birth label owns it, so it went to a person (`LABEL_NOT_RECOGNISED`) and, as proposed, was covered.

A first idea, "drop an AI date of birth with no birth word anywhere", was refused by the replay: 18 true dates of birth are among such proposals.

## The fix

Behind `securedoc.detection.card-row-date.enabled` (default off): a date the AI calls a date of birth is rejected (`CARD_ROW_DATE`) when a copy of it on the page stands on a row holding a card word (language pack `card-context`), and no copy stands on a row, or under a row, that names a birth label (the pack's DATE_OF_BIRTH labels). A copy right under a birth row keeps the date as before (fail closed). Rules' findings are not touched; only the AI's proposal.

**C's guard (look 11:34):** a card word alone does not make a card row. The row must also hold a card number, whole or masked: a run of four digits or more (spaces and dashes between) or four mask characters. So "Cardholder: … <date of birth>" with no card number stays as before. C proposed a year guard (a date within the last 14 years). The replay shows that would keep every one of the dates this fix drops: all 42 copies have years before 2012, because the test documents' deposit dates are not recent. The card-number guard closes the same risk and keeps the fix.

**Known limit (C 11:34):** copies are matched by their printed text, so a copy under a birth label printed in another format ("2/11/1980" against "02/11/1980") is not seen. The replay has no such case.

## Replay on earlier cases

Every AI-alone date-of-birth proposal in the 14 traced rounds on this machine (9 Lambda rounds of 14 Dec, 5 local; 2929 pages), scored against the keys:

- the rule drops **12 must-not values, 0 true dates of birth** (42 copies across the rounds; the same 42 with C's card-number guard);
- 12 true dates of birth and 5 must-not values are unchanged.

## Tests

- New `CardRowDatesTest` (application, 5): the card row, a birth label on the row or the row above, no card word, the value not on the page, and (C's guard) a card word with no card number on the row.
- New `CardRowDateDetectionTest` (api, 3), the service with a stub AI server: on, the deposit date is no date of birth and the birth date stays; off, as before; a copy right under the birth row keeps the date. The first version of the fixture put the signature row right under the "born" sentence, so the test failed as the rule meant it to; I added a neutral line to the fixture and kept that case as the third test.
- `TaskC3DetectionSettingsTest` (17 settings, `cardRowDate=off`, flipped on) and `OperationsLogLinesTest` pass.

Full suite, `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend), first commit: domain 238, application 1367, infrastructure 577 (132 skipped), api 1685 (229 skipped), 0 failures, 0 errors. With C's guard: domain 238, application 1368, infrastructure 577 (132 skipped), api 1685 (229 skipped), 1 failure: `NoRedactedValueSavedTest.aComplianceReportOfTheseRecordsHoldsNoValue`, a chance match of a 4-digit test value inside the report record's random SHA-256 fingerprint (the test masks random ids and times, not hashes); unrelated to this change, it passed on 2 reruns alone. Not changed.

## Docs

Map `docs/architecture/maps/01-detection/01-rules.md`.

## C's follow-up (look 11:48): a card number is a card's number

"A run of four digits or more" also took a year, a ZIP, a ZIP+4 or a phone on a card-word row ("Cardholder: ... Seattle
WA 98101 02/11/1980"). Now the row's card number is a whole card's run of 13 to 19 digits (spaces and dashes between),
four mask characters, or four digits right after a mask or "ending (in)". Same switch; it can only keep more dates held.

- `CardRowDatesTest` 6 (one more): a year, a ZIP, a ZIP+4 and a phone are no card number; "ending in 4471", "****4471"
  and a 15-digit card are.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=CardRowDate*Test,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`, 0 failures.
- Replay (every recorded round 12-14 Dec and the Lambda chain; each AI date-of-birth proposal, old pattern against new):
  the 18 card-row dates the old pattern frees (all must-not) are freed by the new one too; neither frees a true birth
  date. No change on the recorded pages; the year/ZIP/phone gap is closed.

No other product's name or behaviour in code.
