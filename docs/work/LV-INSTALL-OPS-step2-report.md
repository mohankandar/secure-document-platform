# Install-ops step 2 report: the restore rehearsal on Linux, and the erase replay unit

Branch `p1/B-linux-restore`, from next `15e8c7fb`, with `p1/B-linux-service` (step 1, PR #93) merged in, because the
replay unit is installed by step 1's script. This is section 5 step 2 of `docs/design/install-ops.md` (2.3 step 7 and
2.4). The design chat decided at 06:30 to build the replay unit here. The merge into next waits for the owner's brief.

## What changed

- `test-tools/restore-rehearsal/restore-rehearsal.mjs` runs on Windows and on Linux:
  - On Linux it uses rsync (`-aHAX --numeric-ids --delete`, with `.work` left out of the backup) and the `.sh` scripts:
    schema step, setup, demo step, erase replay, destroy customer keys. Windows keeps robocopy and the `.ps1` scripts.
  - `LEXAVAULT_JAR` and `LEXAVAULT_SETUP_JAR` say which jars to use.
  - Its app starts with Liquibase off, as an installation's does. The schema step changes the tables, and the everyday
    account may not. Since task 0114 the local profile alone made the start fail (permission denied on
    `databasechangelog`), on Windows too.
  - When the app stops, the rehearsal prints the app's error lines.
- `install-proof.yml`, new job `restore rehearsal (ubuntu-24.04)`:
  - It runs with the development package's jars, the repository's Linux scripts, Tesseract, and throwaway PostgreSQL
    and Vault containers.
  - It runs every month next to the proof, and on pull requests that touch the rehearsal or the Linux scripts.
  - A failure opens the install-proof issue.
- `install/linux-service/lexavault-erase-replay.service`:
  - A oneshot unit with the service's account, settings and sandbox, running `--erase-replay`. It is never started
    with the machine.
  - `refuse-while-active.sh`, as `ExecStartPre=+` in both units, refuses a start while the other unit runs. I did not
    use `Conflicts=`, which would stop the running unit instead of refusing.
  - The install script installs the unit. Removal takes it out, and is refused while a replay runs.
- `install-proof.mjs` step 9 proves the unit:
  1. It is refused while LexaVault runs, and LexaVault keeps running.
  2. With LexaVault stopped, it runs as `lexavault`.
  3. LexaVault is refused while it runs.
  4. It ends with exit 0, result success, and "done and verified".
- Guides:
  - `backup-and-restore.md` has the Linux commands, which it now says were rehearsed: rsync, `systemctl stop`, `chown`
    and `chmod` after the copy back, `findmnt`, `sha256sum`, and the replay unit. The rehearsal runs as one user, so it
    does not show the `chown`.
  - `INSTALL.md` describes the replay unit.
- Map `14-build-ci-tools.md`.

## Proof

- 50789491780 failed: the app stopped while starting (with no log in the job).
- 50791141139 failed: Liquibase at start, permission denied. Fixed with Liquibase off.
- 50792144063: step 9 with the replay unit passed on both Ubuntu builds. The replay was refused while LexaVault ran,
  LexaVault was refused while it ran, and the replay was done and verified as `lexavault` in 11 s. The rehearsal failed
  at its first case: there was no Tesseract on its runner (LV-PRC-005). Fixed: the job installs Tesseract.
- 50795584271 failed: the case still waited for reading. The app reads through the reading service by default, and
  the rehearsal runs none. Fixed: `SECUREDOC_READING_ENGINE=STANDARD`, as other test tools set it.
- 50797418727 failed: an upload right after a start answered 503 LV-SYS-016 ("server just started"). Fixed: the upload is
  tried again, as a sender and the install proof do.
- 50798387719: **all jobs passed**. That is the install proof on Ubuntu and Windows (development and production builds),
  and the Linux rehearsal, every check passed (ALL PASS):
  - The backup took under a second for 8 stored files.
  - Restore steps: the key service in 13.3 s, the database in 4.8 s. The storage agreed with the database
    (8 rows, none missing or changed).
  - Started before the replay: new work refused (LV-SYS-013), reading works.
  - The replay: "Erase replay done and verified", 3 erased and 3 entries verified, exit 0. The erased case's files
    were gone again. A second run was safe.
  - From the first restore command to the app started: 89.6 s, including the early start, a second replay and the
    checks.
  - Status: the erase log and the key service work. The case from before the backup was there, and its original
    opened with the restored keys. The case made after the backup was lost. A new case completed and was exported.
  - Refused: an older erase log (LV-SYS-014), lost keys (LV-SYS-014). Customer exit: a wrong confirmation destroys
    nothing, then both keys were destroyed with the two dates.
  - No password, key or token in a log, a roles backup or a file.
  - Step 9: the replay unit was done and verified as `lexavault`, and it was refused in both directions.

Not re-run here: the Windows rehearsal (manual). Its path changed only by the jar settings, `-SetupJar`, `-JarPath` and
the two fixes above, which apply to both systems.

The design note (`docs/design/install-ops.md`, on `p1/B-install-ops`) still says `Conflicts=` in 2.3 step 7. It changes
with that note's next edit.

No other product's name or behaviour in code.

## Owner 09:12 (21 Dec): the end-to-end restore test

The owner approved the merge only after an end-to-end restore test that shows the erase replay, data integrity (files
against the database) and the restored application working.

**What changed in the rehearsal**
- It now has a throwaway login system: Keycloak 26.8.2 (the install proof's version) in a container. The login system
  stands for the customer's own, so it is not part of what is lost and restored.
- Setup names that login system: `LocalOidcSignin` writes the sign-in file, as the install proof's development run does.
  On Windows, `Initialize-LexaVaultDatabase -OidcIssuer ...`.
- The app runs in OIDC mode. Every call carries a person's token (password grant, groups of the demo role mapping) and
  no trusted headers.

**New checks after the restore and the replay**
- Without signing in, nothing is shown (401).
- A person signs in. `/api/v1/me` shows OIDC, the restored entity and the person's three roles.
- The restored case opens (200, COMPLETED, its document).
- The document's redaction record opens, and the record's PDF holds no SSN. The test text is first checked to show that
  the search finds the SSN in the original.
- The document file itself is not downloaded (403). This is by design: LexaVault is not a document store. Reading the
  original with the restored keys is shown by processing the case again (an existing check).
- A small new case reaches its export file on disk (`export/.../cycle-1/...pdf`). The file is a PDF and holds no SSN,
  including inside packed (FlateDecode) streams.

**Other changes**
- `backup-and-restore.md`, section 5's table: a person signs in; the case's redaction records open; the new case's file
  is in the export folder.
- Map 14: the rehearsal rows; the line count; the schema step reference, which pointed at the wrong line.

**Run.** Windows, with the jars of `15e8c7fb` (the same backend as this branch):
`node test-tools/restore-rehearsal/restore-rehearsal.mjs`. ALL PASS, 31 checks. From the first restore command to the
app started: 133.8 s.

The first run failed 2 checks. Both called endpoints that are refused for a completed case: the file download (always
refused) and the page preview, which exists only for manual review (LV-REV-002). Both were replaced by the checks above.
The Linux run is in CI (`install-proof.yml`, job `rehearsal`).
