# Report 0223: business setting "Accept duplicate documents"

Date: 2026-12-05
Branch: `feature/0223-accept-duplicates`, from `next` `93f2adc1`. It goes into `next` after PR #79 is merged.
Asked by: the owner, 5 Dec 00:15 (task `queue\0223-task.md`). Plan check answered by the design chat, 01:32: (i) yes, (ii) yes, (iii) yes.

## What it does
- **The setting.** Business Admin has a new card, "Taking in documents", with one switch: **Accept duplicate documents**. It is on by default for every entity, customers' included. It is saved on its own card (`PUT /api/v1/business-admin/intake-settings`, capability TENANT_POLICY_MANAGE), so saving the Sensitive data card cannot undo it. A change is audited as `INTAKE_SETTINGS_CHANGED` with the value before and after ("Changed whether duplicate documents are accepted"). Saving the same value writes nothing.
- **On**, for the watched folder and for external push and scanner: every arrival is its own new case. No joining the contract's open case, no holding case, no skipping of copies, no "already received" (LV-INT-017). A watched-folder case gets a fingerprint of its own (the content plus the drop reference), so the unique (entity, fingerprint) key holds when the same files arrive again.
- **Off:** exactly as before 0223 (task 0104's joining and refusals).
- **Kept in both modes:**
  - The watched folder's record per drop. A drop left in place (accepted behaviour LEAVE / COPY_) or whose archive move failed is seen on every scan; it is still recorded as a duplicate once and never makes a new case per scan. Under On, a re-send needs another folder name.
  - The API's replay of the same request (same source package and revision): that is a retry, not a new arrival.
- **Not covered:** polling (unchanged, task 0081) and manual upload (it has no duplicate check).

## Design chat answers (5 Dec 02:17)
- (i') approved: On means every arrival is its own new case, with no joining. The plan's (i) would have joined a delivered case, because 0104's "open case" includes delivered ones.
- (a) approved: the per-drop record stays in both modes (see above).

## Schema
Changeset `105-accept-duplicate-documents.xml`: `tenant_redaction_policies.accept_duplicate_documents` BOOLEAN NOT NULL DEFAULT true, with remarks and a rollback. Owner approved the schema change (task text, design chat 01:32 (iii)). Data dictionary: see Proof.

## Test tool: one test database (owner-run and `--quick`)
- owner-run makes its test database (`lexavault-0106-pg`) once and uses it again. The password is a file under `%TEMP%\lexavault-0106\db` that the tool makes; it is never printed. The stored files are kept beside it.
- Each round names its drops `<folder>~<round>`, and the intake results and scorecard read only that round's drops and the cases they made. A round stops if a case its drops claim was made before the round started, or if the database holds unfinished processing from an earlier round.
- At the start of every round the entity's sensitive-data settings are put back as the first round found them, with Accept duplicate documents on.
- `--fresh-db` starts from a new database; `--drop-db` removes it. README section "One test database for every round".

## Files
- **Backend:**
  - domain: `TenantRedactionPolicy`, `AuditAction`;
  - application: `BusinessAdminConfigurationService.updateIntakeSettings`, `WatchedFolderIntakeService`, `ExternalIntakeService`, `AuditSentences`, `AppendixDetailAllowList`;
  - infrastructure: entity, adapter, changelog 105;
  - API: `BusinessAdminController`, `UpdateIntakeSettingsRequest`, `BusinessAdminConfigurationResponse.intakeSettings`, `ApplicationServiceConfig.acceptsDuplicates`, `AuditController`.
- **Frontend:** `PolicyArea.tsx` (`IntakeCard`), `client.ts`, `types/index.ts`, `auditRules.ts`.
- **Test tools:** `owner-run.mjs`, owner-run `README.md`.
- **Maps:** 02-intake, 08-casefields-admin, 12-database, 13b-frontend-admin, 14-build-ci-tools.
- No dependency change.
- No other product's name or behaviour in code.

## Proof
Commands, from `backend`:
- `mvn -o -q -B -Pdev-build -pl securedoc-domain,securedoc-application test -Dtest='ExternalIntakeServiceTest,WatchedFolderBatchTest,Task0223IntakeSettingsTest,PolicySaveWithoutChangeTest,WatchedFolderIntakeServiceRecoveryTest'`. All pass:
  - ExternalIntakeServiceTest 22 (1 new);
  - WatchedFolderBatchTest 12 (5 new);
  - Task0223IntakeSettingsTest 6 (new);
  - PolicySaveWithoutChangeTest 6;
  - WatchedFolderIntakeServiceRecoveryTest 19.
- **Red check:** with the watched folder's On branch taken out, 4 of the 5 new watched-folder tests fail. The fifth is the Off test, which passes either way.
- Frontend `npx tsc --noEmit -p tsconfig.json`: exit 0.
- owner-run: `node --check` OK; tool tests `node --test` 24/24.
- **Full verify** (5 Dec 03:21-03:35, under the slot): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (removed after).
  - Domain 176, application 893, scan bridge 149: all pass. Infrastructure 365 with 2 skipped: all pass.
  - API 1247 with 8 skipped: 1 failure, expected: `DataDictionaryPostgresTest`. The committed dictionary has 1181 columns, the live schema 1182 (the new column).
  - The first run also failed `AppendixDetailAllowListTest` (94 against 95): 0223 adds `INTAKE_SETTINGS_CHANGED` to the appendix allow list. Its detail is the switch's on/off value only. **Test changed:** count 95 and a check for the new action, as the test asks when the list changes (`377b34b9`).
- **Frontend** `npm run test:standalone` (with the frontend change, 03:37-04:03): all pass.
  - auth 10, vocabulary 291, ui-framework 8;
  - oidc-signin 242, tablet 110 (WebKit, iPad settings), a11y 456.
- **Not yet:**
  - **Data dictionary:** the permission check refuses `scripts\Update-LexaVault-DataDictionary.ps1` for this session. It is on the owner's morning list (design chat 03:50). Then commit `docs/data` and run the API module again.
- **Two-runs proof** (5 Dec 04:40-05:10, under the slot, AI server; jar rebuilt from `377b34b9`): `node test-tools/owner-run/owner-run.mjs --fresh-db`, then `node test-tools/owner-run/owner-run.mjs` on the same database ("Test database used again", the entity's first policy put back).
  - **The scores are the same** in both scorecards of both rounds:
    - before review: leaks 0, extra redaction 6 words, automatic 3 of 6, findings 113, to a person 9, without a place 1, unread pages 1, intake 6 taken / 1 refused / 1 waiting;
    - as proposed: leaks 0, extra redaction 21 words, automatic 3 of 6, to a person 0.
  - Line by line, the scorecards differ only in times, the case ids (round 2's are new cases), and the order of two reason codes in one cell.
  - The database then held **12 cases with 12 different fingerprints**. The same files, dropped again under new folder names, made new cases (setting on), and round 2 scored only its own 6.
  - Scorecards: `test-tools/owner-run/results/20261205-094012-*` (fresh) and `20261205-095534-*` (same database).
