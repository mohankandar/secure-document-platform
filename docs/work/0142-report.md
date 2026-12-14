# Report 0142: a storage outage waits and resumes, like an AI outage (owner Q6; REGISTER LV-014)

Date: 2026-11-30
Branch: `feature/0142-storage-outage-waits`, from `next` at `ccfffc55` (round 6, after 0141 and 0148)
Outcome: **DONE.**

## Plan check (also in QUEUE-B.md)
The code was as the task says (line numbers moved).
- The stage workers claimed at once. A TEXT or REDACT step the storage refused failed its document, and the gate then failed the case.
- The storage adapter already says which refusals can pass: `STORAGE_IO` is retryable when the folder is missing or not writable, and `STORAGE_NODES_SETTLING` (LV-SYS-016) covers the 30 s after a restart.
- Watched-folder intake already waited on the restart window (task 0125). Support › Status already shows the storage check with its code.

## What changed
- **`StorageOutage`** (beside `AiServerOutage`, task 0116):
  - In any staged step (TEXT, FIND, VISION, REDACT), a storage refusal that can pass is an outage, never the document's. The step's work is not kept, and the job goes WAITING_RETRY with `WAITING_FOR_STORAGE` and LV-SYS-002 (LV-SYS-016 in the restart window), without using a try.
  - No staged job of any stage is taken until a probe finds the storage usable. Then everything goes on by itself.
  - A refusal that can't pass (not retryable, i.e. a wrong setting) still fails as before.
  - Held in memory per server, like the AI outage (map 03 S8 notes both).
- **The probe:** `StoragePort.ready(tenant)` (default true). `LocalFileStorageAdapter` makes the checks a write makes (topology, folder there and writable) and writes nothing. The workers' sweep calls it at most once per probe interval, the same setting as the AI outage (`securedoc.ai.outage.probe-seconds`, default 60). No new setting.
- **IT sees it:**
  - The Cases banner (`GET /operations/processing-pause`) names the reason, "document storage not usable (LV-SYS-002)" or "a LexaVault server is starting (LV-SYS-016)", with the number of cases waiting. A storage outage is told before an AI one, since it stops every stage.
  - The existing critical "Processing stopped, storage not usable" alert (it can't be switched off; it goes after 15 minutes) is also raised while this server's work waits.
  - Support › Status keeps its storage check, with its code and what to do.

## Proof
Throwaway PostgreSQL `lv-b-0137-pg` (127.0.0.1:15532), each test class in its own database. Maven with `-Dmaven.repo.local=C:\dev\lexavault\m2-queue-B`, `-o -Pdev-build`.
- `StorageOutageTest` (application): 3/3. Which refusals are an outage (retryable STORAGE, also wrapped; the restart window; not a wrong setting, an AI failure or another exception), the code (LV-SYS-002 / LV-SYS-016), the probe (not before its interval, then once per interval; asks for the entity whose work hit the outage; ends the outage when usable), `never()`.
- `StagedPipelinePostgresTest` (real PostgreSQL queue, real staged service): 28/28, with three new tests.
  - **The outage**: the storage refuses during the case's TEXT step. The job waits (`WAITING_FOR_STORAGE`, LV-SYS-002, no try used); nothing failed; the case stays Processing; no incident is recorded; the banner count is 1; no job of any stage is taken. The probe keeps it while unusable and ends it when usable. The case then runs through TEXT, FIND and REDACT to its export, and every document is Processed.
  - **The restart window**: the same with LV-SYS-016.
  - **A wrong setting** (not retryable): the document fails as before, and nothing waits.
  - With the old behaviour (`StorageOutage.never()`, set for one run, then put back) the two outage tests **fail**: "it waits ==> expected WAITING_RETRY but was DONE" (the step ended as a failure).
- Backend, whole build: `mvn -o -Pdev-build clean verify`: domain 139, application 496, scan bridge 145, infrastructure 275 (2 skipped), API 1113 (8 skipped); 0 failed.
- Frontend (`LV_E2E_PORT_BASE=15275`): auth 10, vocabulary 281 (the banner with its storage reasons), ui-framework 8, oidc-signin 237, tablet 110, a11y 456; 0 failed.

## Maps
03 (new rule "Storage outage → wait and resume", S2 FIXED, S8, endpoint row, tests), 13a (banner). REGISTER LV-014 **FIXED (0142)**; counts recounted from the rows (OPEN 163, TO BUILD 10, UNVERIFIED 10, RELEASE GATE 3, IDEA 2, MOOT 15, FIXED 38; 241). References to the changed files moved. `python docs/architecture/maps/check-refs.py .`: 0 broken.

## TO-TEST entry (added to `queue\TO-TEST.md` when the round is merged)
## 2026-11-30 · 0142 · A storage outage waits and resumes
- What changed: when LexaVault's document storage can't be used for a while (its folder gone or not writable, or the seconds after a server restart), processing waits instead of stopping cases. Nothing fails; the Cases page says "Processing paused since hh:mm: document storage not usable (LV-SYS-002)" (or "a LexaVault server is starting (LV-SYS-016)") with the number of cases waiting, and IT gets the storage alert after 15 minutes. When the storage is back, the cases go on by themselves.
- How to test:
  1. Start LexaVault and drop a few files.
  2. While they process, make the storage folder unwritable for a minute or two (or stop and start the backend).
  3. Make it writable again (or let the restart finish).
- What you should see: the Cases banner during the outage; afterwards the cases finish, none Stopped.
- What would be a failure: a case Stopped or a document failed because of the outage; no banner while processing waits.

No other product's name or behaviour in code.
