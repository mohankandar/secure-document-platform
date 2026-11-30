# Report 0141: no automatic delete for undelivered cases; grouped stuck-case alerts; 7 days for both copies (REGISTER LV-013, LV-204, LV-208)

Date: 2026-11-30
Branch: `feature/0141-no-auto-delete`, from `next` at `f91f98a5` (round 6, after 0137)
Outcome: **DONE**, built with the recommended answers to four questions (QUEUE-B.md, plan check 0141). They are open for the design chat; each is a small change if the answer differs.

## Plan check (also in QUEUE-B.md)
One clock deleted every never-delivered case: `technical_hold_until`, set from "Keep stopped cases for". It was set by (a) task 0115's export stop, (b) a processing failure and (c) a rejection. Support's Resolve, Superseded, Duplicate and Release hold, and a technical retry, restarted it. The task names the export stop. The same clock also covered (b) and (c), hence the questions:
1. Processing failures (FAILED, never delivered): also never deleted automatically? **Built: yes.**
2. Rejected cases: **built:** deleted a fixed 7 days after the rejection (a person closed them; no setting).
3. Support Resolve / Superseded / Duplicate: **built:** the same fixed 7 days, then the files go. Release hold and Preserve for investigation had nothing left to do: removed.
4. Are "Waiting for you" cases stuck for the IT mails? **Built: no.** Only IT's problems count: export jobs waiting for IT, and failed cases with an open incident.

