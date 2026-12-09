# 0313 report: a business's own number is no SSN; a date's role decides its kind

Design: `docs/work/0313-design.md`. Approved by the design chat on 9 Dec at 13:00:
- **Q1:** new per-language resources, for 0313's two lists only.
- **Q2:** the digits check runs across the case.

R2 (over-redaction). Branch `feature/0313-other-label-date-role`, from `next` `5839f3bf`.

## What changed

Two switches, both **default off**, each named on STARTUP_SETTINGS:

| Switch | STARTUP_SETTINGS | What it does |
|---|---|---|
| `securedoc.detection.other-label-beats-shape.enabled` | `otherLabelBeatsShape=on\|off` | (a) An SSN-shaped value whose only label is a business's own reference, right beside it, is no finding. |
| `securedoc.detection.date-role.enabled` | `dateRole=on\|off` | (b) A date with a role label beside it is never a date of birth or a licence number. A card number's run ends before the expiry date on its line. |

**(a) A business's own number** (`BusinessLabelHolds`, called in `SensitiveDataDetectionService` after the case's own values). The own-label rule holds some SSNs or ITINs for a person as `OTHER_LABEL_CLAIMS`. Such a hold is dropped (no finding, nobody asked) only when all of these are true:
- the label stands right beside the value: before it on its row, or the caption directly above it;
- the words printed there are a business identifier from the language pack ("Service Reference", "Reservation Confirmation No.", "Account Reference", "Order number", "Número de reserva" and others);
- the same digits are not found as another SSN or ITIN anywhere in the document.

Anything else stays with a person as before: a label that is not in the pack ("Reference" alone), another reason (no label, two labels, a near miss), or another kind.

**Across the case** (design chat 9 Dec 13:32 approved the column, expand only, changelog 113). With keys (a customer install), detection no longer drops the hold. It marks it, and the case gate decides:
- every SSN or ITIN finding gets a keyed fingerprint of its digits (platform-core's Fingerprinter, per entity; never the value), and a business hold's is marked `B:`;
- at the case gate, before Review and before any redaction, while the case is still processing, a business hold is let go (dismissed by the system) when no other SSN or ITIN of the case has its digits (`CaseBusinessNumbers`);
- fail closed: the case's holds all stay for a person when a hold has no fingerprint, when an SSN or ITIN of the case has digits that are not known (found in the page picture), when a fingerprint cannot be read, or when the key changed during the case;
- the fingerprint is used only at the gate: never logged, exported, shown or put in the redaction record, and erased with the case's files.

Without keys (a local development start, and the owner-run proofs, which run without keys) the check stays within the document, as described above.

**Known limit:** the gate runs before redaction. An SSN that only the final check finds later, in the redacted file of another document, is not compared with a hold the gate already let go. That other document then goes to a person as before.

The decision shows as "decided automatically by the system", so the frontend needs no new words. No new reason code.

**(b) The date role** (`DateRole`, `BesideWords`). A date has a role when:
- the words before it on its row end with an expiry, issue or validity phrase; or
- the caption directly above it holds one ("Válido hasta / Gültig bis / Geldig tot"); or
- on a page whose title names a card, the field code 4a or 4b stands right before it.

It applies in three places:
- **The AI's answer check:** a date of birth or licence number the AI names is rejected `DATE_ROLE`.
- **The rules:** a date of birth or licence the own-label rule would keep is dropped. The card run (`CARD_RUN_BEFORE_DATE`) ends before a date's slash.
- **Vision, in detection and the final check:** a box whose words are only a date is no licence number, and no date of birth when it has a role.

A date with both a birth label and a role label at one place still goes to a person (`TWO_LABELS_CLAIM`, unchanged).

**The language pack** (`LanguagePack`). It reads `detection/labels/{en,es,pt,de,nl}.properties` with four lists: `business-identifier`, `date-role`, `card-title` and `card-date-role-code`.
- Words are compared in lower case, with accents and surrounding marks dropped.
- A missing resource or an empty list stops the load (fail closed).
- `KindLabels` moves into the pack later, with the language-pack work (design chat Q1).

## Where the 0302 over-redaction came from, and what 0313 does about it

Counts only, from the 0302 proof (ts1w as proposed, `20261209-151423`):

| Rows | Source | 0313 |
|---|---|---|
| 38 SSN-shaped look-alikes ("service reference", "reservation confirmation") | own-label rule held them `OTHER_LABEL_CLAIMS` (39 items in 22 cases before review); the stand-in reviewer covered them | (a) |
| 4 11-digit "account reference" values as a bank account | own-label rule | not in (a), which is SSN/ITIN only, as approved; left for a later round |
| 2 licence dates (field codes 4a/4b only) as date of birth | the AI | (b), AI check |
| 1 ID card's expiry ("Válido hasta") as a licence number | the final check's vision | (b), vision |
| 1 passport's expiry as date of birth | own-label rule (also in 0291's run) | (b), rules, if its caption reads as a role; the 0313 proof's trace will show |
| 1 card expiry with the card number | own-label rule's card | (b), card run, if the run took the month; the layout in `Task0313DateRoleRulesTest` does not reproduce it with the switch off, so the proof's trace will show |

