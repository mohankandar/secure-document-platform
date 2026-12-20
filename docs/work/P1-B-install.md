# P1-B: enterprise sweep of install and upgrade (read-only)

Phase 1, session B, from the design chat 20 Dec 02:31. Read-only: nothing was changed, built or run. Base: next
`f36583b3`. Second look: C. Fixes come in rounds, only after the design chat's yes.

**Checklist** (BUILD-PLAN "Enterprise sweep"): crash, retry, timeout, full disk, wrong setting, malicious input, two at
once, expired credential; fails closed; IT can see why.

**Method.** The code was read in three parts at once: install, upgrade, and release integrity. B then checked every
"must" and a sample of the "shoulds" against the code at the lines named below. Severity: **must** means it blocks a
first customer or loses something. **should** means a gap to close in Phase 1. **note** is a fact with no action yet.

No other product's name or behaviour in code: this report changes no code.

## Summary

| Area | State | Musts |
|---|---|---|
| Pre-flight checks | partly | 2 |
| Offline / air-gapped install | partly | 1 |
| Linux and Windows hosts | partly (Windows scripted, Linux by hand) | 0 |
| Proxy | partly | 0 |
| Upgrade (one machine, cluster) | built | 1 |
| Rollback | partly (binaries only) | 0 |
| Migrations, expand then contract | built | 0 |
| Schema check at start | built | 0 |
| Backup before migrate | missing in code | 0 |
| Migration locking, half-way failure | partly | 0 |
| Signed release, checksums, SBOM | missing | 3 |
| Licence signing (production keys) | built, keys not shipped | 1 |
| Smoke test after install | partly | 0 |
| Diagnostics bundle | partly | 0 |

## Musts

1. **No Java version check.** The installers only check that `java.exe` and `jvm.dll` exist
   (`install/one-machine/Install-LexaVaultOneMachine.ps1:69`, `install/windows-service/Install-LexaVaultService.ps1:99`).
   Java 17 would pass pre-flight and fail later. *Wrong setting.*
2. **The database is first reached after files are written.** No pre-flight reaches PostgreSQL or checks for
   version 16 (INSTALL.md requires 16). The schema step, plan step 3, comes after the folders and jars are in place
   (`Install-LexaVaultOneMachine.ps1:191-211`). *Wrong setting, timeout.*
3. **The one-machine kit cannot finish as shipped.** The nginx `sha256` is empty (`install/windows-service/downloads.json:21`),
   so every nginx zip is refused with `NO_CHECKSUM_SET` (`install/one-machine/OneMachine.Common.ps1:275`). This fails closed
   and the reason is visible, but there is no working path. *Wrong setting.*
4. **A retried rolling patch can destroy the rollback copy.** Each server copies the running jar over `<jar>.previous`
   with no check (`install/cluster/Invoke-LexaVaultRollingPatch.ps1:150-152`). After a failure at server N, a re-run
   overwrites `.previous` on servers 1..N-1 with the new jar, so `-RollBack` then restores the new release. A jar cut
   short by a full disk is kept as `.previous` the same way. *Retry, crash, full disk.*
5. **The customer package is not signed.** It has no checksum file and no SBOM. `scripts/package/make-package.sh:25-31`
   copies the jars, `ui/`, `install/` and the docs, and writes a `VERSION` file, nothing more. *Malicious input.*
6. **The pins check themselves.** The procrun and nginx pins in `downloads.json` ship inside the same unsigned package,
   so anyone who edits the package can change the pins too. *Malicious input.*
7. **The installer scripts are not signed, and nothing checks them.** `Get-AuthenticodeSignature` is used only on
   prunsrv.exe (`install/windows-service/LexaVaultService.Common.ps1:25`). *Malicious input.*
8. **There are no production licence keys and no release step that adds them.** A production build trusts no key and
   refuses every licence (`backend/licence-build/production/META-INF/platform/licence-build.properties:1-2`,
   `docs/install/BUILD.md`). This fails closed, but nothing can be sold until the release step exists.
   *Expired credential (key management).*

