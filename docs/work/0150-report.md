# Report 0150: D21, an SSN only the AI found stopped the case; the database error now says what really happened

Date: 2026-12-01
Branch: `feature/0150-detector-version`, from `origin/next` at `6df889ab` (the integration head).
Outcome: **DONE**. Queue B re-runs v6-11, v6-13 and v6-26 in the round-7 benchmark.

## Plan check (QUEUE-A.md)
The task's places were confirmed at `6df889ab`, with two small differences:
- the unclassified fallback in `TechnicalFailureClassifier` is at `:35-36`, not `:24-26`;
- in the master changelog, 097, 098 and 100 sit early, so 101 goes right after 100.

`FailureLog` belongs to platform-core, but no library change was needed (see 5).

## What changed
1. **The column (D21).** New changelog `101-detector-version-120.xml` widens `findings.detector_version` from VARCHAR(50) to VARCHAR(120), the same as `document_intelligence_bundles.detector_version`.
   - It is included right after 100, so the roll-back count tests are unchanged.
   - Roll-back cuts the values to 50.
   - `FindingEntity` has `length = 120`.
   - The data dictionary was regenerated.
   - No data migration.
2. **The guard.** `DetectorSource` refuses a version over 120 (`MAX_VERSION_LENGTH`). `DetectorSource.fitted` cuts a version that can legitimately grow, ending it with `~`. It is used for:
   - the final check's kind list;
   - the second check's kind list;
   - a vision model's stated version (up to 128).

   The AI version is now built in one place, `SensitiveDataDetectionService.aiFindingVersion`. Its analyzer part is cut first, so the `;validation=`, `;plausibility=` and `;label=OWN` marks are never cut.
3. **The error code.** `LvErrorCodes.infrastructure` now splits database failures:
   - SQLSTATE class 22 or 23 in the cause chain becomes new **LV-SYS-017 "Saving the work failed"** (Stopped, IT Admin, 500);
   - class 08 and everything else stay **LV-SYS-003 "Database not available"**.

   New `DatabaseFailure` reads the type, the SQLSTATE and the table. The table is read by name from the driver, and only a plain name is kept. These were updated together:
   - `LvErrorCode` and the registry tests;
   - `docs/work/lv-error-codes.md` (the repo copy);
   - the guide `docs/api/error-codes.md` (the runbook entry: what to do);
   - the generated `lv-error-guide.properties`, `lv-what-to-do.properties` and `lvErrorCodes.generated.ts`.
4. **The incident goes in its own transaction.** A database failure inside a staged step is no longer recorded in the step's transaction, which PostgreSQL can no longer use (25P02). `runStep` rethrows it as `DatabaseFailureInStep`, and `run` records it once, in the existing new-transaction path. On the old code this left:
   - a `PROCESSING_INCIDENT_SAVE_FAILED` line;
   - a job ending with LV-SYS-003, taken from the later 25P02.
5. **The failure line says what really happened.** `ProcessingIncidentService.technicalDetail` builds `type=<class> sqlState=<state> table=<table> correlation=<id>`:
   - SQLSTATE and table only for a database failure;
   - the table only when the driver names it (PostgreSQL does for a refused rule, not for 22001).

   The incident hook passes it to `LvPlatformCode(code, technical)`, which adds it after the cause. Example: `code=LV-SYS-017 ref=R-… cause="… (type=JpaSystemException sqlState=22001 correlation=…)"`. It never holds the exception message or a value. Every staged run now puts its correlation id, entity and case in the log context, so Hibernate's own error line (`org.hibernate.orm.jdbc.error`) has the same `correlation=`.

   **Limit:** the reference is made after Hibernate logs its line, so the two lines share the correlation id, not the `ref` (said in the plan check).
6. **Component and stage named.** `TechnicalFailureClassifier` classifies a refused write as dependency `DATABASE`, code `DATABASE_WRITE_REFUSED` and LV-SYS-017. It is not retried automatically; the stage is the step's. The taxonomy has its category and an explanation that says IT can retry after the fix. IT's Support retry (the override) is unchanged.
7. **Support screen.** "Retry allowed" is now "Automatic retry". Beside "Retry processing", when the server does not retry by itself, it says: "It is not retried automatically, because it would fail the same way. Retry processing once the cause is fixed." The hint reuses the existing hint paragraph; no layout change.
8. **Docs.** `docs/operations/PROCESSING_LOGS.md` describes the failure line.
9. **Maps:** `03-pipeline` (run, runStep, the new-transaction path), `11-operations` (F2, the database mapping), `12-database` (changelog 101, findings), `01-detection/02-ai-reader` and `03-orchestration` (version builder, line numbers). REGISTER **LV-246** (D21) and **LV-247** (logging and code split), both FIXED; B and C took LV-243 to 245.

