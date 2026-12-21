# Installing LexaVault: step by step, for IT

This is the order of a first install from LexaVault's package. Each step links to its own guide for the details. The install
proof (task 0114, `.github/workflows/install-proof.yml`) follows exactly these steps on a clean Linux and a clean Windows
machine, so if a step here is wrong, the proof fails.

## What you need

- Java 21 (`java` and `jar`), and PostgreSQL 16 with its command-line tools (`psql`, `pg_dump`, `pg_restore`).
- The database's files and its backups on encrypted disks (BitLocker, LUKS, or your cloud's volume encryption): file
  names, case data and the audit trail are in the database, and LexaVault encrypts only the stored documents.
- A database on another machine reached over TLS: the server has a certificate for its name, signed by a CA you hold,
  and every database address below ends in `?sslmode=verify-full&sslrootcert=<that CA's file>`. LexaVault and its
  install commands refuse such an address without `sslmode=verify-full`; a database on the same machine
  (`localhost`, `127.0.0.1`, `[::1]`) needs none; `localhost` is trusted by its name, so keep the server's hosts file
  pointing it at this machine. `sslfactory`, `sslhostnameverifier` and `socketFactory` are refused: the driver checks the server itself.
  Write `sslmode` in lower case with no spaces: the driver reads no other spelling, so any other is refused.
  Name the server in the address itself (`jdbc:postgresql://server:port/database`): the parameters `host`, `port`,
  `service`, `servicefile` and `PGHOST`, `PGPORT`, `PGSERVICEFILE` are refused, since the driver would take them over
  the address's own host.
- Tesseract OCR 5 with its English language data, on the PATH (`tesseract`): LexaVault reads scanned pages with it and
  adds the searchable text to redacted pages. Without it a document stops (LV-PRC-005).
- The package: `lexavault.jar`, `lexavault-setup.jar`, `lexavault-scan-bridge.jar`, `ui/` (the screens), `install/`, `docs/`
  and `VERSION`.
- Your licence, your sign-in file and your role mapping (`SETUP.md`). A development package also holds the demo files
  (`install/demo/`); a production package refuses them.
- The key service: HashiCorp Vault with Transit (`KEY_SERVICE.md`). Without it LexaVault does not start.
- Your login system (OIDC), with the groups of your role mapping in its tokens.
- For the AI: a model server on this machine or your private network (`application.yml`, `securedoc.ai.*`), pinned by digest.

## 1. The database and its two accounts

An administrator account creates two database logins and the database:

```
create role lexavault_owner login password '...';   -- owns the tables, runs the schema step
create role lexavault_app login password '...';     -- the everyday account LexaVault runs with
create database lexavault owner lexavault_owner;
revoke all on database lexavault from public;
grant connect on database lexavault to lexavault_app;
```

Keep both passwords in your secret store. LexaVault never prints them.

### The database server's log

When PostgreSQL refuses a write, its own log can show the key's value or the whole failing row (a file name, a
document number). LexaVault's own log never does. On the database server, either keep
`log_error_verbosity = terse` (no detail lines) or treat the server's log as holding customer data: same access rules,
same retention as the documents. Keep `log_parameter_max_length_on_error` at 0 (the default) as well: above 0 the
server logs a refused statement's values too.

## 2. The schema step, with the owner account

```
LEXAVAULT_SCHEMA_DB_URL=jdbc:postgresql://dbhost:5432/lexavault?sslmode=verify-full&sslrootcert=C:/LexaVault/config/db-ca.pem
LEXAVAULT_SCHEMA_DB_USER=lexavault_owner
LEXAVAULT_SCHEMA_DB_PASSWORD=...
java -cp lexavault.jar -Dloader.main=com.securedoc.install.SchemaStep \
  org.springframework.boot.loader.launch.PropertiesLauncher apply --runtime-user lexavault_app
```

