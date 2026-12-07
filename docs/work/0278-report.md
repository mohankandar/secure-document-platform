# Report 0278: LexaVault and the reading service as Windows services

Date: 2026-12-07
Branch: `feature/0278-windows-service`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: the design chat 7 Dec 06:25 (stage-1 plan, installer), and 06:58 (B's question: **procrun**, Apache Commons
Daemon, Apache-2.0; the customer downloads the signed `prunsrv.exe`; dry run only on this machine).

## What changed
1. **The app can run under procrun** (`api/WindowsService.java`, `SecureDocumentPlatformApplication.main`).
   - procrun's jvm mode calls the jar's launcher twice in one Java process: with `--lexavault.service=start` the app starts
     as with `java -jar` and the call waits (procrun's rule) until the stop; with `--lexavault.service=stop` the waiting
     start is told to stop and the call returns at once. The start then closes the app the graceful way of 0275 (work in
     hand finishes, up to 30 s) and returns.
   - The two calls meet on a latch kept in the system properties: Spring Boot's launcher loads the app in a class loader
     of its own for each call, so a static field is not shared.
   - A stop during the start is kept. A failed start, or an app that ends by itself, ends the process with exit code 1,
     so Windows counts a failure and restarts it.
   - Without either argument nothing changes (`java -jar lexavault.jar`, the first-entity command). Both arguments, one
     twice or another value: refused at once (`SERVICE_MODE_UNKNOWN`).
2. **Install and remove scripts** (`install/windows-service/`, in the package with `install/`):
   - `Install-LexaVaultService.ps1`:
     - registers LexaVault (procrun jvm mode, `JarLauncher`, stop timeout 60 s, above the 30 s graceful wait);
     - runs it as its own virtual account `NT SERVICE\LexaVault` (no password), or a group managed service account;
     - restart on failure: `sc failure` 1 min, 1 min, 5 min, reset after a day, and `sc failureflag 1`;
     - logs: the app's JSON log file to `<install>\logs` by default, procrun's log and the console output beside it;
     - optional `-Startup delayed`, `-MaxHeapMB`, `-Start`.
   - **Secrets.** procrun keeps a service's environment in the registry. So the settings file (INSTALL.md step 4 as
     `KEY=VALUE`) refuses any password, token or secret key, and any value holding `password=`, `secret=` or `token=`. The
     database password goes in `config\application.properties` (given to the app with
     `--spring.config.additional-location`), and the script lets only the service account, SYSTEM and Administrators read
     `config\`. The script prints keys, never values.
   - **Every check is made before the first change**, and anything wrong refuses with `SERVICE_INSTALL_REFUSED` and
     changes nothing:
     - a secret in the settings, a separator (`;` `#` `'`), a key twice, a line that is not `KEY=VALUE`;
     - no jar, no `jvm.dll`;
     - a `prunsrv.exe` not signed by The Apache Software Foundation;
     - the service exists already;
     - not an administrator;
     - an account with a password.
   - `-WhatIf` checks and prints every step and changes nothing.
   - **The reading service** (`-ReaderFolder`, `-Python`, `-ReaderArguments`): procrun exe mode
     (`python.exe reading_service.py`), its own virtual account, restart on failure, its log in `<install>\logs\reader`.
     The Microsoft Store `python.exe` stub is refused.
   - `Remove-LexaVaultService.ps1`: stops each service (gracefully) and removes it. Package, `config\` and `logs\` stay.
     `-WhatIf` too.
   - `service-settings.example.env`, `application.properties.example` (made-up values).
3. **Licence list.** procrun is listed as a download the customer makes at install time (`install/windows-service/downloads.json`,
   Apache-2.0, 1.6.1, the Apache download page). `test-tools/licence-list` reads that record (`--downloads`, a `download`
   row each, an incomplete entry refuses). `docs/release/THIRD-PARTY-LICENCES.md`/`.csv` gain that one row and the
   count; the other 177 rows are unchanged.
4. **Docs.**
   - `INSTALL.md` step 4, new part "Run LexaVault as a Windows service": download and check procrun, the settings and
     the password file, check with `-WhatIf` then install, the account's rights, logs, stop/start/remove/upgrade, and the
     reading service.
   - `READING-SERVICE.md` section 2 points to it (the Task Scheduler way stays, one or the other).
5. **No switch.** The service mode runs only when procrun passes its arguments; `java -jar` is unchanged. Nothing is added
   to `STARTUP_SETTINGS`.

## Tests
- `WindowsServiceTest` (7):
  - the mode is read from the arguments, and anything unclear is refused;
  - the start call waits while the service runs, the stop call returns at once, then the app is closed (its beans'
    stop ran) and the start call returns, with no failure;
  - a stop during the start is kept;
  - an app that ends by itself, and a start that fails, end with exit code 1;
  - the stop reaches the start across two class loaders (a second copy of the class, as the launcher makes);
  - nothing is set without the service's arguments.
- `scripts/testing/Test-LexaVault-WindowsService.ps1` (41 checks, **dry run only**, a made-up install folder in the
  temporary folder, service names no install uses):
  - the plan for LexaVault (7 steps): procrun jvm mode through `JarLauncher`, start/stop arguments, the settings folder,
    stop timeout 60, the log folder, the virtual account, restart on failure, the failure flag, the folder rights;
  - every setting named by key and no value printed;
  - with the reading service, delayed start and `-Start` (17 steps): exe mode with its options and its own log folder;
    the reading service starts before LexaVault;
  - the refusals above (5 at once, none planned, no refused value printed), no jar, an account with a password; a group
    managed service account taken; a missing password file named;
  - the removal: nothing installed under those names, nothing done; no service registered.
- `test-tools/licence-list`: 18 run (2 new: the download record, and the shipped record is complete).
- **The real launcher** (`LauncherProbe`, a one-off file in the scratchpad, not committed): the built jar's
  `JarLauncher.main("--lexavault.service=stop")` counted down a latch put in the system properties by the calling class
  loader, and the app's class was not visible to that loader. See "Commands run".
- No test adjusted.

## Commands run
- `mvn -B -q -o -Pdev-build -pl securedoc-api test -Dtest=WindowsServiceTest`: 7 run, 0 failed.
- `powershell -File scripts/testing/Test-LexaVault-WindowsService.ps1`: 41 passed, exit 0.
- `python -m unittest` in `test-tools/licence-list`: 18 run, OK.
- The licence list: the committed rows plus the record, written by the script's own `write` (no release jar or reading
  service environment on this branch); the diff is the one row, the source and the count.
- `bash scripts/ci/check-product-names.sh`: clean.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Full: `cd backend; mvn -B -o -Pdev-build clean verify` (below-normal priority, no `install`): **BUILD SUCCESS**, 0
  failed. Domain 193, application 1088, scan bridge 149, infrastructure 399 (107 skipped), API 1293 (171 skipped: the
  database tests; this change touches no database code).
- `java -cp backend/securedoc-api/target/securedoc-api-0.1.0-SNAPSHOT.jar LauncherProbe.java`: `SERVICE_STOP_REQUESTED`,
  `latchCount=0 sameObject=true`, and the app's class was not visible to the caller's class loader. The app was not started.

## Maps
- `09-platform-setup.md` F1 point 5: the main method and the service mode.
- `11-operations.md`: `StartupFailureLogger`'s line moved (21 → 30).
- `14-build-ci-tools.md`: rows for `install/windows-service/` and the dry-run test; the licence list reads the downloads.

## Not done, and what the first real install should confirm
- **No service was registered on this machine** (design chat: dry run only). These procrun points come from its
  documentation and are not proven here:
  - that `NT SERVICE\<name>` set with `sc config obj=` after procrun's install works with procrun's jvm mode;
  - the console files' names under `--StdOutput auto` (INSTALL.md names only procrun's own log);
  - how procrun reports the process ending with exit code 1 to Windows (the failure flag is set for it);
  - that `prunsrv.exe` from the Apache download carries an Authenticode signature of The Apache Software Foundation.
    If it does not, the script refuses it: then the check must be changed to the download's checksum.
- A live check on a Windows test machine (install, start, `Stop-Service` during work, kill → restart, remove) is the
  next step. It needs a machine where registering a service is allowed.
- The reading service is still not in the package (READING-SERVICE.md); the script takes its folder from wherever IT put it.

No other product's name or behaviour in code.
