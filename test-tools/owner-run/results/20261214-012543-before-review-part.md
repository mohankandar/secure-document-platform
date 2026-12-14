# Owner test round 20261214-012543 · before-review · set fs1w

2026-12-14 01:27 UTC · commit `70d2c849` · text model qwen3.5:9b · vision model qwen3-vl:8b-instruct · reasoning effort none · AI server http://localhost:11434 · reading python (http://127.0.0.1:8765), clean-up off · reading fallbacks 0 · documents read: python 14, mixed 0, standard 0

Redaction kinds on for the entity (locked ones always on): BANK_ACCOUNT_NUMBER, BANK_ROUTING_NUMBER, CREDIT_CARD_NUMBER, CREDIT_SCORE, CVV, DATE_OF_BIRTH, DRIVERS_LICENSE_NUMBER, EIN, NATIONAL_ID_NUMBER, PASSPORT_NUMBER, PIN, SSN

## Totals

| | |
|---|---|
| Leaks (values still readable in a delivered file) | **0** |
| Unreadable page accepted unchanged (values on a page held as unreadable, released unchanged; apart from leaks) | 0 |
| Extra redaction (words covered that are not sensitive) | 0 |
| Automatic (done before anyone touched it) | 0 of 2 cases (0%) |
| Cases stuck (no change for 15 minutes) | 0 |
| Cases waiting for a person | 2 |
| Findings | 29 (sent to a person 13, without a place 3) |
| Unread pages | 3 |
| Folder drops | 2: 2 taken, 0 refused, 0 waiting |
| Files not delivered (yet) | 14 |
| Cases to Review (in Review before anyone touched them: a finding, a page to check, the case field check, or other) | 2 of 2 |
| Controls flagged (should be 0) | 0 |
| In Review with nothing in the Review queue (should be 0) | 0 |

Target (round 5): 0 leaks, at most 2 of 2 cases to Review. Here: 0 leaks, 2 to Review (met).

## v6 score (task 0153)

Values to cover: **26** (the expected file; the task named 235). Covered 0, **missed 0**, on an unreadable page accepted unchanged 0 (apart from missed), in files not delivered (yet) 26. Hard for OCR: 11 (missed 0).

Must-not values: 79 (the task named 419). **Wrongly covered 0**; read on neither page 0; kept (reading differs: placed nowhere, no cover, read only on the original) 0; not delivered (yet) 79.

Cases: exported 0, to Review 2, stopped 0 (of 2).

**Review, two ways** (owner 9 Dec 01:19/01:22): true review = held only on values no person can read; system review = the rest, the R3 target at most 30 in 1,000 contracts; stopped: IT apart (0331).

System review 2 of 2 = 1000 per 1,000 (target at most 30); true review 0 = 0 per 1,000 (not counted); stopped: IT 0 = 0 per 1,000.

| Era | Cases | Review | True review | System review | System % |
|---|---|---|---|---|---|
| 1975-1989 | 1 | 1 | 0 | 1 | 100 |
| 1990-2005 | 1 | 1 | 0 | 1 | 100 |

**Found but asked** (owner 11 Dec 16:33, first priority): items sent to a person whose value was already found and placed. Truth from the answer key: true value / must-not / neither.

Found but asked: 10 items in 2 cases.

| Kind | Reason | Items | True value | Must-not | Neither |
|---|---|---|---|---|---|
| DRIVERS_LICENSE_NUMBER | LABEL_NOT_RECOGNISED | 2 | 1 | 0 | 1 |
| CREDIT_CARD_NUMBER | CHARACTERS_UNSURE | 1 | 0 | 0 | 1 |
| CREDIT_CARD_NUMBER | SHAPE_NOT_VALID | 1 | 0 | 0 | 1 |
| CREDIT_CARD_NUMBER | STRONG_SHAPE_NO_LABEL | 1 | 1 | 0 | 0 |
| CREDIT_SCORE | CHARACTERS_UNSURE | 1 | 0 | 0 | 1 |
| DATE_OF_BIRTH | CHARACTERS_UNSURE | 1 | 0 | 0 | 1 |
| DRIVERS_LICENSE_NUMBER | LEFT_READABLE | 1 | 0 | 1 | 0 |
| SSN | OTHER_LABEL_CLAIMS | 1 | 0 | 1 | 0 |
| SSN | STRONG_SHAPE_NO_LABEL | 1 | 0 | 0 | 1 |