It makes or updates every table, and gives `lexavault_app` exactly its rights: data rights on LexaVault's tables (the audit
trail is added to and read, never changed), the platform tables' own rights, and nothing on the step's history. Details:
`SCHEMA_STEP.md`. Run it again on every upgrade, with every LexaVault server stopped.

## 3. Setup, with the everyday account

```
PLATFORM_SETUP_DB_URL=jdbc:postgresql://dbhost:5432/lexavault?sslmode=verify-full&sslrootcert=C:/LexaVault/config/db-ca.pem
PLATFORM_SETUP_DB_USER=lexavault_app
PLATFORM_SETUP_DB_PASSWORD=...
PLATFORM_SETUP_VAULT_ADDR=https://vault.internal:8200   # the key service; setup makes the customer's keys there
PLATFORM_SETUP_VAULT_TOKEN=...                          # a login with policy platform-crypto-setup only (KEY_SERVICE.md)
java -cp lexavault-setup.jar -Dloader.main=com.documentplatform.setup.SetupCommand \
  org.springframework.boot.loader.launch.PropertiesLauncher apply --licence licence.json --signin signin.json \
  --product LEXAVAULT --product-roles install/product-roles.json --config-out platform-tenant.properties
```

Run `plan` first and read it. Setup writes `platform-tenant.properties`; keep it beside LexaVault (or name it in
`PLATFORM_TENANT_CONFIG`). Details: `SETUP.md`, `LICENSING.md`, `KEY_SERVICE.md` (customer keys).

Then activate and name the first entity, with LexaVault's settings of step 4 in the environment (it starts, does this and
ends; running it again with the same values changes nothing):

```
java -jar lexavault.jar --activate-first-entity --entity-slot=ENT-... --entity-name="Your entity's name"   --server.port=0 --server.address=127.0.0.1
```

It answers `ACTIVATED` (or `UNCHANGED`). Exit codes: 0 done, 2 refused (the code says why), 1 failed. Details: `SETUP.md`.

## 4. Start LexaVault with the everyday account

```
SPRING_DATASOURCE_URL=jdbc:postgresql://dbhost:5432/lexavault?sslmode=verify-full&sslrootcert=C:/LexaVault/config/db-ca.pem
SPRING_DATASOURCE_USERNAME=lexavault_app
SPRING_DATASOURCE_PASSWORD=...
SECUREDOC_SECURITY_OIDC_ISSUER_URI=https://login.example/realms/yours   # your login system, as in the sign-in file
SECUREDOC_SECURITY_OIDC_AUDIENCE=...                                    # the sign-in file's apiAudience
SECUREDOC_SECURITY_OIDC_PROVIDER_ID=...                                 # the sign-in file's providerId
SECUREDOC_STORAGE_LOCAL_ROOT_PATH=/var/lib/lexavault/storage            # where LexaVault keeps its work files
SECUREDOC_WORK_FOLDER=/var/lib/lexavault/storage/.work                 # working copies only; default <storage>/.work (task 0144)
PLATFORM_ERASELOG_LOCATION=/var/lib/lexavault-erase-log                 # outside the database and its backups (ERASE_LOG.md)
PLATFORM_CRYPTO_VAULT_ADDRESS=https://vault.internal:8200               # the key service, with LexaVault's own login
PLATFORM_CRYPTO_VAULT_ROLEID=...  PLATFORM_CRYPTO_VAULT_SECRETIDFILE=... # AppRole, policy platform-crypto-app (KEY_SERVICE.md)
SECUREDOC_LOGGING_CONFIG=classpath:logback-json-rolling.xml             # the log file (task 0152); leave out for console only
SECUREDOC_LOG_DIR=/var/log/lexavault                                    # where the log file goes
SECUREDOC_NODE_ID=api-1                                                 # optional: this server's name (default host-port)
java -jar lexavault.jar
```

