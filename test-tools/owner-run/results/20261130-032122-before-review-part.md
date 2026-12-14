# Owner test round 20261130-032122 · before-review

2026-11-30 03:22 UTC · commit `336cdc21` · text model qwen3.5:9b · vision model qwen3-vl:8b-instruct · Ollama 0.40.18

Redaction kinds on for the entity (locked ones always on): CREDIT_CARD_NUMBER, CREDIT_SCORE, CVV, DATE_OF_BIRTH, PIN, SSN

## Totals

| | |
|---|---|
| Leaks (values still readable in a delivered file) | **0** |
| Extra redaction (words covered that are not sensitive) | 0 |
| Automatic (done before anyone touched it) | 0 of 1 cases (0%) |
| Cases stuck (no change for 15 minutes) | 0 |
| Cases waiting for a person | 1 |
| Findings | 0 (sent to a person 0, without a place 0) |
| Unread pages | 0 |
| Folder drops | 1: 1 taken, 0 refused, 0 waiting |
| Files not delivered (yet) | 1 |

## Intake

| Drop | Files | Result | Code | Case | Status | Time |
|---|---|---|---|---|---|---|
| drop-13-clean-control | 1 | taken (ACCEPTED) | - | a1a78613 | PENDING_REVIEW | 6 s |

## Findings per case

| Drop | Findings | Kinds | Sent to a person (reasons) | Without a place | Unread pages | Case field check (task 0107) |
|---|---|---|---|---|---|---|
| drop-13-clean-control | 0 | - | 0 | 0 | 0 | HELD: contract_number NOT_FOUND, member_number NOT_FOUND |

## Per file

| File | Delivered | Leaks (page: kind, read by) | Extra redaction (page: words) |
|---|---|---|---|
| 12-clean-no-sensitive-data.pdf | no | - | - |

How to read this: README.md next to the tool. Values are never shown here, only kinds and pages.
