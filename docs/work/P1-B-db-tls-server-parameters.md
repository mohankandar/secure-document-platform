# P1-B: the database TLS check refuses an address that names its server in a parameter

C found the gap on 20 Dec at 15:30 and proved it against the driver. The design chat said "Yes, fix the TLS gap in
LexaVault now" at 15:37 (D-044). Branch `fix/B-db-tls-url-host`, from next `9ee45070`.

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
- **After C's look (15:56, one must):** the same names are refused as the pool's driver properties
  (`spring.datasource.hikari.data-source-properties.*`). With no host in the address (`jdbc:postgresql:db`), the
  driver takes `PGHOST` from the properties the pool passes beside it. C proved this through HikariCP 7.1.0 and the
  driver: the connection went to the property's host. The first version of this report said the address's host
  wins, and that holds only when the address has a host. The pool's keys are now read case-ignored (Spring's
  `Binder`, every key lower-cased), and that covers `sslfactory`/`sslhostnameverifier` too: `containsProperty`
  had matched one spelling only.

## Tests and proof

| Run | Result |
|---|---|
| `DatabaseTlsCheckTest` with the new `theServerIsNamedOnlyInTheAddressItselfNeverInItsParameters` (C's four addresses; each parameter in four spellings, with and without `sslmode=verify-full`, with and without a value; a harmless parameter still accepted), before the fix | fails: `jdbc:postgresql://localhost/db?PGHOST=db.remote.example` passed the check |
| The same, after the fix | 10/10 pass |
| New `InstallDbServerParameterTest` (the four addresses through `InstallDb.fromEnvironment`: exit 2, `DB_SETTINGS_INVALID`, the message names the form to use and never the host; a plain `localhost:5432` address accepted), with the check put back as on next | fails: nothing was thrown for the first address |
| The same, with the fix | 2/2 pass |
| New `DatabaseTlsCheckTest.theServerIsNeverNamedInThePoolsDriverProperties` (each server name in several spellings as a pool property, with `jdbc:postgresql:db`, `localhost` and a verified remote address; `SSLFACTORY`/`SslHostnameVerifier` as pool properties; a harmless pool property still accepted), before the must fix | fails: `PGHOST` with `jdbc:postgresql:db` started |
| The same, after | 11/11 pass (and `InstallDbServerParameterTest` 2/2) |
| securedoc-api tests (`mvn -B -Pdev-build -pl securedoc-api -am test`, with the modules it needs) | exit 0; securedoc-api 1896 tests, 0 failed, 252 skipped; after the must fix 1897, 0 failed, 252 skipped |
| New `everyRemoteAddressTheCheckAcceptsIsOneTheDriverVerifies` (C's GAP of 16:30: 14 spellings of the mode on a remote address; every one the check accepts must give `VERIFY_FULL` from the driver's own `Driver.parseURL` and `SslMode.of`; other spellings of the name refused on `localhost` too) and `aSocketFactoryIsRefusedInTheAddressAndAsAPoolProperty`, before the fix | both fail: `SSLMODE=verify-full` was accepted while the driver does not verify; `socketFactory` was accepted |
| The same, after (mode read only under the exact name `sslmode`, value URL-decoded, not trimmed; other spellings of the name refused; `socketFactory` added to the refused parameters) | 13/13 pass (and `InstallDbServerParameterTest` 2/2); securedoc-api 1899 tests, 0 failed, 252 skipped |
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
- **Case kept:** `InstallDbServerParameterTest` and the two new `DatabaseTlsCheckTest` tests hold C's four addresses
  and the pool-property route. They fail if any route comes back. The first version missed the pool-property
  route, which is the same rule applied once more: the driver reads the host from three places, not two.
- **Second case (the mode's spelling):** the check read `sslmode` case-ignored and trimmed, the driver reads it by its
  exact name, so `SSLMODE=verify-full` passed the check and the driver connected without verifying. The test now asks
  the driver itself what every accepted address means, so a check and its consumer cannot drift apart unseen.

No other product's name or behaviour in code.
