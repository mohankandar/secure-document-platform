# Report 0268 (parts 1, 2 and the Admin and New case screens of part 3)

Date: 2026-12-07
Task: `docs/work/0268-task.md`, with the design chat's answers (20:47) and the owner's 20:57 decision. Design chat 23:20: "then start 0268 parts 1-3. CPU only, no merges."
Branch: `feature/0268-case-fields` (from `fb034a10`, 0258 part 5).

**Parts 1 to 6 are done.** Part 3's Review card is the third commit; parts 4 to 6 (scope confirmed by the design chat at 05:55) the fourth.

## What changed

**Part 1: the setting** (no schema change).
- **Required at export** is a named per-field setting `required-at-export` in platform-core's `fld_field_extension`, stored like "not printed in documents" (`CaseFieldSettings.REQUIRED_AT_EXPORT`).
- A field counts as required at export when it is required at intake, or when it has the row set. So today's required fields read as both ticked with no data change (answer 2).
- On save (same transaction as the list), `markRequiredAtExport`:
  - stores the setting by label;
  - stores a field required at intake as both (a request saying otherwise is corrected, never refused), so unticking intake later leaves export ticked (the stricter side);
  - refuses (CFG_001) any field that is required at export only and not checked in documents, including list codes, with the reason "LexaVault can only fill it from the documents" (answer 1). The refusal undoes the whole save.
- The audit names the setting and the count, never a value.
- The API sends `requiredAtExport` both ways (Business Admin) and in `GET /intake/identifier-definitions`.

