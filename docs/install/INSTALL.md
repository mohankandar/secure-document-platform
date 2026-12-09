# Installing LexaVault: step by step, for IT

This is the order of a first install from LexaVault's package. Each step links to its own guide for the details. The install
proof (task 0114, `.github/workflows/install-proof.yml`) follows exactly these steps on a clean Linux and a clean Windows
machine, so if a step here is wrong, the proof fails.

## What you need

- Java 21 (`java` and `jar`), and PostgreSQL 16 with its command-line tools (`psql`, `pg_dump`, `pg_restore`).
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

## 2. The schema step, with the owner account

```
LEXAVAULT_SCHEMA_DB_URL=jdbc:postgresql://dbhost:5432/lexavault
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
PLATFORM_SETUP_DB_URL=jdbc:postgresql://dbhost:5432/lexavault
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
SPRING_DATASOURCE_URL=jdbc:postgresql://dbhost:5432/lexavault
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
