# Report 0154: deletion and alert corrections to 0141

Date: 2026-12-01
Branch: `feature/0154-deletion-alerts`, from `next` at `9a734781` (round 7, after 0155)
Outcome: **PARTLY DONE**. Rules 1-9 are built. Scans waiting in ATTENTION_REQUIRED are not yet counted in the daily summary and the report: they live only in the Scan Bridge, and how the backend should read them is a question for the design chat (QUEUE-C 02:05). Until then a port answers "not known" and the screens say "scans not known", never 0.

## Plan check (QUEUE-C.md 02:05 and 02:50)
Each owner rule, what the code did, and the change:
1. **Anything waiting for IT is never deleted:** already so (0141, 0144). No change.
2. **Closed cases follow the keep settings from the close.** Before: `deleteAfterClosing` set a fixed 7 days. Now each copy is deleted at the close plus its own keep setting:
   - the original's time is kept in `technicalHoldUntil`, because `originalDeleteAt` means "delivered" (`currentBatchDelivered`);
   - the redacted copy's time is kept in `redactedDeleteAt`, the same field and purge as a delivered case;
   - neither is ever later than a time already set.
   A cancel is closed like a rejection, at the five callers of `cancel()` that can leave files. The sixth caller, the empty-case expiry, only cancels cases with no documents.
3. **The real status is kept:** only the deletion clock changed. The case panel now reads "(<keep setting> after the case was closed)".
4. **Support actions:** confirmed: no Reject for IT; Preserve and Release are refused. Leftovers (an unused `holdDays`, uncalled `markInvestigationHold*`, the always-refused `technical-hold` endpoint) are CLEANUP only and were not changed.
5. **Outages mail IT at once:** destination paused or needing IT, all destinations unreachable, storage stopped, source unreachable and repeated failures now default to "at once, then every 4 h" (before: after 15 min). Recovered stays.
6. **No per-problem mail:** `stuck.problem` is retired. A condition already stored ends without a message.
7. **Daily summary at 8:00 in the entity's time zone.** The library times conditions only as "after X, then every Y", and refuses a once-a-day schedule for a critical event. So `stuck.cases` is reported under a key of the local day, and only from the set hour (`StuckSummaryTime`). That gives one mail per local day, with no drift, no new table, and correct behaviour across daylight saving. The hour is the event's threshold "Sent daily at (hour, 0-23)", default 8, in the notification settings. The zone is the entity's (`EntityTimeZonePort`), else the server's. Content: cases, problems, the oldest wait, scans when known, a link; no names. It is critical, so it can't be switched off, and there is no Recovered mail. Scans: see the open question.
8. **"Waiting for you" is not IT's:** confirmed; the stuck queries count only NEEDS_IT exports and failed cases.
9. **Report line "Waiting for IT":** cases waiting for IT now (an export stopped for IT, or a failure with an open problem, not closed), each once, with the oldest wait; plus scans when known. It goes in the API (operations view only), the CSV, and under the Operations › Pipeline card.

No migration: holds that 0141 set for closed cases are at most 7 days, within every keep setting, and nothing is installed at a customer.

## What changed
- Domain: `PackageLifecycle.deleteAfterClosing(closedAt, policy)`.
- Application:
  - `PackageLifecycleService` uses the tenant's keep settings at close, and has a new `recordCancelled`;
  - `CancelledCases` (new) is told by `CaseFieldCheckDecisions`, `HeldBatchJoiner`, `ExternalIntakeMaintenanceService` (expiry, refusal) and `WatchedFolderIntakeService` (half-made intake);
  - `ScanAttentionPort` (new, NOT_KNOWN by default);
  - `PackageLifecycleSummary.originalKeepHours`;
  - `OperationalReportSnapshot.Processing` gains the waiting-for-IT fields (old constructor kept).
- API:
  - `LexaVaultEvents`: OUTAGE timing; `stuck.problem` retired; summary timing and hour threshold; a "scans" count;
  - `StoredNotices.stuck()` rewritten (one summary at the set hour), with `atClock` as a test seam; the unused `problem()` was removed;
  - `StuckSummaryTime` (new);
  - `PackageLifecycleResponse.originalKeepHours`;
  - `OperationalReportsResponse.Processing`, `OperationsController` (mapping and CSV rows);
  - the cancel wiring in `ApplicationServiceConfig` and `CaseFieldCheckConfig`.
- Infrastructure: `JpaOperationsReadAdapter` ("Waiting for IT" query).
- Frontend:
  - `caseRules.closedDeletionNote` and its use in `CaseDrawer`;
  - `reportRules.waitingForItLine` and its use in `Reports` (the Pipeline card);
  - types.

