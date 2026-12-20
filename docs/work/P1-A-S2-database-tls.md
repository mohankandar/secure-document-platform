# P1-A S2: a database on another machine is reached only over verified TLS

Branch `p1/A-S2-database-tls`, from next `f36583b3`. Finding S2 (high) in `docs/work/P1-A-storage.md`; with the design chat's yes to Q2 (database encryption at rest and TLS stated as install requirements).

## What was wrong

Nothing asked for TLS to PostgreSQL. With the database on another machine, file names, case data and the audit trail crossed the network in clear, and a weaker TLS mode (`require`, `verify-ca`) would not catch a server that answers in the database's name.

## What changed

- New start check `DatabaseTlsCheck` (added beside `DeliveryTypeCheck`, before any bean): `spring.datasource.url` naming a host that is not loopback must have `sslmode=verify-full` (the last `sslmode` given, as the driver reads it). Loopback is `localhost`, `127.x`, `::1`; names are never looked up. A non-PostgreSQL address is refused. The message says what to add and never repeats the address. No setting allows less.
- The install commands (schema step, demo step, identity migration, data dictionary) apply the same rule through `InstallDb` (exit 2, `DB_SETTINGS_INVALID`).
- `INSTALL.md` "What you need": the database files and backups on encrypted disks; a remote database over TLS with `sslmode=verify-full&sslrootcert=...`; the example addresses carry it. Same in `service-settings.example.env`.
- Map `09-platform-setup.md` (start check, install database settings); `16-cross-cutting.md` line ref.

## Not covered here

- The one-machine kit's URL check refuses `?sslmode=...`; B takes that with the install fixes (B, 03:02). Until then the kit works with a database on the same machine only.
- platform-core's setup command (`PLATFORM_SETUP_DB_URL`) is platform-core's; it accepts the same address, but it does not refuse a weaker one. A note for platform-core, not a LexaVault change.

## Proof

- Tests written before the rule: `DatabaseTlsCheckTest` (8), `SchemaStepTest.aDatabaseElsewhereWithoutVerifiedTlsIsRefusedBeforeAnyConnection`. They were not run before the rule existed (the class did not compile without it).
- First suite run: `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: 1 failure, `SchemaStepTest.aPasswordInTheUrlIsRefusedAndNotRepeated`: its address names a host elsewhere, and the TLS refusal came before the password-in-address refusal. Fixed in `InstallDb` (the password refusal comes first); the test is unchanged.
- After the fix: `mvn -o -Pdev-build -pl securedoc-api -am test`: BUILD SUCCESS; domain 257, application 1763, infrastructure 744 (134 skipped), api 1833 (237 skipped), 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.

## Look fixes (C, 08:21: one should, one note)

- **should:** the address's own `sslfactory` or `sslhostnameverifier` could replace the server check while `sslmode=verify-full` stays. Both are now refused, in the address (also for localhost) and in `spring.datasource.hikari.data-source-properties.*`. New test `verifiedTlsCannotBeUndoneByAnotherWayToCheckTheServer`.
- **note:** INSTALL.md says a hosts-file name that points to this machine is not loopback and needs verified TLS.
- Proof: `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest='DatabaseTlsCheckTest,SchemaStepTest'`, 16/16 green. The new test was written with the fix and has no run against the old code. The CI run of this commit runs every suite.
- Map 09: DatabaseTlsCheckTest (9), ref `DatabaseTlsCheck.java:21-124`. check-refs 0 broken.