| Kind | Covered | Missed | Hard for OCR: covered | Hard for OCR: missed | Not delivered |
|---|---|---|---|---|---|
| BANK_ACCOUNT_NUMBER | 0 | 0 | 0 | 0 | 3 |
| BANK_ROUTING_NUMBER | 0 | 0 | 0 | 0 | 3 |
| CREDIT_CARD_NUMBER | 0 | 0 | 0 | 0 | 3 |
| CREDIT_SCORE | 0 | 0 | 0 | 0 | 1 |
| CVV | 0 | 0 | 0 | 0 | 3 |
| DATE_OF_BIRTH | 0 | 0 | 0 | 0 | 3 |
| DRIVERS_LICENSE_NUMBER | 0 | 0 | 0 | 0 | 3 |
| EIN | 0 | 0 | 0 | 0 | 2 |
| SSN | 0 | 0 | 0 | 0 | 5 |

| Trap | Field check expected | Outcome | As expected |
|---|---|---|---|

Field-check cases as expected: **0 of 0**.

## Measures (task 0166, LV-Test-Strategy §4) · set fs1w

Per kind. Leaks: values still readable in a delivered file, before review and as proposed (the stand-in reviewer). Covered automatically: before anyone touched the case. To a person: findings sent to Review, by reason (the finding's reason code). Covered while off: values of a kind the entity has off that were covered anyway. Box: covered values whose redaction box sits on the value (centre covered, half overlapped) / not; "-" where the expected file has no boxes.

| Kind | On | Values | Leaks before review | Leaks as proposed | Covered automatically | To a person (reason n) | Covered while off | Box on / off |
|---|---|---|---|---|---|---|---|---|
| BANK_ACCOUNT_NUMBER | yes | 3 | 0 | - | 0 | 0 | - | - |
| BANK_ROUTING_NUMBER | yes | 3 | 0 | - | 0 | 0 | - | - |
| CREDIT_CARD_NUMBER | yes | 3 | 0 | - | 0 | CHARACTERS_UNSURE 1, SHAPE_NOT_VALID 1, STRONG_SHAPE_NO_LABEL 1 | - | - |
| CREDIT_SCORE | yes | 1 | 0 | - | 0 | CHARACTERS_UNSURE 1 | - | - |
| CVV | yes | 3 | 0 | - | 0 | 0 | - | - |
| DATE_OF_BIRTH | yes | 3 | 0 | - | 0 | CHARACTERS_UNSURE 1 | - | - |
| DRIVERS_LICENSE_NUMBER | yes | 3 | 0 | - | 0 | LABEL_NOT_RECOGNISED 2, LEFT_READABLE 1 | - | - |
| EIN | yes | 2 | 0 | - | 0 | 0 | - | - |
| NATIONAL_ID_NUMBER | yes | 0 | 0 | - | - | 0 | - | - |
| PASSPORT_NUMBER | yes | 0 | 0 | - | - | 0 | - | - |
| PIN | yes | 0 | 0 | - | - | 0 | - | - |
| SSN | yes | 5 | 0 | - | 0 | OTHER_LABEL_CLAIMS 1, STRONG_SHAPE_NO_LABEL 1 | - | - |

| Set | |
|---|---|
| Must-not values wrongly covered | 0 of 79 |
| Must-not values kept, reading differs (placed nowhere, no cover, read only on the original) | 0 of 79 |
| False page checks (a page check on a page with no value of a kind turned on, none expected) | 0 of 3 page checks |
| Field-check traps as expected | - |
| Pages read by the vision model | 12 |
| Time: first job queued to last job done (s) | 79 |
| Time: median case, dropped to settled (s) | 82 |


## Leaks, over-redaction and Review cost (task 0183) · round 20261214-012543 · commit `70d2c849`

Leaks: **0** before review. Over-redaction: **0** before review. Cases to Review: **2 of 2**.

**Review cost** (before review; ranked by the cases each cause alone sends to Review)

| Reason code | Detector | Items | Cases | Cases it alone sends to Review |
|---|---|---|---|---|
| CHARACTERS_UNSURE | vision | 3 | 1 | 0 |
| ITEM_NOT_PLACED | vision-page-check | 2 | 1 | 0 |
| LABEL_NOT_RECOGNISED | ai:qwen3.5:9b | 1 | 1 | 0 |
| LABEL_NOT_RECOGNISED | vision | 1 | 1 | 0 |
| LEFT_READABLE | final-check | 1 | 1 | 0 |
| OTHER_LABEL_CLAIMS | own-label-rule | 1 | 1 | 0 |
| SHAPE_NOT_VALID | final-check | 1 | 1 | 0 |
| STRONG_SHAPE_NO_LABEL | own-label-rule | 1 | 1 | 0 |
| STRONG_SHAPE_NO_LABEL | vision | 1 | 1 | 0 |
| TEXT_NOT_READABLE | vision-page-check | 1 | 1 | 0 |

Time: first job queued to last job done 79 s. FIND: 14 jobs, working 25 s, waiting 341 s. VISION: 12 jobs, working 72 s, waiting 113 s. (0 PIPELINE_STATUS lines.)


## Result block (owner 12 Dec)

**Result block · set fs1w · manager's vision Full read**

| Measure | Result |
|---|---|
| Leaks | 0 before review |
| Wrong covers (over-redaction) | 0 before review (of 79 must-not) |
| Covered | 0 of 26 before review |
| Review: system / true | 2 / 0 of 2 |
| Stopped (IT) | 0 |
| Clerk and assistants alone (first check) | Review 2 · misses: measured only with the manager's vision off |
| With the manager (second check) | Review 2 · it caught 2 item(s), sending 0 case(s) to Review alone |


## Time per stage (task 0153: measured, not fixed)

First job queued to last job done: 79 s. Vision pages read: 12; per page 6.0 s on average, median 5.7 s, 90 % within 8.1 s, slowest 12.8 s.

| Stage | Jobs done | Queued to done (s, all jobs) | Working (s, from the log) | Waiting (s) | First queued to last done (s) |
|---|---|---|---|---|---|
| TEXT | 14 | 135 | 30 | 105 | 18 |
| FIND | 14 | 367 | 25 | 341 | 52 |
| VISION | 12 | 185 | 72 | 113 | 42 |
| REDACT | 14 | 193 | 69 | 124 | 29 |

## Controls flagged

Values or whole documents that must NOT give a finding. Kinds and pages only.

| Drop | File | Type | Control | Flagged (kind, page) |
|---|---|---|---|---|

## Consistency per document type

Findings per document type and kind: automatic, or sent to a person. **Mixed** = automatic in some files of the type and sent to a person in others.

| Document type | Kind | Automatic (files) | To a person (files) | Mixed |
|---|---|---|---|---|
| 1099 | EIN | 1 (1) | 0 (0) | - |
| ach authorization | BANK_ACCOUNT_NUMBER | 2 (2) | 0 (0) | - |
| ach authorization | BANK_ROUTING_NUMBER | 2 (2) | 0 (0) | - |
| card authorization | CREDIT_CARD_NUMBER | 0 (0) | 2 (2) | - |
| card update form | CREDIT_CARD_NUMBER | 0 (0) | 1 (1) | - |
| card update form | CVV | 1 (1) | 0 (0) | - |
| collection letter | BANK_ROUTING_NUMBER | 1 (1) | 0 (0) | - |
| collection letter | SSN | 1 (1) | 1 (1) | **mixed** |
| loan application | CREDIT_SCORE | 0 (0) | 1 (1) | - |
| loan application | DATE_OF_BIRTH | 0 (0) | 1 (1) | - |
| loan application | DRIVERS_LICENSE_NUMBER | 0 (0) | 1 (1) | - |
| loan application | SSN | 0 (0) | 1 (1) | - |
| US driver license copy, OH (image) | DATE_OF_BIRTH | 1 (1) | 0 (0) | - |
| US driver license copy, OH (image) | DRIVERS_LICENSE_NUMBER | 0 (0) | 1 (1) | - |
| US driver license copy, WV (image) | DATE_OF_BIRTH | 1 (1) | 0 (0) | - |
| US driver license copy, WV (image) | DRIVERS_LICENSE_NUMBER | 1 (1) | 1 (1) | **mixed** |
| Voided check (image, MICR line) | BANK_ACCOUNT_NUMBER | 1 (1) | 0 (0) | - |
| Voided check (image, MICR line) | BANK_ROUTING_NUMBER | 1 (1) | 0 (0) | - |
| w2 | EIN | 1 (1) | 0 (0) | - |
| w2 | SSN | 1 (1) | 0 (0) | - |
| w9 | SSN | 1 (1) | 0 (0) | - |

Mixed: collection letter / SSN; US driver license copy, WV (image) / DRIVERS_LICENSE_NUMBER.

## Intake

| Drop | Files | Result | Code | Case | Status | Time |
|---|---|---|---|---|---|---|
| fs1w-14-financial-westbrook | 7 | taken (ACCEPTED) | - | 7e557cfd | PENDING_REVIEW | 70 s |
| fs1w-34-financial-whitlock | 7 | taken (ACCEPTED) | - | efcd4d99 | PENDING_REVIEW | 82 s |

## Findings per case

| Drop | Findings | Kinds | Sent to a person (reasons) | Without a place | Unread pages | Case field check (task 0107) |
|---|---|---|---|---|---|---|
| fs1w-14-financial-westbrook | 17 | BANK_ACCOUNT_NUMBER 1, BANK_ROUTING_NUMBER 1, CREDIT_CARD_NUMBER 2, CREDIT_SCORE 1, CVV 1, DATE_OF_BIRTH 2, DRIVERS_LICENSE_NUMBER 2, EIN 1, SSN 3, UNREAD_PAGE 3 | 10 (SHAPE_NOT_VALID 1, CHARACTERS_UNSURE 3, LABEL_NOT_RECOGNISED 2, STRONG_SHAPE_NO_LABEL 1, TEXT_NOT_READABLE 1, ITEM_NOT_PLACED 2) | 3 | 3 | - |
| fs1w-34-financial-whitlock | 12 | BANK_ACCOUNT_NUMBER 2, BANK_ROUTING_NUMBER 3, CREDIT_CARD_NUMBER 1, DATE_OF_BIRTH 1, DRIVERS_LICENSE_NUMBER 2, EIN 1, SSN 2 | 3 (STRONG_SHAPE_NO_LABEL 1, LEFT_READABLE 1, OTHER_LABEL_CLAIMS 1) | 0 | 0 | - |

## Per file

| File | Delivered | Leaks (page: kind, read by) | Extra redaction (page: words) |
|---|---|---|---|
| 617374118052-01-card-authorization.pdf | no | - | - |
| 617374118052-02-w9-like.pdf | no | - | - |
| 617374118052-03-w2-like.pdf | no | - | - |
| 617374118052-04-loan-application.pdf | no | - | - |
| 617374118052-05-drivers-license.pdf | no | - | - |
| 617374118052-06-ach-authorization.pdf | no | - | - |
| 617374118052-07-card-update-form.pdf | no | - | - |
| 619195820553-01-voided-check.pdf | no | - | - |
| 619195820553-02-1099-like.pdf | no | - | - |
| 619195820553-03-mortgage-note.pdf | no | - | - |
| 619195820553-04-drivers-license.pdf | no | - | - |
| 619195820553-05-card-authorization.pdf | no | - | - |
| 619195820553-06-ach-authorization.pdf | no | - | - |
| 619195820553-07-collection-letter.pdf | no | - | - |

How to read this: README.md next to the tool. Values are never shown here, only kinds and pages.
