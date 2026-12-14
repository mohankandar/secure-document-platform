# Schema step: install guide for IT

The schema step is the only thing that changes LexaVault's database. The app never changes the database at startup
for the platform tables, and the schema step is run by you, before setup and before starting a new release.

It runs six things. The case fields run first, so that what a database of before held is moved before its old tables are
dropped (`CASE_FIELDS.md`); the others follow in this order. Each keeps its own history table:

| Run | What it creates | Source in the release | History table |
|---|---|---|---|
| App tables | LexaVault's own tables (cases, documents, audit, ...) | Liquibase changelog `db/changelog/db.changelog-master.xml` | `databasechangelog` |
| Identity | Customer, entity slots, login connection, group grants, integration client bindings, grant history, platform-wide grants (`idn_` tables; version 6 from platform-core 1.2.0, task 0113) | platform-core Flyway location `db/platform/identity` | `idn_schema_history` |
| Licensing | The stored licence, usage ledger (`lic_` tables; version 2). Setup stores the licence here; the app checks it at start (`LICENSING.md`) | platform-core Flyway location `db/platform/licensing` | `lic_schema_history` |
| Notifications | Event settings, outgoing messages, conditions and approval requests (`notif_` tables; version 1, task 0059). The app checks them at start (`NOTIFICATIONS.md`) | platform-core Flyway location `db/platform/notifications` | `notif_schema_history` |
| Erase log | Where the database stands in the erase log (`erl_` tables; version 3, task 0060). The app checks them at start (`ERASE_LOG.md`) | platform-core Flyway location `db/platform/erase-log` | `erl_schema_history` |
| Case fields | Field definitions and values (`fld_` tables; version 3 from platform-core 1.3.0, task 0113). Runs first. The app checks them at start (`CASE_FIELDS.md`) | platform-core Flyway location `db/platform/fields` | `fld_schema_history` |

The platform runs start their own history at version 0 in a schema that already holds the app's tables, so their
version 1 always runs. The identity run always goes to the latest version in the release: a database at identity
version 1 to 4 gets the missing versions on the next run (platform-core 0.7.0 refuses anything older than version 5,
`IDN_VERSION_OLDER`; the app then does not start). Version 3 (`V3__grant_history.sql`) adds `idn_grant_history`, insert-only, which the Audit page
reads. Version 4 adds `idn_platform_grant`; version 5 makes the connection and binding histories insert-only. Licensing
version 2 keeps the licence clock and the highest licence version. Running the step again changes nothing.

## Running it

Run it as the schema owner. The database settings come from the environment, never from options, and the password is
never printed:

| Variable | Example |
|---|---|
| `LEXAVAULT_SCHEMA_DB_URL` | `jdbc:postgresql://dbhost:5432/securedoc` |
| `LEXAVAULT_SCHEMA_DB_USER` | the schema owner |
| `LEXAVAULT_SCHEMA_DB_PASSWORD` | its password |

```
scripts/Invoke-LexaVault-SchemaStep.ps1 apply [-RuntimeUser app_user]     (Windows)
scripts/Invoke-LexaVault-SchemaStep.sh apply [--runtime-user app_user]    (Linux)
```

Both run `com.securedoc.install.SchemaStep` from the backend jar.

