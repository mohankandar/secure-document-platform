# Report 0127: Postgres test classes no longer use up the machine's local ports

Date: 2026-11-29
Branch: `feature/0127-test-db-pool`, from `next` at `2d665d1` (round 4, after ROUND 3 DONE)
Outcome: **DONE** (test-only; no product change, no TO-TEST entry)

## Cause
The Postgres test classes built their data source with Spring's `DriverManagerDataSource`, which opens a new TCP connection for every query and closes it straight after. Every closed connection holds a local port in TIME_WAIT for about two minutes. `StagedPipelinePostgresTest` alone opened more than 16,000 connections in one run, and up to 13,971 ports were in TIME_WAIT at once (of 16,384), so a second session running a heavy Postgres class at the same time failed with `BindException: Address already in use`.

## What changed (tests only)
1. New `TestDatabasePool` (securedoc-api tests, `api/testsupport`): a HikariCP pool of at most 20 connections for a test class's own database. HikariCP is already on the classpath (Spring Boot JDBC) and already used by `BulkNightPostgresTest`: no new dependency.
2. The four classes with the same JPA test setup now take their `DataSource` bean from it: `StagedPipelinePostgresTest`, `OperationalContinuityPostgresTest`, `UploadCaseLockPostgresTest`, `SearchableRedactedPagesPolicyPostgresTest`. Each closes its Spring context (and so the pool) before dropping its database.
3. `PostgresTestDatabase` (shared by the infrastructure module's Postgres test classes): its `jdbc()` template uses a pool of at most 10 connections, closed in `close()` before the database is dropped.
4. Left as they are: `StagedPipelinePostgresTest`'s one "other server" connection (it has to be a separate connection), and the install-package tests (a few connections each).

Pooling carries no state from one use to the next: the product takes only transaction-scoped advisory locks (`pg_advisory_xact_lock`) and sets no session settings (checked).

## Proof
Build: `mvn -Pdev-build install -DskipTests` (`-Dmaven.repo.local=C:\dev\lexavault\m2-queue-B`). Postgres tests against the throwaway container `qa-0127-pg` (removed afterwards). TIME_WAIT sampled every 3 s with `netstat` (connections to the test server's port); connections opened counted from the server's `log_connections`.

| `StagedPipelinePostgresTest`, one run | Before | After |
|---|---|---|
| Peak TIME_WAIT | **13,971** (of 16,384) | **0** once the earlier run's had drained (2,139 at the start were left over from the "before" run) |
| Connections opened | more than 16,276 (logging was switched on partway through) | **19** |
| Result | 25/25 | 25/25 |

- **20 runs in a row green:** `StagedPipelinePostgresTest` 20 out of 20 runs, 25/25 tests each, run as 4 parallel streams of 5 against the same server (06:34-07:14). Four at once is the case that used to fail with BindException. Times: 48-103 s per run, and about 870-1,170 s for runs 3 and 4 while the machine was at 100% CPU (other sessions' runs plus the run below).
- Alone on a quieter machine, its slowest test (`fiftyRuns...`) took 50 s, and a thread dump every 4 s found no thread waiting for a pool connection (40 samples).
- Infrastructure module, all `*PostgresTest` (107 tests, they use `PostgresTestDatabase`): 106 pass, including the migration rollback tests on pooled connections. 1 failure: `JdbcCasePriorityPostgresTest.theClaimWithCaseTurnsStaysQuickOnATenThousandJobQueue` "one claim took 567 ms" (limit 250), while it ran alongside the 4 streams at 100% CPU. Run again alone 3 times: pass, **17, 18 and 21 ms** per claim (report 0121 recorded 41 ms with a new connection per query), so the pooled connection is not slower. The failure was load.
- securedoc-api `OperationalContinuityPostgresTest`, `UploadCaseLockPostgresTest`, `SearchableRedactedPagesPolicyPostgresTest`: 21/21.

## For the design chat
`theClaimWithCaseTurnsStaysQuickOnATenThousandJobQueue` measures time against a fixed 250 ms limit, so it can fail on an overloaded machine (it did here once, at 567 ms). It is not about ports. It could be its own task if wanted.

No other product's name or behaviour in code.
