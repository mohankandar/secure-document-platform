# Several LexaVault servers on one machine, behind nginx

For IT. Three API servers and two UI servers on one machine, behind nginx, sharing one database, one file storage, one AI
server and one reading service. The sample nginx file is `install/cluster/nginx-lexavault.conf` (in the package's `install/` folder). Install one server
first (`INSTALL.md` steps 1 to 6); the others are copies of its start with another port. On Windows, the one-machine kit
(`ONE-MACHINE.md`, task 0285) does all of this with one script: the servers as Windows services, nginx, the UI sites.

## 1. The API servers

Start each server as in `INSTALL.md` step 4, with the same settings, and only these different:

```
SERVER_PORT=8081          # 8082, 8083 for the others
SECUREDOC_NODE_ID=api-1   # optional: api-2, api-3. Left out, the name is the host name and the port (myhost-8081).
```

All three use the same database, the same `SECUREDOC_STORAGE_LOCAL_ROOT_PATH`, the same AI server and reading service.
A share is mounted as the storage folder itself, never one share per entity folder inside it: a share that drops then
leaves an empty folder, and LexaVault waits for it to come back (LV-SYS-002); a document's file missing while its entity's
folder is there is treated as lost (LV-SYS-012).

`SECUREDOC_WORK_FOLDER` may be the same folder: each server works in its own subfolder, named after its node id.

What the servers share without any further setting (task 0273):
- **Sign-in:** a bearer token on every request, no server session, so any server answers any request.
- **The case work** (Text, Find, Vision, Redact, Export): one job queue in the database; each job is taken by one server
  only, and a job whose server stops goes back to the queue.
- **The watched folder:** one server scans it at a time (a lease in the database); when that server stops, another takes
  over at its next scan after the lease runs out (30 s lease, 60 s between scans). `SECUREDOC_WATCHED_FOLDER_COORDINATION_ENABLED=false` turns this off, for one server only.
- **Polling:** each source is checked by one server at a time.
- **Retention purge, empty-case expiry, external-intake expiry:** one server at a time runs each
  (`SECUREDOC_CLUSTER_RUN_ONCE`, default `true`).
- **Notices and approvals:** an approval is asked once and a notice is sent once (the database records each). A server's
  own conditions (its AI model, its disk, its intake space) are reported under its node id, so they need different names:
  leave `SECUREDOC_NODE_ID` out, or give each server its own.

No server changes a table at start: the schema step does that (`SCHEMA_STEP.md`), so the servers start in any order.

## 2. The UI servers

The package's `ui/` folder is the whole UI. Serve it from two static web servers (for example two small nginx or IIS
sites) on ports 5181 and 5182, each sending `index.html` for any address that is not a file (a single-page app). The UI
calls `/api/v1` on the address it was loaded from, so nginx in front sends both to the right place.

## 3. nginx

Copy `install/cluster/nginx-lexavault.conf`, change the server name, the certificate and the addresses, then `nginx -t` and
`nginx -s reload`. It sends `/api/` to the API servers and everything else to the UI servers, sets `X-Forwarded-Proto`
itself, takes uploads up to 60 MB and never repeats a POST on another server.

