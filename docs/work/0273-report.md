# Report 0273: cluster small fixes (one machine, several servers)

Date: 2026-12-07
Branch: `feature/0273-cluster-small-fixes`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: the owner 7 Dec 01:02 through the design chat (01:03, round 11, R11-3), after B's readiness check
(`queue/docs/two-tenant-readiness-20261207.md`, 00:10).

## What changed
1. **A real name for every server.** `securedoc.logging.node-id` (`SECUREDOC_NODE_ID`) no longer defaults to `unknown`.
   When it is not set (or set to `unknown`), a start-up hook (`NodeIdentityDefaults`, registered in
   `META-INF/spring.factories`) makes it from the host name and the port (`myhost-8081`), letters, digits, dot, dash and
   underscore only, at most 64 characters. Three servers on one machine get three names. A name that is set is kept. The
   watched folder's `watched-folder-node-id` takes the same name unless it is set itself.
   - **Bug this fixes:** a server's own conditions (AI model down, reading service down, disk almost full, intake
     stopped) are told apart by the node id (`StoredNotices`). With every server `unknown`, a healthy server took
     another server's condition as its own and cleared it.
2. **Watched-folder coordination on by default** (`SECUREDOC_WATCHED_FOLDER_COORDINATION_ENABLED`, default now `true`, in
   `application.yml` and `PlatformAdminProperties`). One server at a time scans the folder (the existing lease in
   `watched_folder_leases`). Off: a server scans on its own, as before (one server only).
   - **Also fixes LV-008 by default:** a claim stranded by a crash or a licence stop is recovered by the next lease
     generation (recovery needs a fencing token above 0, which single-server mode never had). Still open with
     coordination off.
3. **Purge and expiry jobs run on one server at a time** (new switch `securedoc.cluster.run-once`,
   `SECUREDOC_CLUSTER_RUN_ONCE`, default `true`). The retention purge round (with its finished-job, unrecorded-file and
   delivery-leftover clean-ups), the empty-case expiry and the external-intake expiry each take a PostgreSQL session lock
   `lexavault.run-once:<job>` on a connection of their own while they run (`RunOnce`). A server that finds the lock taken
   skips that round. A server that stops loses its session and so its lock. A lock that cannot be given back takes its
   connection out of the pool. No table, no schema change. Off: every server runs every job, as before.
4. **Checked, no change needed (once across servers already):**
   - approvals: asking (row lock `for update skip locked` plus the request row);
   - notices: approval-done told once (`notification_published` insert-on-conflict); one-off notices the same;
   - pipeline jobs (`SKIP LOCKED` claims), polling (a lease per source).
   - The approvals clean-up (`DeliveryApprovals.removeOld`, daily) runs on every server, but it only deletes old rows:
     a second run finds nothing. Left as it is.
5. **A readiness address for a load balancer:** health probes are on for every install (were Kubernetes only).
   `/actuator/health/readiness` and `/actuator/health/liveness` answer status only, open without sign-in, like
   `/actuator/health`.
6. **nginx sample** `install/cluster/nginx-lexavault.conf` (in the package's `install/` folder):
   - 3 API servers (8081-8083) and 2 UI servers (5181-5182), HTTPS, uploads up to 60 MB;
   - `X-Forwarded-Proto` set by nginx, never passed on from the client (map 02 S13);
   - a POST is never repeated on another server; `/actuator/` is not public.
   - Guide `docs/install/CLUSTER.md`: per-server settings, what is shared, the UI servers, readiness, taking one server
     out. It says plainly that a patch of one server at a time is not supported yet.
7. **Docs:**
   - `SCHEMA_STEP.md`: the out-of-date line saying the app runs its changelog at start is corrected (task 0114 turned that
     off).
   - `INSTALL.md`: `SECUREDOC_NODE_ID`; readiness no longer described as Kubernetes only.
   - `NOTIFICATIONS.md`: the node-id default.
8. **Named at start:** `STARTUP_SETTINGS` ends with `nodeId=`, `watchedFolderCoordination=on|off`, `runOnce=on|off`.
9. **v6e-02's answer key (R10 leftover):** the answer key already said pass (`queue/test-sets/watched-drops-v6e-expected.json`,
   6 Dec 18:42). owner-run still printed "expected ?" for all three v6e traps, because the v6e drop folders on disk are
   named with the drops' suffixes (`v6e-02-timeshare-haddad-2-2-2-2-3-4`) and the answer was looked up by the exact name.
   - owner-run now finds the answer by the exact name, else by the one expected folder whose name plus `-<digits>`
     suffixes is the drop's (`contractFor` in `test-tools/owner-run/originals.mjs`); none or several gives "?".

