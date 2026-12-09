# 0282: the install proof with production-shaped licence keys

Date: 2026-12-07. Queue B. From the design chat (14:25): the install proof also runs a **production** build with a production-kind licence, signed by a throwaway test key that the proof trusts. No real key is used and nothing comes from Vault. CPU only. Branch `feature/0282-install-proof-production-licence` from `next` `930977ea`. **Not merged into `next`.**

## What changed

- **`ProofLicenceFiles` (test source, opt-in):** it runs only with `-Dlexavault.proof.licence.out=DIR`.
  - It makes an Ed25519 key pair on the spot, signs four licences, and then drops the private key, so no other licence can ever be signed for that key.
  - It writes only public files:
    - `licence-keys.json`: one key, **not** a development key;
    - four PRODUCTION licences for `TEN-PROOF-0001`, with slots ENT-PROOF-0001 and 0002: 1 valid, 2 expiring in 20 days, 3 ended 5 days ago (in grace), 4 valid again, each a higher version;
    - `proof-licence.properties`.
  - It refuses a folder that already holds a keys file.
- **`ProofLicenceFilesTest` (3 tests):**
  - the states (VALID, EXPIRING, EXPIRED_IN_GRACE, VALID), PRODUCTION, no test environment, and no private key in any file;
  - it never replaces a keys file;
  - on a production build that trusts the key, setup takes the licence with an https login system, refuses an http one (`SETUP_HTTP_ISSUER_NOT_ALLOWED`), and the development build refuses the key (`LICENCE_UNKNOWN_KEY_ID`).
- **`.github/workflows/install-proof.yml`:**
  - A new input `build` = both | development | production (default both).
  - A new `licence` job runs the generator and checks that no PRIVATE text is in its output.
  - `package` and `previous` run once per kind. For production, they put the proof's `licence-keys.json` where a release puts the production keys and build **without** `-Pdev-build`.
  - `proof` runs once per system and kind.
- **`test-tools/install-proof/install-proof.mjs`**, under `LEXAVAULT_BUILD_KIND=production` with `LEXAVAULT_PROOF_LICENCE`:
  - **https login system.** keytool makes a localhost certificate for 2 days; its password is made at run time and never printed. Keycloak runs on https. The script trusts the certificate through `NODE_EXTRA_CA_CERTS`. LexaVault gets it as `PLATFORM_OUTBOUND_PRIVATE_CA_FILE`, with `PLATFORM_OUTBOUND_ALLOW_INTERNAL_ADDRESSES=true`.
  - **Its own sign-in files.** It writes the sign-in file and role mapping as a customer does. The role mapping also names a slot that no licence lists.
  - **Step 4:** the delivered file has **no** test mark under PRODUCTION. Under the demo licence it has one, as before.
  - **Step 7, the licence:**
    - `LICENCE_STATE state=VALID` in the start log;
    - `/api/v1/licensing` reports kind PRODUCTION, not a test environment, VALID;
    - renewals by the guide's `LicenceCommand store`, with no restart, give EXPIRING (1 to 30 days), then EXPIRED_IN_GRACE with a grace end date and uploads still taken, then VALID;
    - the second slot is activated and becomes ACTIVE; the slot that no licence lists is refused.
    - On the development build, step 7 checks that the demo licence is NON_PRODUCTION and a test environment.
  - The upgrade is now step 8.
- **`test-tools/install-proof/test-mark.mjs` with its test:** it finds the test mark's `/NonProduction` flag, also inside compressed object streams. A plain byte search missed it.
- **Map** `14-build-ci-tools.md` (flow 4, rows, line references) and the "The install proof" section of **`docs/install/INSTALL.md`**.

## Finding 1: token checks ignore the private CA setting

`SecurityConfig.java:116` builds the token check with `NimbusJwtDecoder.withIssuerLocation(issuer)`. It reads the login system's discovery document and keys with its own client, which trusts only the JVM's trust store, not `platform.outbound.private-ca-file`.

A customer whose login system has a certificate from a private CA would get through setup and the sign-in test, but tokens would then fail, unless they also add the CA to the JVM trust store.

- **What the proof does about it.** It gives its JVMs a trust store holding the login system's certificate (`JVM_TRUST`, `-Djavax.net.ssl.trustStore`, a JKS read without a password), and step 3 says so in its result.
- **Switch:** `LEXAVAULT_PROOF_JVM_TRUST=off` leaves the trust store out, to show the failure. The default is on.
- **Why it is not fixed here.** The fix belongs in the sign-in path, next to the frozen OIDC area, so it is asked as a question, not done.

## Proof (commands run, on this machine)

| Command | Result |
|---|---|
| `mvn -B -o -Pdev-build -pl securedoc-api -am test -Dtest='ProofLicenceFilesTest,LicenceBuildTest' -Dsurefire.failIfNoSpecifiedTests=false` (in `backend`) | 10 tests, 0 failed (ProofLicenceFilesTest 3, LicenceBuildTest 7) |
| `node --test test-tools/install-proof/test-mark.test.mjs` | 4 tests, 0 failed |
| `test-mark.mjs` on 139 delivered files from development runs | 139 marked |
| `node --check test-tools/install-proof/install-proof.mjs` | OK |
| A production build with the proof's key: the keys file copied into `backend/licence-build/production/META-INF/platform/`, then `mvn -o -q clean package -DskipTests`; the file was removed afterwards | The jars carry only the proof's key. Setup from that jar: https gives SETUP_DB_SETTINGS_MISSING (past the licence and the sign-in file), http gives SETUP_HTTP_ISSUER_NOT_ALLOWED, the demo licence gives LICENCE_UNKNOWN_KEY_ID |
| The keytool steps of the TLS start (key pair, export, JKS import) in a scratch folder, then loading `trust.jks` in Java with no password | 1 certificate entry; the folder was removed |
| `python docs/architecture/maps/check-refs.py .` | 7333 references, 0 broken |

**Not run:**
- The whole production proof end to end. It needs Keycloak, Vault and PostgreSQL client tools downloaded, and none of them are on this machine. It runs in CI (`install-proof.yml`).
- The switch tested both ways (`LEXAVAULT_PROOF_JVM_TRUST` on and off) has not been run either. It needs the end-to-end run, so it is waiting on that.
- `install-proof.yml` is not on `main`, so it cannot be started by hand. It runs on a pull request; a draft PR into `next`, never merged, is asked about in QUEUE-B.

## Open

- **Question to the design chat:** whether to run both kinds on every run (B recommends yes), and whether B may open a draft PR to run CI.
- **Question to the design chat:** finding 1. Should the token check use `platform.outbound.private-ca-file`? That is next to the frozen OIDC area, so it needs the owner's word.

No other product's name or behaviour in code.