The rules tests show that the date pages built in tests are not covered by the rules even with the switch off. The rules' date-role check is therefore a guard there. The AI and vision paths are where the switch changes the outcome, and their tests show that in both positions.

## Tests

| Test | What |
|---|---|
| `Task0313LanguagePackDateRoleTest` (8) | The lists load from every language. An empty list fails closed. Business identifiers and date roles as whole phrases. A caption above, a multilingual caption, a role before the value on its row, 4a/4b only on a card's page, text without boxes. |
| `Task0313BusinessLabelHoldsTest` (5) | A business label on the row or the caption above: no finding. The same digits elsewhere keep the hold. "Reference" alone, another reason or another kind: unchanged. A label far from the value: unchanged. |
| `Task0313VisionDateRoleTest` (3) | On: the expiry boxed as a licence or as a date of birth is no finding, and the birth date is untouched. Off: as before. A check line or a wider box is never dropped. |
| `Task0313DateRoleRulesTest` (5) | Rules on: no date of birth at the expiry, the 4a or the 4b date, and the birth date stays covered. 4a/4b need a card title. The card run ends before the expiry. Off (and the default adapter): unchanged. |
| `Task0313DetectionServiceTest` (4) | Through the detection service, both positions. (a) off: the service-reference SSN is held for a person; on: no finding; on, with the same digits under "SSN:": both kept. (b) on: the AI's 4a/4b dates of birth are rejected; off: offered as before. |
| `Task0313DetectionServiceTest`, 3 more | With keys: the service-reference SSN is kept and marked `B:` (never the digits); the same digits under "SSN:" in the document: both carry the plain fingerprint (the document rule already refuses the hold); off: no fingerprint. |
| `Task0313CaseBusinessNumbersTest` (12) | The gate: let go when no other SSN has its digits; kept when an ITIN or SSN in another document has them; kept without a fingerprint, with an unreadable one, with an SSN of unknown digits, with a key changed during the case; a dismissed SSN does not count; decided findings and other kinds untouched; runs twice harmlessly. The fingerprint is of the digits only, and any failure gives none. The page batch file keeps it; two candidates at one place keep their common digits. Real keyed fingerprints (platform-core test keys). |
| `StagedPipelinePostgresTest.task0313_*` (3) | The real pipeline on a throwaway PostgreSQL: on, a lone business hold is let go and the case is delivered without Review; on, the same digits as an SSN in the other document go to Review; off, Review as before. |
| `Task0313ValueFingerprintsSettingTest` (3) | No fingerprints without keys; with keys the same digits give the same fingerprint per entity; a refusing key service gives none (the hold stays). |
| `Task0313FindingFingerprintMappingTest` (2) | Stored with a new finding, read back, kept by the gate's decision; blank stores none. |
| `EraseReplayDrillPostgresTest.theDrill` (extended) | The erased case's fingerprint is gone, comes back with a restore and is erased again by the replay; a live case keeps its own. |
| `OperationsLogLinesTest.task0313_*` (1) | `otherLabelBeatsShape=off dateRole=off` by default, `on` when set. |

## Commands run

