# Report 0227: accept a drop folder name used before

Date: 2026-12-05
Branch: `feature/0227-repeated-drop-names` from `next` `12824429`, moved onto `27dd2e7d`. Built and tested in worktree `lv-c-base`.
Owner's answers (QUEUE-C 19:18): default **on**; schema change (2 columns, changelog 106) and the second Business Admin toggle approved (studio frozen area OK for this toggle only). Design chat 19:08: time plays no part (fail closed).

## Plan check
Before 0227 a watched-folder drop was a duplicate when the latest record for its name had the same content fingerprint and was ACCEPTED or DUPLICATE; other content under the same name already went on. Where the folder went after intake (move, leave, copy) was configured but not recorded, so that rule was what kept a folder left in the root from making a case on every scan. Plan posted in QUEUE-C 18:36.

## Change
- **Where the folder went is recorded.** `WatchedFolderSourcePort.applyDispositionReporting` (default: `NOT_APPLIED`, so a source that can't tell never lets a drop repeat); `LocalWatchedFolderSourceAdapter` answers MOVED, LEFT, COPIED or NOT_APPLIED (switched off, folder gone, fenced claim, unknown behaviour). `WatchedFolderIntakeService.applyDispositionBestEffort` stores it on the record just written (`intake_observations.folder_disposition`), FAILED when the move throws. A crash between the record and the move leaves it null (unknown).
- **New setting** `tenant_redaction_policies.accept_repeated_drop_names` (default on), beside Accept duplicate documents: `PUT /business-admin/intake-settings` takes `acceptRepeatedDropNames` (left out: the stored value stays); the response's `intakeSettings` carries it; the Sensitive data save keeps it; audit `INTAKE_SETTINGS_CHANGED` names both settings, before and after.
- **The rule.** The same name and files are a new case only when the latest record is ACCEPTED with folder MOVED **and** both settings are on. With Accept duplicate documents off the same files are "already received" whatever the name, so the new setting needs it on (the toggle is disabled then). Everything else (LEFT, COPIED, NOT_APPLIED, FAILED, unknown, a DUPLICATE record, either setting off) is a duplicate as before. The new case's fingerprint adds the earlier record's id, so it never resumes the earlier case and a retry after a crash finds its own; 0223's fallback to a half-made case by content is skipped for it. Log `WATCHED_FOLDER_DROP_REPEATED_NAME drop=<reference>` (codes only).
- **UI:** a second toggle on the "Taking in documents" card (`studio/admin/PolicyArea.tsx`), `types/index.ts`.
- **Schema:** changelog 106 (2 columns, each with `remarks`), run right after 105 in the master.

## Tests
- New: `WatchedFolderBatchTest` +5 (a new case each time after a move; not moved, left, copied, failed or unknown: a duplicate; needs both settings; other content under the same name unchanged; a retry after a crash finds its own case). `Task0223IntakeSettingsTest` +3 (default on; off saved and audited; left out keeps it, other saves keep it, no change writes nothing). `LocalWatchedFolderSourceAdapterTest` +2 (moved, left, copied, not applied; a fenced claim).
- Red check: with the rule switched off (`repeatedArrival` false), 2 of the new tests fail; restored.
- **Changed tests (named):** `Task0223IntakeSettingsTest.switchingItOffIsSavedAndAuditedWithTheValueBefore`: the audit line now names both settings. `WatchedFolderAllOrNothingTest`'s observation stub counts distinct records (a second save of the same record, its folder disposition, is an update, as in the real adapter); its assertion "one intake-problem record" is unchanged.
- `mvn -o -B -q -Pdev-build test -pl securedoc-api -am -Dtest='WatchedFolder*Test,Task0223IntakeSettingsTest,LocalWatchedFolderSourceAdapterTest' -Dsurefire.failIfNoSpecifiedTests=false`: all pass (WatchedFolderBatchTest 17, AllOrNothing 7, Recovery 19, Task0223IntakeSettingsTest 9, LocalWatchedFolderSourceAdapterTest 21 with 3 skipped as before (links can't be made here), scheduler tests 8, lease 3, settings 2).
- Rebased (fast-forward) onto `next` `27dd2e7d` (0225b + 0229; no file overlap); the targeted tests above re-run there: pass.
- **Still to run (design chat 20:07: tomorrow morning, first slot gap):** jar package, the data-dictionary script and `docs/data` (an owner command if the permission check refuses it), backend clean verify with a throwaway PostgreSQL, frontend `npm ci` + `test:standalone` (incl. `test:tablet`). Not merged until then.

**Maps:** `02-intake.md`, `08-casefields-admin.md`, `12-database.md`, `13b-frontend-admin.md`. `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Audit sentence (design chat 20:07, part of the approved toggle):** `INTAKE_SETTINGS_CHANGED` now reads "Changed how documents are taken in" (backend `AuditSentences`, studio `auditRules.ts`); it covers both settings. `ComplianceReportServiceTest`, `PolicyHistoryTest`, `Audit*Test`: pass.

No other product's name or behaviour in code.
