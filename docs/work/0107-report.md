# Report 0107: the case number must match its documents

Date: 2026-11-28
Branch: `feature/0107-case-number-match`, from `origin/next` at `70d0af9` (holds 0104, which this task builds on). Wave 2: not in `next` until wave 1's PR is merged and `next` is fast-forwarded.
Outcome: **DONE, in `next` for round 2** (after "ROUND 1 DONE"; latest `origin/next` `7fa69f9` merged in first, no conflicts, no migration taken). The owner round with `--typo` is left for the owner (needs the local model, about an hour). Builds: reactor only (`-am`), nothing installed into the shared Maven repository (rule 11).

## What it does
Before export, every case field is looked for in the text LexaVault already read from the case's documents (the PDF's own text and OCR). No AI, no vision model (owner). Per case, not per page or document:

| The documents show | Outcome | The case |
|---|---|---|
| the entered value in at least one document, no look-alike anywhere | Matches | goes on (approval or export) |
| a look-alike (numbers and ids: one or two characters different, two neighbours swapped, OCR-confusable characters; names: one letter different) | Doesn't match | waits in Review, export blocked |
| the value in no document | Not found | waits in Review, export blocked |
| a list (dropdown) field, or one the admin marked "not printed in documents" | Not checked | no hold |

- Comparison per field type: digits (dashes, dots, slashes and single spaces ignored), letters and digits (separators and case ignored), words for names and addresses (case, accents, order, punctuation, one-letter initials ignored; for an address also house numbers, state and street words like St/Street), dates (US month-first numbers, ISO, "March 7, 2026", "7 March 2026"), money ("$1,250.00", "1250").
- Never auto-corrected. A person chooses **Save** (corrected values) or **Keep as entered**; a reason is required for either, and both go to the audit trail. Either way the case moves on to its next step. No "send back to intake" (owner 21:44).
- A corrected value that names another contract re-checks 0104's matching. If that contract has another open case, the screen shows it first; on confirming, this case's documents join it as its next batch and this case is cancelled (its stored files erased). Without another case, this case takes the corrected contract's record.
- Every intake path and every new batch (0104): the check runs at the gate every case passes before approval and export (`completeStagedPackageIfReady`), once per batch.
- One Review (owner 21:51): a held case is an ordinary Review case (yellow, Review button). Review shows the check (the approved screen "Review Â· case-field mismatch") with the **redacted** copy on the right, never the original.
- Sensitive case fields are compared in memory only. Nothing stores a value: the table keeps field keys and outcomes, the audit lines name keys and outcomes, the look-alike is read again from the text when the screen opens. A sensitive field's values are shown, and decided, only by people with `CASE_FIELD_SENSITIVE_VIEW`.

