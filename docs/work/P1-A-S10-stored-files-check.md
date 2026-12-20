# P1-A S10: stored files compared with their records

Branch `p1/A-S10-stored-files-check` from `next` (`f36583b3`). Design chat 08:32: "S10: yes as proposed; (b) right: a record already DELETED means the file must stay erased, so erase at once through the erase log."

## What was wrong

A storage restored apart from its database showed only as single documents refused when opened (LV-SYS-012, S3). Files erased since the storage backup came back on disk. Nothing erased them before the hourly sweep's 24-hour delay, and IT was never told how many files were lost.

## What changed

- `StoredFilesAudit` (infrastructure) compares each storage folder's `stored_files` records with the files, in batches of 500 by key:
  - A record whose file is not there is counted as **missing**.
  - A file whose artifact record is DELETED and that is on disk again is **erased at once through the erase log** (kind `unrecorded-file`, whose check refuses only a record that is not DELETED). A later database restore replays that erasure like any other.
  - A storage folder that is missing or empty is **not reachable**: its records are not compared, because a dropped share leaves an empty mount point. That is an outage, not lost files. The folder's own check already reports it.
  - Counts only; never a file name or a key. A key that leaves its folder is never followed.
- `StoredFilesCheck` (API) is the Support check `stored-files`, shown as "Stored files":
  - Missing files are a problem with LV-SYS-012, whose steps already say to restore from the same database's backup or have the source send the document again.
  - Details hold the counts `checked`, `missing`, `erasedAgain` and `storageNotReachable`.
  - The comparison runs on its own timer, never in a request. It starts 2 minutes after start, then runs a day after this server's last one, and never on two servers at once (`RunOnce`).
  - A comparison that was skipped or failed is tried again 10 minutes later.
  - Log lines are `STORED_FILES_COMPARED` (counts) and `STORED_FILES_COMPARE_FAILED` (type and LV code).
- IT notice `system.stored-files-missing` "Stored files missing":
  - It is technical and critical (cannot be switched off).
  - IT is told at once, then every 4 hours, and gets Recovered when a comparison finds none missing.
  - Each server clears only its own notice.
- No setting, no schema change, no new LV code.

## Not done: "check now"

The proposal said "and on Support's 'check now'". Support has "Check now" only for a destination, and there is no general one. The design chat answered (20 Dec 09:33): no new button now; the comparison at start and daily is enough. A general "check now" is in BACKLOG as P3-SUPPORT-CHECKNOW (Phase 3, support).

## Behind the work gate

The comparison erases again a file whose record says erased, so it is behind the work gate like every other job that changes data: while the gate is shut (a restore, a key-service stop) it does not run. `ProtectionRulesTest.everyScheduledTaskIsGatedButTheSignsOfLife` counts the scheduled tasks; its count went from 18 to 19 with that reason in the test.

## Look fix: a file being erased is not counted as missing

An erase deletes the file and then its record in one transaction; a comparison reading between the two saw the record without its file and reported a lost file for a day. A key found without its file is now looked at again at the end of the run, and counted only if its record is still there and its file still is not (up to 10,000 kept for that second look per run; any beyond are counted at once, since a storage that lost that many is not a race).

- New `aFileBeingErasedDuringTheRunIsNotCountedAsMissing` (the record goes between the pass and the second look). Against the old code: expected 1 missing, was 2. With the fix: StoredFilesAuditPostgresTest 3/3 (throwaway PostgreSQL).
- Infrastructure suite: domain 257, application 1763, infrastructure 747 (137 skipped), 0 failures.
- Not taken under the stop: a "checked again within a day" line on the notice (new screen wording), and a lighter daily walk of erased records (fine at today's sizes).

## Proof

- `StoredFilesAuditPostgresTest` on a throwaway container (`postgres:16-alpine`, port 55433, CI-only test credentials, stopped after): 2 tests, 0 failures. New code, so there is no run against old code.
- `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: domain 257, application 1763, infrastructure 746 (136 skipped), 0 failures; api 1829 with 1 failure: `ProtectionRulesTest.everyScheduledTaskIsGatedButTheSignsOfLife` counts the scheduled tasks and found the new one (19, expected 18). Changed the expected count to 19 with its reason (see "Behind the work gate"); this is a change to a test, said here.
- The first run of the focused tests did not compile: two tests used a check state name that does not exist (`PROBLEMS`; it is `HAVING_PROBLEMS`). Fixed in the tests.
- After both fixes, `mvn -o -Pdev-build -pl securedoc-api -am test`: api 1829 (237 skipped), 0 failures; StoredFilesCheckTest 4/4, OwnCheckNoticesTest 4/4, ProtectionRulesTest 7/7.
- Frontend: `node --experimental-strip-types --test src/studio/support/statusRules.test.ts`: 2/2. The change there is one name in the status list ("Stored files"); no screen's look or structure changes.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps

- 07: the job row, the test, and the file size.
- 11: the check, the notice and the log lines. Refs were shifted once for LexaVaultEvents and StoredNotices.
- 13b: the Support label.
- check-refs: 0 broken.

No other product's name or behaviour in code.