## Commands run and results
- Backend: `mvn -o -Pdev-build verify` in `backend/` (reactor only; PostgreSQL tests on a throwaway `lv-c-0154-pg`): **BUILD SUCCESS**. The run started before I removed the unused `StoredNotices.problem()` (no callers); afterwards `mvn -o -Pdev-build -pl securedoc-api -am test-compile` was clean.
- Frontend: `npm run test:vocabulary`: 283 passed, 0 failed (with the new caseRules and reportRules tests). `tsc --noEmit`: clean.
- Frontend `npm run test:standalone` (with `LV_E2E_PORT_BASE=15375`): auth 10, vocabulary 283, ui-framework 8, oidc-signin 237, tablet 110, a11y 456: all passed, 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 6607 references, 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- Maven: reactor builds only, nothing installed (rule 11). PostgreSQL tests on a throwaway `lv-c-0154-pg`, removed afterwards.

## Tests: counts per module, and any failures with their output
Backend: domain 141, application 497, scan bridge 145, infrastructure 278 (2 skipped), API 1133 (8 skipped): 0 failures, 0 errors.

Tests 0141 changed and this task updated:
- `KeepAtMostSevenDaysTest`: closed cases follow each keep setting (24 h / 5 days, 5 days / 24 h, 7 / 7), never later; a redacted copy already deleted gets no new time; never deleted while undelivered at 1, 7, 30 and 365 days.
- `PackageLifecycleDashboardRetentionTest`: new `rejectedSupportClosedAndCancelledCasesDeleteEachFileAtItsOwnKeepSettingAfterTheClose`; the Support-close test renamed and checked at the keep setting.
- `OperationalContinuityPostgresTest`: Support close is checked at the keep setting; new `theReportCountsAStoppedCaseAsWaitingForItUntilSupportClosesIt`.
- `NotificationsAppPostgresTest`:
  - the stuck test is replaced by `stuckCasesGetOneDailySummaryAtTheSetHourNoPerProblemMailAndNoRecovered`: nothing before 8:00 in the zone; one summary from 8:00; no per-problem mail; not again the same day; the hour set to 0 in the settings sends it; no Recovered;
  - the notice test now expects a paused destination to be told at once;
  - the defaults check covers the outages and the hour setting.
- `ExternalIntakeMaintenanceServiceTest`: a cancel is passed on to `CancelledCases`.

New tests:
- `StuckSummaryTimeTest`: 8:00 in New York, not before; the same instant in two zones; one key per day over three days of minute checks; a daylight-saving day; another hour.
- `MailAndSecretsTest.outagesAreToldAtOnceAndThePerProblemAlertIsRetired`.
- `caseRules.test.ts` "task 0154" and `reportRules.test.ts` "task 0154".

## Files changed
See the commit (`git show --stat`). Maps:
- `07-retention.md`: flows B and F, features, tests, #15 settled.
- `11-operations.md`: notices, outages, Support close, catalogue, the report line.
- `04-cases.md`: cancel callers and the retention border.
- `13a-frontend-cases.md`: the panel text.
- `13b-frontend-admin.md`: the summary hour and the report line.
- `OWNER-QUESTIONS.md`: Q19 with the owner's times.
- `REGISTER.md`: 0154 notes on LV-013 and LV-204; 07 #15 settled.

## Commits
One commit on `feature/0154-deletion-alerts` (see `git log`), merged into `next` with `--no-ff`.

## Not done, and why
- **Scans in the summary and the report:** they wait for the design chat's answer on how the backend reads the Scan Bridge (QUEUE-C 02:05; recommended: a read-only bridge endpoint "attention count and oldest per entity", read behind `ScanAttentionPort`). It's one small task after the answer.
- **Edge case:** if everything waiting is fixed during the day and a new problem starts later that day, the summary is sent a second time that day (a new condition under the same day's key). I left it: the mail is still correct, and avoiding it would need a stored "sent today" mark.

## Questions for the owner
None new. The scan feed question is with the design chat.

## TO-TEST entry (for B)
"Deletion and alerts (0154):
- Reject a case, close a failed case in Support, and let a polled intake expire: each case's panel says 'Files deleted on <date> (<keep setting> after the case was closed)'; with keep settings of 24 h (originals) and 5 days (redacted copy), the original goes after 24 h and the redacted copy after 5 days.
- A case waiting for IT is never deleted.
- Pause a destination: IT gets a mail at once, not after 15 minutes, and none 'per problem'.
- With a case waiting for IT: one 'Stuck cases' mail at 8:00 in the entity's time zone (counts and a link only), not again that day; change the hour in Admin › Notifications.
- Reports › Operations shows 'Waiting for IT: N cases (oldest waiting …); scans not known'."

No other product's name or behaviour in code.
