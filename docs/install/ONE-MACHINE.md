# LexaVault as a small cluster on one Windows machine (task 0285)

For IT. One script puts LexaVault on one Windows machine in the shape of a customer's cluster:

- three API servers, each a Windows service with its own folder, jar and port (`CLUSTER.md` section 1);
- the reading service, as a Windows service (`READING-SERVICE.md`);
- two UI sites serving the screens with their sign-in settings (`config.json`, task 0277);
- the front: nginx on https, sending `/api/` to the API servers and the rest to the UI sites (`CLUSTER.md` section 3);
- one database, one file storage folder, one AI server and one reading service, shared by the three servers.

It uses the package's own pieces, as `INSTALL.md` does: the schema step, setup, the first entity, the Windows service
script (task 0278) and the nginx sample (task 0273). It makes no development shortcut: a production package and a
production licence. Afterwards the servers can be patched one at a time (`CLUSTER.md` section 5, task 0284): the kit
writes the rolling patch's servers file.

The scripts are in the package's `install\one-machine\` folder.

## What you need

What a customer brings to any install (`INSTALL.md`, "What you need"), ready before the kit runs:

| | Setting in the kit's file | Note |
|---|---|---|
| The package (unpacked) | `package` | `lexavault.jar`, `lexavault-setup.jar`, `ui\`, `install\`, `VERSION` |
| Java 21 | `javaHome` | |
| The database and its two accounts (`INSTALL.md` step 1) | `database` | the passwords in two files, named by `ownerPasswordFile` and `appPasswordFile` |
| The key service (`KEY_SERVICE.md`) | `keyService` | setup's token in a file (`setupTokenFile`, policy `platform-crypto-setup`); LexaVault's AppRole role id and its secret-id file |
| The login system, on https | (the sign-in file) | the kit takes its issuer, provider, audience and the screens' client from the sign-in file, so they are never typed twice |
| A private certificate authority, if the login system uses one | `privateCaFile`, and `-TrustStore` | see "A private certificate authority" below |
| The licence and the sign-in file (with its role mapping) | `setup.licence`, `setup.signin` | |
| The first entity's slot and name | `firstEntity` | a slot the licence holds |
| The front's certificate and key | `front.certificate`, `front.certificateKey` | for `front.serverName` |
| The senders' CA bundle, if senders prove themselves with a client certificate | `front.senderCa` | optional; see "Senders' client certificates" below |
| procrun's zip | `procrunZip` | `INSTALL.md`, Windows service, step 1: checked against Apache's SHA-512 |
| nginx for Windows' zip | `nginxZip` | from https://nginx.org/en/download.html; checked against the SHA-256 in `install\windows-service\downloads.json` |
| The reading service's folder and Python 3.12 | `reader` | optional; leave `reader` out to use none |
| The AI server's settings | `settings` | non-secret settings for every API server, for example `SECUREDOC_AI_SETTINGS` (the AI settings file) |

**No password, token or secret goes in the kit's file**: only the paths of the files that hold them. The kit refuses a
setting whose name is a secret, and one it sets itself (the port, the node id, the database, the login system, the
folders, the key service).

## Run it

Copy `install\one-machine\one-machine.example.json`, fill it in, then in PowerShell as an administrator:

```
.\install\one-machine\Install-LexaVaultOneMachine.ps1 -SettingsFile .\one-machine.json
.\install\one-machine\Install-LexaVaultOneMachine.ps1 -SettingsFile .\one-machine.json -Apply
```

Without `-Apply` it checks everything and prints every step (`ONE_MACHINE_PLAN`), changing nothing; it names what is
still missing (`MISSING ...`). Read it first. With `-Apply` every check is made before the first change, and anything
wrong refuses the install (`ONE_MACHINE_REFUSED`), with nothing changed: a root folder that holds other files, a port
already in use, a service of that name already there, a missing file, a zip whose checksum differs, a secret in the
settings, a Java that is not Java 21 (read from its `release` file, `java=`), and a database that can't be reached
with the owner account or is not PostgreSQL 16 (`database=`; the package's `check-db`, before anything is written).
A database on another machine needs `?sslmode=verify-full&sslrootcert=<CA file>` at the end of `database.url`.

The steps, in order:

1. The folders under `root`: `storage` (with `.work`), `erase-log`, `logs`, `ui`, `nginx`, and the kit's mark
   (`lexavault-one-machine.txt`).
2. Each API server's folder (`root\api-1`, ...): the package's jar and `install\`, its settings
   (`config\service-settings.env`: no secret) and the database password (`config\application.properties`, as in
   `INSTALL.md`).
3. The schema step, with the owner account (`INSTALL.md` step 2).
4. Setup `plan`, then `apply`, with the everyday account (`INSTALL.md` step 3): licence, sign-in, the customer's keys.
   It writes `root\platform-tenant.properties`, which every server reads.
5. The first entity (`INSTALL.md` step 3).
6. The screens: the package's `ui\` into `root\ui`, with `config.json` (the login system and the screens' client).
7. nginx: the checked zip into `root\nginx`; its file made from `install\cluster\nginx-lexavault.conf` with this
   machine's ports (the front on `127.0.0.1:<front.port>`, the API upstream, the UI sites); `nginx -t`.
8. The rolling patch's servers file, `root\servers.json`.
9. Each API server as a Windows service (`install\windows-service\Install-LexaVaultService.ps1`), the first one with the
   reading service; each service's account may change the storage, work and erase-log folders and read setup's file
   and the key service's secret-id file.
10. nginx as the Windows service `LexaVaultNginx` (it stops with `nginx -s quit`).
11. Start the reading service, the API servers and nginx, then the health check (below). `-NoStart` leaves them
    stopped (they start with Windows).

It stops at the first step that fails and says which (`ONE_MACHINE_FAILED`); `Remove-LexaVaultOneMachine.ps1` takes
away what was done. The secrets are read from their files only to be handed to a command's environment (or, for the
database password, to the service's `config\application.properties`); no step prints one.

## Check it

```
.\install\one-machine\Test-LexaVaultOneMachine.ps1 -SettingsFile .\one-machine.json
```

It only reads. One line per part, `HEALTH_OK` or `HEALTH_FAIL` with what it got: each service running; each API server's
`readiness` and `health` (asked of the server itself); the reading service; each UI site's screens and `config.json`;
the front's screens on https, `/api/` reaching an API server (401 without a token), and `/actuator/` closed (404).
Exit 0 when every part passes. Then sign in at `https://<front.serverName>:<front.port>/` and follow a case to its
delivery (`INSTALL.md` step 6). Processing storage is set once by platform operations (`INSTALL.md` step 5):
`root\storage`, the same path for every server.

