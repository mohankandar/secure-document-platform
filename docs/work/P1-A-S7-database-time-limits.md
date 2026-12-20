# P1-A S7: every database connection has time limits

Branch `p1/A-S7-database-time-limits`, from next `f36583b3`. Finding S7 (medium) in `docs/work/P1-A-storage.md`; it is also B's scale must 3 (`docs/work/P1-B-scale.md`), one fix, owned here (design chat 07:31).

## What was wrong

The pool set only its size. No statement limit, no limit on a transaction left open and idle, and no wait limit on the connection: one slow query or one stuck thread held a pool connection for ever, and a few of them starved the workers and the screens.

## What changed

- `application.yml`, in its own document at the end (so no other line moves): the driver gets `options` `-c statement_timeout=…s -c idle_in_transaction_session_timeout=…s` and `socketTimeout`, from three settings in seconds: `securedoc.database.statement-timeout-seconds` (120, `SECUREDOC_DB_STATEMENT_TIMEOUT_SECONDS`), `idle-in-transaction-timeout-seconds` (600), `socket-timeout-seconds` (150).
- New start check `DatabaseTimeLimitsCheck` (beside `DeliveryTypeCheck`, before any bean): each limit is a whole number of seconds above 0, and the socket limit is above the statement limit, so the server cuts first and its log says which statement and why.
- Checked before choosing the values: the only blocking locks are short transaction locks (`pg_advisory_xact_lock` x3, `FOR UPDATE` x6); the erase code keeps its own `lock_timeout`. The install commands use their own connections and are not limited (the schema step's DDL can run long).
- Maps: `12-database.md` (the limits), `09-platform-setup.md` (start checks).

The values were posted to the design chat as a PERMISSION (QUEUE-A); the setting names carry `_SECONDS`, which my post left out.

## Proof

- Tests written first: `DatabaseTimeLimitsCheckTest` (3) and a new step in `FreshDatabaseStartPostgresTest.theAppStartsOnItWithoutInsertingAnythingAndServesTheDemoEntity`: on a live connection of the started app, `show statement_timeout` is `2min`, `show idle_in_transaction_session_timeout` is `10min`, and the connection's network timeout is 150 000 ms.
- PostgreSQL tests on a throwaway container (`postgres:16-alpine`, port 55433, CI-only test credentials, stopped after): `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=FreshDatabaseStartPostgresTest,DatabaseTimeLimitsCheckTest`: 9 tests, 0 failures (FreshDatabaseStartPostgresTest 6, run, not skipped).
- `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS; domain 257, application 1763, infrastructure 744 (134 skipped), api 1827 (237 skipped), 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.

## Look fixes (C, 08:21: one should, one note)

- **should:** an address could replace the limits with its own `options` or `socketTimeout`. The start check now refuses either one in `spring.datasource.url`. New test `anAddressCannotReplaceTheLimits`.
- **note:** INSTALL.md step 4 explains the limits and what a connection pooler such as PgBouncer needs: `options` in `ignore_startup_parameters`, and the limits set on the database role instead.
- Proof: `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest='DatabaseTimeLimitsCheckTest'`, 4/4 green. The new test was written with the fix and has no run against the old code. The CI run of this commit runs every suite.
- Map 12: DatabaseTimeLimitsCheckTest (4), ref `:18-54`. check-refs 0 broken.