## Tests
- `OperationsLogLinesTest.theSettingsLineNamesTheServerAndTheClusterSwitches` (API): the name and both switches, on and off.
- `NodeIdentityDefaultsTest` (6): host-port when unset; three ports, three names; `unknown` and blank count as unset; a set
  name is kept and the folder follows it; the folder's own name is kept; names are safe (pattern of `StoredNotices`, 64).
- `Task0273WatchedFolderCoordinationTest` (4): on by default; on, the lease held elsewhere: no scan (STANDBY); on, the
  lease held here: scans with its fencing token; off: scans with no lease (token 0).
- `RunOnceTest` (6): off runs always; on runs when the lock is free and gives it back; skips while another holds it; no
  database: skipped; a failing job gives the lock back; an unlock that fails takes the connection out of the pool.
- `RunOncePostgresTest` (2, PostgreSQL): two pools on one database (two servers): while one runs a job the other skips it
  and another job is not held up; afterwards it runs anywhere; when the first server's session ends mid-run, the other
  takes the job.
- `Task0273ClusterSettingsTest` (3): the shipped defaults (node id empty, coordination and run-once true, probes on,
  details never). `Task0273ReadinessAddressTest` (2): readiness and liveness open, the rest of actuator and the API not.
- `originals.test.mjs` (+1): the answer of a renamed drop folder; a different name or two candidates give none.
- **Tests adjusted (said here):**
  - `WatchedFolderSchedulerFailureTest`: its setup now turns coordination off, because these tests are about one server
    scanning on its own and on is the new default.
  - `TestDatabasePool` (test support): its comment now names the session locks.

## Commands run
- `cd backend; mvn -B -o -Pdev-build clean install` (below-normal priority), the full reactor: **BUILD SUCCESS**, 0 failed.
  - Domain 193, application 1088, scan bridge 149, infrastructure 399 (107 skipped), API 1310 (173 skipped): the skipped
    tests are the database tests, which run only with a test database set.
- Two earlier runs, said here:
  - The first `clean install` stopped at the API module's test compilation (a new test read a package-private field; the
    test was moved to the security package).
  - A rerun with `-rf :securedoc-api` failed with `NoClassDefFoundError` in two infrastructure test classes
    (`PdfRoutingMarkerDetectionAdapterTest`, `LocalFileStorageAdapterTopologyTest`). That run read the shared `~/.m2`
    snapshot jars, most likely replaced by another session's `mvn install` while the tests ran. It is not a code fault:
    both classes passed in the full reactor build above.
- PostgreSQL on a throwaway container (`postgres:16-alpine`, port 55473, removed afterwards; the development databases
  untouched): `mvn -pl securedoc-api surefire:test -Dtest=RunOncePostgresTest,OperationalContinuityPostgresTest`:
  **15 run, 0 failed** (RunOnce 2, OperationalContinuity 13, which starts the app's context with the new defaults).
- `node --test *.test.mjs` in `test-tools/owner-run`: 68 run, 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Follow-up (7 Dec 03:4x): the `securedoc.cluster.run-once` comment in `application.yml` described a lease in
  `watched_folder_leases` and the approvals clean-up; it now says what the code does (a session lock per job; the
  approvals clean-up still on every server). Two map line numbers moved by one. Comment only:
  `Task0273ClusterSettingsTest` 3 and `OperationsLogLinesTest` 5, 0 failed; check-refs 0 broken.
- Not run: a live start of three servers behind nginx (the GPU slot is A's; no frontend change).

## Maps
`02-intake.md` (coordination default, S3), `04-cases.md` (empty-case expiry), `07-retention.md` (purge round),
`09-platform-setup.md` (node id, run-once, health probes), `11-operations.md` (per-server notices),
`14-build-ci-tools.md` (package `install/cluster`, owner-run `contractFor`), `REGISTER.md` (LV-008 FIXED by default).

## Switches
- `securedoc.platform-admin.watched-folder-coordination-enabled` (default now **true**): tested both positions.
- `securedoc.cluster.run-once` (new, default **true**): tested both positions (unit and PostgreSQL).
- Both are named on `STARTUP_SETTINGS`. Defaults on for safety in a cluster; one server works with either value (with
  coordination on it also recovers stranded claims). Neither is a new processing technique
  that needs a measured round.

No other product's name or behaviour in code.
