# 0318 design: one evidence record per candidate

Assignment: the design chat, 9 Dec at 16:15 (b). Background: `queue/docs/Detection-Strategy-Design.md`, sections 4 and 13, and the foundation rule (4): one evidence record and one scoring method for every kind.

Branch `feature/0318-evidence-record`, from `feature/0317-kinds-list` `94c0731c`.

## 1. What it is

Every candidate gets one **evidence record**: every signal we have about it, in one place. This applies to every finding of every kind and every reader (text rules, the list's finder, the AI, vision, form fields, the final check).
- **What 0318 changes:** it only *records*. No cover, keep or person decision changes. Scoring from the record is 0319.
- **Shown as the reason:** in Review and in the redaction record, for example "covered because: SSN label, valid SSN, same number proven on page 3".
- **Never a value:** no digits or characters of a value, and no text read from the page except the label phrase as printed. That phrase is already stored today in `label_words`.

The existing `EvidenceRecord` (a finding's status history, not stored) is something else. The new type is `CandidateEvidence`, in `domain/finding`.

## 2. The signals and where each comes from today

| Signal | Values | Source today |
|---|---|---|
| Shape | `MATCHED` (one of the kind's shapes), `DAMAGED` (a misread of a shape), `NONE` (no shape: AI or vision alone) | `ValueShapes.of`, `ListKindFinder`, the rule readers |
| Proof | `PASSED`, `FAILED`, `MASKED`, `NO_PROOF`, and the check's name (`luhn`, `ssn-rules`, …) | `ProofChecks` (0317) |
| Words for | `OWN` (own label on its line), `ABOVE` (label alone on the line above), `CONTEXT` (0295: its sentence or column header), `NONE` | `OwnLabelRule` (the `;label=OWN` mark), `ListKindFinder`, 0295 `ContextLayer` |
| Words against | `OTHER_LABEL` (0313 (a): a business reference), `DATE_ROLE` (0313 (b): issue or expiry), `NONE` | `BusinessLabelHolds`, the date-role checks |
| Layout | `TEXT`, `TABLE`, `CELL`, `FORM_FIELD`, `PICTURE`, `NONE` | 0295 `ContextLayer.Region`, form fields, vision |
| Reading | the reader (`PDF_TEXT`, `OCR`, `VISION`, `FORM_FIELD`) and its quality: the lowest word confidence under the value, to 2 decimals | placement `reader`, `FindingLocationMapper.resolveSpanConfidence` |
| Labeller | the labeller's probability, or empty | none yet: the slot stays empty until a labeller exists |
| Repeats in the case | `PROVEN_ELSEWHERE`, `CONFLICTS`, `NONE` | the 0313 fingerprints (`CaseBusinessNumbers`); 0320 widens this |
| AI answer | `AGREED`, `DISAGREED`, `NOT_ASKED`, `NOT_READ` | the AI path (origin paths), `aiNotRead` |
| Whose | empty (later phase, section 8) | none |
| Outcome | `COVERED`, `PERSON` with its reason code, `KEPT` | placement reason, status |

An item the code cannot fill is recorded as unknown, never guessed. 0319 treats unknown as "middle" (safe direction).

## 3. Switch

`securedoc.detection.evidence-record.enabled`, default off. STARTUP_SETTINGS shows it as `evidenceRecord=on|off`.
- **Off:** nothing is recorded; Review and the record are as today.
- **On:** the record is written with each finding and shown.

Because no decision changes, the proof is that ts1w and v6d/v6/v6e give the **same** leaks, wrongly covered values and Review items in both positions, while every finding carries a record.

## 4. Questions for the design chat

1. **Where it is stored.**
   - **A (recommended):** one new nullable column, `findings.evidence` VARCHAR(400), holding a compact versioned text such as `e1;shape=MATCHED;proof=PASSED:luhn;for=OWN;against=NONE;layout=CELL;read=OCR:0.93;rep=NONE;ai=AGREED`. It is expand only: findings saved before stay empty, and empty is read as "not recorded". It is erased with the finding, as today.
   - **B:** a side table `finding_evidence` (one row per finding, one column per signal). Easier to query, but a second write per finding.
   - Either way it is a schema change (changelog 120, number to be agreed with B and C).
2. **Who writes the reason sentence.**
   - **Recommended:** the server, in one place (`EvidenceWords`, English, through the language pack later). The same sentence goes into the redaction record and to Review.
   - The screen shows it as is. C keeps the layout, and the codes go along for the screen's own icons.
3. **Layout needs 0295.** 0295 is not in `next` yet; its measurement (~18:00) decides Docling's place. Until 0295 lands, the layout slot is filled from form fields and vision only, plus `NONE`. When 0295 merges, its regions fill the slot. Agreed?

## 5. Order of work

1. `CandidateEvidence` (domain): its encoding (versioned, refuses any unknown field when read back) and the tests.
2. Fill it on every path where findings are made: text rules, the list's finder, the AI, vision, form fields, the case gate (repeats), the final check. Keep it through the page-batch files (appended at their end, as earlier fields).
3. Store it (after question 1).
4. `EvidenceWords`: the reason sentence. The redaction record gets `evidence` (the codes) and `because` (the sentence). Review gets `evidence` and `because` (C's screen).
5. Proof: ts1w and v6d/v6/v6e on the laptop, both positions, the same outcomes. Report.

No other product's name or behaviour. No new dependency.
