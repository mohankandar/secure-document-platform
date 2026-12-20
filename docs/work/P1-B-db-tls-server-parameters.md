# P1-B: the database TLS check refuses an address that names its server in a parameter

C found the gap on 20 Dec at 15:30 and proved it against the driver. The design chat said "Yes, fix the TLS gap in
LexaVault now" at 15:37. Branch `fix/B-db-tls-url-host`, from next `9ee45070`.

## The gap

`DatabaseTlsCheck` (S2) reads the server only from the address part, `jdbc:postgresql://<here>/db`. The PostgreSQL
driver (JDBC 42.7.14, LexaVault's version) takes the URL parameters `host`/`PGHOST` and `port`/`PGPORT` over that
part. C ran the driver's own `parseURL` on these four addresses: each one reaches `db.remote.example`, and the check
called each one "this machine only" and let it through without `sslmode=verify-full`:
- `jdbc:postgresql://localhost/db?PGHOST=db.remote.example`
- `jdbc:postgresql://localhost/db?host=db.remote.example`
- `jdbc:postgresql:///db?host=db.remote.example`
- `jdbc:postgresql:db?PGHOST=db.remote.example&PGPORT=6000`

The install commands had the same gap, because `InstallDb` uses `DatabaseTlsCheck.problem`.

## What changed

- `DatabaseTlsCheck.problem` refuses an address with any of the parameters `host`, `pghost`, `port`, `pgport`,
  `service`, `servicefile` or `pgservicefile`, with or without a value, case ignored. That covers `service=` too: a
  `pg_service.conf` entry can name any host. The refusal applies whatever the `sslmode`: the server is named in the
  address itself only.
- The message says what to do, "name it in the address itself, jdbc:postgresql://server:port/database", and never
  repeats the address.
- `docs/install/INSTALL.md` says the same in its TLS bullet.
- Map 09 (the rule, its tests, the ref `DatabaseTlsCheck.java:23-142` and the file's line count).
- Not changed: `PGHOST` or `host` given as a pool driver property. C found the address's host wins there.

## Tests and proof

| Run | Result |
|---|---|
| `DatabaseTlsCheckTest` with the new `theServerIsNamedOnlyInTheAddressItselfNeverInItsParameters` (C's four addresses; each parameter in four spellings, with and without `sslmode=verify-full`, with and without a value; a harmless parameter still accepted), before the fix | fails: `jdbc:postgresql://localhost/db?PGHOST=db.remote.example` passed the check |
| The same, after the fix | 10/10 pass |
| New `InstallDbServerParameterTest` (the four addresses through `InstallDb.fromEnvironment`: exit 2, `DB_SETTINGS_INVALID`, the message names the form to use and never the host; a plain `localhost:5432` address accepted), with the check put back as on next | fails: nothing was thrown for the first address |
| The same, with the fix | 2/2 pass |
| securedoc-api tests (`mvn -B -Pdev-build -pl securedoc-api -am test`, with the modules it needs) | exit 0; securedoc-api 1896 tests, 0 failed, 252 skipped |
| `python docs/architecture/maps/check-refs.py .` | 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

Nothing in the repository builds a database address with these parameters (searched with `git grep`, outside the new
tests).

## Never again

- **Defect:** a host check read the address's host part, while the driver also reads the host from the address's
  parameters, and the parameters win.
- **Rule for any check of an address:** check it the way its consumer reads it. List every way the consumer takes
  the thing checked (here the host: the address, its URL parameters, a service file). Refuse each way the check does
  not read itself.
- **Case kept:** `InstallDbServerParameterTest` and the new `DatabaseTlsCheckTest` test hold C's four addresses. They
  fail if any route comes back.

No other product's name or behaviour in code.