## Shoulds

**Pre-flight**
- No disk-space check in any installer. The only space guard is the app's own intake stop at run time. *Full disk.*
- The licence, sign-in, certificate and token files are only checked to exist. The licence is read at plan step 3, and
  nothing checks certificate expiry (`Install-LexaVaultOneMachine.ps1:80-96`). *Expired credential.*
- `keyService.address` accepts `http://` (`OneMachine.Common.ps1:77`). *Wrong setting.*
- The database URL pattern allows no `?sslmode=` parameters, so the kit cannot set TLS to the database
  (`OneMachine.Common.ps1:70`). *Wrong setting.*
- The database password is written to `config\application.properties` (`Install-LexaVaultOneMachine.ps1:202-203`)
  before the folder's rights are narrowed. A crash in between leaves the file with the inherited rights. *Crash.*
- Nothing stops two installer runs at once: there is no lock or mutex. *Two at once.*
- In the service kit, the `mkdir` and `Start-Service` steps throw a raw PowerShell error instead of a
  `SERVICE_INSTALL_FAILED` line (`LexaVaultService.Common.ps1:161-162`). *IT can see why.*

**Offline, hosts, proxy**
- There is no offline bundle and no air-gapped guide. The reading service's pip packages need `download.pytorch.org`,
  and no wheelhouse is documented (`docs/install/READING-SERVICE.md:91-92`). Its packages are pinned by version but not
  by hash.
- Linux has no installer or service script (no systemd unit). It runs only by hand from INSTALL.md, as the install
  proof does on ubuntu-24.04. The one-machine, service and cluster kits are PowerShell and Windows services only.
- The AI and reading-service clients use a plain JDK `HttpClient` with no proxy (`OpenAiCompatibleSensitiveContentAnalysisAdapter.java:137`,
  `AiServerPin.java:32`). That is fine only while the AI server stays on the private network.
- The OIDC key fetch goes through Spring's default client (`SecurityConfig.java:116`), not the outbound proxy rules.
  Mail does not use the proxy either.
- The proxy docs contradict each other. SETUP.md:75 says a proxy with sign-in stops the app, while
  `OutboundRulesConfig.java:30` and NOTIFICATIONS.md allow it (task 0059).
- Neither installer can set the proxy password reference: its key is refused by the secret-word filter, so it has to
  be added by hand.

**Upgrade, rollback, migrations**
- There is no lock against two rolling patches at once, and a failed patch does not resume: the server stays `down`
  in nginx (the message is clear, `ROLLING_PATCH_FAILED step=…`).
- The real patch and the real `-RollBack` are untested. `scripts/testing/Test-LexaVault-RollingPatch.ps1` covers only
  the dry run and the refusals.
- There is no operator command to roll the schema back: `SchemaStep` has apply, check-app, status and
  customer-installed. After a contract step the documented way back is a restore from backup (SCHEMA_STEP.md:159-163).
- The backup before a migration is only a step in the guides. Neither the schema step nor the patch script checks for
  one or takes one. *Crash.*
- Flyway and Liquibase failures report only the exception's class name (`SchemaStep.java:208-209`, `:274`), so IT
  cannot see which changeset failed or why: checksum, lock, full disk, SQL state. *IT can see why.*
- `lock_timeout` and `statement_timeout` are not set. During `--expand-only`, while the servers are serving, DDL can wait
  indefinitely and hold the app's queries behind it. *Timeout.*
- When `apply` is killed it leaves a stale Liquibase lock, and there is no command to release it. *Crash.*
- `securedoc.schema.app-check=false` turns off the schema check at start (`AppSchemaCheck.java:78`). It is logged, but
  it fails open. *Wrong setting.*
- SCHEMA_STEP.md:128 still says "No changeset of the app is labelled yet", but 22 changesets carry `labels="expand"`.
  Changesets 110, 115 and 118 have no label although map 12 calls them expand-only. That fails closed: they count as
  contract steps.

