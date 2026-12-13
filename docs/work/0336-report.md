# Report 0336: the clerk on the items for a person (integration of 0329d)

Date: 2026-12-12
Branch: `feature/0336-clerk`, rebased on `next` `83e33d78` (round 16)
Plan: `docs/work/0336-clerk-integration-plan.md`. Design chat OK 12 Dec 10:12, with the rule "kind = the proof's kind" added. The owner approved the schema change on 12 Dec at 11:10.

**Status: built (steps 1-4b), switch default off. Step 5 (the proof with qualify.mjs) is still to do.**

## What was built (commits)

| Commit | Step | What |
|---|---|---|
| `d76ece4e` | 1-2 | `detection/suspects/SuspectList` and `detection/clerk/ClerkRules` (pure) |
| `eb070930` | 3 | `ClerkPort`, `ClerkQuestion`, `ClerkModelAdapter` (vision server), prompt `clerk-profile-1.txt` |
| `17cb7773` | 4a | `ClerkService` (pure, two phases), `Finding.dismissAutomatically`; a placed finding joins its run by the page text's offsets too |
| `47b954c1` | migration | changelog `124-clerk-stage.xml`: 'CLERK' added to `ck_pipeline_jobs_stage`, expand only, rollback deletes CLERK jobs first; remark, data dictionary |
| `9f5751ab` | 4b | the CLERK stage: `ClerkJob`/`ClerkStep`, queued after a document's search, the model asked outside any transaction, applied in the step's transaction, the case gate waits for it; workers, switch, STARTUP_SETTINGS |

### The pipeline (step 4b)

- **The switch:** `securedoc.detection.clerk.enabled`, **default off**, internal only. Off means no CLERK job, no workers and no change (tested).
- **When a CLERK job is queued:** one per document, when its search is gathered and it has asked items. An asked item is DETECTED, has a box and has a reason for a person.
- **What is never asked:** the findings of the final check and the second check (`final-check*`, `second-check`), so the clerk never dismisses them.
- **How the job runs:** as VISION does. It is an AI stage, so claims are refused during an AI outage. It retries and is timed. It asks the model outside the transaction (`askClerk`); a failure logs `CLERK_NOT_ASKED` and every item stays with a person.
- **The case gate** waits while a CLERK job of the case is open.
- **Workers:** a fixed pool of 2 CLERK workers, started only when the switch is on.
- **Log lines:** `CLERK_DECIDED document= asked= covered= kept= person= saved= pages= answered= profile= millis=` (counts only), and STARTUP_SETTINGS `clerk= clerkProfile=clerk-profile-1`.

## Differences from the plan and from the PoC (said plainly)

1. **One reading per page.** The PoC proved from docTR and Tesseract; the product has one page text. So fewer items are settled, with the same safety.
2. **The suspect list takes the whole value.** The PoC kept only the first group's box of a spaced number.
3. **How decisions are recorded.**
   - A cover is recorded as `confirmAutomatically("CLERK_<proof>")` and a keep as `dismissAutomatically("CLERK_<proof>")`, stored as `decided_by = AUTO:CLERK_OWN_LABEL` and so on.
   - The redaction record writes `decidedBy=AUTOMATIC rule=CLERK_…`.
   - **The finding's placement and its person reason stay as they were.** The plan said placement reason; the proof is in the decision, not the placement.
4. **Not built: the label words on the evidence record.** The decision names the proof but not the words that proved it. I propose this as a follow-up, if wanted.
5. **CLERK is not shown** in the queue view's stage order, PIPELINE_STATUS's stage counts, or the capacity settings.
   - The lease adapter's and trial report's stage lists also leave it out, as they leave out VISION: a case with a CLERK job always has TEXT and FIND jobs.
6. **The clerk's zone reading follows round 16's single setting** (`MrzCheckSetting`, OCR-tolerant on by default), as detection does.

## Tests and commands

- Earlier steps (each green before the next):
  - SuspectListTest 11, ClerkRulesTest 14, ClerkQuestionTest 1, ClerkModelAdapterTest 5, ClerkServiceTest 4, FindingDismissAutomatically0336Test 2.
  - FindingDecision0294 7.
