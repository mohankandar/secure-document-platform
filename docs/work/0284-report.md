# Report 0284: rolling patch and roll back

Date: 2026-12-07 (night)
Branch: `feature/0284-rolling-patch`, from `next` `c0aab292` (0280 in). Not merged (the owner merges).
Asked by: the design chat 7 Dec 22:38 (stage-1 plan), building on 0273 (cluster), 0275 (graceful stop) and 0276
(expand/contract rule, app-against-schema check). Plan posted in QUEUE-C before building.

## What changed
1. **The `contract` label** (the one rule change, QUEUE-C plan (1)). With 0276 alone a new release refused to start while
   any of its changesets was missing, so after an expand-only step it could never start. Now a changeset that removes
   what only the release before used carries `labels="contract"`, and a release whose only missing changesets are
   `contract` ones starts (`OLDER_CONTRACT_PENDING`, WARN `APP_SCHEMA_CHECK state=contract-pending`). A missing changeset
   with neither label still refuses (`APP_SCHEMA_OLDER`, fail closed); a database newer by a contract step still refuses
   (`APP_SCHEMA_NEWER`). Behind switch `securedoc.schema.contract-pending` (`SECUREDOC_SCHEMA_CONTRACT_PENDING`, default
   on; off = 0276 exactly; `STARTUP_SETTINGS ... contractPending=on|off`). No changeset is labelled today, so nothing
   changes until a release uses the labels. The release's labels are now read from its changelog.
2. **Schema step** (`RollingSchema.java`):
   - `apply --expand-only [--runtime-user X]`: only the app changesets labelled `expand`, then the grants. Refused (exit 2,
     `EXPAND_ONLY_REFUSED`, nothing run) when a pending app changeset is neither `expand` nor `contract` (Liquibase would
     run an unlabelled one whatever the filter), or a platform-core run has pending migrations (they carry no label).
   - `check-app`: whether this jar would start on this database, by the start check's own comparison; exit 0 or 3.
   - The PowerShell wrapper takes `-Command check-app` and `-ExpandOnly`; the shell wrapper's usage names both.
