# Report 0276: the expand/contract rule, and a check at start that a release fits the database

Date: 2026-12-07
Branch: `feature/0276-schema-compat`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: the design chat 7 Dec 03:20 ((b): first steps toward a patch of one server at a time, readiness gap 1) and
03:52 (option (1) of B's 03:21 question: the four-column right).

## What changed
1. **The rule, written down** (`docs/install/SCHEMA_STEP.md`, "Changing the schema"):
   - what a release may change while servers of the release before still run (**expand**: new tables, indexes,
     columns that may be empty or have a default, wider columns, copied data);
   - what must wait until no server of an older release runs (**contract**: drops, renames, `not null`, narrower types,
     new rules, new meanings); a rename takes three releases.
   - An expand changeset is labelled `labels="expand"`. One without the label counts as a contract step (fail closed).
   - Today no changeset is labelled, so an upgrade is still "stop every server, schema step, start".
2. **The check at start** (`AppSchemaCheck`, rule in `AppSchemaCompatibility`). Before the server serves anything, it
   compares its release's changesets (read from the changelog in the jar, those that run on PostgreSQL) with the
   database's history (`databasechangelog`). A changeset is known by id, author and file name.
   - A changeset of the release missing in the database: refused, `APP_SCHEMA_OLDER` (run this release's schema step).
   - Changesets in the database the release does not know: accepted only if every one is labelled `expand` (logged
     `APP_SCHEMA_CHECK state=newer-expand`), else refused, `APP_SCHEMA_NEWER`.
   - The history cannot be read: refused, `APP_SCHEMA_UNREADABLE` (fail closed).
   - Changesets of the five changelog files removed from the release on purpose (035, 037, 093, both 095s) are left out:
     older databases still list them.
   - Where the app runs the changelog itself (the local development start), the check runs after it.
   - Refusals log counts and at most three changeset ids, never data.
3. **A change to task 0114, on purpose** (design chat 03:52, option 1): the schema step's `--runtime-user` now lets the
   app's everyday account read four columns of `databasechangelog` (`id, author, filename, labels`). Before, it had
   no right on Liquibase's tables. No other column, no change, nothing on `databasechangeloglock`.
   - No new table and no changeset: **no schema change**, so the data dictionary is unchanged.
   - The upgrade steps already run `apply --runtime-user` (INSTALL.md section 8). An app whose user has not had that
     run since this release is refused with `APP_SCHEMA_UNREADABLE`, and the message says what to run.
4. **Named at start:** `STARTUP_SETTINGS` ends with `appSchemaCheck=on|off`.

## Tests
- `AppSchemaCompatibilityTest` (7): the same changesets match; missing is older; newer all `expand` is accepted
  (labels in any case, among others); newer without the label, empty, `contract` or `expanded` is refused; older wins
  over newer; retired files are left out; a changeset is known by id, author and file name in any folder, and another
  author is another changeset.
- `AppSchemaCheckTest` (5):
  - on by default as shipped; off reads nothing;
  - on with the history unreadable: refused `APP_SCHEMA_UNREADABLE`, naming the SQL state and `--runtime-user`;
  - this release's changelog is read, every changeset once, and none from a retired file;
  - each refusal carries its code.
- `AppSchemaCheckPostgresTest` (5, PostgreSQL), as the app's everyday account after `apply --runtime-user`:
  - the release the schema step ran starts;
  - an account without the right is refused, and with the switch off it starts as before;
  - a newer release's expand row is accepted and its contract row refused (off: starts);
  - a retired file's row is no reason to refuse;
  - a missing changeset of this release is refused as older (off: starts); with the row back, it starts.
- `OperationsLogLinesTest.theSettingsLineNamesTheAppSchemaCheck` (both positions).
- `FreshDatabaseStartPostgresTest` (6) starts the real app on a database brought up by the install steps, with the
  check on: it starts.
- **Test adjusted (said here):** `SchemaStepPostgresTest.theRuntimeUserWorksOnLexaVaultsTablesAndNeverChangesTheAuditTrail`
  checked that the runtime user could not read `databasechangelog` at all. It now checks that the user can read the
  four columns, and cannot read another column, update, delete, or read the lock table.
- **Checked against the development database** (read only: changeset id, author and file name):
  - the release's 154 changesets and the database's 154 match;
  - the local start keeps working with the check on.
  - That comparison ran once from a temporary test class, deleted afterwards.
- A mistake caught by the tests: the first retired-file list held `089-connection-allowed-hosts.xml`, whose include was
  removed once and later put back. `AppSchemaCheckTest` refused it as still in the release, and it is now off the list.

## Commands run
- `mvn -o -Pdev-build -pl securedoc-api test -Dtest=AppSchemaCompatibilityTest,AppSchemaCheckTest,OperationsLogLinesTest,SchemaStepPostgresTest,AppSchemaCheckPostgresTest,FreshDatabaseStartPostgresTest`
  - On a throwaway `postgres:16-alpine` (`lexavault-0276-pg`, 127.0.0.1:55476), removed afterwards; the development
    databases were not touched.
  - Result: 5 + 5 + 7 + 5 + 9 + 6 run, 0 failed.
- Full: `cd backend; mvn -B -o -Pdev-build clean verify` (below-normal priority, no `install`): **BUILD SUCCESS**, 0
  failed. Domain 193, application 1088, scan bridge 149, infrastructure 399 (107 skipped), API 1304 (176 skipped: the
  database tests, run next).
- Every API PostgreSQL test on a throwaway database (`lexavault-0276-pg`, removed afterwards):
  `mvn -o -Pdev-build -pl securedoc-api surefire:test -Dtest=*PostgresTest`: **170 run, 0 failed**. Several of them start
  the real app on databases the install steps brought up, so the check ran on, and passed, in each.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps
`09-platform-setup.md` (schema step flow: the new right; settings row `securedoc.schema.app-check`). `14-build-ci-tools.md`
(schema step row points at the rule). Install: `docs/install/SCHEMA_STEP.md`, `docs/install/INSTALL.md` section 8.

## Switches
- `securedoc.schema.app-check` (`SECUREDOC_SCHEMA_APP_CHECK`, new, default **on**): both positions tested (unit and
  PostgreSQL); named on `STARTUP_SETTINGS`. It is a safety check, not a processing technique, so no measured round.
- **Merging:** 0266, 0273, 0275 and 0276 each add to the end of `STARTUP_SETTINGS`; keep the additions one after the
  other.

## Not done (next steps toward a patch of one server at a time)
- No roll-back command for a customer (Liquibase rollback is used in tests only).
- The platform runs (identity, licensing, ...) keep their own checks, which refuse any other version
  (`IDN_VERSION_NEWER`); a one-server-at-a-time patch across a platform-core version needs platform-core to allow it.
- A live check with two releases on one database.

No other product's name or behaviour in code.
