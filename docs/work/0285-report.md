# Report 0285: one-machine cluster install kit (stage 1)

Date: 2026-12-08
Branch: `feature/0285-one-machine-cluster`, from `next` `c0aab292`, with 0278-c `30fba2b8`, 0284 `e81cc64b` and 0282
`c0f88e3d` merged in (one map conflict in map 14, both sides kept). Not merged (the owner merges).
Asked by: the design chat, 8 Dec 06:50 (QUEUE-C). Plan and questions posted in QUEUE-C before building.

**State: tested with made-up files (dry runs and refusals), committed.** Nothing was installed, started or registered;
a live install on a test machine is still to do.

## What changed
1. **`install/one-machine/`** (shipped in the package's `install\`):
   - `Install-LexaVaultOneMachine.ps1`: dry run unless `-Apply`. Every check before the first change; a dry run names
     what is still missing (`MISSING ...`), a real run refuses it. Steps: folders; each API server's folder (jar,
     `install\`, settings without secrets, the password in `config\application.properties` as 0278 does); schema step
     (owner account); setup plan + apply (everyday account, customer keys); first entity; the screens with
     `config.json`; nginx from the checked zip with its file made from 0273's sample (`nginx -t`); the rolling patch's
     `servers.json`; each API server as a Windows service through 0278's script (the first with the reading service),
     folder rights for each service account; nginx as service `LexaVaultNginx`; start, then the health check.
   - `Test-LexaVaultOneMachine.ps1`: the health check, read-only: services running, each server's readiness and
     health, the reading service, each UI site's screens and `config.json`, the front's screens on https, `/api/`
     reaching a server (401) and `/actuator/` closed (404).
   - `Remove-LexaVaultOneMachine.ps1`: dry run unless `-Apply`; nginx stopped first, then each server gracefully
     (0278's script), then nginx's service and the kit's folders. Refuses a root without the kit's mark. Never touches
     the database, key service or login system; storage and erase log stay unless `-RemoveDocuments`.
   - `OneMachine.Common.ps1`, `one-machine.example.json`.
2. **0278's service script:** `-DisplayName` (Windows refuses two services with one display name; default unchanged
   for `LexaVault`) and `-JvmOption` (only `-D`/`-X`, no secret; used for the login system's trust store, finding 1 of
   report 0282).
3. **`install/windows-service/downloads.json`:** nginx for Windows 1.28.0 (BSD-2-Clause) as a customer download, its
   `sha256` empty: the kit refuses every nginx zip until it is set (question (d)). `THIRD-PARTY-LICENCES` not
   regenerated yet (`test-tools/licence-list` does it).
4. **A defect found in 0284 while reading this kit (fixed here and on 0284's branch, uncommitted):** the rolling
   patch's steps were scriptblocks made with `GetNewClosure()`. Such a scriptblock runs in a module of its own and cannot
   see the script's functions (`Set-Down`, `Invoke-Nginx`, `Wait-For`, `Test-ServerReady`), so `-Apply` would have
   failed at its first server step (the dry run, all 0284's test covers, never runs a step). Now each step gets its
   values as a table set as variables when it runs (`Invoke-Step`); the kit's own scripts use the same. Needs a run to
   prove it.
5. **Docs:** `docs/install/ONE-MACHINE.md` (new), pointers in `INSTALL.md` and `CLUSTER.md`.

## Tests
- New `scripts/testing/Test-LexaVault-OneMachine.ps1` (made-up files only; nothing installed, started or registered):
  settings refusals; each server's settings pass the service script's own secret check; the nginx file (ports, UI
  sites, closed `/actuator/`, one upstream line per server for the rolling patch; a changed sample refused); install
  and removal dry runs (order, nothing changed, no secret printed); `-Apply` refused here; root not empty; a port in
  use; the health check failing part by part; the service script's two new options. Run on 8 Dec: see "Commands run".

## Commands run
- `git merge` of 0278-c, 0284, 0282 into the branch; map 14 conflict resolved by hand.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- Earlier refused by the permission check: the kit's dry run with the example settings; a PowerShell syntax parse.
- 8 Dec, owner's OK and permission rule: `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/testing/Test-LexaVault-OneMachine.ps1`.
  First run: 39 passed, then a stop in part 8 (the service script's dry run): JAVA_HOME ends with `\`, which, passed
  through `powershell -File`, swallows the closing quote ("Illegal characters in path"). **Test changed (owner's OK):**
  it passes the Java folder without its closing `\`. **Service script changed:** `-JavaHome` is taken without its
  closing `\`; one holding a quote is refused with that reason instead of failing on Test-Path. Second run: **54
  passed, 0 failed, exit 0.**
- 0284's `Test-LexaVault-RollingPatch.ps1` here, with 0284's three fixes (report 0284): **32 passed, 0 failed.**

## Open (design chat / owner)
- (a) database, (b) key service, (c) login system on https, (d) nginx's checksum: QUEUE-C 8 Dec, with
  recommendations. The kit takes all four as settings (the customer's shape: it never creates them), so an answer
  changes the settings file, not the kit.
- 0278 (`30fba2b8`) does not have the service script's `-JavaHome` change; it comes with 0285.
- A test package for the laptop (production build trusting 0282's throwaway key): described in ONE-MACHINE.md, not
  scripted yet.
- Nothing was installed, started or registered on this machine.

## Maps
- `14-build-ci-tools.md`: the package's `install/one-machine/`; the kit's row; the test's row.

No other product's name or behaviour in code.
