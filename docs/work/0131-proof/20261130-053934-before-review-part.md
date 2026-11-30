# Owner test round 20261130-053934 · before-review · set real-v3

2026-11-30 05:43 UTC · commit `3399770a` · text model qwen3.5:9b · vision model qwen3-vl:8b-instruct · Ollama 0.40.18

Redaction kinds on for the entity (locked ones always on): BANK_ACCOUNT_NUMBER, BANK_ROUTING_NUMBER, CREDIT_CARD_NUMBER, CREDIT_SCORE, CVV, DATE_OF_BIRTH, DRIVERS_LICENSE_NUMBER, PIN, SSN

## Totals

| | |
|---|---|
| Leaks (values still readable in a delivered file) | **0** |
| Extra redaction (words covered that are not sensitive) | 96 |
| Automatic (done before anyone touched it) | 7 of 9 cases (78%) |
| Cases stuck (no change for 15 minutes) | 0 |
| Cases waiting for a person | 2 |
| Findings | 70 (sent to a person 1, without a place 1) |
| Unread pages | 1 |
| Folder drops | 9: 9 taken, 0 refused, 0 waiting |
| Files not delivered (yet) | 4 |
| Cases to Review (in Review before anyone touched them: a finding, a page to check, the case field check, or other) | 2 of 9 |
| Controls flagged (should be 0) | 0 |
| In Review with nothing in the Review queue (should be 0) | 0 |

Target (round 5): 0 leaks, at most 2 of 9 cases to Review. Here: 0 leaks, 2 to Review (met).

## Controls flagged

Values or whole documents that must NOT give a finding. Kinds and pages only.

| Drop | File | Type | Control | Flagged (kind, page) |
|---|---|---|---|---|
| real-02-marchetti | 610047090557-credit-application.pdf | Credit application | Reference Number - should NOT be a finding | none |
| real-10-whitaker | 610050686137-credit-application.pdf | Credit application | Reference Number - should NOT be a finding | none |
| real-18-holloway | 610034683803-club-rules-POS-receipt.pdf | Club rules + POS receipt | long legal text, no sensitive values - should produce no findings | none |
| real-18-holloway | 610034683803-credit-application.pdf | Credit application | Reference Number - should NOT be a finding | none |
| real-21-halvorsen | 610076137036-club-rules-POS-receipt.pdf | Club rules + POS receipt | long legal text, no sensitive values - should produce no findings | none |
| real-24-pemberton | 610099717670-club-rules-POS-receipt.pdf | Club rules + POS receipt | long legal text, no sensitive values - should produce no findings | none |

## Consistency per document type

Findings per document type and kind: automatic, or sent to a person. **Mixed** = automatic in some files of the type and sent to a person in others.

| Document type | Kind | Automatic (files) | To a person (files) | Mixed |
|---|---|---|---|---|
| Autopay enrollment | BANK_ACCOUNT_NUMBER | 4 (3) | 0 (0) | - |
| Autopay enrollment | BANK_ROUTING_NUMBER | 1 (1) | 0 (0) | - |
| Autopay enrollment | CREDIT_CARD_NUMBER | 2 (2) | 0 (0) | - |
| Credit application | CREDIT_SCORE | 3 (3) | 0 (0) | - |
| Credit application | DATE_OF_BIRTH | 3 (3) | 0 (0) | - |
| Credit application | DRIVERS_LICENSE_NUMBER | 3 (3) | 0 (0) | - |
| Credit application | SSN | 3 (3) | 0 (0) | - |
| ID copy | DATE_OF_BIRTH | 7 (6) | 0 (0) | - |
| ID copy | DRIVERS_LICENSE_NUMBER | 6 (6) | 0 (0) | - |
| Promissory note + TIL | SSN | 6 (6) | 0 (0) | - |
| Purchase agreement | DATE_OF_BIRTH | 10 (6) | 0 (0) | - |
| Purchase agreement | SSN | 10 (6) | 0 (0) | - |
| Purchase agreement (signed, scanned) | DATE_OF_BIRTH | 5 (3) | 0 (0) | - |
| Purchase agreement (signed, scanned) | SSN | 6 (3) | 0 (0) | - |

Mixed: none.

## Intake

| Drop | Files | Result | Code | Case | Status | Time |
|---|---|---|---|---|---|---|
| real-02-marchetti | 5 | taken (ACCEPTED) | - | 7241baef | COMPLETED | 180 s |
| real-05-ramirez | 2 | taken (ACCEPTED) | - | 7960718c | PENDING_REVIEW | 120 s |
| real-08-achebe | 2 | taken (ACCEPTED) | - | ce646c15 | COMPLETED | 185 s |
| real-10-whitaker | 5 | taken (ACCEPTED) | - | 09373a6d | COMPLETED | 186 s |
| real-13-vasquez | 2 | taken (ACCEPTED) | - | 209ce856 | COMPLETED | 175 s |
| real-16-whitfield | 2 | taken (ACCEPTED) | - | 6ebcca25 | PENDING_REVIEW | 166 s |
| real-18-holloway | 6 | taken (ACCEPTED) | - | 83d77880 | COMPLETED | 188 s |
| real-21-halvorsen | 3 | taken (ACCEPTED) | - | ad2307db | COMPLETED | 180 s |
| real-24-pemberton | 3 | taken (ACCEPTED) | - | e707af01 | COMPLETED | 169 s |

