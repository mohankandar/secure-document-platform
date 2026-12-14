# Owner test round 20261130-031826 · before-review · set real-v3

2026-11-30 03:20 UTC · commit `336cdc21` · text model qwen3.5:9b · vision model qwen3-vl:8b-instruct · Ollama 0.40.18

Redaction kinds on for the entity (locked ones always on): CREDIT_CARD_NUMBER, CREDIT_SCORE, CVV, DATE_OF_BIRTH, PIN, SSN

## Totals

| | |
|---|---|
| Leaks (values still readable in a delivered file) | **0** |
| Extra redaction (words covered that are not sensitive) | 9 |
| Automatic (done before anyone touched it) | 1 of 1 cases (100%) |
| Cases stuck (no change for 15 minutes) | 0 |
| Cases waiting for a person | 0 |
| Findings | 3 (sent to a person 0, without a place 0) |
| Unread pages | 0 |
| Folder drops | 1: 1 taken, 0 refused, 0 waiting |
| Files not delivered (yet) | 0 |
| Cases to Review (a finding or a case field check waits for a person) | 0 of 1 |
| Controls flagged (should be 0) | 0 |

Target (round 5): 0 leaks, at most 2 of 1 cases to Review. Here: 0 leaks, 0 to Review (met).

## Controls flagged

Values or whole documents that must NOT give a finding. Kinds and pages only.

| Drop | File | Type | Control | Flagged (kind, page) |
|---|---|---|---|---|

## Consistency per document type

Findings per document type and kind: automatic, or sent to a person. **Mixed** = automatic in some files of the type and sent to a person in others.

| Document type | Kind | Automatic (files) | To a person (files) | Mixed |
|---|---|---|---|---|
| Promissory note + TIL | SSN | 1 (1) | 0 (0) | - |
| Purchase agreement | DATE_OF_BIRTH | 1 (1) | 0 (0) | - |
| Purchase agreement | SSN | 1 (1) | 0 (0) | - |

Mixed: none.

## Intake

| Drop | Files | Result | Code | Case | Status | Time |
|---|---|---|---|---|---|---|
| real-01-underwood | 3 | taken (ACCEPTED) | - | 01577627 | COMPLETED | 79 s |

## Findings per case

| Drop | Findings | Kinds | Sent to a person (reasons) | Without a place | Unread pages | Case field check (task 0107) |
|---|---|---|---|---|---|---|
| real-01-underwood | 3 | DATE_OF_BIRTH 1, SSN 2 | 0 | 0 | 0 | CLEAR |

## Per file

| File | Delivered | Leaks (page: kind, read by) | Extra redaction (page: words) |
|---|---|---|---|
| 610008893969-autopay-enrollment.pdf | yes, 1 pages | none | none |
| 610008893969-promissory-note-TIL.pdf | yes, 2 pages | none | none |
| 610008893969-purchase-agreement.pdf | yes, 4 pages | none | p1: 7; p2: 1; p4: 1 |

How to read this: README.md next to the tool. Values are never shown here, only kinds and pages.