**Senders' client certificates (optional, task 0309b).** A sender (push or scanner) can be asked for a client
certificate as well as its sign-in token, never instead of it. nginx checks the certificate: put the CA bundle that
signs the senders' certificates where `ssl_client_certificate` says and remove the `#` of that line and of
`ssl_verify_client optional;`. nginx then passes a certificate it checked itself to the app in `X-Client-Cert`, on the two
sender paths only; on every other path, and from outside, the header is cleared. Tell the app where nginx is:
`SECUREDOC_INTAKE_CLIENT_CERTIFICATE_TRUSTED_PROXIES` (addresses or ranges, as numbers, for example `127.0.0.1` or
`10.0.0.0/24`). Left empty (the default) the app never reads the header, and a request that carries it is refused
(LV-AUT-011). The app works out the fingerprint and the dates from the certificate itself. Which certificates a
connection accepts is set per connection (a later step: where they are kept waits for the owner's word); until then no
connection asks for one, so nothing changes for senders. A refused certificate is LV-AUT-012, audited with its
fingerprint only.

**Is a server ready?** Ask each server directly, not through nginx:

```
curl http://127.0.0.1:8081/actuator/health/readiness    # {"status":"UP"}: it takes requests
curl http://127.0.0.1:8081/actuator/health              # every required check (database, login system, ...)
```

`readiness` is `UP` once the server has started and turns `OUT_OF_SERVICE` when it starts to stop. `liveness` is there
too. Open without sign-in, status only. nginx (the open-source version) does not ask these itself: it leaves out a server
that fails twice for 10 seconds; a monitoring tool or a load balancer that can poll uses `readiness`.

## 4. Taking one server out

1. Add `down` to its line in the `lexavault_api` upstream and `nginx -s reload`: no new request goes to it.
2. Stop it. A job it was working on goes back to the queue and another server finishes it (claims run out within 2
   minutes); the watched folder and the run-once jobs move to another server by themselves.
3. Start it again, check `readiness`, remove `down` and reload.

## 5. Patching one server at a time, and rolling back (task 0284)

A release can be put on the servers one at a time while the others keep serving, when its schema changes follow the
expand/contract rule (`SCHEMA_STEP.md`, "Patching one server at a time"). Otherwise the schema step's `--expand-only`
refuses it, and the upgrade stops every server (`INSTALL.md` step 8).

**What it needs.**
- Each API server runs as a Windows service (`INSTALL.md`, "Run LexaVault as a Windows service"): `Stop-Service` stops
  it gracefully, so the requests in hand finish (task 0275). A server killed by force is not a graceful stop; the script
  refuses a server that is not a service.
- A servers file: copy `install\cluster\servers.example.json` and give nginx's program, folder and file, and for each
  server its name, address (as in the `lexavault_api` upstream), service and jar.
- The schema step settings in the environment (`LEXAVAULT_SCHEMA_DB_URL`, `_USER`, `_PASSWORD`), for its `check-app`.

**Steps.**
1. Take a database backup (`backup-and-restore.md`).
2. The expand step with the new jar: `schema step apply --expand-only --runtime-user <app user>`.
3. Read the dry run, then run it:

   ```
   .\install\cluster\Invoke-LexaVaultRollingPatch.ps1 -ServersFile servers.json -NewJar D:\release\lexavault.jar
   .\install\cluster\Invoke-LexaVaultRollingPatch.ps1 -ServersFile servers.json -NewJar D:\release\lexavault.jar -Apply
   ```

   Before any change it checks that every server is a service and ready now, that every address stands once in nginx's
   file, and that `check-app` says the new jar starts on this database. Then, for each server in turn: `down` in nginx,
   `nginx -t`, reload; a graceful stop; the running jar kept as `<jar>.previous` and the new one copied in; start, and
   wait until `readiness` is `UP`; `down` taken away, `nginx -t`, reload. It stops at the first step that fails: that
   server stays out of nginx and says why (`ROLLING_PATCH_FAILED`); the servers before it run the new release.
   Run it again after the cause is fixed: a server that already runs the new jar is left as it is (`ROLLING_JAR
   ... ALREADY_NEW`), so its `<jar>.previous` still holds the release before. Every jar copy is checked whole before it
   takes the jar's name; a copy cut short (a full disk) stops the patch and leaves the file it would replace as it was.
4. Once every server runs the new release: the contract step, `schema step apply --runtime-user <app user>`.

**Rolling back.** Before the contract step, `-RollBack -Apply` puts each server's `<jar>.previous` back the same way,
one server at a time (the jar it replaces is kept as `<jar>.rolled-back`). After the contract step it is refused: the
release before would not start on that database (`check-app`: `starts=no`). It is also refused when the servers'
`<jar>.previous` are not the same file: `check-app` checks one release, and the servers would run different ones.

The script prints every step and never a setting's value. It never registers or removes a service and never changes
the database; nginx's file is copied to `<file>.before-rolling-patch` before the first change.