## How it is built
- Domain: `CaseFieldTextCheck` (pure matching, per case).
- Application: `CaseFieldCheckService` (the gate and the screen read), `CaseFieldCheckDecisions` (Save, Keep, move to the other case), `CaseFieldCheckPages` (a page of the redacted copy), `CaseDocumentTexts`, `CaseFieldCheckKinds`; `CaseFieldService.forCheck`, `supplied`, `correct`; `CaseFieldSettings.markNotPrinted` (an extension of the field, no migration); `DocumentPackage.correctBusinessRecord` (only in Review).
- Gate: `CaseFieldGate` in `TriggerPackageProcessingService`. A held case goes PROCESSING â†’ PENDING_REVIEW, as for findings. After the decision it resumes (unless findings are open) and the gate lets it pass.
- Migration **095** `case_field_checks` (task allows migrations; included after 094, so the roll-back tests' counts stay; every column commented).
- API: `GET /api/v1/case-field-checks/held`, `GET /api/v1/packages/{id}/case-field-check`, `POST .../case-field-check/decision`, `GET .../case-field-check/page` (PNG of the redacted copy). Same case access check as the case.
- Audit actions `CASE_FIELD_CHECK_CLEAR`, `CASE_FIELD_CHECK_HELD`, `CASE_FIELD_CHECK_DECIDED` (in the audit screen's document group, with plain sentences).
- Frontend: `FieldCheck.tsx` (the approved artboard), `fieldCheckRules.ts` (words, tested), Review shows held checks (and links to them while findings are open); Business Admin field editor: "Printed in documents" switch, and the field's line says "not checked in documents".
- Intake paths (`test-tools/intake-paths`): its made-up documents don't print the case numbers, so every case is held; a stand-in reviewer keeps each held check (per batch) and the case goes on. A new line passes only when cases were held and all were kept.
- Owner round (`test-tools/owner-run`): the manifests keep their own numbers (they are the ones printed in the documents; every round has a new database); `--typo` swaps two digits of the first drop's contract number; `--new-numbers` gives the old behaviour; the stand-in reviewer keeps a held check as entered; the scorecard has a "Case field check" column.

## Decisions taken (no owner question needed; say if any should change)
1. **Look-alike thresholds:** same length only; one different character for 5 to 7 characters, up to two from 8; shorter values match only exactly. A number of another length is never a look-alike (the run-2 member number is the contract number without its first digit). A value of another case field is never a look-alike.
2. **"Exact somewhere and a look-alike elsewhere"** holds the case (the task's rule 2, first bullet).
3. **A case where nothing can be read** (all handwritten, text missing) is "not found" and goes to Review (owner widening). Fails closed.
4. **Dates are read month-first** for numbers (03/07/2026 is March 7), as LexaVault's other date rules.
5. **Corrections** are made here for single-value text, number, date and money fields; an address, a list or a multi-value field is corrected on the case, not on this screen.
6. **"Next: export"** names the step, not the destination's name (the destination's name would need the export profile; later if wanted).
7. **No highlight box** on the redacted page for the look-alike yet: the page opens at the look-alike's page, and "Next match" walks through them.

## Proof
| Run | Result |
|---|---|
| `mvn -o -q -pl securedoc-domain test -Dtest=CaseFieldTextCheckTest` | 24 of 24 |
| `mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest=CaseFieldCheckServiceTest,DocumentPackageBatchTest,CaseFieldTextCheckTest` | all pass (service 14: the task's five "Prove it" cases, a field marked not printed, a case without fields, a new batch checked again, the screen's values and page, Keep needs a reason, Save writes the corrected value, nothing corrected is refused, a correction naming another open case shows it first, a corrected contract re-links the case) |
| `node --experimental-strip-types --test src/studio/fieldCheckRules.test.ts` | 8 of 8 |
| `npm run build` | built |
| `mvn -o -Pdev-build -pl securedoc-api -am test -Dmaven.test.failure.ignore=true` (throwaway Postgres `qc-0107-pg`) | domain 137, application 463 pass; infrastructure 235: 1 timing failure (`JdbcQueueWorkPostgresTest` pace 297 vs 295; alone 3 of 3 pass; in the first run another timing test, `JdbcExportFollowupsPostgresTest`, failed once and passed alone 3 of 3); API 1026: 1 failure, the dictionary before it was regenerated |
| `mvn -Pdev-build clean package -DskipTests`, `scripts\Update-LexaVault-DataDictionary.ps1` | 122 tables, every table and column commented |
| `-Dtest=DataDictionaryPostgresTest` (API) | 3 of 3 |
| `npm run test:standalone` | all pass (10, 267, 19; browser 236, 110, 416) |
| `node test-tools\intake-paths\intake-paths.mjs` | first run: every "Processed" waited in Review (the check held cases whose documents don't show their numbers: as designed); tool updated, second run **ALL PASS**, held 10, kept 10 |

| After merging `origin/next` `7fa69f9`: `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=CaseFieldTextCheckTest,CaseFieldCheckServiceTest,DocumentPackageBatchTest,DataDictionaryPostgresTest,AuthorizationEndpointContractTest` (throwaway `qc-0107m-pg`, removed); `npm run build`; `npm run test:vocabulary` | 24, 14, 5, 3, 5 pass; built; 267 of 267 |

The pace test that failed once (`JdbcQueueWorkPostgresTest`) is fixed on `fix/queue-pace-test` (report `0107-pace-test-report.md`, 20 of 20 runs); "ROUND 1 DONE" came two minutes before its proof finished, so by the owner's limit it waits for round 3 and 0107 went in alone.

No other product's name or behaviour in code.

## Left
- The owner round with `--typo` (`node test-tools\owner-run\owner-run.mjs --typo`): one case should wait at the check with "Doesn't match".
