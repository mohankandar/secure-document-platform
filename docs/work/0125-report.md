# Report 0125: documents no longer refused for 30 s after a restart

Date: 2026-11-29
Branch: `feature/0125-restart-storage`, from `next` at `7cad1e9` (round 3)
Outcome: **DONE** (round 3; goes into `next` after C's install-proof fix)

## Cause
Every server writes a row in `processing_storage_nodes` every 5 s, and a local-folder storage takes no document while two rows were seen in the last 30 s (`LocalFileStorageAdapter.ensureProviderSafeForCurrentTopology`). A stopped server left its row, so for up to 30 s after any restart (and after the first-entity command) an upload got HTTP 502 LV-SYS-002 "can't read or write its document storage", not retryable.

## What changed
1. **Clean stop:** `ProcessingStorageNodeMonitor` removes its own row when the server stops cleanly (`@PreDestroy`; new `removeNode(nodeId, processInstanceId)`). Only that start's row goes; a failure there is logged and does not hold up the stop. A clean restart and the first-entity command never count two servers.
2. **Hard stop (killed, machine down):** when two servers count in the 30 s window but only one reported in the last 10 s, the storage answers the new **LV-SYS-016** "Server just started" (Waiting, nobody acts): HTTP **503** with **`Retry-After: 5`**, retryable. Two servers that both still report keep LV-SYS-002 as before (a local folder is still refused for two live servers).
3. **Watched folder:** a drop that meets LV-SYS-016 is given back untouched (not refused, not moved to problems, nothing recorded) and the next scan takes it.
4. **First-entity command:** nothing to change: it stops cleanly, so its row is gone and the storage is taken at once (install proof below).
5. LV-SYS-016 in the code list, guide, what-to-do text, `docs/api/error-codes.md` and the generated frontend list. `docs/install/INSTALL.md` step 5 rewritten (clean stop: at once; hard stop: up to 30 s, LV-SYS-016, senders retry).
6. **Install proof:** the 6-12 s wait before each case is removed. An upload that gets LV-SYS-016 is tried again every 2 s (at most 20) and the count is printed. The storage step still tests again on LV-CFG-001, needed for the upgrade step's previous build (built before 0125).

No new table or column (task point 3: `processing_storage_nodes` checked in `docs/data/DATA-DICTIONARY.md`; only a delete by its own key). No migration, no new dependency.

## Tests
- `ProcessingStorageNodeMonitorLeaveTest` (new, 2): a clean stop removes this server's own row; a failed removal is only logged.
- `ProcessingStorageNodesPostgresTest` (new, throwaway PostgreSQL): a removed start no longer counts; the same server's other start and other servers still count; removing twice changes nothing.
- `LocalFileStorageAdapterTopologyTest` (+1): a server that stopped a moment ago gives LV-SYS-016, retryable, nothing written; once it no longer counts the document is stored. The existing two-live-servers test still gives LV-SYS-002.
- `WatchedFolderBatchTest` (+1): the drop waits untouched and is not refused; the next scan takes it.
- `GlobalExceptionHandlerTest` (+1): LV-SYS-016 answers 503 with `Retry-After: 5`; another retryable failure gets no Retry-After.
- `LvErrorCodeRegistryTest` counts (SYS 16, 165 codes); frontend `lvCodes.test.ts` count.

**Run** (reactor build, `-Dmaven.repo.local=C:\dev\lexavault\m2-queue-B`, rule 11; Postgres tests against the throwaway container `qa-0125-pg`, removed afterwards):
- `mvn -Pdev-build verify` (whole backend): domain 112, application 450, scan bridge 144, infrastructure 236 (2 skipped), all pass. API 1031: 0 failures, **12 errors, all in `StagedPipelinePostgresTest`**, every one `BindException: Address already in use` while connecting. Cause: the machine was out of local ports (16,384): 11,563 connections in TIME_WAIT to another session's throwaway database plus this class's own. Not 0125 (it does not touch the pipeline).
- Once the TIME_WAIT connections drained: `-Dtest=StagedPipelinePostgresTest,GlobalExceptionHandlerTest`: pass. That class alone leaves about 13,600 connections in TIME_WAIT, so two sessions running it, or a similar class, at once can run the machine out of ports (note for the design chat).
- `mvn -Pdev-build verify -pl securedoc-setup,securedoc-test-support` (skipped by the failed run): pass.
- Frontend (one run): `npm run test:vocabulary` 259/259, `npm run build` OK.
- `DataDictionaryPostgresTest` 3/3 (no schema change).

## Left for the milestone
The full proof set (two-server proof, 3 frontend runs, export end-to-end). The install proof itself runs in the round PR's CI.

## Questions
None.

No other product's name or behaviour in code.
