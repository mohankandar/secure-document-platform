# 0311 report: case footprint (in progress)

Design: `docs/work/0311-design.md`, approved by the design chat on 9 Dec at 12:32. The report grows with each part. This first section is the design's step 1: the load test of section 5.2.

## Load test (design 5.2)

**Result: go.** Every number is far inside its target.

| Step | Target | Result |
|---|---|---|
| One contract's history, 10,000 asks | p95 under 300 ms | p50 1.5 ms, **p95 2.2 ms**, p99 2.7 ms; slowest 133.2 ms (see below) |
| A contract that does not exist, 1,000 asks | | p50 0.4 ms, p95 0.6 ms, p99 0.7 ms |
| Chain-trigger insert, one entity, 1 million rows | | **1.08 ms an insert** |
| Chain-trigger insert, 10 entities at once, 1 million rows | | 2,938 inserts a second, 3.40 ms each |
| Verify over the whole chain, 72 million rows | the nightly budget, 1 h | **253 s** (284,042 rows a second) |
| Load: 5,000,000 cases, 69,999,980 events, 96 month partitions | | 2,144 s; tables and indexes 44 GB |

**The slowest lookup:** run again under `EXPLAIN (ANALYZE, BUFFERS)`, it took 0.070 ms. It used two index scans, one per month partition, with 11 buffers, all from cache. So the 133 ms was a first read from disk, not the plan.

**Verify is timing only.** The loaded rows carry made-up hashes, so every row shows as a difference, as the tool expects. Verify's correctness is part of the tamper test (design 9, step 6).

**How it was run:** 12 Dec, 02:53 to 03:53.
- **Code:** `feature/0311-case-footprint` `ad1afcfc`, jar built 11 Dec 20:01.
- **Database:** its own throwaway PostgreSQL 16 (`lexavault-0311-load`, `shared_buffers` 1 GB). The schema was applied by the jar's own schema step, changelog 114 included. The container and its network were removed at the end, and no other database was touched.
- **Machine:** the owner's laptop (32 logical CPUs), quiet: C's CPU sample had finished, and no other build or run was going.

```
bash test-tools/footprint-load/run.sh
```

A small trial first (`CASES=20000 INSERTS=2000 LOOKUPS=500 MISSES=50`): p95 1.0 ms, 1.09 ms an insert.

No other product's name or behaviour in code.