3. **The rolling patch** `install/cluster/Invoke-LexaVaultRollingPatch.ps1` (+ `RollingPatch.Common.ps1`,
   `servers.example.json`; shipped in the package's `install/`). A dry run unless `-Apply`. Checks first, all of them:
   two servers or more, each a Windows service (a hard kill is not a graceful stop: refused), each address on exactly one
   line of nginx's file, each ready now, the jars there, and `check-app` says the jar to run starts. Then per server:
   `down` + `nginx -t` + reload; `Stop-Service` (graceful); the running jar kept as `<jar>.previous`, the new jar in;
   `Start-Service`, readiness `UP`; `down` away + `nginx -t` + reload. Stops at the first failing step (that server stays
   out of nginx). `-RollBack` puts `<jar>.previous` back the same way; after a contract step `check-app` says the old jar
   would not start, so it is refused before any server is touched. nginx's file is copied first. Never registers a
   service, never changes the database, prints no setting's value.
4. **Docs**: `CLUSTER.md` section 5 (the runbook; replaces "not supported yet"), `SCHEMA_STEP.md` (the commands, exit 3,
   the `contract` label, "Patching one server at a time": expand, check, servers, contract; roll back before / after the
   contract step), `INSTALL.md` step 8 (pointer), the nginx sample's comment.

## Tests
- `AppSchemaCompatibilityTest` +4: only contract steps missing = contract pending; an unlabelled one missing is still
  older (and is the one named); contract pending with a newer contract step in the database = newer; the label is read
  like `expand`.
- `AppSchemaCheckTest` +2: contract pending starts with the switch on, refuses `APP_SCHEMA_OLDER` with it off; the switch
  defaults on.
- `OperationsLogLinesTest` +1: `contractPending=on|off`.
- New `RollingSchemaPostgresTest` (6, throwaway PostgreSQL): check-app match / newer expand starts / newer contract would
  not start (3); expand-only with nothing pending runs nothing and grants; an unlabelled pending app changeset refuses
  expand-only and check-app says older; a pending platform migration refuses expand-only; `--expand-only` is for apply
  only.
- New `scripts/testing/Test-LexaVault-RollingPatch.ps1` (made-up files only): nginx `down` edits (added on one line only,
  idempotent, taken away gives the file back, whole-address match, comments ignored, two lines counted), the dry run of
  a patch (16 steps for 3 servers, one server at a time, nothing changed), roll back (refused without `.previous`, then
  planned), refusals (neither/both options, missing jar, one server, shared address/jar, address not in nginx's file, no
  service), and `-Apply` here refusing before any change. Run on 8 Dec: see "Run on 8 Dec" below.
- No live run: nothing was started, stopped, registered or reloaded on this machine (design chat: not without the
  owner's OK). A live check needs Windows services (0278) and nginx on a test machine.

## Commands run
- `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=AppSchemaCompatibilityTest,AppSchemaCheckTest,OperationsLogLinesTest,SchemaStepTest`:
  first run a compile error (a lambda captured a changing variable), fixed; then 37 passed (6 + 7 + 11 + 13).
- Throwaway PostgreSQL `lv-c-0284-pg` (postgres:16-alpine, 127.0.0.1:55484, password in the session's scratch folder),
  `LEXAVAULT_TEST_PG_*` set: `-Dtest=RollingSchemaPostgresTest,AppSchemaCheckPostgresTest,SchemaStepPostgresTest`: 6 + 5 + 9
  passed.
- Full verify: see "Proof".
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

## Proof
`LEXAVAULT_TEST_PG_*` on the throwaway PostgreSQL, below-normal priority (during A's slot; agreed in MERGE-SLOT 23:00):
`mvn -o -B -Pdev-build verify`: **BUILD SUCCESS, 0 failed**: domain 204, application 1126, scan bridge 149,
infrastructure 420 (3 skipped), API 1382 (10 skipped). The throwaway container was removed afterwards.

## Not done / for the owner
- A live rolling patch on a test machine (services from 0278, nginx). 0278 is not in `next` yet; until it is, the
  servers must be made Windows services another way.
- Platform-core runs: a pending platform migration refuses the expand step (no label there); mixed versions of
  platform-core (`IDN_VERSION_NEWER`, 0276's note) are unchanged.

## Found after the push (8 Dec, while building 0285; fixed and run, committed after `e81cc64b`)
- The `-Apply` path could not have worked: each step was a scriptblock made with `GetNewClosure()`, which runs in a
  module of its own and cannot see the script's functions (`Set-Down`, `Invoke-Nginx`, `Wait-For`, `Test-ServerReady`).
  The dry run (all this report's test covers) never runs a step, so nothing showed it. Fix: each step's values are
  given as a table and set as variables when it runs (`Invoke-Step`). The dry-run test does not reach a step; a live
  `-Apply` on a test machine is still to do (see "Not done").

## Run on 8 Dec (owner's OK and permission rule in C's session)
`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/testing/Test-LexaVault-RollingPatch.ps1`:
- First run: 22 passed, then 1 failed and a stop. (1) **Script defect:** a `server` written after `{` or `;` on one
  line (`upstream b { server 127.0.0.1:8081; }`) was not seen, so the same address twice was not refused. Fixed in
  `RollingPatch.Common.ps1`: such a line counts, unless a `#` comes first. (2) **Test defect:** `.Clone()` does not
  exist on Windows PowerShell 5.1's ordered tables; the test copies a server's table by hand (`Copy-Server`).
- Second run: 30 passed, 1 failed: 'two servers with one address or one jar'. **Test defect, test changed (owner's
  OK, 8 Dec 17:53):** its third server took api-3's jar, but api-3 was not in that list, so no jar was shared (the
  script was right to refuse only the address). It now takes api-1's jar.
- Third run: **32 passed, 0 failed, exit 0.** Nothing was started, stopped, registered or reloaded.


## Maps
- `09-platform-setup.md`: the schema step's two commands; the `contract-pending` switch; the new test.
- `14-build-ci-tools.md`: `install/cluster`'s new files; the schema step wrappers; the new test script.

No other product's name or behaviour in code.
