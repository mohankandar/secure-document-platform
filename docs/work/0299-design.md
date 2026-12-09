# 0299 design: the bulk overnight migration night kit (R11)

Design chat 2026-12-09 03:58. The first customer moves its whole archive (1970s to today) from its old archive system through LexaVault into its destination in nightly batches. This task builds the tools to rehearse one such night and to read its result. **No product change**: where the product falls short, it becomes a finding (section 6).

## 1. Where it lives

`test-tools/night-kit/` (Node, like owner-run; tests with `node --test`). It reuses owner-run's way of starting the app (throwaway Postgres, local delivery, simulator scanner, the AI settings from `lexavault-ai.properties`) and its local sign-in headers. Nothing touches the protected containers.

## 2. The drop maker (part 1)

- **Set:** a new made-up part **`mig1`** from B's generator (`test-tools/timeshare/tsgen.py`, task 0289), its own seed (`20261299`), about **222 cases = about 2,000 PDFs**, a third per era. Built in a throwaway container as `build-ts1.sh` does, into `C:\dev\lexavault\test-pdfs\migration-mig1`. Never ts1w or ts1h, never their seeds or folders (asked B in QUEUE-B, 04:01).
- **The generator stays on B's branch** until 0289 merges; the kit names its path as a setting (`--generator <folder>`), it does not copy it.
- **Dripping:** `drop.mjs` copies cases into the watched folder in waves (`--wave 50 --every 120s`, or all at once), each case PDFs first and the **trigger file last** (`--trigger lexavault|xml|customer-json`; xml and customer-json need 0293 and a saved mapping on an entity folder, 0274 switch on). It writes `drops.json`: case name, drop time, file names and sizes. That is the "documents in" list.

## 3. The reconciliation (part 2)

`reconcile.mjs` reads `drops.json` and the throwaway database (read-only SQL through `docker exec psql`, as owner-run does) and puts **every document in exactly one bucket**:

| Bucket | From |
|---|---|
| delivered | case COMPLETED and a `package_export_records` row |
| in Review | case PENDING_REVIEW / IN_REVIEW / PENDING_FINAL_APPROVAL |
| stopped, by LV code | case FAILED; code from `pipeline_jobs.last_lv_code`, else `processing_incidents.reason_code` |
| refused at intake, by LV code | `intake_observations` REJECTED; code from the INTAKE_REJECTED audit detail |
| still working | CREATED / SUBMITTED / PROCESSING, or a job READY / RUNNING / WAITING_RETRY |
| **unaccounted** | none of the above: a drop with no observation, a file with no document row, a folder left in `_processing` |

Per case and in total: `in = delivered + in Review + stopped + refused + still working`, and **unaccounted must be 0**. It also counts **doubles**: more than one case per drop, more than one document per dropped file, more than one export record per case and cycle, a stage job done twice. Doubles must be 0. Exit code 1 on any unaccounted or double. Counts and codes only, never a value.

## 4. Stop and resume (part 3)

`stop-resume.mjs`: drop a wave, wait until some cases are mid-pipeline (jobs RUNNING) and one drop is in `_processing`, **hard-stop the app** (kill the process, as a power cut), start it again on the same database and folders, wait until quiet, reconcile. Pass: unaccounted 0, doubles 0. Run twice: with watched-folder coordination **on** (the installed setting) and **off** (owner-run's setting), because the code behaves differently (finding F1). Options for a second and third stop during the same case (finding F2).

## 5. The morning report (part 4)

`morning-report.mjs` writes one Markdown page an operator reads at 07:00:

- the night in one line: documents in, delivered, in Review, stopped, refused, still working, unaccounted (must be 0), doubles (must be 0);
- **stopped and refused by reason**: LV code, its short name and what-to-do (from the product's error guide), case count; for **LV-PRC-012** the line "Support → Retry N cases stopped as too busy since <time>" (task 0297);
- time: first drop to last case finished, **time per 100 documents** and per 100 pages, slowest stage (from the app log's `CASE_FINISHED` lines);
- **GPU or CPU**: what the kit saw on the AI server during the night (`nvidia-smi` and the AI server's model list, sampled by the kit), because the product does not record it (finding F4).

## 6. Findings so far (from reading the code; checked again by the runs)

- **F1. A drop half-picked-up can stay in `_processing` for good when coordination is off.** `LocalWatchedFolderSourceAdapter.recoverStaleClaims` returns at once when the fencing token is 0 (single node, coordination off). owner-run starts the app that way. With coordination on, it is moved back after `stale-claim-after-ms` (5 min).
- **F2. Each stop during a running stage costs one attempt.** An expired claim counts as an attempt; at `max-attempts` 3 the case stops as LV-PRC-008 (`JdbcPipelineJobRepository.RELEASE_EXPIRED_SQL`). Two restarts in one night are fine; a third during the same long case stops it. Jobs come back about 2 min after start (claim lease 120 s).
- **F3. Nothing checks that a PDF has finished copying.** A case counts as complete when its trigger file is there. The migration export must write the trigger file last, after the PDFs are closed (or use a `files` list, which refuses a missing file).
- **F4. The product records neither time per document nor GPU or CPU.** `CASE_FINISHED` has per-case times (kept in memory for at most 2,000 cases, this server only; a case stopped by an expired claim gets no line). `STARTUP_SETTINGS` names the AI host and models but not the hardware.
- **F5. A refused drop's LV code is only in the audit detail text** (`intake_observations` keeps the rejection name, not the LV code), so a report must read the audit line.

Each finding goes to the design chat with a proposed task; none is fixed here.

## 7. Proof and load

- Unit tests (`node --test`) for the bucket rules, the double checks and the report, on made-up database rows.
- A **small real run now** (about 10 cases, CPU, mock or local AI as the slot allows) to prove the tools end to end, including one stop and resume.
- **The full 2,000-document night books a night slot later** (GPU, MERGE-SLOT). Building the `mig1` set is CPU work in a container (about the size of ts1w × 3.7); it is booked outside A's quiet CPU run.