## Findings per case

| Drop | Findings | Kinds | Sent to a person (reasons) | Without a place | Unread pages | Case field check (task 0107) |
|---|---|---|---|---|---|---|
| real-02-marchetti | 13 | BANK_ACCOUNT_NUMBER 1, CREDIT_CARD_NUMBER 1, CREDIT_SCORE 1, DATE_OF_BIRTH 4, DRIVERS_LICENSE_NUMBER 2, SSN 4 | 0 | 0 | 0 | CLEAR |
| real-05-ramirez | 7 | DATE_OF_BIRTH 3, DRIVERS_LICENSE_NUMBER 1, SSN 2, UNREAD_PAGE 1 | 1 (final-check 1) | 1 | 1 | - |
| real-08-achebe | 3 | DATE_OF_BIRTH 1, SSN 2 | 0 | 0 | 0 | CLEAR |
| real-10-whitaker | 13 | BANK_ACCOUNT_NUMBER 1, CREDIT_CARD_NUMBER 1, CREDIT_SCORE 1, DATE_OF_BIRTH 4, DRIVERS_LICENSE_NUMBER 2, SSN 4 | 0 | 0 | 0 | CLEAR |
| real-13-vasquez | 7 | DATE_OF_BIRTH 4, DRIVERS_LICENSE_NUMBER 1, SSN 2 | 0 | 0 | 0 | CLEAR |
| real-16-whitfield | 6 | DATE_OF_BIRTH 2, SSN 4 | 0 | 0 | 0 | HELD: contract_number LOOKS_ALIKE |
| real-18-holloway | 12 | BANK_ACCOUNT_NUMBER 2, BANK_ROUTING_NUMBER 1, CREDIT_SCORE 1, DATE_OF_BIRTH 3, DRIVERS_LICENSE_NUMBER 2, SSN 3 | 0 | 0 | 0 | CLEAR |
| real-21-halvorsen | 4 | DATE_OF_BIRTH 2, DRIVERS_LICENSE_NUMBER 1, SSN 1 | 0 | 0 | 0 | CLEAR |
| real-24-pemberton | 5 | DATE_OF_BIRTH 2, SSN 3 | 0 | 0 | 0 | CLEAR |

## Per file

| File | Delivered | Leaks (page: kind, read by) | Extra redaction (page: words) |
|---|---|---|---|
| 610047090557-autopay-enrollment.pdf | yes, 1 pages | none | p1: 20 |
| 610047090557-credit-application.pdf | yes, 1 pages | none | p1: 2 |
| 610047090557-id-copy.pdf | yes, 1 pages | none | none |
| 610047090557-promissory-note-TIL.pdf | yes, 2 pages | none | p2: 1 |
| 610047090557-purchase-agreement.pdf | yes, 4 pages | none | p1: 3 |
| 610087916827-id-copy.pdf | no | - | - |
| 610087916827-purchase-agreement.pdf | no | - | - |
| 610070497478-promissory-note-TIL.pdf | yes, 2 pages | none | p2: 2 |
| 610070497478-purchase-agreement-signed-scan.pdf | yes, 3 pages | none | none |
| 610050686137-autopay-enrollment.pdf | yes, 1 pages | none | p1: 18 |
| 610050686137-credit-application.pdf | yes, 1 pages | none | p1: 1 |
| 610050686137-id-copy.pdf | yes, 1 pages | none | none |
| 610050686137-promissory-note-TIL.pdf | yes, 2 pages | none | none |
| 610050686137-purchase-agreement.pdf | yes, 5 pages | none | p1: 9 |
| 610088226205-id-copy.pdf | yes, 1 pages | none | p1: 3 |
| 610088226205-purchase-agreement.pdf | yes, 4 pages | none | p1: 10; p2: 2; p3: 1 |
| 610050223890-promissory-note-TIL.pdf | no | - | - |
| 610050223890-purchase-agreement-signed-scan.pdf | no | - | - |
| 610034683803-autopay-enrollment.pdf | yes, 1 pages | none | p1: 13 |
| 610034683803-club-rules-POS-receipt.pdf | yes, 12 pages | none | p2: 1; p3: 1 |
| 610034683803-credit-application.pdf | yes, 1 pages | none | p1: 1 |
| 610034683803-id-copy.pdf | yes, 1 pages | none | none |
| 610034683803-promissory-note-TIL.pdf | yes, 2 pages | none | none |
| 610034683803-purchase-agreement.pdf | yes, 4 pages | none | p1: 2; p2: 1; p4: 1 |
| 610076137036-club-rules-POS-receipt.pdf | yes, 12 pages | none | p4: 1 |
| 610076137036-id-copy.pdf | yes, 1 pages | none | none |
| 610076137036-purchase-agreement.pdf | yes, 3 pages | none | p3: 1 |
| 610099717670-club-rules-POS-receipt.pdf | yes, 16 pages | none | none |
| 610099717670-promissory-note-TIL.pdf | yes, 2 pages | none | p2: 1 |
| 610099717670-purchase-agreement-signed-scan.pdf | yes, 3 pages | none | p1: 1 |

How to read this: README.md next to the tool. Values are never shown here, only kinds and pages.
