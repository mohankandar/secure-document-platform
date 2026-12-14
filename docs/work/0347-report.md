# 0347: the finished-job cleanup takes its batch without checking every eligible job first (report)

Asked by the design chat, 13 Dec 07:35 (morning order), from 0346's ranked list, item 3: "C writes the finished-job cleanup fix (0347, code only, no schema change; 3.3 s per batch → target under 100 ms at 258k), tests on its throwaway db." Branch `feature/0347-finished-job-cleanup`, from `next` `83e33d78`.

## The cause

`JdbcFinishedJobCleanupRepository.DELETE_FINISHED_JOBS_SQL` found every eligible job of the entity before it took its batch. It then ran both case checks (an open job in the case; a stored redacted copy) once per job, so about 13 times per case, sorted them all and only then took the 1,000 oldest. 0346's database (200,000 cases, 258,000 eligible jobs) measured 2 to 3 seconds per batch. The service runs up to 100 batches per entity per run, so clearing a backlog took minutes per entity.

## What changed

- **The statement.** Each status (DONE, STOPPED) is read oldest first from the existing index `idx_pipeline_jobs_tenant_status (tenant_id, status, updated_at)`, and the two streams are merged. The case rules are checked job by job, as scalar subqueries, so the planner keeps them per row and stops when the batch is full. The rules are the same as before: purged, off the Cases list for a DONE job, no open job in the case, no stored redacted or split copy. The final select locks the chosen jobs (`FOR UPDATE SKIP LOCKED`) and checks their own status and age again, so a job put back in the queue meanwhile is never deleted. Oldest first is kept, with `id` breaking ties as before.
- **JIT off for this statement.** The planner cannot know the batch stops early, so it costs the statement as if it read every finished job. Above `jit_above_cost`, PostgreSQL then spent about 280 ms compiling a statement that runs in about 25 ms. The repository runs the delete in a short transaction of its own with `SET LOCAL jit = off`; it commits on its own, as before. Inside a caller's transaction, the setting ends with that transaction. Nothing stays on a pooled connection.
- No schema change, no new index. The port and the service are unchanged.

**One difference.** Before, `SKIP LOCKED` sat inside the batch's own scan, so with two servers cleaning at once each could fill its batch from other jobs. Now a job another session holds is left out of this batch. The batch then comes back short, and that server's run for the entity ends: the other server is already cleaning it. Only one server runs the cleanup at a time in practice (it runs inside the retention purge), so this changes nothing there.

## Proof

**On 0346's throwaway database** (200,000 cases; for this trial, about 90,000 cases purged and hidden, with 10% of the older cases left unpurged and 10% still on the Cases list; cutoff 30 days):
- The same 1,000 jobs: the old and the new statement pick exactly the same rows (1,000 of 1,000).
- `EXPLAIN ANALYZE` in a transaction rolled back: old about 2,000 ms (2,900 ms with JIT), new **25 ms**.
- With 52,000 blocked jobs at the head (the 20,000 oldest cases unpurged): old 1,576 ms, new **85 ms**.
- The real classes, 1,000 jobs a batch, deleted and committed (`pg_stat_statements`, time in the database): today's class 1,884 ms on average (2 batches); 0347's class **66 ms on average, 53 to 101 ms** (5 batches). Measured from Java, with a new connection on each call: 2,150 / 1,955 ms against 95 to 99 ms after the first call.

**Tests** (`JdbcFinishedJobCleanupPostgresTest`, throwaway PostgreSQL): the 9 existing tests unchanged and green: the keep rules, oldest first, per entity, open jobs never removed. 3 new:
- `theConnectionIsLeftAsItWasAfterTheDelete`: autocommit back on, `jit` as before, the delete committed.
- `insideACallersTransactionTheCallerDecides`: no commit of its own; the caller's rollback undoes it.
- `theBatchMergesTheTwoOldestFirstStreams`: the plan can merge the two index streams (`Merge Append` on `idx_pipeline_jobs_tenant_status`). The old statement had no two branches to merge, so it can never show this.

`mvn -o -B -Pdev-build test -pl securedoc-infrastructure -am -Dtest=JdbcFinishedJobCleanupPostgresTest`: 12 tests, 0 failures.

Full verify: `mvn -o -B -fae -T2 -Pdev-build verify` in `backend`, own throwaway database: BUILD SUCCESS, 0 failures: domain 238, application 1,343, scan bridge 149, infrastructure 569 (6 skipped), API 1,645 (11 skipped).

## Maps

- 03-pipeline: the cleanup's lines and how it reads; test count 12.
- 07-retention: the class's lines.
- 12-database: the cleanup's lines per table.

## Rules

No schema change. No other product's name or behaviour in code.