**Part 2: the export step.**
- A field required at export with no value gets the outcome **MISSING**, which always holds the case. It is stored as `key=MISSING` in the existing `outcomes` text.
- **Where it is looked for:** only numbers and ids, only in their own place (after the field's label), using the field's exact length if it has one. A value read there becomes the existing per-document DIFFERENT result carrying it, so nothing new is stored and the `result` check constraint is unchanged. Names, dates, amounts and plain text are not looked for, so part of a name is never offered; the reviewer enters them.
- **What the reviewer is offered:** the same rule as a correction. The value must pass the field's rules and appear on a typed page; a value read only from a scan is shown but not offered.
- **Cases already waiting** (answer 3): when a batch's check was already clear or decided and a field newly required at export is empty, the gate runs the check again and holds the batch (`holdAgain`). The earlier decision stays in the row and the audit trail.
- **Decision** (owner 20:57):
  - While a field is missing, Keep is refused.
  - Save must give every missing field a value, which goes through the field's own rules.
  - The audit adds `enteredByReviewer=<keys>`, never the value.
  - A hidden sensitive missing field can be entered only with `CASE_FIELD_SENSITIVE_VIEW` (the existing check for held sensitive fields; a missing field's sensitivity now comes from its rules).
  - Nothing is rejected automatically.

**Part 3, Admin and New case** (artboard AdminCaseFieldsR10).
- **Case fields table:**
  - columns are Field · Main ID · Required at intake · Required at export · Checked in documents · Searchable;
  - the notes "always", "from intake" and "list code" sit beside locked boxes;
  - "What each choice means" sits beside the table, with the drawn words;
  - the edit sheet has the two switches with the same locking.
- **Same rule on the screen:** the screen refuses the same combination as the server, with the same reason.
- **"Printed in documents" is now "Checked in documents"** everywhere it is shown, including Review's line "To stop checking a field, turn off 'Checked in documents'…".
- **Differences from the drawing**, to keep what the screen already does:
  - the order arrows and the Edit button stay;
  - Shown moved to the edit sheet only;
  - saving stays the card's "Save changes" (the drawing has "Save case fields" in the side panel);
  - the drawing's yellow header shading, which marks the new columns on the mock, is not copied.
- **New case:** a field required at export only is marked Optional, with the hint "Can be added later; needed before export".

## Tests

Added:
- Backend domain `CaseFieldDocumentCheckTest`, 3 tests:
  - a missing number read in its own place (typed and scan), always held, no value in `toString`;
  - not printed, unreadable and wrong length give not found;
  - another field's value is never taken, and a name is not looked for.
- Backend application `CaseFieldSettingsTest`, 4 tests:
  - intake implies export without any data change;
  - export alone is kept and survives unticking intake;
  - export only plus not checked is refused;
  - a list code is refused at export only and allowed at intake.
- Backend application `CaseFieldCheckServiceTest`, 4 tests:
  - a missing number holds the case, and its typed printed value is offered;
  - a value read only from a scan is not offered;
  - a missing name is not looked for; Keep is refused, a blank value is refused, an entered value is saved and audited as `enteredByReviewer`, and the case goes on;
  - a clear case is held again at its next export.
- Backend Postgres `CaseFieldCheckDocumentsPostgresTest`: `holdAgain` on a decided check, MISSING read back, a held check left alone, an unknown batch.
- Frontend `adminRules.test.ts` (3 tests) and `intakeRules.test.ts` (1 test).
- Frontend `e2e-oidc/adminBusiness.spec.ts`, 1 test: the locked boxes and notes, the side panel words, both refusals, intake locking export, and what is sent.

Changed:
- `adminBusiness.spec.ts` "Case fields: … headings over their columns": the column list is now the new one.
- `keyboard0089.spec.ts`: tabs to "Required at intake" (was "Required when a case is created").
- `screens0132.spec.ts` and `fieldCheckRules.test.ts`: the Review line now says 'Checked in documents'.
- The in-memory store in `CaseFieldCheckServiceTest` has `holdAgain` (and its outcomes can change).

## Proof

Backend, from `backend` (below-normal priority, `cmd /c "start /belownormal /wait /b ..."`):
- `mvn -o -B -Pdev-build test`: BUILD SUCCESS. Domain 179, application 1069, scan bridge 149, infrastructure 393 (107 skipped), API 1277 (169 skipped); 0 failures, 0 errors.
- Postgres, on a throwaway container `lv-c-0268-pg` (created for this and removed after), with `LEXAVAULT_TEST_PG_URL/USER/PASSWORD` set: `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=CaseFieldCheckDocumentsPostgresTest,CaseFieldsAppPostgresTest`: 5 and 9 passed.

Frontend, from `frontend/securedoc-ui`, with `LV_E2E_PORT_BASE=15375`, below-normal priority (`npm run test:<suite>`):
- test:auth 10 pass; test:vocabulary 305 pass; test:ui-framework 8 pass (`tsc --noEmit` clean); test:oidc-signin 258 pass; test:tablet 110 pass; test:a11y 488 pass.
- No failures in any suite.

`python docs/architecture/maps/check-refs.py .`: 0 broken.

## Follow-ups (design chat 01:12), second commit

- **0269 merged in** (`feature/0269-field-check-panel` into this branch; own branches only). Clean merge.
- **The `case_field_checks.outcomes` remark names MISSING.** Edited in `102-02-comments` (`102-case-field-check-documents.xml`), which already runs on change (0156 updated the same remark that way), so no new change set: the roll-back tests that count change sets from the end are unchanged. Remarks only, no column change. Data dictionary regenerated.
- **Admin refuses "required at export" only for an address, a list or a field with several values** (CFG_001, "… can't be entered in Review. Make it required at intake instead."), on the server and on the screen. One rule, `CaseFieldCheckKinds.enterableInReview`, now also used by Review's field check and decision (same behaviour as before). Review taking them is in the backlog.
- Tests: `CaseFieldSettingsTest` +1 (address and several values refused at export only, fine at intake); `adminRules.test.ts` +1. On the first run the new backend test failed: its in-memory store has no transaction, so the first refusal's stored setting made the second call refuse the first field again. The test now uses a fresh store per field (in the app, the refusal is undone by the caller's transaction). A test fix, not a product change.

Proof of the second commit (with 0269 merged in), below-normal priority:
- `cd backend; mvn -o -B -Pdev-build package` (all tests, builds the jar; no install): BUILD SUCCESS. Domain 179, application 1070, scan bridge 149, infrastructure 393 (107 skipped), API 1277 (169 skipped); 0 failures, 0 errors.
- `bash scripts/Update-LexaVault-DataDictionary.sh` (its own throwaway container, removed by the script): "every table and column has a comment"; `docs/data/DATA-DICTIONARY.md` changed only in the `outcomes` row.
- Frontend, `LV_E2E_PORT_BASE=15375`: test:auth 10, test:vocabulary 308, test:ui-framework 8 (`tsc --noEmit` clean), test:oidc-signin 258, test:tablet 110, test:a11y 494; 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## The Review card for a missing field, third commit

- The field check panel shows a field that is required at export and was not entered as **Missing** (stopped): "Not entered. Needed before export." with an entry box ("<field>: enter it from the documents"). The title counts missing fields with the others to check.
- Keep is refused while a field is missing; Save sends the entered values with the other decisions, and the server checks them against the field's own rules (unchanged server, parts 1-2).
- A missing field found on a typed page offers its printed value (Use printed value fills it, no box). The box appears only when no usable printed value was found, never for a hidden (sensitive) field, which is left to a person who may see it, and never for a field Review can't take (`enterable`, the same rule as `CaseFieldCheckKinds.enterableInReview`).
- The printed-value-blocked-by-scan rule leaves a missing field out (there is nothing printed to compare).
- Frozen `studio` area: the owner's own 0268 decision (Review takes a missing field).
- Tests: `fieldCheckRules.test.ts` +4 (named as missing, holds the case, never "doesn't match"; when the box is offered; the line that refuses Keep; Save sends the printed or typed value and names an empty one); `e2e-a11y/screens0258.spec.ts` +3 (not found: "Not entered", the box, Keep refused, the value sent after Undo; found on a typed page: Use printed value, no box; hidden: no box).
- Map 13a: the Missing state.

Proof of the third commit (frontend only; no backend file changed), `LV_E2E_PORT_BASE=15375`, below-normal priority: test:auth 10, test:vocabulary 312, test:ui-framework 8 (`tsc --noEmit` clean), test:oidc-signin 258, test:tablet 110, test:a11y 500; 0 failed. `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Parts 4 to 6, fourth commit (design chat 05:55)

**Part 4, step-through** (frontend only). With two or more fields to decide, the field check panel shows one at a time: "Field 1 of 3", Previous field and Next field. The fields that need nobody stay listed under it. Reason and the button stay pinned, and one decision is sent for all fields (the server call is unchanged). A Save refused for an empty missing field shows that field; what was typed stays when stepping.

**Part 5, another open case before the decision.** The field check's GET answers `otherCase`: the other open case of the same entity that the Primary field's printed value belongs to, else null. It runs saving's lookup read only (`CaseFieldCheckDecisions.otherCaseFor`; a new `CaseFieldService.findByPrimary` uses platform-core's existing `FieldValues.findByPrimary`, which never creates a record). The panel says "<value> already belongs to another open case. …" above the Reason. Nothing moves; saving still answers MOVE_NEEDED as before. A hidden value is never named.

**Part 6, name comparison**, behind the internal switch **`securedoc.casefields.name-comparison`, default false** (named on `STARTUP_SETTINGS` as `nameComparison=`).
- On: a plain-text field of words whose label holds the word "name" ("Borrower name") is read in its own place (after its label, up to the next column) and compared by the owner's rules (`NameComparison`): the primary owner only unless the case gives more; case, spacing, punctuation and accents ignored; "Last, First" turned round; a middle name on one side only matches; 1 or 2 letters off is Close, which always holds the case for a person ("Close match" on the card); more is Different. With no own place on a page, the name is looked for anywhere as before. Nothing is ever changed.
- Off: names are compared as before (anywhere on a page, never held for a near miss).
- Default off: the rule can hold more cases for Review, so the default is for the owner to choose from a measured run (the standing rule). Which fields count as names (the label word "name") is C's choice; an admin flag per field would be the alternative.
- Design chat 07:30: it **stays off** in the round-10 merge; a later run measures on against off (Review count) and the owner decides the default then. The label word "name" is fine for now; an admin flag goes to the backlog only if a real field gets it wrong.

Tests:
- Backend: `NameComparisonTest` (4, new); `CaseFieldDocumentCheckTest` +4 (on and off on the same pages); `CaseFieldCheckKindsTest` (2, new); `CaseFieldCheckServiceTest` +3 (part 5: another case named and nothing changed; a value of no record names none and creates no record; no warning when hidden, not offered, matching, or this same case); `OperationsLogLinesTest` (the switch on the line, off and on).
- Frontend: `fieldCheckRules.test.ts` +4 (steps, the step of an empty missing field, the other-case line, "Close match"); `screens0258.spec.ts` +5 (two fields stepped with Reason and button in view; one decision for all and the refused Save shows the missing field; one field: no steps; another case said before the decision; none when there is none).
- First runs: `CaseFieldCheckKindsTest` needed a pattern for its custom-pattern field (the platform requires one); a test fix.

Proof of the fourth commit, below-normal priority:
- `cd backend; mvn -o -B -Pdev-build test`: BUILD SUCCESS. Domain 187, application 1075, scan bridge 149, infrastructure 393 (107 skipped), API 1277 (169 skipped); 0 failures, 0 errors.
- Frontend, from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375`: test:auth 10, test:vocabulary 316, test:ui-framework 8 (`tsc --noEmit` clean), test:oidc-signin 258, test:tablet 110, test:a11y 510; 0 failed.

Maps: 08 (names; another open case), 11 (`nameComparison=`), 13a (step-through, another case, Close match); line references moved in 11, 13a, CLEANUP and REGISTER. `python docs/architecture/maps/check-refs.py .`: 0 broken.

No schema change, no dependency. No other product's name or behaviour in code.

## Questions (answered by the design chat at 01:12, QUEUE-C)

Answers: 1 yes (feature into feature), 2 yes (remarks-only changeset and dictionary), 3 refuse in Admin for now (Review taking them goes to the backlog). These come in the next commits on this branch.

Asked:

1. **May I merge my `feature/0269-field-check-panel` into `feature/0268-case-fields`** (own branches only, nothing into `next`) to build the missing-field card in Review? Without it, the card would be built on the old panel and redone.
2. **The `case_field_checks.outcomes` remark** lists the outcome names (0156), and MISSING is new. Updating the remark is a new changelog changeset (no column change), and the data dictionary would be regenerated. Should I do it, or leave the remark as it is?
3. **An address, list or multi-value field** that is required at export only can't be entered in Review (the field check doesn't correct these today), so such a case can only be rejected. Should Admin refuse "required at export only" for these too, or should Review take them?

No schema change (one new named setting in `fld_field_extension`; MISSING in existing free text). No new dependency (`npm ci` from the existing lockfile in the new worktree). No other product's name or behaviour in code.