**Release integrity, smoke test, diagnostics**
- No SBOM. Trivy scans the jars in CI but writes nothing out (`ci.yml:286-288`). No workflow builds or publishes a
  signed release.
- The dev and CI PostgreSQL image is pinned by tag, not by digest (`docker/compose/postgres.yml:3`). The product itself
  ships no container images.
- The licence keys file holds no validity dates and there is no revocation list. A leaked signing key can be withdrawn
  only by shipping a new build.
- The smoke test `install/one-machine/Test-LexaVaultOneMachine.ps1` reads only. It never sends a document through and
  never checks the licence state or the key service. It is not in CI and is marked "NOT RUN YET" (map 14:153).
- The diagnostics bundle exists only inside the running app (`SupportStatusController.java:71-85`). When the app will
  not start, which is when IT needs it, nothing collects logs, service state or settings. Its secret filter is a
  known-string list plus a prefix list.
- MONITORING.md:32 and the IT support guide say the IT Admin downloads the bundle, but the code allows only
  PLATFORM_OPERATIONS (task 0271).

## Built and proven (kept as is)

- Every installer check runs before the first change: `*_REFUSED` with exit 2 and "nothing was changed". The default is a
  dry run. A mid-run failure prints `*_FAILED step=n/N` with exit 1.
- Settings input is checked strictly: names, ports, `; # '` refused, secret-looking keys refused.
- procrun is accepted only with a matching SHA-512 or an Apache Authenticode signature (`SERVICE_INSTALL_REFUSED`
  otherwise). The reading-service models are pinned by size and SHA-256, and a mismatch leaves the engine
  `ENGINE_NOT_READY` (`test_doctr_engine.py`).
- The schema step is separate, and the app changes no table at start (`SchemaAtStartTest`,
  `SchemaStepTest.startupNeverRunsFlyway`).
- Expand then contract: `apply --expand-only` refuses unlabelled changesets and pending platform runs
  (`RollingSchemaPostgresTest`, `AppSchemaCompatibilityTest`, `AppSchemaCheckPostgresTest`).
- At start the app refuses an older, newer or unreadable schema (`APP_SCHEMA_OLDER`, `APP_SCHEMA_NEWER`,
  `APP_SCHEMA_UNREADABLE`; `AppSchemaCheckTest`).
- A migration that fails half-way carries on when re-run (`SchemaStepPostgresTest`,
  `ExistingDatabaseStartPostgresTest.afterTheOwnersHalfFailedRunTheNextStartFinishes`).
- Settings survive an upgrade: the policy (`PolicyKeptAtUpgradePostgresTest`), case fields (`CaseFieldCarryOverPostgresTest`),
  identity (`IdentityMigrationPostgresTest`) and runtime grants.
- Licences are Ed25519-signed, and a production build refuses the development key (`LicenceBuildTest`).
  The licence states run VALID, EXPIRING, EXPIRED_IN_GRACE, GRACE_OVER (install proof step 7, Linux and Windows).
- The outbound proxy settings are checked at start (`OUTBOUND_SETTINGS_INVALID`, fails closed).
- The rolling patch runs every check before it changes anything, and a dry run is the default. `-RollBack` runs
  `check-app` with the old jar and refuses after a contract step.

## Proposed fix order (for the design chat's yes)

1. Musts 4, 1, 2 and 3, as one installer round:
   - make `.previous` safe on a retry (write it once per release, and compare hashes);
   - add Java and PostgreSQL version checks and a database reach check to pre-flight;
   - set the nginx pin.
2. Musts 5-8, as a release round:
   - a signed package with a SHA-256 manifest and an SBOM;
   - sign the scripts, or check them against the signed manifest;
   - pins taken from the signed manifest;
   - a release step that adds the production licence keys.
3. Shoulds in Phase 1:
   - the schema step's messages and timeouts, and a lock release;
   - a backup check before `apply`;
   - an offline diagnostics script;
   - a Linux service unit;
   - proxy for the OIDC key fetch, or a documented JVM setting;
   - fix the stale and contradicting docs.
