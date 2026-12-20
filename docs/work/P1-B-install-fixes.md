# P1-B install fixes: musts 1, 2 and 4, and the `?sslmode=` kit change

The design chat said yes to the fixes on 20 Dec at 07:31, ending its list with "then install's 8 (the `?sslmode=` kit
change with A's S2)". This branch is `p1/B-install-preflight-and-rollback`, taken from next `f36583b3`. The findings
are in the sweep report `docs/work/P1-B-install.md`, on branch `p1/B-install-sweep`.

## What changed

1. **Java 21 itself (must 1).** A new function, `Test-JavaVersion` in `LexaVaultService.Common.ps1`, reads
   `JAVA_VERSION` from the Java folder's `release` file without running Java. Both installers now refuse anything that
   is not Java 21, including a folder with no release file or a version they can't read:
   - `Install-LexaVaultService.ps1`;
   - the one-machine kit, which prints its finding as `java=`.

   Before, Java 17 passed this check and failed later.
2. **The database before anything is written (must 2).** The one-machine kit's pre-flight now runs the package's new
   `SchemaStep check-db` command, as the owner account.
   - It reaches the database. If it can't, it stops with DB_UNREACHABLE (exit 1).
   - It checks the version. Anything but PostgreSQL 16 stops with DB_VERSION_NOT_SUPPORTED (exit 2).
   - It reads one setting and changes nothing. Its result line is printed as `database=`.

   Without Java 21 the database is reported as not checked. Before, the first time the database was reached was the
   schema step, after the folders and jars were already written.
3. **A rolling patch run again keeps the rollback copy (must 4).** `Invoke-JarSwap` in `RollingPatch.Common.ps1`
   handles each server's jar:
   - A server that already runs the new jar is left as it is (`ROLLING_JAR ... ALREADY_NEW`). A re-run therefore never
     copies the new jar over `<jar>.previous`.
   - A rollback run again leaves `<jar>.rolled-back` as it is.
   - Every copy goes to `<file>.incoming` first and is checked whole by its SHA-256. Only then does it take the file's
     name. A copy cut short, for example by a full disk, is refused and removed, and the file it would have replaced
     is untouched.
4. **`?sslmode=` in the kit (with A's S2).** `database.url` may now end in `?sslmode=verify-full` or
   `?sslmode=verify-full&sslrootcert=<C:/...>`. A database on another machine without it is refused. `sslmode=require`
   and any other addition to the address are refused too.

Docs: `ONE-MACHINE.md` (the new refusals and the TLS address) and `CLUSTER.md` (running a patch again).
Maps: 09-platform-setup (`check-db`) and 14-build-ci-tools (both test scripts). Their line refs were shifted once
from HEAD.

**Not in this branch: musts 3 and 5 to 8.** They need material only the owner holds:
- must 3: a checked nginx download and its SHA-256;
- must 5: signing the package, with checksums and an SBOM;
- must 6: pins that can't be changed along with the package;
- must 7: signed installer scripts;
- must 8: production licence keys and the release step that adds them.

## Proof

- **The rolling-patch test.** Command:
  `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\testing\Test-LexaVault-RollingPatch.ps1`.
  - Against the old scripts, the new checks can't run: `Invoke-JarSwap` does not exist there.
  - The old step was replayed on a throwaway folder: on the re-run, `<jar>.previous` held release 2, the new one.
  - With the fix, every check passes, the 7 new ones included.
- **The one-machine test.** Command:
  `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\testing\Test-LexaVault-OneMachine.ps1`.
  - Against the old kit: the 3 address checks fail, and the Java checks can't run because `Test-JavaVersion` does not
    exist there.
  - With the fix, every check passes: Java 21, 17 and 8, no release file, an unreadable version, a Java 17 install
    refused before any step with nothing changed, the database not checked without Java, and four TLS cases plus four
    accepted addresses.
  - My first run failed one check. The cause was in my test helper: a `[string]` parameter turned `$null` into `''`.
    I fixed the helper.
- **`check-db`, on a throwaway PostgreSQL 16 of my own.** The container was `lvb-p1n-pg16` on 127.0.0.1:55462 and was
  removed afterwards. With the `LEXAVAULT_TEST_PG_*` settings pointing at it, the command was
  `cd backend; mvn -B -Pdev-build -pl securedoc-api -am test -Dtest=SchemaStepCheckDbTest,SchemaStepTest`.
  9 tests ran, 0 failed, 0 skipped. They cover a database that can't be reached (exit 1, password never printed), the
  version rule (16 accepted, 15 and 17 refused, unreadable refused), and the real PostgreSQL 16 accepted.
- **Suites.** Command: `mvn -B -Pdev-build -pl securedoc-api -am test`. The build succeeded.

  | Module | Tests | Failed | Skipped |
  |---|---|---|---|
  | domain | 257 | 0 | 0 |
  | application | 1763 | 0 | 0 |
  | infrastructure | 744 | 0 | 134 |
  | api | 1827 | 0 | 238 |

  The extra api skip is the PostgreSQL case, which runs only with a throwaway database.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- **Not run:** the kit's database pre-flight end to end, with a packaged jar against a live database. A packaged jar
  is needed for that. The PowerShell side is covered by the dry-run tests, and the Java side by the tests above.

No other product's name or behaviour in code.