- Step 4b, against a throwaway Postgres (`lexavault-0336-pg`, created and removed by me):
  - `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest='StagedPipelinePostgresTest,ClerkServiceTest,…'`: StagedPipelinePostgresTest **39/39** (2 new: clerk on, the job after FIND, the gate waits, the model asked outside a transaction, a cover recorded `AUTO:CLERK_OWN_LABEL`; clerk off or nothing asked, no CLERK job), JdbcPipelineJobRepositoryPostgresTest 15, OperationsLogLinesTest 23. **This run applies migration 124.**
  - Full backend before the rebase: `mvn -o -Pdev-build test`.
    - First run: **8 infrastructure failures**. Migration tests roll back a fixed number of changesets, and 124 adds one on the way back past 118. Each of the 6 test classes now counts one more, with "124" added to its comment. Those tests now also run 124's rollback.
    - Rerun `-rf :securedoc-infrastructure`: infrastructure **566**, API **1,646 (11 skipped)**, **BUILD SUCCESS**. Domain, application (1,373) and scan bridge were green in the first run.
- `scripts/Update-LexaVault-DataDictionary.sh`: only the three `pipeline_jobs` lines changed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- **After the rebase on `83e33d78`** (`mvn -o -Pdev-build clean install` with the throwaway Postgres, 12 Dec 12:20-12:43): domain, application, scan bridge and infrastructure green; API **1,652 tests, 1 failure**: `Task0327bOneZoneDefaultTest`.
  - **Cause:** the clerk's wiring reads a third zone setting (`@Value`), and the test asserted the exact set of zone-setting reads.
  - **Changed test (another task's, accepted by the design chat 13:20):** the exact-equality assert is now two `containsAll` asserts, so the zone settings the redaction and detection read must still be the same; the clerk's read is allowed beside them.
  - Rerun `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=Task0327bOneZoneDefaultTest`: **2/2**, BUILD SUCCESS.

## Defect found by the first proof round, fixed (`b6ac0657`)

- **Round `20261212-203101`:** the CLERK job for v6e-09 stayed READY and was never claimed. No clerk worker threads were left.
- **Cause:** `ProcessingCapacity.bulkTurn` threw a NullPointerException for CLERK, a stage that has no capacity settings. The call sat outside the worker's try block, so the exception killed both clerk threads.
- **Fix:** the clerk's fixed workers never ask the capacity. A failing Bulk turn for any stage is logged, and the worker looks again instead of dying.
- **Test:** `ClerkWorkersWithCapacityTest` (2 tests). It was red without the fix (2 failures) and is green with it. The targeted run of `api.processing.*Test`, `StagedPipelinePostgresTest` and `OperationsLogLinesTest` passed: 89 tests, 0 failures.
- **Follow-up (design chat 16:50, not built in 0336):** a case waiting at the clerk gate with no live worker must never wait silently. After N minutes it should raise a health line or an LV code, so IT sees it. I propose this as its own small task.

## Second defect, found by proof round (b): a case's second CLERK job was dropped (fix in 124-02)

- **What:** a CLERK job belongs to one document, but the job identity index (changelog 080) keyed the document only for TEXT, FIND, VISION and REDACT. The insert is `ON CONFLICT DO NOTHING`, so a case's second and later CLERK jobs were dropped silently.
- **Measured on ts1w `20261212-231457`:** 234 documents in 60 cases had items for the clerk, but only 60 CLERK jobs were made (one per case). 174 documents never reached the clerk. Their items stayed with a person, so this is fail-closed, but the clerk was under-measured.
- **Fix:** change set 124-02 makes CLERK a per-document stage in `ux_pipeline_jobs_identity`, `idx_pipeline_jobs_stage_package` (C's note, 18:47) and `ck_pipeline_jobs_stage_document`. The design chat accepted it at 19:50, within the owner's 11:10 yes.
- **Test:** `StagedPipelinePostgresTest.everyDocumentWithAnItemForAPersonGetsItsOwnClerkJobAndTheGateWaitsForAll` (three documents in one case). The 6 migration tests that roll back past 118 count one more change set.

## The clerk keeps nothing (design chat 12 Dec 20:55)

- `ClerkService.apply`: a clerk keep changes nothing. The item stays with a person, and the keep is logged as a hint (`CLERK_KEEP_HINT finding= kind= why=`, codes only). `CLERK_DECIDED` says `keepHints=`.
- A keep may come back only after its own PoC, with the bar set beforehand: 0 true values kept on v6d, v6, v6e, ts1w, fs1w and every trap.
- **Changed test, said plainly:** `ClerkServiceTest.questionsDecideApply` expected a keep to dismiss the item. It now expects the item still DETECTED and asked.
- **New test:** `coOwnersSsnIsNeverKept`, shaped like ts1w-43: with three different answers, the co-owner's SSN ends covered or asked. It passed before the change as well, so it is a guard, not the red test. The red test is `questionsDecideApply`.
- **The gap with 0329d (asked by the design chat):** 0329d asked about this same item, and the clerk answered "social security number" ("SSN#"), so it was covered. In the product the answer named another kind. The difference lies in what the product asks (one reading; OCR lost "SSN#" and the value on that row) or in vision varying between runs, not in the rules. To be shown by a one-document replay that saves both questions.

## Commands and results for the two fixes (13 Dec, after B's night)

- **Red** (the fixes set aside, the committed versions put back), with the throwaway Postgres `lexavault-0336-pg`:
  - `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='ClerkServiceTest,StagedPipelinePostgresTest#everyDocumentWithAnItemForAPersonGetsItsOwnClerkJobAndTheGateWaitsForAll'` gives `questionsDecideApply`: expected DETECTED, but it was DISMISSED.
  - With `-Dmaven.test.failure.ignore=true`, the per-document test reports "one CLERK job per document": expected 3, but it was 1.
- **Green** (fixes back): `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest='Clerk*Test,SuspectListTest,StagedPipelinePostgresTest,JdbcPipelineJobRepositoryPostgresTest,OperationsLogLinesTest,*MigrationPostgresTest,JdbcClaimLockAndQueueOrderPostgresTest,SearchableRedactedPagesSettingPostgresTest,Task0327bOneZoneDefaultTest,com.securedoc.platform.api.processing.*Test'`:
  - application 31, infrastructure 48 (the 6 migration tests with one more change set), API 102. **BUILD SUCCESS, 0 failures.**
- `scripts/Update-LexaVault-DataDictionary.sh`: only the two `pipeline_jobs` index lines changed. Every table and column has a comment.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. No product names in the added lines.
- **Still to come before the PR:** the full backend verify, and the morning rounds on the fixed jar (fs1w, then ts1w/fs1w and the v6 sets with the manager's vision OFF).

## Proof (step 5)

All rounds: proof jar `4269d5a0` (0336 with the worker fix, plus 0331's tools), python reading, a fresh database, clerk on (`clerk=on clerkProfile=clerk-profile-1` checked in STARTUP_SETTINGS), and the manager's vision ON. The manager-vision-OFF column and fs1w run in the morning on the jar with 124-02.

| Set (round) | Leaks before · as proposed | Wrong covers before · as proposed | Covered before · as proposed | Review system / true | Stopped (IT) | First check alone | With final check |
|---|---|---|---|---|---|---|---|
| v6d (`20261212-215708`) | 0 · 0 | 0 · 0 of 440 | 183 / 207 · 207 | 3 / 0 of 30 | 0 | Review 1 | Review 3; caught 2 items, 2 cases to Review alone |
| v6 (same round) | 0 · 0 | 0 · 0 of 443 | 172 / 211 · 211 | 5 / 0 of 30 | 0 | Review 1 | Review 5; caught 5 items, 4 cases to Review alone |
| v6e (same round) | 0 · 0 | 0 · 0 of 449 | 172 / 198 · 198 | 3 / 0 of 30 | 0 | Review 1 | Review 3; caught 2 items, 2 cases to Review alone |
| ts1w (`20261212-231457`) | 0 · 28 | 1 · 91 of 2,312 | 14 / 1,207 · 824 | 47 / 0 of 60 | 12 (17 as proposed) | Review 47 | Review 47; caught 45 items, 0 cases to Review alone |

- The misses of the first check alone are measured only with the manager's vision off (morning).
- **v6 sets:** across 90 cases the clerk was asked once (2 items, v6e-11's card authorisation) and decided neither. The other 9 items for a person were all the manager's, which the clerk never sees.
- **ts1w, against B's round-15 ts1w (no clerk):** as proposed 28 vs 28 leaks and 91 vs 108 wrong covers; Review 47 vs 48; found-but-asked 240 vs 261; stopped 17 vs 16.
- **ts1w, what the clerk did** (59 jobs, under-measured, see above): asked 67 items, **covered 0, kept 23** (all SSN), **left 44** for a person.
- **The one wrong cover before review** (a signing date as DOB) came from the first check's confidence policy, not the clerk.

### The clerk caused one leak (ts1w)

- Of its 23 keeps, 16 were delivered. 15 are right (control documents and a points contract); 7 were in stopped cases and were not scored.
- **1 is a leak:** ts1w-43 `730161792329-04-ts-purchase.pdf` p1, the co-owner's SSN after "SSN#". The clerk kept it as claimed by another label (`AUTO:CLERK_OTHER_LABEL`).
- Without the clerk the item goes to a person, and the as-proposed stand-in covers it. A kept item is not asked, so a person would not see it either.
- **0336 was not mergeable as it stood.** The design chat decided at 20:55: the clerk may cover, never keep (built, see above).

No other product's name or behaviour in code.

## The clerk in the debug trace (for the ts1w-43 replay)

- Until now the clerk wrote nothing to the development debug trace, so a replay of one document showed only the `CLERK_DECIDED` counts.
- `ClerkStep` now records, with `--debug-trace` on: each page's `clerk.question` (suspects, the ids asked, the profile), `clerk.reply` (answered or its code; each answer's kind and quoted reason) and each item's `clerk.decision`; the suspects' boxes are drawn on the page picture. With the trace off, nothing is gathered.
- New test `ClerkStepTraceTest` (2).
- Command: `cd backend; mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest='Clerk*Test' -Dsurefire.failIfNoSpecifiedTests=false`. Result: ClerkQuestionTest 1, ClerkRulesTest 14, ClerkServiceTest 5, ClerkStepTraceTest 2; 0 failures.
- The first compile failed because the new test used AssertJ, which the application module does not have. It now uses JUnit's assertions.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. No other product's name or behaviour in code.

## Third defect: a clerk failure stopped a case (ts1w-37, LV-SYS-001)

- Found while making the stopped-case table for round `20261212-231457`: ts1w-37 stopped with LV-SYS-001, `StringIndexOutOfBoundsException` on the clerk's worker thread, in the job's apply phase (the ask phase already catches its failures; the apply phase did not).
- The log has no stack trace, so the exact line is not known. I tested one guess (the search's offsets past the clerk's own shorter reading of the page): the rules already handle it, so it is kept as a guard test only, not claimed as the cause.
- Fix: `ClerkStep.decidedOrNone`. A failure while deciding decides nothing (nothing is saved before this point), every item stays with a person, and the case goes on. It is logged `CLERK_NOT_DECIDED document= type= at=Class.method:line`, codes only, so the next round names the line.
- Tests: `ClerkStepTraceTest.aFailureWhileDecidingLeavesEveryItemWithAPersonAndNamesWhereItWasThrown` (new method, so no red run before it); `ClerkServiceTest.anItemPastThePageTextStaysWithAPerson` (guard, green before the fix too).
- Command: `cd backend; mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest='Clerk*Test' -Dsurefire.failIfNoSpecifiedTests=false`. Result: ClerkQuestionTest 1, ClerkRulesTest 14, ClerkServiceTest 6, ClerkStepTraceTest 3; 0 failures.
- No other product's name or behaviour in code.

## Fourth defect, the cause of the ts1w-43 leak: the clerk was asked about the wrong words

- The one-document replay with the clerk's debug trace (round `20261213-143055`, ts1w-43, clerk on, manager's vision ON) shows the item for the co-owner's SSN (box at the SSN, 0.572/0.385) asked as suspect 9, whose words are "you sign this". The clerk answered "not sensitive"; in round `20261212-231457` that keep dismissed the SSN, which leaked. 0329d had asked about the SSN itself and answered "social security number".
- Cause: `ClerkService.item` placed an item by the finding's text offsets whenever it had them. The CLERK stage reads its pages with the standard reader (`StagedProcessingService.readingFor`: only TEXT, FIND and VISION use the platform's reading), while the search used the Python reader, so the offsets fell on other words.
- Fix: `Item.on(page)`: on a page whose words have boxes the item is placed by its box (every asked item has one); offsets only on a plain-text page. Used for the suspect list, the asked ids and the decision.
- Not changed: which reader the clerk uses. Reading with the platform's reader would also make its suspects match the search's; that is for the design chat.
- Test: `ClerkServiceTest.anItemIsAskedByItsBoxOnAPageWithBoxes` (red: asked "you sign this"; green: asked the SSN).
- Commands: `mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest='Clerk*Test,SuspectListTest' -Dsurefire.failIfNoSpecifiedTests=false`: ClerkQuestion 1, ClerkRules 14, ClerkService 7, ClerkStepTrace 3, SuspectList 11; 0 failures. `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='StagedPipelinePostgresTest'` (throwaway `lexavault-0336-pg`): 40 tests, 0 failures.
- No other product's name or behaviour in code.

## The clerk reads with the platform's reader (design chat 13 Dec 10:18)

- `StagedProcessingService.readsPages` now includes CLERK, so the clerk's pages are read as the search's are (Python under `--reading python`); its reading is counted and logged `DOCUMENT_READING stage=CLERK` like the other steps (the same reading leaves `documents.reading` as it was).
- **Test changed on purpose, said plainly:** `Task0218ReadingScopeTest.thePlatformsReadingForTheStepsThatFindValues_standardForTheRest` now expects the platform's reading for CLERK too (red before the change: `CLERK expected PYTHON but was STANDARD`; green after).
- Command: `mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest='Task0218ReadingScopeTest,Clerk*Test,SuspectListTest,StagedProcessing*Test' -Dsurefire.failIfNoSpecifiedTests=false`: 0 failures.
- API module (throwaway `lexavault-0336-pg`): `StagedPipelinePostgresTest` 40, `Task0263ReadingServiceCheckTest` 4, `DocumentReadingPostgresTest` 3; 0 failures. Maps updated (04-ocr-vision, 03-pipeline, 01-rules).

## C's review (13 Dec 10:26), items 1, 2, 4, 5 and 6 (design chat 11:56)

1. **A case never waits forever at the clerk gate.** `StageJobWorkers` now starts one clerk worker when the clerk is off (two when on). A CLERK job left open, queued while the clerk was on or by a server with it on, is finished `CLERK_OFF`, with its items left with a person, and the gate goes on.
   - Tests: `ClerkWorkersWithCapacityTest.withTheClerkOffAnOpenClerkJobIsStillTakenSoTheGateNeverWaitsForever`, and `StagedPipelinePostgresTest.aClerkJobLeftOpenWhenTheClerkIsSwitchedOffIsFinishedAndTheCaseGoesOn` (the job ends DONE `CLERK_OFF`, the items stay DETECTED, the case goes to Review).
2. **Fail-closed after deciding, for any clerk implementation.** `StagedProcessingService.clerk` catches any failure from `apply` except a database failure (`LvErrorCodes.isDatabaseFailure`, which goes the usual way). It logs `CLERK_NOT_DECIDED job= package= type= at=` and ends `NOT_DECIDED`: items with a person, case to Review, no incident. `ClerkStep` saves last, so nothing of it was saved.
   - Test: `aFailureWhileTheClerkDecidesLeavesTheItemsWithAPersonAndTheCaseGoesToReview`.
4. **A failing ask, at pipeline level:** `aFailingAskLeavesTheItemsWithAPersonAndTheCaseGoesToReview` (`NOT_ASKED`, items DETECTED, Review).
5. **AI outage: the clerk waits like the other AI stages.** The model adapter turns a failure into a page not answered, so the pipeline now looks at the replies. `Prepared.notAnsweredAsAnOutage()` is true for `NOT_AVAILABLE`, `TIMEOUT`, `HTTP_429` or `HTTP_5xx`; with the servers confirmed down (`aiOutage.confirms()`), the job waits (`WAITING_FOR_AI_SERVER`), and an outage-kind exception does the same. With the servers up, one page's failure goes to a person as before.
   - Tests: `duringAnAiServerOutageTheClerkWaitsLikeTheOtherAiStages` (waits, no review, asked again once back) and `aPageNotAnsweredWhileTheServersWorkGoesToAPersonAsBefore`.
6. **`Finding.dismissAutomatically` is removed**, with its test file `FindingDismissAutomatically0336Test` (deleted on the design chat's order of 11:56). A keep is a hint only until its PoC passes.

Item 3 (the 0345 merge) is B's in round 18.

**Commands:** `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=StagedPipelinePostgresTest,ClerkWorkersWithCapacityTest,Clerk*Test,SuspectListTest,Finding*Test,Task0218ReadingScopeTest"`, on the throwaway Postgres. All green:

| Test class | Tests |
|---|---|
| `StagedPipelinePostgresTest` | 45 (5 new) |
| `ClerkWorkersWithCapacityTest` | 3 (1 new) |
| `ClerkServiceTest` | 7 |
| `ClerkStepTraceTest` | 3 |
| `ClerkRulesTest` | 14 |
| `ClerkQuestionTest` | 1 |
| `ClerkModelAdapterTest` | 5 |
| `SuspectListTest` | 11 |
| `Task0218ReadingScopeTest` | 4 |

No test expectation changed except the removed test file. No other product's name or behaviour in code.

## Port onto round 18 (design chat 12:17)

Branch `feature/0336-clerk-r18`, from `origin/merge/round18` `1bc97df2`, merging `feature/0336-clerk` `442319b8`. Three conflicts, resolved to round 18's layout:

- `ApplicationServiceConfig`: the clerk switch is wired through the new `DetectionSettings.CLERK` constants (`securedoc.detection.clerk.enabled`, default `false`), and the clerk's vision link comes from `ClerkConfig.visionLink`.
- `StageJobWorkers`: 0345's `workerCounts()` is kept; the clerk's fixed pool is added to `pools`, so the clerk's workers are counted (2 when on, 1 when off). New test `theClerksWorkersAreInTheWorkerCountsOnOrOff`.
- Map 04-ocr-vision: round 18's lines plus 0336's two phrases.

`OperationsLogLines` uses the same constants for `clerk=`. `TaskC3DetectionSettingsTest` counts 15 settings (14 before) and checks ` clerk=off`. Changelog 124 does not clash (round 18 adds 125).

**Commands:** `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=StagedPipelinePostgresTest,ClerkWorkersWithCapacityTest,Task0345StageWorkCheckTest,TaskC3DetectionSettingsTest,OperationsLogLinesTest,Clerk*Test,SuspectListTest,Task0218ReadingScopeTest,Finding*Test,Task0344ChecksumRunTest"` on the throwaway Postgres: 16 classes, 149 tests, all green (StagedPipelinePostgres 45, ClerkWorkersWithCapacity 4, Task0345StageWorkCheck 8, TaskC3DetectionSettings 2, OperationsLogLines 26, Clerk* 30, SuspectList 11, Task0218ReadingScope 4, Finding* 18, Task0344ChecksumRun 12). `python docs/architecture/maps/check-refs.py .`: 0 broken.

It joins round 18 only after the 0336 proof rounds and C's second look. No other product's name or behaviour in code.

## The keep trial's "TIN" fix (design chat 13 Dec 15:00, item 4)

On fs1w (round `20261213-175145`, fs1w-43's 1099-like form) the clerk kept a true SSN. It named the value "TIN", `kindOf` knew no such word, and **any kind word that was no sensitive kind counted as "not sensitive"**. A weak other label on the row then made the keep.

The clerk's off-list words on fs1w and ts1w-b1, read from their traces:
- On fs1w: "tin" 13 times, "soc. sec. #" and "soc_sec" (all an SSN).
- Names of non-sensitive things: references, confirmations, file, member, statement and batch numbers.
- "date" (3 on each run).

The clerk answered "not_sensitive", as its prompt asks, only once per run.

- **`kindOf` learns the taxpayer words:** TIN (as a word; "routing" is no TIN), soc. sec., SS No., taxpayer and tax identification → SSN; EIN and employer identification → EIN (a kind that is usually off, so a person).
- **Fail closed on unknown words:** a kind word that is no sensitive kind may keep only when it names a known non-sensitive thing (`NOT_SENSITIVE_THINGS`, 51 words). Any other word goes to a person as `KIND_NOT_RECOGNISED`.
- **Effect on the two traced runs:**
  - the 16 SSN-word answers become SSN, and fs1w-43's TIN keep is gone;
  - the 6 "date" answers go to a person;
  - every reference/confirmation/file/member keep is unchanged.
- The keep is still a hint only.

**Tests:** `ClerkRulesTest` 17, with 3 new:
- `taxpayerWords`;
- `aTinAnswerIsNeverAKeep`;
- `onlyAKnownNonSensitiveThingMayKeep`.

**Commands:** `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Clerk*Test,SuspectListTest,StagedPipelinePostgresTest,Task0218ReadingScopeTest"` on the throwaway Postgres: all green.

| Test class | Tests |
|---|---|
| `ClerkRulesTest` | 17 |
| `ClerkServiceTest` | 7 |
| `ClerkStepTraceTest` | 3 |
| `ClerkQuestionTest` | 1 |
| `ClerkModelAdapterTest` | 5 |
| `ClerkWorkersWithCapacityTest` | 4 |
| `SuspectListTest` | 11 |
| `StagedPipelinePostgresTest` | 45 |
| `Task0218ReadingScopeTest` | 4 |

**Bar (unchanged):** 0 true values kept on every set and trap; checked on the next traced runs.

No other product's name or behaviour in code.

## Keep words that name a kind the entity covers (C's second look, 13 Dec 15:47)

- **The problem:** several keep words name kinds in our own catalog, or a close neighbour: phone, telephone and fax (PHONE_NUMBER); zip and postal (part of ADDRESS); member, membership, plan, group, claim and policy (health-plan numbers, close to MEDICAL_RECORD). For an entity with that kind on, the clerk's "phone number" still kept the value.
- **The fix:** each of these words counts as non-sensitive only while the entity has its kind off (`ClerkRules.KEEP_ONLY_WHILE_OFF`). When the kind is on, the answer goes to a person (`KIND_NOT_RECOGNISED`). "Medical record", "MRN" and "patient id" now name MEDICAL_RECORD.
- **What stays the same:** entities without those kinds keep exactly as before, so the keep trial's numbers on the v6 and ts1w sets do not change.
- **Test:** `ClerkRulesTest.aKeepWordThatNamesAKindTheEntityHasOnIsNoKeep`.
- **Command:** `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Clerk*Test" -Dsurefire.failIfNoSpecifiedTests=false`. Exit 0: 38 tests in 6 classes. ClerkRulesTest has 18 tests.

### C's second look (13 Dec 16:30): unknown settings go to a person
- **The point:** `notSensitiveThing(word, kindsOn)` counted a keep-only-while-off word ("phone") as a keep when the entity's kinds were unknown (`kindsOn == null`). That is the leak direction. It was unreachable today, because the caller fails first, but it was wrong.
- **The fix:** with the kinds unknown, such a word keeps nothing, and the item goes to a person. Other keep words are unchanged.
- **Test:** the same test now also asserts `notSensitiveThing("phone number", null)` is false. That assertion fails without the fix.
- **Command:** `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=ClerkRulesTest,Clerk*Test,Task0336*Test,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`. Exit 0: 40 tests in 7 classes, 0 failures (ClerkRulesTest 18).
- No other product's name or behaviour in code.
