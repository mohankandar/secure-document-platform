# Several LexaVault servers on one machine, behind nginx

For IT. Three API servers and two UI servers on one machine, behind nginx, sharing one database, one file storage, one AI
server and one reading service. The sample nginx file is `install/cluster/nginx-lexavault.conf` (in the package's `install/` folder). Install one server
first (`INSTALL.md` steps 1 to 6); the others are copies of its start with another port.

## 1. The API servers

Start each server as in `INSTALL.md` step 4, with the same settings, and only these different:

```
SERVER_PORT=8081          # 8082, 8083 for the others
SECUREDOC_NODE_ID=api-1   # optional: api-2, api-3. Left out, the name is the host name and the port (myhost-8081).
```

All three use the same database, the same `SECUREDOC_STORAGE_LOCAL_ROOT_PATH`, the same AI server and reading service.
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

A patch of one server at a time while the others run is not supported yet: an upgrade stops every server (`INSTALL.md`
step 8), because a release may change tables the release before cannot read.