## Remove it

```
.\install\one-machine\Remove-LexaVaultOneMachine.ps1 -SettingsFile .\one-machine.json
.\install\one-machine\Remove-LexaVaultOneMachine.ps1 -SettingsFile .\one-machine.json -Apply
```

nginx stops first (no new request comes in), then each API server and the reading service stop gracefully and are
removed (task 0278's script), then nginx's service. Then the folders the kit made. It refuses a root without the kit's
mark. It never touches the database, the key service or the login system. The storage and the erase log stay
(documents and the record of what was erased) unless `-RemoveDocuments` is given: only for a test install.

## A private certificate authority

A login system whose certificate comes from your own authority: name it in `privateCaFile` (LexaVault's
`platform.outbound.private-ca-file`), and give the kit `-TrustStore <file>.jks`, a Java trust store with the same
authority (read without a password). The token check reads the login system with Java's own trust store, not with
`privateCaFile` (finding 1 of report 0282): without `-TrustStore` setup and the sign-in test pass, but every token is
refused. The kit gives the trust store to each service and to its own Java steps.

## Senders' client certificates

Optional (task 0309b). Name the CA bundle that signs the senders' certificates in `front.senderCa`. The kit then switches
on nginx's certificate check (`ssl_client_certificate`, `ssl_verify_client optional`), lets the nginx service read the
file, and tells each API server to take the certificate header from this machine's nginx only
(`SECUREDOC_INTAKE_CLIENT_CERTIFICATE_TRUSTED_PROXIES=127.0.0.1`). Without `front.senderCa` nothing of this is switched on.
A certificate is always asked in addition to the sender's sign-in token, never instead of it (`CLUSTER.md` section 3).

## A test on one machine (not for customers)

To try the kit on a development machine with a production package, the package and licence come from the install
proof's way (task 0282): `ProofLicenceFiles` makes a throwaway key, its licences (two entity slots) and the key's public
file; that file goes where a release puts its production keys, in a temporary copy of the source only, and the package
is built there without `-Pdev-build`. The private key is never written down: no other licence can be signed for that
package. The database, the key service and the login system for such a test are the tester's own, never the ones that
hold real data.