## Tests
- `AiOnlySsnSavedPostgresTest` (new, PostgreSQL): the product's detection service with the real connector and a stub AI server; a rule reader that finds nothing; the real rules still check the value. An AI-only valid SSN with its own label gives the version `1.5.0;validation=SUPPORTS;plausibility=PASS;label=OWN` (53) and is covered (0.80 or more), and FIND goes on. The finding row is then written to a `findings` table made by the install's schema step. **On the old column it fails with `value too long for type character varying(50)`**, the owner's error. Run by taking the 101 include out of the master file, then putting it back.
- `OperationalContinuityPostgresTest.aWriteTheDatabaseRefusesIsOneIncidentInSupportWithItsCodeAndNoFailedIncidentSave` (new): the FIND step's write is refused (22001). The test checks:
  - the case is FAILED and the FIND job ends LV-SYS-017;
  - nothing of the step was kept;
  - exactly one incident (DATABASE, `DATABASE_WRITE_REFUSED`, stage named, not retryable) is visible in Support with LV-SYS-017;
  - no `SAVE_FAILED` line.

  **On the old code** (`StagedProcessingService` and `TechnicalFailureClassifier` set back to `6df889ab` by name, then restored from copies; no `git stash`) it fails: `PROCESSING_INCIDENT_SAVE_FAILED` is logged and the job ends `LV-SYS-003`.
- `DetectorVersionLengthTest` (new, 8): the domain limit equals the changelog's width; every AI version × validation outcome × PASS/HOLD × own label fits; a too-long analyzer version is cut and keeps its marks; vision, final check and second check with every kind, page checks and fixed versions all fit.
- `DetectorSourceVersionLengthTest` (new, 5).
- `LvErrorCodesTest` (+4): 22001 and 23505 give SYS-017; 08001, 25P02 and no state give SYS-003; the wrapped chain; `DatabaseFailure` without the message; the table from the driver.
- `ProcessingIncidentServiceTest` (+2): the failure line text; never the message.
- `supportRules.test.ts` (+1): "Automatic retry: no", IT still has Retry, and the hint.
- **Changed counts, said plainly:**
  - `LvErrorCodeRegistryTest`: SYS 16 → 17 codes, 165 → 166 in all;
  - `lvCodes.test.ts`: 165 → 166.

  Both are the new code, not a hidden failure.

## Proof
- Whole backend with a throwaway PostgreSQL (`lv-a-0150-pg`, removed afterwards): `cd backend; mvn -o -Pdev-build clean verify` with `LEXAVAULT_TEST_PG_*` set. Result: **BUILD SUCCESS**, 0 failed:
  - domain 144;
  - application 502;
  - scan bridge 145;
  - infrastructure 275 (2 skipped);
  - API 1127 (8 skipped).
- **After merging `origin/next` (0155, `9a734781`) into the branch** (REGISTER conflict only: C's LV-243 and A's LV-246/247 kept, counts plus A's two): the same command again, **BUILD SUCCESS**, 0 failed: domain 144, application 502, scan bridge 145, infrastructure 278 (2 skipped), API 1136 (8 skipped). No schema change came in, so the data dictionary stands.
- Frontend: `npm run test:vocabulary` 282/282, `test:auth` 10/10, `test:ui-framework` 8/8 (including `tsc --noEmit`); `test:tablet` 110 passed, `test:oidc-signin` 237 passed, `test:a11y` 456 passed (all of `test:standalone`).
- `scripts\Update-LexaVault-DataDictionary.ps1`: every table and column has a comment; the dictionary changed only for `findings.detector_version`.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- `bash scripts/ci/check-product-names.sh`: clean.
- Real-model behaviour: queue B (v6-11, v6-13, v6-26 in the round-7 benchmark; expected: all three go through or to Review, none stops).

## Not in this task
- Continuing a stopped case by hand: 0151.
- Log noise and the log file: 0152.
- The API's own failure line (`FailureReferences`, from an API error answer) still carries only the code: it has no exception to read. Noted in LV-247.

No other product's name or behaviour in code.