Every database connection has time limits: a statement 120 s, a transaction left open and idle 10 min, no answer
150 s (`SECUREDOC_DB_STATEMENT_TIMEOUT_SECONDS`, `SECUREDOC_DB_IDLE_IN_TRANSACTION_TIMEOUT_SECONDS`,
`SECUREDOC_DB_SOCKET_TIMEOUT_SECONDS`). The database address may not set `options` or `socketTimeout` (the start
refuses it). A connection pooler in transaction mode (PgBouncer) refuses the limits the app sends: add `options` to
its `ignore_startup_parameters`, and set `statement_timeout` and `idle_in_transaction_session_timeout` on the
`lexavault_app` role instead. Do not set `spring.datasource.hikari.connection-init-sql` to change these limits
(for example `SET statement_timeout=0`): it runs on every new connection and would undo them.

**The log file (task 0152).** With the two logging settings above, LexaVault writes its log, one JSON line per event, to
`$SECUREDOC_LOG_DIR/securedoc-platform.json` as well as to the console. The file is rotated daily and at 50 MB; 7 days are
kept, 1 GB in all. `SECUREDOC_LOG_MAX_FILE_SIZE`, `SECUREDOC_LOG_MAX_HISTORY` (days) and `SECUREDOC_LOG_TOTAL_SIZE_CAP`
change those limits. The folder needs to be writable by the LexaVault account only. The log never holds document values,
names or page text: codes, counts, ids and times only. How to read it: `docs/operations/PROCESSING_LOGS.md`. A deployment
whose platform collects the console log can leave both settings out.

`SECUREDOC_WORK_FOLDER` holds the short-lived working copies of documents while a step runs (PDF steps, OCR, decrypted
copies, uploads). Keep it inside the protected storage area, on a disk only the LexaVault account and the backup see; the
app makes the folder readable by its own account only. Each server uses its own subfolder and empties it at start; anything
older than 12 hours (`SECUREDOC_WORK_FOLDER_MAX_AGE_HOURS`) is deleted every 15 minutes. Upload and polling copies in it are
encrypted with a key held only in memory. It needs no backup.

**Stopping it (task 0275).** A stop waits for the requests in progress, up to 30 seconds
(`SECUREDOC_SERVER_SHUTDOWN_TIMEOUT`), and takes no new one; work in the background (a case being read or redacted) is
picked up again at the next start or by another server. `SECUREDOC_SERVER_SHUTDOWN=immediate` cuts requests in progress
instead, as releases before 0275 did.

The issuer, audience and provider ID must be the sign-in file's: a token of any other login system is refused. It is ready
when `/actuator/health` answers 200 (UP: every required check is up, the login system and the database too;
`/actuator/health/readiness` says only whether this server takes requests, for a load balancer: task 0273,
`CLUSTER.md`). Several servers: `CLUSTER.md`. Its own checks: `MONITORING.md`. Where files go, the delivery
(`SECUREDOC_DELIVERY_TYPE`, for a folder `local` with `SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH`), the AI server and the
sign-in: `DESTINATIONS.md`, `IDENTITY_MIGRATION.md`, `NOTIFICATIONS.md`, `application.yml`.

### Run LexaVault as a Windows service (task 0278)

On Windows, LexaVault runs as a service: it starts with Windows, without a window, and stops gracefully (work in hand
finishes first, up to 30 seconds). Windows restarts it when it fails: after 1 minute, again after 1 minute, then after 5
minutes; the count starts again after a day without a failure. The scripts are in the package's `install\windows-service\`
folder.

