# Report 0275: a graceful stop (behind a switch)

Date: 2026-12-07
Branch: `feature/0275-graceful-stop`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: the design chat 7 Dec 03:20 (B's option (a) of 02:40), from B's readiness check (patch: "`shutdown: immediate`
cuts requests in progress").

## What changed
1. **A stop waits for the requests in progress.**
   - `server.shutdown` is now `${SECUREDOC_SERVER_SHUTDOWN:graceful}`, with
     `spring.lifecycle.timeout-per-shutdown-phase: ${SECUREDOC_SERVER_SHUTDOWN_TIMEOUT:30s}`.
   - A server being stopped takes no new request and lets those in progress finish, for at most 30 s. A server taken out
     of a load balancer for a patch or a restart therefore drops no upload, approval or review answer in progress.
   - With 0273's readiness address, that address says OUT_OF_SERVICE from the start of the stop.
2. **This changes task 0056's choice, knowingly.** Task 0056 (`617e2338`) set `immediate` only to keep Spring Boot 3.3's
   stop after the move to Boot 4, not for a reason of its own. `SECUREDOC_SERVER_SHUTDOWN=immediate` gives that behaviour
   back: requests in progress are cut. Any other value is refused at start.
3. **Named at start:** `STARTUP_SETTINGS` ends with `stop=graceful/30s` (or `immediate/...`).
4. Background work (stage jobs, case leases, the watched folder) is not changed: what a stopped server was doing is
   picked up at the next start or by another server, as before (claims and leases run out).
5. The scan bridge (on a workstation, `securedoc-scan-bridge`) keeps `immediate`; it serves no load balancer.

## Tests
- `Task0275GracefulStopTest` (4):
  - the shipped default is graceful with 30 s;
  - `immediate` and another timeout bind, and another value is refused (BindException);
  - on a real embedded Tomcat (as the app uses), graceful: a 4 s request in progress when the stop starts finishes with
    200 "done", and the stop reports IDLE;
  - immediate: the same request is cut (no "done").
- `OperationsLogLinesTest.theSettingsLineNamesHowTheServerStops` (both positions).
- No test adjusted.

## Commands run
- `mvn -o -Pdev-build -pl securedoc-api test -Dtest=Task0275GracefulStopTest,OperationsLogLinesTest`: 4 + 5, 0 failed.
- `cd backend; mvn -B -o -Pdev-build clean verify` (below-normal priority; no `install`, so the shared `~/.m2` is left
  alone), the full reactor: **BUILD SUCCESS**, 0 failed. Domain 193, application 1088, scan bridge 149, infrastructure 399
  (107 skipped), API 1291 (171 skipped): the skipped tests are the database tests, which run only with a test database set.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Not run: a live stop of a server behind nginx (part of the live three-server check, in the next GPU slot).

## Maps
`09-platform-setup.md` (settings row). Install: `docs/install/INSTALL.md` section 4 (stopping it).

## Switches
- `server.shutdown` (`SECUREDOC_SERVER_SHUTDOWN`, default **graceful**), `spring.lifecycle.timeout-per-shutdown-phase`
  (`SECUREDOC_SERVER_SHUTDOWN_TIMEOUT`, 30s): both positions tested; named on `STARTUP_SETTINGS`.
- **Merging:** 0266, 0273 and 0275 each add to the end of `STARTUP_SETTINGS` (`OperationsLogLines.startupSettingsLine`);
  merging them needs the three additions kept one after the other.

No other product's name or behaviour in code.
