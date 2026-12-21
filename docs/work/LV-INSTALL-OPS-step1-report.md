# Install-ops step 1 report: LexaVault as a Linux service (systemd)

Branch `p1/B-linux-service`, from next `15e8c7fb`. This is section 5 step 1 of the approved design
`docs/design/install-ops.md`: the systemd unit, the install and remove scripts, and the install-proof step. The
merge into next waits for the owner's brief.

## What was added

- `install/linux-service/lexavault.service`. The service runs as `lexavault` (no login) from `/var/lib/lexavault`.
  Settings come from `/etc/lexavault` (`lexavault.env`, `application.properties`, the tenant and AI settings).
  `systemctl start` returns only when readiness answers (`wait-until-ready.sh`, up to 5 min). A stop is graceful
  (exit 143 counts as a success). systemd restarts the service after any end, every 60 s, with no start limit. The
  service needs the storage and erase-log file systems mounted (`RequiresMountsFor`) and cannot run beside the
  erase replay. Hardening: `ProtectSystem=strict`, `PrivateTmp`, `ProtectHome`, and writes only to the storage,
  the erase log and the logs.
- `install/linux-service/install-lexavault-service.sh --what-if | --apply`. Before it changes anything it checks
  every condition and lists every refusal at once. It needs root, systemd, curl, the package's VERSION and Java 21.
  The settings file must be owned by root and closed to others, and it may hold no secret values (it refers to them).
  The heap must look like `2g`, the storage must be under `/var/lib/lexavault/storage`, and the erase log must be on
  its own file system. The secret-id file must be 0400, and an existing `lexavault` account must have no login. Then
  it makes the account, copies the package to `/opt/lexavault/<version>`, links `current`, sets the owners and modes,
  and enables the service (`--start` also starts it). It never prints a setting's value.
- `install/linux-service/remove-lexavault-service.sh --what-if | --apply`. It stops, disables and removes the unit.
  The package, settings, data and logs stay.
- `lexavault.env.example` and `application.properties.example`.
- `docs/install/INSTALL.md`, section "Run LexaVault as a Linux service (systemd)". Map `14-build-ci-tools.md`.
- Install proof step 9 (Ubuntu only), on the fresh installation:
  1. The installer refuses an erase log on the storage's file system and changes nothing.
  2. On its own file system, `--what-if` changes nothing.
  3. `--apply`, then `systemctl start` returns when ready, and a case completes as the `lexavault` account.
  4. A stop is graceful: 143, result success.
  5. The service is back and ready after `kill -9` and after the app ends by itself.
  6. Without the erase log's file system the service does not start, and nothing is written in the empty folder.
  7. Removal keeps the package, settings and logs.

## Proof

- Install script on a local Ubuntu container: 4 refusals at once, nothing changed; what-if unchanged; apply set the
  owners and modes as designed; no value printed.
- Install proof runs on this branch:
  - 50777229779 failed. `ExecStartPost` lost its execute bit in the build artifact. Fix: run it with `/bin/sh`.
  - 50780924572 failed. The processing storage was in `/tmp`, which `PrivateTmp` hides from the service. Fix: the
    storage must be under `/var/lib/lexavault/storage`.
  - 50783068325 failed. Step 9 configured the app of step 8's upgraded installation. Fix: start the fresh
    installation's app first.
  - 50785202300: development, step 9 passed (the service was ready 14 s after `systemctl start`; it was back
    75 s after `kill -9` and 75 s after ending by itself). Production failed before the service: 403 LV-AUT-004,
    because after step 7 the production run's people have two entities. Fix: step 9 names the entity on its
    calls.
  - 50787038483: all jobs passed (Ubuntu and Windows, development and production; steps 1 to 9 on Ubuntu).
    Step 9, development: ready 16 s after `systemctl start`; back 77 s after `kill -9` and 77 s after ending by
    itself. Production: ready in 10 s; back in 71 s and 71 s. Both: graceful stop (143, success), no start without
    the erase log's file system, removal kept the package, settings and logs.

No other product's name or behaviour in code.
