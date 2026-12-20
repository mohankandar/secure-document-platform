# P1-C D4: the split-copy purge query asks what the purge asks

Branch `p1/C-D4-purge-waits-for-store-splits`, from next `f36583b3`. Finding: delivery must 4 in `docs/work/P1-C-delivery.md` (branch `p1/C-delivery-sweep`). **The finding was overstated, and is now a should.**

## What the sweep said, and what is true

The sweep said split copies could be purged while the case's document-store job for splits (SPLIT_STORE_EXPORT) was still open, because `DUE_SPLIT_COPIES_SQL` excludes only copies with an open SPLIT_EXPORT job. That was wrong on its effect. `ExportRetentionService.purgeDueSplitCopies` (`:203-206`) skips every copy whose case has an open SPLIT_STORE_EXPORT job, so no copy is deleted early.

What does remain is a weaker problem. The query hands the purge copies that it then skips. The query has a batch limit (`LIMIT :limit`), so while a case's store job stays open, those skipped copies come back first in every batch. Enough of them can fill the batch and hold back copies that really are due.

## What changed

- `DUE_SPLIT_COPIES_SQL` also excludes a copy whose case has an open SPLIT_STORE_EXPORT job. This is the same rule as the service's.
- Maps 06 and 07, with line references shifted once from the base.

## Test (written first)

`JdbcExportFollowupsPostgresTest.anOpenStoreJobOfTheCaseKeepsTheSplitCopyOutOfTheDueList`: a due copy is listed; another case's open store job does not hold it back; its own case's open store job does; once that job is done, the copy is listed again.

## Proof

Own throwaway PostgreSQL 16 (`lexavault-c-d4-pg`, removed after), from `backend/`:

- Before the fix (the new clause taken out): `mvn -o -q -Pdev-build -pl securedoc-infrastructure -am clean test -Dtest=JdbcExportFollowupsPostgresTest -Dsurefire.failIfNoSpecifiedTests=false`: 12 run, 1 failed, the new `anOpenStoreJobOfTheCaseKeepsTheSplitCopyOutOfTheDueList` (expected 0 due, was 1).
- After: the same command, 12/12 pass.
- `mvn -o -Pdev-build -pl securedoc-infrastructure -am clean test` with PostgreSQL on: domain 257, application 1763, infrastructure 745 (6 skipped), 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
