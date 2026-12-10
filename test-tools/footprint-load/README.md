# Case footprint load test (task 0311, design 5.2)

Made-up rows only, on a throwaway PostgreSQL 16 that the script starts and removes. Target: one contract's history in
under **300 ms at the 95th percentile** with 5 million cases over 8 years (about 70 million events, 96 month partitions).

```
cd backend && mvn -Pdev-build clean install -DskipTests && cd ..
bash test-tools/footprint-load/run.sh
```

A small trial first: `CASES=20000 INSERTS=2000 LOOKUPS=500 MISSES=50 bash test-tools/footprint-load/run.sh`.

Steps and what each prints: see `load.py`. The full run takes CPU and disk for one to two hours: post in MERGE-SLOT
before it starts. The results file holds numbers only.