- `apply` runs the six steps. With `--runtime-user`, it also sets that database user's rights on the `idn_`,
  `lic_`, `notif_`, `erl_` and `fld_` tables to exactly what platform-core 0.7.0 lists, and **takes any other right on them away** (for an upgrade
  run it with `--runtime-user` once): SELECT, INSERT, UPDATE and DELETE, except

  | Table | Rights |
  |---|---|
  | `idn_grant_history`, `idn_login_connection_history`, `idn_machine_binding_history`, `lic_clock_reset` | SELECT, INSERT |
  | `lic_last_seen`, `erl_position` | SELECT, INSERT, UPDATE |
  | `lic_version_floor`, `idn_schema_version`, `lic_schema_version`, `notif_schema_version`, `erl_schema_version`, `fld_schema_version` | SELECT |
  | `idn_schema_history`, `lic_schema_history`, `notif_schema_history`, `erl_schema_history`, `fld_schema_history` (Flyway's) | none |

  On Liquibase's own history, `databasechangelog`, the user may read four columns only: `id`, `author`, `filename`
  and `labels` (task 0276, so the app can check at start that its release fits the database; before, the user had no
  right on Liquibase's tables). Nothing on `databasechangeloglock`.

  No DDL rights. A user that owns the tables is refused (`RUNTIME_USER_OWNS_TABLES`): if the app connects as the schema
  owner (the local development setup does), leave the option out.
- `apply --expand-only` (task 0284, a patch of one server at a time; see the end of this guide): only the app
  changesets labelled `expand` run, while the release before still runs on the other servers. `--runtime-user` works as
  with `apply`. It is **refused** (exit 2, `EXPAND_ONLY_REFUSED`, nothing run) when a pending app changeset is labelled
  neither `expand` nor `contract`, or when a platform run has pending migrations (they carry no label): then stop every
  server and run `apply`.
- `check-app` (task 0284): says whether this jar would start on this database, by the same check the app makes at start,
  without starting it: `APP_SCHEMA_CHECK verdict=... starts=yes|no`, exit 0 when it would start, 3 when not. It reads
  `SECUREDOC_SCHEMA_CONTRACT_PENDING` as the app does.
- `status` prints the number of app changesets and the version of each platform run.
- `customer-installed` exits 0 when setup has stored a customer and 4 when not. (The local start scripts no longer use
  it: they run setup with the demo files while `DemoStep installed` says the demo step has not run, task 0037 fix 1.
  See `install/demo/README.md`.)

Exit codes: 0 done, 1 failed (nothing half-done is left by the platform runs; run it again), 2 refused (a setting or
option is missing or wrong, or `--expand-only` cannot run), 3 this jar would not start (`check-app` only), 4 no customer
(`customer-installed` only). A failure names the run and the SQL state or
exception type, never the password.

## Order of a fresh install

1. Schema step (`apply`).
2. Setup (`docs/install/SETUP.md`): your licence, sign-in file and role mapping; it creates the customer's keys.
3. Start the app.

An upgrade is: stop every server, schema step, then start the new release. **To the release of task 0060**: migration 065 gives
every stored file its protection record; a server of the release before must not run any more (`KEY_SERVICE.md`). Set the key
service and the erase log location first, and run setup once so that the keys exist.

**To the release of task 0113 (platform-core 1.3.0):** identity goes to version 6 and case fields to version 3. A server of
the release before does not start on them (`IDN_VERSION_NEWER`), so stop **every** LexaVault server before the schema step,
then start only the new release. `Update-And-Start.ps1` and `Start-LexaVault-Local.ps1` do this on one machine: they stop
the running app first, and the schema step runs only while no backend runs. After it, a login connection replaces the active
one only after a test sign-in with a token (paste one on the login-connection screen); drafts tested before need that once more.

## Changing the schema: expand first, contract a release later (task 0276)

This rule is for whoever writes a changeset in the app's changelog. It is what will let servers be patched one at a time:
while some servers still run the release before, the database already has the new release's schema. So a release's
changes must leave the release before working. Changes that would break it wait for a later release.

**Expand: allowed while servers of the release before still run.**
- A new table, a new index, a new sequence.
- A new column that may be empty or has a default. The release before never writes it, so the new release must accept
  rows without it.
- A wider column (longer text, a larger number).
- New rows in a list table that the release before ignores.
- A copy of existing data into a new column or table (large tables in batches, so no table is locked for long).

**Contract: only once no server of a release that uses the old thing runs.**
- Dropping or renaming a table or a column.
- `not null` on a column that the release before leaves empty.
- A narrower type, or a check or unique rule that the release before could break.
- A new meaning for a value that already exists.

**A rename is three releases.**
1. Release N adds the new column, writes both columns and reads the old one.
2. Release N+1 reads the new one; its changeset copies what the old one held.
3. Release N+2 drops the old column, as a contract step.

**Marking.**
- An expand changeset carries `labels="expand"`.
- Task 0284: a contract changeset that removes what only the release before used carries `labels="contract"`. It runs
  after every server runs the new release (`apply`), and the new release starts before it has run.
- A changeset with neither label counts as a contract step that the new release needs at once (fail closed): it needs
  the stop-every-server upgrade above.
- Where Liquibase cannot undo a changeset by itself (data changes, drops), the changeset gets a `<rollback>` block.
- Every new table or column still gets its comment in the changelog (`docs/data/DATA-DICTIONARY.md`).

**Today.**
- No changeset of the app is labelled yet, so every existing one counts as a contract step. An upgrade remains: stop
  every server, run the schema step, start the new release.
- One-server-at-a-time patching can begin with the first release whose new changesets are all `expand`. It also needs
  the platform runs to allow it: identity version 6, for example, does not (`IDN_VERSION_NEWER`).
- **The check at start (task 0276).** Each server compares its release's changesets with the database's history
  before it serves anything:
  - a changeset of its release missing in the database: it does not start (`APP_SCHEMA_OLDER`; run this release's
    schema step);
  - changesets in the database that its release does not know: it starts only when each one is labelled `expand`, and
    logs `APP_SCHEMA_CHECK state=newer-expand`; otherwise it does not start (`APP_SCHEMA_NEWER`);
  - the history cannot be read: it does not start (`APP_SCHEMA_UNREADABLE`). The app's database user needs the four
    columns above: **after upgrading to this release, run `apply` with `--runtime-user` once**.
  - Changesets of the files a release has removed on purpose are left out.
  - The switch is `SECUREDOC_SCHEMA_APP_CHECK` (default `true`; `false` turns the check off, as before). The start's
    `STARTUP_SETTINGS` line says `appSchemaCheck=on|off`.
  - Task 0284: the changesets of its release that are missing are all labelled `contract`: it starts and logs
    `APP_SCHEMA_CHECK state=contract-pending` (a WARN). Switch `SECUREDOC_SCHEMA_CONTRACT_PENDING` (default `true`;
    `false`: those refuse as `APP_SCHEMA_OLDER`, as in task 0276). `STARTUP_SETTINGS` says `contractPending=on|off`.

## Patching one server at a time (task 0284)

The order, for a release whose new app changesets are all labelled `expand` or `contract` (CLUSTER.md section 5 has the
steps on the servers):

1. **Expand**: `apply --expand-only --runtime-user <app user>` with the **new** release's jar. The servers of the release
   before keep running (`newer-expand` at their next start).
2. **Check**: `check-app` with the new jar says `starts=yes` (`contract-pending` when it has contract changesets).
3. **The servers, one at a time**: `install\cluster\Invoke-LexaVaultRollingPatch.ps1` (CLUSTER.md section 5).
4. **Contract**: once every server runs the new release, `apply --runtime-user <app user>` with the new jar.

**Rolling back** (the release before on every server again, one at a time, with the same script's `-RollBack`):
- after the expand step: allowed; the release before starts on an expanded schema (`newer-expand`).
- after the contract step: refused. `check-app` with the old jar says `starts=no` (`APP_SCHEMA_NEWER`), the script
  refuses before it touches a server, and the old release would not start anyway. Roll forward with a fix instead, or
  restore the database backup taken before the upgrade (`backup-and-restore.md`) with every server stopped.

A release with a pending changeset that has neither label, or a pending platform run, cannot be patched this way:
`--expand-only` refuses it. Stop every server for that upgrade (`INSTALL.md` step 8).

## Notes

- An installed server changes no table at start (`spring.liquibase.enabled: false` in `application.yml`, task 0114):
  every change, the app's own tables included, comes from this step. Only the local development start
  (`application-local.yml`) still runs the app's changelog at start. So servers of a cluster can start in any order
  after the step, and none of them takes Liquibase's lock (task 0273).
- Flyway is in the backend jar only for this step: `spring.flyway.enabled` is `false` in `application.yml`.
