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

## Proof (step 5): to come

qualify.mjs on ts1w, fs1w, v6d, v6 and v6e, plus both trap sets, with the switch on vs off. The bar: 0 leaks, 0 wrong covers, traps held, found-but-asked reduced, time stated. Results in the owner's standard block per set.

No other product's name or behaviour in code.