1. **Download procrun.** The service runs through Apache Commons Daemon's procrun (`prunsrv.exe`, Apache License 2.0;
   listed in `THIRD-PARTY-LICENCES.md` as a download). It is not in the package. Download the Windows binaries from
   https://commons.apache.org/proper/commons-daemon/download_daemon.cgi. Then either:
   - give the zip itself with `-ProcrunZip <path>\commons-daemon-1.6.1-bin-windows.zip` (recommended): the script checks it
     against the SHA-512 Apache publishes for it (kept in `install\windows-service\downloads.json`), refuses it if it
     differs, and takes `amd64\prunsrv.exe` out of it into `<install>\service\`. Give the same `-ProcrunZip` to
     `Remove-LexaVaultService.ps1`; it uses `prunsrv.exe` only if it is still the zip's copy. Another procrun version
     needs `downloads.json` updated with its published SHA-512 first.
   - or copy `amd64\prunsrv.exe` to `<install>\service\prunsrv.exe` yourself (or give `-Prunsrv`): the scripts then take
     only a `prunsrv.exe` signed by The Apache Software Foundation.
2. **The settings.** Copy `install\windows-service\service-settings.example.env` to `<install>\config\service-settings.env`
   and fill in step 4's settings, one `KEY=VALUE` per line. **No password, token or secret goes there**: Windows keeps a
   service's settings in the registry, so the script refuses them. The database password goes in
   `<install>\config\application.properties` as `spring.datasource.password=...` (`application.properties.example`). The
   script lets only the service's account, SYSTEM and Administrators read `config\`. The key service's secret id stays in
   its own file (`PLATFORM_CRYPTO_VAULT_SECRETIDFILE`). Left out, the log settings point to `<install>\logs` and setup's
   file to `<install>\platform-tenant.properties`.
3. **Check, then install.** In PowerShell as an administrator, from `<install>\install\windows-service`:

   ```
   .\Install-LexaVaultService.ps1 -JavaHome "C:\Program Files\Eclipse Adoptium\jdk-21..." -WhatIf
   .\Install-LexaVaultService.ps1 -JavaHome "C:\Program Files\Eclipse Adoptium\jdk-21..." -Start
   ```

   `-WhatIf` checks everything and prints each step without changing anything: read it first. Every check is made before
   the first change. Anything wrong (a secret in the settings, no `lexavault.jar`, no Java, an unsigned `prunsrv.exe`, a
   procrun zip that differs from Apache's checksum, a service of that name already there) refuses the install with `SERVICE_INSTALL_REFUSED` and changes nothing. The
   script never prints a setting's value.
   - The service is called `LexaVault` (`-ServiceName`) and runs as its own account, `NT SERVICE\LexaVault`, which has no
     password. Give that account the rights LexaVault needs: change rights on the storage, work and erase-log folders,
     read rights on the key service's secret-id file. A group managed service account (`-Account DOMAIN\name$`) works
     too. An account with a password is not set by the script (set it afterwards in Services).
   - `-Startup delayed` starts it a little after boot (useful when the database runs on the same machine); `-MaxHeapMB`
     sets Java's largest heap.
   - Tesseract must be on the machine's PATH, not only on the installing person's.
4. **Logs.** LexaVault's log file goes to `<install>\logs\securedoc-platform.json` (the log file of step 4, unless the
   settings say otherwise). procrun's own log (`lexavault-service.<date>.log`) and the console output files are beside
   it. The console output says `SERVICE_STARTED`, `SERVICE_STOPPED`, or `SERVICE_ENDED_BY_ITSELF` when the server ended
   without being asked; then it ends with an error code, so that Windows restarts it.
5. **Stop, start, remove.** `Stop-Service LexaVault` stops it gracefully (procrun waits up to 60 seconds, then ends the
   process). `.\Remove-LexaVaultService.ps1` stops and removes the services (`-WhatIf` first). It keeps the package,
   `config\` and `logs\`. For an upgrade (step 8), stop the service, replace `lexavault.jar`, run the schema step, and
   start the service again.
6. **The reading service as a service too.** Give `-ReaderFolder` (the folder with `reading_service.py`) and, if
   `python.exe` is not on the PATH, `-Python`. It becomes the service `LexaVaultReader`, running as
   `NT SERVICE\LexaVaultReader`, restarted the same way, with its log in `<install>\logs\reader`. Its options go in
   `-ReaderArguments`, which must say `--engine doctr` (for example `"--engine doctr --max-reads 2"`, `READING-SERVICE.md` section 5; task C1: anything else is refused, and LexaVault does not read pages from another engine). It replaces the Task Scheduler task of
   `READING-SERVICE.md` section 2: use one or the other. It holds nothing between pages, so procrun ends it within 10
   seconds at a stop.
7. **Live check (a test machine only).** `scripts\testing\Check-LexaVault-WindowsService-Live.ps1 -OnATestMachine
   -InstallFolder <install> -ProcrunZip <zip>` registers the service for real, then checks: it starts and answers its
   health check, `Stop-Service` stops it gracefully (`SERVICE_STOPPED` in its log), Windows starts it again after its
   process is ended by force, and removal takes it away. Each step says PASS or FAIL; the removal always runs. It
   refuses to run without `-OnATestMachine` or when a service of that name already exists.

### Run LexaVault as a Linux service (systemd)

On Linux, LexaVault runs as the systemd service `lexavault`: it starts with the machine, stops gracefully (work in hand
finishes first, up to 30 seconds; systemd waits 60), and systemd starts it again 60 seconds after any end it did not ask
for, with no limit. A server that ends by itself may end with code 0 on Linux, so every such end counts. The files are in
the package's `install/linux-service/` folder. Ubuntu 24.04 is the proven system (the install proof runs it).

1. **The folders.** LexaVault runs as the account `lexavault` (no login, no home), made by the script. Its places are
   fixed:

   | Folder | What it holds |
   |---|---|
   | `/opt/lexavault/<version>/`, and `/opt/lexavault/current` pointing to the release in use | the package, read-only (root) |
   | `/etc/lexavault/` | the settings (root:lexavault, 0750; the files 0640) |
   | `/var/lib/lexavault/storage/` | the document storage, on an encrypted disk (`lexavault`, 0700) |
   | `/var/lib/lexavault-erase-log/` | the erase log, on **another file system** than the storage (`ERASE_LOG.md`) |
   | `/var/log/lexavault/` | the log file; the console output goes to the journal (`journalctl -u lexavault`) |

   Mount the erase log's own file system at `/var/lib/lexavault-erase-log` first (an `/etc/fstab` line). The service waits
   for both folders' mounts at every start (`RequiresMountsFor=`), and does not start when one can't be mounted: otherwise
   it would write into the empty folder under the mount, and the erase log would have a gap. The database's disk can't be
   checked from here: keep it on its own disk too.
2. **The settings.** Copy `install/linux-service/lexavault.env.example` to `/etc/lexavault/lexavault.env` and fill in
   step 4's settings, one `KEY=VALUE` per line, with `LEXAVAULT_MAX_HEAP` (for example `4g`). **No password, token or
   secret goes there**: the script refuses them. The database password goes in `/etc/lexavault/application.properties`
   as `spring.datasource.password=...` (`application.properties.example`); the key service's secret id stays in its own
   file (`PLATFORM_CRYPTO_VAULT_SECRETIDFILE`, made readable by `lexavault` only). Both files belong to root and may not
   be readable by everyone. Setup's file goes to `/etc/lexavault/platform-tenant.properties` (step 3's `--config-out`).
   The service sets the log folder, the telemetry file, setup's file and `/etc/lexavault/lexavault-ai.properties` itself;
   leave them out. The storage and erase-log settings must name the folders above.
3. **Check, then install.** As root:

   ```
   bash install/linux-service/install-lexavault-service.sh --what-if --java /usr/lib/jvm/java-21/bin/java
   bash install/linux-service/install-lexavault-service.sh --apply --java /usr/lib/jvm/java-21/bin/java --start
   ```

   `--what-if` checks everything and prints each step without changing anything: read it first. Every check is made before
   the first change. Anything wrong refuses the install with `SERVICE_INSTALL_REFUSED` and changes nothing: a secret in the
   settings, settings readable by everyone, no `lexavault.jar`, a Java that is not 21, storage or erase-log settings
   outside the folders above, or an erase log on the storage's file system. The script never prints a setting's value.
   `--java` defaults to the `java` on the PATH. The script puts the package under `/opt/lexavault/<version>`, gives
   `/etc/lexavault` to `root:lexavault`, makes the folders, and installs and enables `lexavault.service`.
   `systemctl start lexavault` returns only once the server takes requests (`/actuator/health/readiness`), within 5
   minutes. Tesseract must be in `/usr/bin`. In step 5, give the processing storage a folder under
   `/var/lib/lexavault/storage`: the service can write nowhere else, and it does not start while its processing storage's
   folder is missing (`LV-SYS-005`, `MON_PATH_MISSING`).
   The same holds for every folder LexaVault writes to: an entity's watched folder (section 5.1: it renames files into
   `_processing`, `_archive` and `_problem`) and a folder destination must be under `/var/lib/lexavault` too. A folder
   elsewhere (a share under `/mnt`, for example) is read-only for the service and fails when it is used; it needs a
   drop-in, `systemctl edit lexavault` with `[Service]` and `ReadWritePaths=<folder>`, then `systemctl restart lexavault`.
   That drop-in is not proved yet.
   The key service's secret-id file (`PLATFORM_CRYPTO_VAULT_SECRETIDFILE`) must be a file under `/etc/lexavault/`, not a
   link: the install gives it to `lexavault`, mode 0400.
   The ready check asks the app on plain HTTP (`127.0.0.1`, `SERVER_PORT`). With TLS on the app's own port the start
   times out after 5 minutes; keep TLS in the web server in front (`ONE-MACHINE.md`).
4. **Stop, start, remove.** `systemctl stop lexavault` stops it gracefully. `remove-lexavault-service.sh --what-if`, then
   `--apply`, stops it and removes the unit; the package, `/etc/lexavault`, the storage, the erase log, the logs and the
   account stay. For an upgrade (step 8): `systemctl stop lexavault` on every server, unpack the new package, run the
   schema step, run the install script from the new package (it moves `current`), `systemctl start lexavault`. A rollback
   moves `current` back, while the schema change keeps the expand/contract rule (`CLUSTER.md` section 5).
5. **The erase replay after a restore** has its own unit, `lexavault-erase-replay.service`, installed with LexaVault's
   and never started with the machine: `systemctl stop lexavault`, then `systemctl start lexavault-erase-replay`
   (`backup-and-restore.md`, section 4 step 7). Each of the two refuses to start while the other runs.
6. **Not yet here:** the reading service's unit. A database or key service on this machine is only ordered before
   LexaVault, never required.

### The screens and their sign-in settings (task 0277)

The screens are the files in the package's `ui/` folder: serve them as static files from a web server of your choice,
on the address people will use (the same address as the API, with `/api/` passed on to LexaVault).
Their sign-in settings are set here, at install time, not when the package is built:

1. Copy `install/ui/config.example.json` to `ui/config.json`.
2. Set `oidcIssuer` to your login system (the same issuer as `SECUREDOC_SECURITY_OIDC_ISSUER_URI` above) and
   `oidcClientId` to the screens' client in your login system (the sign-in file's browser client).
3. Optional: `oidcScope` (scope words, with `openid`; default `openid profile email`) and `oidcRedirectUri` (where
   the login system sends people back; default the screens' own address with `/`; it must be on that address).
4. Serve `config.json` with the screens, not cached for long (it is read at every page load). With several UI servers,
   put the same file on each.

The file holds no secret: only the login system's address and the screens' public client id. Addresses use `https`
(`http` only for `localhost`). Any other setting name, or a value that is not allowed, makes the sign-in screen say
"Sign-in is not set up correctly for this installation" and nobody can sign in until the file is corrected; the reason
is in the browser's console (`UI_SIGNIN_SETTINGS_INVALID`). A server that answers a missing `config.json` with the
screens' page counts as no file. A build made with the old build-time values (`VITE_OIDC_ISSUER`, `VITE_OIDC_CLIENT_ID`,
`VITE_OIDC_SCOPE`, `VITE_OIDC_REDIRECT_URI`) still uses them when there is no `config.json`.

## 5. Where LexaVault keeps its documents (Platform Operations)

A person of your platform operations group (the `*` row of your role mapping) signs in and sets the processing storage once:
Admin › Platform operations › Processing storage › add a location (a folder every LexaVault server reaches at the same
path), **Test** it, then **Make it the default**. The page shows **Ready** when every running server checked it. Until
then a document can't be stored (LV-SYS-002, "LexaVault can't read or write its document storage"). A server that
stops cleanly (a restart, the first-entity command) no longer counts at once; one that was stopped hard (killed, or its
machine went down) still counts for up to 30 seconds: then the location can't be made the default yet ("not validated
healthy on every active application node": test again), and a document sent in that time is asked to come again in a few
seconds (LV-SYS-016; systems that send documents, and the watched folder, try again by themselves). The same through the API: `POST /api/v1/platform/processing-storage/providers`
(`LOCAL_FILESYSTEM` and the folder), `.../providers/{id}/test`, `.../providers/{id}/activate-default`.

### 5.1 Each entity's own watched folder (optional, off by default)

Each entity's IT admin can set its own watched folder in Admin › Integrations (the Folder method), so its drops become that
entity's cases. Two settings turn this on (environment variables, or `config/application-local.yml`):

| Setting | Environment variable | Meaning |
|---|---|---|
| `securedoc.intake.watched-folder.per-entity` | `SECUREDOC_INTAKE_WATCHED_FOLDER_PER_ENTITY` | `true` reads each entity's own folder. Default `false`: only the folder set at installation is read. |
| `securedoc.intake.watched-folder.allowed-roots` | `SECUREDOC_INTAKE_WATCHED_FOLDER_ALLOWED_ROOTS` | The base folders (comma-separated) an entity's folder must be inside, for example `D:\LexaVault\entities`. Empty: no entity may set a folder. |

- An entity's folder must be a folder **inside** a base, never the base itself. It may not go through a link or junction, and
  it may not overlap the installed folder or another entity's folder. This is checked when the IT admin saves and again before
  every check of the folder.
- Every server needs the same path to the folders (a share). In a cluster, each folder is read by one server at a time.
- The folder set at installation keeps working as before, alongside.
- The start-up line `STARTUP_SETTINGS … watchedFolderPerEntity=on|off` shows the switch.

**The trigger file of an entity's folder** (tasks 0293 and 0304). In the folder's "Trigger file" section the IT admin sets
how a drop's trigger file is found and read; nothing is coded per sender:

- **Start from an example:** choose one of the sender's own trigger files. LexaVault finds its format from its content, lists
  its fields, and the admin picks which one fills each case field, the file list, the priority and the level. The example is
  read once and never kept, logged or audited; a value that looks sensitive is shown only as its shape ("9 digits"). The typed
  paths stay under "Advanced".
- **Formats:** LexaVault JSON (the default), JSON, XML (no DOCTYPE), CSV/TSV or any one-character delimiter, `name=value`
  text, fixed-width text, Excel `.xlsx` (first sheet, stored values only; formulas are never worked out and a workbook with
  macros is refused) and a marker (any file; its content is not read). Text must be UTF-8 or UTF-16 with its mark. Limits:
  1 MiB, 1,000 rows, 200 columns, 50 parts in an `.xlsx`. Rows of a CSV, fixed-width or Excel file are one per document
  (they must agree on the case's fields, else LV-INT-031) or one row for the case.
- **When a drop is ready:** when the trigger file is there (as before); when the trigger file **and** a completion marker
  (for example `batch.xml.done`) are both there; or when **no lock file** (for example `*.lck`) is left and nothing in the drop
  has changed for the settle time (60 s by default, 10 s to 1 h; it can also be set for the other two). A waiting drop shows
  LV-INT-030; a lock left for 24 hours is logged once (`waiting=lock-too-long`). Marker and lock files are never documents.
- **Test** reads a pasted sample or a file through the settings on screen; nothing is stored.

## 6. Check it

Sign in as a person of the entity, create a case with one document and follow it to its delivery (Cases, or the API),
deciding what the review shows. Then stop LexaVault and start it again: the case is still there.

## 7. Backup and restore

Back up the whole database (`pg_dump -Fc`), and restore it to a test copy once to know it works (`backup-and-restore.md`).
The schema step's `status` reads the copy.

## 8. Upgrade

1. Back up the database (step 7).
2. Stop every LexaVault server.
3. Run the new build's schema step with the owner account, as in step 2 (`apply --runtime-user lexavault_app`).
4. Start the new build as in step 4, and check it (step 6): the cases from before are there.

Setup and the first entity are not run again.

With several servers behind nginx, a release whose schema changes follow the expand/contract rule can instead be put on
the servers one at a time while the others serve, and rolled back the same way (task 0284: `CLUSTER.md` section 5).

**At start, each server checks that its build fits the database (task 0276).** A build whose schema step has not run
does not start (`APP_SCHEMA_OLDER`), nor does an older build on a database a newer build has changed in a way it cannot
work with (`APP_SCHEMA_NEWER`), nor one whose database user cannot read the changelog history
(`APP_SCHEMA_UNREADABLE`: run step 3 with `--runtime-user`). `SCHEMA_STEP.md` explains the rule.
`SECUREDOC_SCHEMA_APP_CHECK=false` turns the check off.

## The install proof

The proof runs these steps with the demo files, a throwaway login system (Keycloak from its own zip, with one person and one
administrator), a throwaway key service (Vault from its own zip, development mode; its root token stands in for the logins)
and a stand-in AI server (the runners have no GPU), and checks that no secret is in the package. Its case has
one finding the AI is not sure of, decided in review. It upgrades from the previous build: the previous package installed in
a database of its own with a case, then steps 8.2 to 8.4 with this package. It runs on every release tag and once a month; a
failure opens an issue labelled `install-proof`. Results and guide fixes: `docs/work/0114-report.md`.

Since task 0282 it proves both builds. The development build installs with the demo licence, and its delivered file
carries the test mark. The production build (no `-Pdev-build`) trusts one throwaway key, made for the run and put where a
release puts its production keys; its private key signs the proof's PRODUCTION licences and is then thrown away. That
install uses its own sign-in file and a login system on `https` (a production licence takes no `http` one), named to
LexaVault as a private certificate authority (`platform.outbound.private-ca-file`, `SETUP.md`). It checks that the
delivered file has no test mark, that LexaVault starts on a valid licence, that the renewal in `LICENSING.md` shows the
licence as expiring, in its grace (new work still taken) and valid again, and that the licence's second entity slot can
be activated while a slot no licence lists cannot. Results: `docs/work/0282-report.md`.

On Linux it then installs LexaVault as a service (step 9, the section above): the script refuses an erase log on the
storage's file system and changes nothing; `--what-if` changes nothing; `--apply --start` returns once LexaVault takes
requests and the case is still there; a stop is graceful; systemd starts it again after `kill -9` and after it ends by
itself; an erase log whose file system can't be mounted keeps it from starting, with nothing written in the empty folder;
and the removal keeps the package, the settings and the logs.

## Several servers on one Windows machine

`ONE-MACHINE.md` (task 0285): one script does steps 2 to 4 for three API servers as Windows services, the reading
service, two UI sites and nginx in front, with a health check at the end and a script that removes it again.