## What changed
**Q2: an undelivered case is never deleted automatically.**
- Removed: `PackageLifecycleService.stopUndeliveredAtKeepLimit` and its wiring, `PackageLifecycle.holdFromFailure`, `ensureNeverExportedTechnicalHold`, `extendTechnicalHold`, `restartTechnicalHold`, `PackageLifecycleService.recordTechnicalFailure` (its 4 callers set nothing now) and `restartTechnicalAttentionRetention`. **Deleted files** (removal named by the task and listed in CLEANUP as SUPERSEDED 0115): `UndeliveredExports.java`, `JdbcUndeliveredExports.java`, `JdbcUndeliveredExportsPostgresTest.java`.
- New `PackageLifecycle.deleteAfterClosing`: a case closed without delivery is deleted 7 days later (never later than a time already set). It is used by `recordRejection` (rejection) and `scheduleDeletionAfterSupportClosed` (Support's close actions; failed cases only).
- A technical retry starts no deletion time. `POST /packages/{id}/technical-hold` is still refused (LV-CFG-011), with a new text.
- Support: `PRESERVE_FOR_INVESTIGATION` and `RELEASE_HOLD` are unknown actions now (LV-CFG-001). The Support screen already offered neither; its hint and close texts now say "kept until the problem is fixed or closed; deleted 7 days after it is closed".
- Admin: "Keep stopped cases for" is gone from the screen, its help text and its check. The API ignores the value if sent and keeps the stored one. The column `never_exported_hold_hours` stays and is no longer read (clean-up candidate; no schema drop).
- The compliance report says "Cases not delivered: Kept until IT acts; never deleted automatically".
- Case panel: "Files deleted on <date> (7 days after the case was closed without delivery)"; the "files deleted" reason reads "closed without delivery".

**Migration 100** (`100-undelivered-kept-until-it-acts.xml`, right after 097 and 098 as 097's note asks; first written as 098, renumbered when A's 0139 took 098): (01) redacted copy 1 to 168 hours; (02) clears the deletion time of not-delivered, not-deleted cases, except rejected or cancelled ones and cases Support already resolved. On a new database 02 is marked as run (its tables come later in the changelog; there is nothing to clear). No new table or column.

**Q17: both copies up to 7 days.** `MAX_REDACTED_CACHE_HOURS` = 168 (was 72). The per-destination periods follow, and the screens read the limit from the API. **Migration 099** (`099-destination-keep-at-most-7-days.xml`) widens the per-destination database check to 1-168 h. It is included right after 044 (which makes the table) and before 045, so the roll-back tests that count change sets from the end are unchanged. Without it, a destination period of 73-168 h would have failed in the database; the maps pass found this before the commit. Table and column remarks updated in 090 (runOnChange); data dictionary regenerated (5 lines).

**Q12: stuck-case alerts** (notifications library 1.3.0, no change to it):
- `stuck.problem` "Cases stuck on a problem": one condition per problem, critical, told at once, at most one reminder a day, with the number of cases waiting and a link. A problem is an export to one destination failing with one code (jobs waiting for IT), or one kind of processing failure (stage and reason) of failed cases not yet closed.
- `stuck.cases` "Stuck cases": one summary (cases, problems, oldest since), first after an hour, then once a day, only while something is stuck. Critical, so it can't be switched off; its timing can be changed.
- Both end without a Recovered message (`conditionSuperseded`).
- Retired: `export.cases-need-it`, `retention.undelivered-a-day`, `retention.undelivered-deletion-soon`. A stored condition of one is ended without a message.

## Tests changed (said so here, as the rules ask)
What they checked was the old rule; each now checks the new one.
- `KeepAtMostSevenDaysTest` (domain): rewritten. Both copies up to 7 days; no deletion time for an undelivered case; closed: 7 days, never later; delivered: own dates.
- `PackageLifecycleDashboardRetentionTest`: the 0115 stop test is replaced by `aCaseNotDeliveredIsNeverDeletedAutomaticallyEvenAfterSevenDays` (sweeps at 1, 7, 8, 30 and 365 days: nothing deleted, nothing stopped). The Technical-attention purge test now starts from Support closing the case.
- `OperationalContinuityPostgresTest`:
  - a stopped case has no deletion time;
  - Preserve and Release are refused and the case is not deleted 30 days later;
  - the history test closes the case through Support first (the incident is then RESOLVED, not AUTO_CLOSED);
  - the dispositions expect 7 days.
- `PackageProcessingRecoveryServiceTest` (no deletion time, nothing scheduled), `RejectCaseServiceTest` (`recordRejection`), `ComplianceReportServiceTest` (new line), `ExportRetentionTest` (169 is out of range, 73 is not), `JdbcExportFollowupsPostgresTest` (the database takes 168, refuses 169), `SupportIncidentControllerAuthorizationTest` (current action names).
- `NotificationsAppPostgresTest`: "Cases waiting for IT" became "Cases stuck on a problem".
- Frontend: `adminRules.test.ts`, `caseRules.test.ts`, `e2e-oidc/support.spec.ts` (new hint text), `e2e-oidc/adminBusiness.spec.ts` (no stopped-cases field; the redacted copy at 5 days is saved without the old field), `e2e-a11y/helpTip.spec.ts`.

New tests:
- `UndeliveredKeptMigrationPostgresTest`: 100 run as on an existing database. Cleared for an export stop, a processing failure and an open incident; kept for rejected, cancelled, resolved by Support and delivered. The redacted copy may be 168, not 169.
- `NotificationsAppPostgresTest.stuckCasesAreToldPerProblemWithOneSummaryAndNoRecovered`:
  - nothing stuck, nothing told;
  - 3 problems (2 export codes, 1 processing), cases counted once, a closed case left out;
  - 3 mails to entity B's IT Admin only, with no content, at once; the summary after an hour, once;
  - all fixed: conditions ended, no Recovered.

## Proof
Throwaway PostgreSQL `lv-b-0137-pg` (postgres:16-alpine, 127.0.0.1:15532). Each test class uses its own database, dropped afterwards. Maven with `-Dmaven.repo.local=C:\dev\lexavault\m2-queue-B` (rule 11), `-o -Pdev-build`.
- Backend, whole build with the PostgreSQL tests on: `mvn -o -Pdev-build verify`: domain 139, application 483, scan bridge 144, infrastructure 265 (2 skipped), API 1080 (8 skipped); 0 failed, BUILD SUCCESS. On the way: the earlier full runs failed on the tests listed under "Tests changed" (old rule) and on migration 100 (then 098) on a new database (fixed with its precondition). Those are fixed; this run is the clean one.
- After merging `next` (`ecf4c2c4`: A's 0139 and C's 0143; maps merged, my migration renumbered 098 → 100): `mvn -o -Pdev-build clean verify`: domain 139, application 483, scan bridge 144, infrastructure 265 (2 skipped), API 1095 (8 skipped); 0 failed.
- Frontend on the merged tree: auth 10, vocabulary 279, ui-framework 8, oidc-signin 237, tablet 110, a11y 450; 0 failed.
- After merging `next` again (`797476f5`: A's 0140, C's 0144; maps only conflicted): `mvn -o -Pdev-build clean verify`: domain 139, application 486, scan bridge 145, infrastructure 270 (2 skipped), API 1105 (8 skipped) with **1 failure**: `VisionModelAdapterTest.anItemThatCannotBePlacedMakesThePageIncomplete` (vision area, not touched by 0141). Run alone twice on the same tree it passes (11/11 both times), so it depends on the order or load of the full run. Reported to A in QUEUE-A.md, not changed here. Frontend on this tree: auth 10, vocabulary 279, ui-framework 8, oidc-signin 237, tablet 110, a11y 450; 0 failed.
- **Final, after merging `next` a third time** (`a6524534`: A's 0147, C's 0145 and 0146; maps only conflicted, one REGISTER row): `mvn -o -Pdev-build clean verify`: domain 139, application 493, scan bridge 145, infrastructure 275 (2 skipped), API 1110 (8 skipped); **0 failed** (the vision test above passed in this run). Frontend: auth 10, vocabulary 279, ui-framework 8, oidc-signin 237, tablet 110, a11y 450; 0 failed. Maps: 0 broken references; REGISTER recounted (OPEN 163, TO BUILD 11, UNVERIFIED 10, RELEASE GATE 3, IDEA 2, MOOT 15, FIXED 36; 240), CLEANUP 185 candidates + 2 removed.
- Migration tests with roll-back counts (`VisionMigrationPostgresTest`, `StageJobsMigrationPostgresTest`, `DocumentStoreNamesMigrationPostgresTest`): green, so 099's place keeps their counts.
- Data dictionary: `scripts\Update-LexaVault-DataDictionary.ps1 -JarPath backend\securedoc-api\target\securedoc-api-0.1.0-SNAPSHOT.jar` (jar from `mvn package`, nothing installed): every table and column has a comment; 5 lines changed (the remarks).
- Frontend (`LV_E2E_PORT_BASE=15275`), `npm run test:standalone`: auth 10, vocabulary 279, ui-framework 8, oidc-signin 237, tablet 110, a11y 450; 0 failed. Before that, the vocabulary and oidc runs each failed once on a text this task changed (`caseRules.test.ts`, `e2e-oidc/support.spec.ts`). Both were updated (listed above) and re-run.

## Maps
Updated in the same commit: 07 (Flows B and F rewritten, features, settings, suspects, tests), 06, 03, 11 (notifications catalogue, Support actions), 12 (099, 100), 13a, 13b, 04, 05, 10, README (rows 06/07) and CLEANUP. CLEANUP: CL-105 and CL-108 REMOVED (0141). New candidates: the `never_exported_hold_hours` column and field, the request/response fields, `OperationalNotices.Sources.needsIt` (unused now), `markInvestigationHoldReleased`, and two audit actions no longer written. REGISTER: LV-013, LV-204 and LV-208 are **FIXED (0141)**. The related MOOT items stay MOOT, their references to deleted code now named in words. Counts recounted from the rows: OPEN 168, TO BUILD 12, UNVERIFIED 10, RELEASE GATE 3, IDEA 1, MOOT 15, FIXED 23; 232 in all. Every map reference to a changed file was moved to its new line; references to deleted code name it without a line. `python docs/architecture/maps/check-refs.py .`: 0 broken.

Open, not in this task (noted in map 07 #15): a CANCELLED case that was not delivered gets no deletion time and is not counted as stuck. Most cancels are of empty or joined cases; not traced further. A question for the design chat.

## TO-TEST entry (added to `queue\TO-TEST.md` when the round is merged)
## 2026-11-30 · 0141 · Undelivered cases are kept until IT acts; stuck-case alerts; 7 days for both copies
- What changed: a case that was not delivered (its export keeps failing, or processing failed) is never deleted automatically; it waits in Support. When IT closes it there ("Close without processing again", "replaced", "duplicate"), or a person rejects a case, its files go 7 days later. Admin › Keeping and deleting has no "Keep stopped cases for" any more; redacted copies can be kept up to 7 days, like originals. IT gets one e-mail per problem ("Cases stuck on a problem", with the number of cases) and one daily "Stuck cases" summary while anything is stuck; no "Recovered" e-mails for these. "Stuck cases" can't be switched off in Notifications.
- How to test:
  1. `Update-And-Start` (migrations 099 and 100 run).
  2. Admin › Keeping and deleting: set "Keep redacted copies for" to 7 days and save.
  3. Admin › Notifications: find "Cases stuck on a problem" and "Stuck cases"; try to switch "Stuck cases" off.
  4. Make an export fail for IT (for example a destination with a wrong sign-in), then send a case to it.
- What you should see: step 2 saves; step 3 refuses to switch it off; step 4: Support › Export shows the problem, IT gets one "Cases stuck on a problem" e-mail with the number of cases, and the case's files are still there days later.
- What would be a failure: an undelivered case's files deleted without IT closing it; a "Recovered" e-mail for stuck cases; one e-mail per case instead of per problem; a case name or document content in an e-mail.

No other product's name or behaviour in code.