From `backend`, `MAVEN_OPTS=-XX:ActiveProcessorCount=2`, beside the 0295 proof on the laptop:
- `mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest='Task0313*' -Dsurefire.failIfNoSpecifiedTests=false`: 16 tests, 0 failed. Two `Task0313BusinessLabelHoldsTest` cases failed at first: the rule reports "Reference" for "Service Reference", so the printed words beside the value decide now (`BesideWords`).
- `mvn -o -q -Pdev-build -pl securedoc-infrastructure -am test -Dtest=Task0313DateRoleRulesTest -Dsurefire.failIfNoSpecifiedTests=false`: 5, 0 failed. At first the ID card test failed: its spaced dates are no dates for the rules, so the test uses dotted dates.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='Task0313*,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`: 0 failed. At first the licence case asserted that the date at field code 3 stays a date of birth. It does not, with either switch position: no birth label, so the rule drops it, as before 0313. The assertion now checks only 4a/4b.
- `python docs/architecture/maps/check-refs.py .`: 7,386 references, 0 broken (460 references remapped to the moved lines by a difflib mapping).
- Full verify: `mvn -o -q -Pdev-build verify`: **BUILD SUCCESS, 0 failed** (domain 212, application 1190, scan bridge 149, infrastructure 445, API 1424).

The case gate (second commit):
- `mvn -o -q -Pdev-build test -pl securedoc-application -am -Dtest='Task0313*,PageBatch*,VisionFindings*' -Dsurefire.failIfNoSpecifiedTests=false`: 0 failed (Task0313CaseBusinessNumbersTest 12, VisionFindingsTest 15, PageBatchPlacement0105Test 1). At first one test used an entity kind that does not exist; fixed in the test.
- `mvn -o -q -Pdev-build test -pl securedoc-api -am -Dtest='Task0313*,OperationsLogLinesTest,NoRedactedValueSavedTest' -Dsurefire.failIfNoSpecifiedTests=false`: one failure at first. The test expected the reference to stay a business hold beside an SSN of the same digits in the same document; the document rule refuses that hold, so both carry the plain fingerprint. That is the safer result; **the test's expectation was changed** to it. Then 0 failed.
- On a throwaway container (`lexavault-0313-pg`, postgres:16, port 55413, removed afterwards), with `LEXAVAULT_TEST_PG_URL/USER/PASSWORD` set: `mvn -o -q -Pdev-build test -pl securedoc-api -am -Dtest='StagedPipelinePostgresTest,EraseReplayDrillPostgresTest' -Dsurefire.failIfNoSpecifiedTests=false`: StagedPipelinePostgresTest 36, EraseReplayDrillPostgresTest 1, 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 7,393 references, 0 broken (453 references remapped to the moved lines).
- Full verify: `mvn -o -Pdev-build verify` (Maven at 2 cores): **BUILD SUCCESS, 0 failed** (domain 212, application 1201, scan bridge 149, infrastructure 445, API 1435; Postgres-only tests skipped there, run above).
- **Data dictionary: not regenerated yet.** `scripts\Update-LexaVault-DataDictionary.ps1` was refused twice by this session's permission check; asked of the owner. Until it runs, CI's `DataDictionaryPostgresTest` will fail on the new column.

## Proof (pending)

On the laptop GPU after the 0295 proof, with 0313 on top of 0289's ts1w and both switches on:
- ts1w as proposed: must-not wrongly covered down, leaks not up, Review items down;
- v6d/v6/v6e: leaks 0, must-not 0, Review unchanged;
- traps held.

The default is chosen from the ts1w measurement (design chat).

## Maps

- `01-detection/01-rules.md`: the date role in the rules, the card run, the language pack.
- `01-detection/02-ai-reader.md`: the AI's date-role check.
- `01-detection/03-orchestration.md`: step 7b, a business's own number.
- `01-detection/04-ocr-vision.md`: the vision date-role check.
- `11-operations.md`: the two settings.
- `03-pipeline.md`: gate step 3b. `07-retention.md`: the fingerprints go with the case's files. `12-database.md`: changelog 113.
- Line references in the other maps moved with the code.

No other product's name or behaviour in code. One schema change, expand only: `findings.value_fingerprint` (changelog 113, approved by the design chat 9 Dec 13:32, number agreed with B and C 13:40). No new dependency (platform-core's crypto and its test keys were already used).
