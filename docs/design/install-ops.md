# Install and operations on Linux: design note (LV-INSTALL-OPS)

**PROPOSAL, 2026-12-20; APPROVED as a design by the design chat on 2026-12-21 05:00, with the points below (sections 3.2, 4 and 5). Section 5 step 1 is being built (`p1/B-linux-service`); nothing else is built yet.** It covers three things: LexaVault as a Linux
service, the backup and recovery runbook on Linux, and the load test plan. The questions for a decision are in section 4,
each with a recommendation.

## 0. What exists and what is missing

| Area | What exists | What is missing |
|---|---|---|
| Service | Windows: procrun, `install/windows-service/`, a live check, restarts after a failure (`INSTALL.md`, "Run LexaVault as a Windows service") | Linux has only `java -jar lexavault.jar` (`INSTALL.md` step 4). The install proof runs that on Ubuntu, but not as a service |
| Backup and restore | `backup-and-restore.md`, rehearsed on Windows by `test-tools/restore-rehearsal/restore-rehearsal.mjs` (robocopy, the `.ps1` replay) | The Linux steps say "not rehearsed": copying the storage, and `Invoke-LexaVault-EraseReplay.sh` |
| Load | `test-tools/load-run/load-run.mjs` (one server, a stand-in AI, 400 and 4,000 documents, 7 checks); the Windows performance scripts (`scripts/Invoke-LexaVault-Performance*.ps1`); `sizing-guide.md`, a draft measured on a laptop | No plan with pass marks. Section 7 of the sizing guide lists what was never measured |

## 1. LexaVault as a Linux service (systemd)

### 1.1 What would be shipped

The package gets an `install/linux-service/` folder, built to match the Windows one:

- `lexavault.service`: the unit.
- `lexavault-erase-replay.service`: a one-shot unit that runs the replay with the service's own settings (section 2.3).
- `lexavault-reader.service`: optional, for the reading service.
- `lexavault.env.example` and `application.properties.example`: the settings, and the secret settings.
- `install-lexavault-service.sh --what-if | --apply` and `remove-lexavault-service.sh`. As on Windows, every check runs
  before the first change, a refusal changes nothing (`SERVICE_INSTALL_REFUSED`), and no setting's value is printed.

### 1.2 The account

- A system account and group, both `lexavault`: no login shell (`/usr/sbin/nologin`) and no home folder. It owns only
  LexaVault's own folders.
- The reading service gets an account of its own, `lexavault-reader`.

### 1.3 The folders

| Folder | Owner and rights | What it holds |
|---|---|---|
| `/opt/lexavault/<version>/` | root, 0755 | The package, read-only. `/opt/lexavault/current` is a link to the release in use. An upgrade or a rollback moves that link |
| `/etc/lexavault/` | root:lexavault, 0750 | `lexavault.env` (0640), `application.properties` with the database password (0640), `platform-tenant.properties`, the licence, the CA files |
| `/etc/lexavault/vault-secret-id` | lexavault, 0400 | The key service's secret id (`PLATFORM_CRYPTO_VAULT_SECRETIDFILE`) |
| `/var/lib/lexavault/storage/` | lexavault, 0700 | The document storage (`SECUREDOC_STORAGE_LOCAL_ROOT_PATH`), on an encrypted disk. The work folder is `.work` inside it |
| `/var/lib/lexavault-erase-log/` | lexavault, 0700 | The erase log (`PLATFORM_ERASELOG_LOCATION`), on **another file system**, with its own backup (`ERASE_LOG.md`) |
| `/var/log/lexavault/` | lexavault, 0750 | The JSON log (`SECUREDOC_LOG_DIR`). The console output goes to the journal |

The install script would refuse:

- an erase log on the same file system as the storage (`findmnt -T`). The database's disk can't be checked from here, since
  the database may run on another machine, so the install guide says that one;
- `application.properties` or the secret-id file readable by anyone but root and `lexavault`;
- a secret in `lexavault.env` (the same list of names as the Windows script refuses).

### 1.4 The unit (a draft)

```ini
[Unit]
Description=LexaVault
Wants=network-online.target
After=network-online.target postgresql.service vault.service lexavault-reader.service
RequiresMountsFor=/var/lib/lexavault/storage /var/lib/lexavault-erase-log
Conflicts=lexavault-erase-replay.service

[Service]
Type=exec
User=lexavault
Group=lexavault
WorkingDirectory=/var/lib/lexavault
EnvironmentFile=/etc/lexavault/lexavault.env
ExecStart=/usr/bin/java -Xmx${LEXAVAULT_MAX_HEAP} -jar /opt/lexavault/current/lexavault.jar \
  --spring.config.additional-location=file:/etc/lexavault/application.properties
ExecStartPost=/opt/lexavault/current/install/linux-service/wait-until-ready.sh
TimeoutStartSec=5min
TimeoutStopSec=60s
KillSignal=SIGTERM
SuccessExitStatus=143
Restart=always
RestartSec=60s
StartLimitIntervalSec=0
UMask=0077
LimitNOFILE=65536
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
PrivateDevices=yes
ReadWritePaths=/var/lib/lexavault /var/lib/lexavault-erase-log /var/log/lexavault
CapabilityBoundingSet=

[Install]
WantedBy=multi-user.target
```

Why each part:

- **The start order.**
  - `After=` only orders the start, so a unit that is not on this machine is simply left out.
  - The database and the key service are `After=`, never `Requires=`. A database restart must not stop LexaVault: it
    reports DOWN and comes back by itself (`MONITORING.md`).
  - Whether LexaVault starts when the key service is up but sealed has not been checked. See question 5.
- **`RequiresMountsFor=`.** This guards against a real danger. If the erase log's share is not mounted, LexaVault would
  write into the empty folder under it, on the root disk. Once the share is mounted again, those entries are hidden, and
  the log has a gap. This line stops the start until both folders are mounted.
- **Stopping.** A stop sends SIGTERM, and Spring's graceful shutdown waits up to 30 s (`SECUREDOC_SERVER_SHUTDOWN_TIMEOUT`).
  `TimeoutStopSec=60s` gives the same margin as procrun's 60 s. The JVM ends a SIGTERM stop with code 143, which
  `SuccessExitStatus=143` counts as a clean stop.
- **Restarting.** On Windows a server that ends by itself ends with code 1, through `WindowsService`. Plain `java -jar`
  has no such code on Linux: it may end with 0. `Restart=always` covers that: systemd does not restart a unit
  that was asked to stop.
  - Windows restarts after 1 min, 1 min, then 5 min. Here it is every 60 s, with no limit (`StartLimitIntervalSec=0`).
  - systemd 254 and later can space restarts further apart (`RestartSteps=`, `RestartMaxDelaySec=`). Ubuntu 24.04 has
    systemd 255; RHEL 9 does not have those settings.
- **Ready means ready.** `wait-until-ready.sh` polls `http://127.0.0.1:<port>/actuator/health/readiness`, up to
  `TimeoutStartSec`. `systemctl start` then returns only once the server takes requests, so nginx and a script that comes
  after it find it ready. Spring Boot does not tell systemd it is ready, so `Type=notify` would need code.
- **The console output goes to the journal.** The journal reads it all the time. (D-047, found 20 Dec: a pipe nobody
  drains stops every request that logs. No wrapper may sit between the app and its output.)
- **Hardening.**
  - `ProtectSystem=strict` with `ReadWritePaths=` lets the app write only to its three folders.
  - `MemoryDenyWriteExecute=` is left out on purpose: the JVM's compiler needs memory that can be both written and run.
  - Tesseract must be in the system path (`/usr/bin`); the account's own path is not used.

### 1.5 The reading service

`lexavault-reader.service` runs `python -m reading_service ... --engine doctr` from a virtual environment under
`/opt/lexavault/reader-venv`, as `lexavault-reader`, with the same restart settings.

`READING-SERVICE.md` describes Windows only. LexaVault keeps running when the reader is down (task 0270), so the main
unit only orders itself after the reader and never requires it.

### 1.6 Upgrade and rollback

1. `systemctl stop lexavault` on every server.
2. Unpack the new release to `/opt/lexavault/<new>`.
3. Run the schema step with the owner account (`INSTALL.md` step 8).
4. Move `current` to the new release.
5. `systemctl start lexavault`.

A rollback moves the link back, as long as the schema change follows the expand/contract rule (`CLUSTER.md` section 5).
The start check (`APP_SCHEMA_OLDER`/`NEWER`) stays the guard.

### 1.7 Proof

- Add a Linux service step to the install proof on `ubuntu-24.04` (the runners have systemd).
- It installs with `--apply` and checks:
  - the server starts and `systemctl start` returns once it is ready;
  - `systemctl stop` is graceful (exit 143, and a request that was running completes);
  - `kill -9` is followed by a restart within about 60 s;
  - a server that ends by itself is restarted;
  - an unmounted erase-log folder blocks the start;
  - removal leaves the package, `/etc/lexavault` and the logs in place.
- This mirrors `Check-LexaVault-WindowsService-Live.ps1`.

## 2. Backup and recovery runbook (Linux)

The rules stay those of `backup-and-restore.md` and `ERASE_LOG.md`. This section gives the Linux commands, and says how to
get them rehearsed.

### 2.1 What to back up, and how long to keep it

The table in `backup-and-restore.md` section 1 stays as it is. On Linux:

| What | Linux command | Kept |
|---|---|---|
| Database | `pg_dump --format=custom` and `pg_dumpall --roles-only --no-role-passwords` (as now) | Retention (35 days by default, 30 to 90) |
| Document storage | `rsync -aHAX --numeric-ids --delete /var/lib/lexavault/storage/ <backup>/<date>/storage/`, into a folder of its own each time. Leave out `.work` (it needs no backup) | Retention, from the **same time** as the database |
| Erase log | `rsync -aHAX` of the whole folder to **separate storage**, every hour | At least retention plus 30 days (65 by default) |
| Key service | `vault operator raft snapshot save`. The unseal or recovery keys are kept apart from it | **At most** the retention |
| Settings | `/etc/lexavault/`, but not `application.properties` or the secret id (those belong in the password store) | While in use |

Retention, unchanged:

- Destroy every backup of the database, the storage and the key service when it is older than the retention.
- LexaVault does not do this for you, so the backup tool's expiry must be set to it.
- A database older than what the erase log keeps can't be used (`ERASE_LOG_GAP`).

### 2.2 Taking a backup

- **Offline, as rehearsed:**
  1. `systemctl stop lexavault` on every server.
  2. The database, then the storage, then the key service.
  3. `systemctl start lexavault`.
- **The erase log on its own schedule:** a `lexavault-eraselog-backup.timer` example that runs hourly and is shipped
  switched off (question 8).
- **Online backup (not offered yet, question 7).** "The database first, then the storage" should be safe as things stand:
  - A file written after the dump has no record. It is removed later as `unrecorded-file`.
  - A file erased between the dump and the copy is in the erase log. The replay erases it again, or finds it already gone.
  - That reasoning must be rehearsed before it goes into the guide.

### 2.3 Restoring

1. `systemctl stop lexavault` on every server. Keep the sources from sending.
2. **The key service**, only if it was lost: a new Vault, then `vault operator raft snapshot restore -force`, then unseal
   with the old Vault's keys.
3. **The database**:
   - roles first, then set the app user's password;
   - then `pg_restore --exit-on-error --single-transaction` into an empty database of the same name.
4. **The storage**:
   - `rsync -aHAX --numeric-ids --delete <backup>/<date>/storage/ /var/lib/lexavault/storage/`;
   - then `chown -R lexavault:lexavault` and `chmod 0700` on the folder.
5. **The erase log**:
   - Check that it is mounted and current (`findmnt`, and the newest file's time).
   - It is **never** restored from the database's backup.
   - If it was lost itself, restore its own newest backup.
6. **Check the files against the database**: `stored_files` (`storage_key`, `ciphertext_sha256`) against
   `sha256sum`, which prints in lower case. No file may be missing or different.
7. **The replay, before any work:** `systemctl start lexavault-erase-replay`.
   - The unit runs the package's `lexavault.jar` with `--erase-replay` (what `Invoke-LexaVault-EraseReplay.sh` runs), as
     `lexavault`, with the same `EnvironmentFile`, settings and sandbox as the service.
   - It can't start while LexaVault runs, and LexaVault can't start while it runs (built in step 2: an `ExecStartPre=+`
     check in both units, not `Conflicts=`, which would stop the running one instead of refusing).
   - Its result must say `Erase replay done and verified`, with exit 0 (`systemctl status`, or `journalctl -u`).
   - If it does not, fix the cause it names and run it again. Running it again is safe.
8. Wait 30 seconds (`ERASE_LOG.md`, step 5). Then `systemctl start lexavault`.
9. Verify as `backup-and-restore.md` section 5 says, then let the sources send.

Starting too early breaks nothing: new work is refused with LV-SYS-013. Stop the server and go on with step 7.

### 2.4 Rehearsal on Linux

- Make `restore-rehearsal.mjs` work on both systems:
  - rsync on Linux, robocopy on Windows;
  - the `.sh` replay on Linux, the `.ps1` on Windows.
- Run it on `ubuntu-24.04` every month next to the install proof, with the same throwaway containers. The runner has Docker.
- The Linux lines in `backup-and-restore.md` then say "rehearsed", or they keep saying what was not.

## 3. Load test plan

### 3.1 What is tested

| Stage | What | Where | AI |
|---|---|---|---|
| L1 | The steps that don't use the AI (reading text, redacting, exporting), the queue, memory, database connections, and a queue of 40,000 documents | The laptop, or a CI runner | Stand-in (`load-run.mjs`) |
| L2 | Capacity of one server with the real models, one GPU: pages per hour by document mix (sizing guide section 4, on server hardware) | A rented GPU machine | Real |
| L3 | Two LexaVault servers and two AI servers, text and vision on a GPU each: what each one adds | The same | Real |
| L4 | Soak: 8 hours at 70% of the L2 capacity, then 24 hours once before a release | The same | Real |
| L5 | Peak: 150% of capacity for 1 hour, then the drain | The same | Real |
| L6 | Failures under load: one server killed, the AI server down for 5 min, the key service sealed for 5 min, a database restart, the erase-log share gone, the reading service stopped | L1 setup first, then real | Both |

### 3.2 The made-up documents

All are invented, with no real customer document and no virus test file. One fixed **load mix**, versioned, with a SHA-256
list, built from the sets that exist:

- `test-tools/finset` (the financial pack, task 0321) and `test-tools/idset` (ID copies).
- The synthetic test files `owner-files` uses, including its `long` folder.
- The 60-page loan package of task 0033: 56 typed pages, one form, one ID copy, one check, one fax.
- `load-run.mjs`'s generated one-page documents, every second one a picture that needs OCR.

The mix, by pages:

- 70% typed, 20% scanned (OCR), 10% for the vision model (forms, IDs, checks, faxes, handwriting).
- By size: 40% 1 to 5 pages, 40% 10 to 60 pages, 20% 100 to 300 pages.

Each document has an **answer list** of its made-up values (`test-tools/no-redacted-values` already makes such files).

**Provenance first (design chat 21 Dec 05:00, D-052).** Before a document goes into the mix, its synthetic origin (the
task or README that made it) is recorded in the mix manifest, beside its SHA-256. Anything without a documented
synthetic origin stays out. This holds for every source above, `owner-files` and its `long` folder included.

### 3.3 How much

- **L2 and L3:**
  - one case at a time, then 2, 4, 8 and 16 at once, 30 minutes each, so the curve shows where the gain stops;
  - one row group per hardware type, as in the sizing guide.
- **L4 and L5:** sized to a reference customer (question 10).
  - Proposed: 20,000 pages a working day, with peaks of 3 times the hourly average.
  - That is about the low end of the laptop's row B (27,000 to 37,500 pages in 8 hours).
- **L1:** 40,000 documents in the queue (sizing guide section 7, item 8). The runs so far reached 4,000.

### 3.4 Pass marks

| Mark | Pass |
|---|---|
| Nothing lost | Every case ends where it should: exported, in review, or refused with its code. 0 lost, 0 exported twice |
| Nothing leaked | Every delivered file passed the product's final check. 0 answer-list values in the delivered files' text layer or OCR. A sample is looked at by eye: the design chat's marks are the result, and the scripts only point |
| Throughput | L2 is measured, with no pass mark, and becomes the sizing guide's row. L4 holds the reference load with the queue not growing hour on hour |
| Waiting time | At 70% load, a 10-page typed document's time from intake to export (95th percentile) is at most 2 times its time with nothing else running |
| Time left | The queue's estimate is within 20% at a quarter and half way through the drain (as in task 0078). After L5 the drain ends within the estimate plus 20% |
| Memory | Under the limit set. Over 8 hours, the heap after a collection in the last hour is within 10% of the first hour's |
| Disk and database | Free disk always above 15%. Database connections below the pool. No statement hits its 120 s limit |
| Errors | No LV-SYS code other than the ones injected in L6 |
| Failures | After every L6 failure, all cases finish with no person stepping in. Nothing is erased without its erase-log entry |
| Clean after | The work folder is empty, there is no stored file without a record, and the erase log's entries match the erasures in the audit |

### 3.5 Tools and records

- Extend `load-run.mjs` and do not write a new tool. It gets:
  - the load mix and the answer lists;
  - several servers;
  - a real AI server;
  - the failure steps.
- The Windows `.ps1` performance scripts stay as they are, for Windows.
- One JSON record per run, next to the replay-gate records, with the build, the hardware, the mix's checksum and each mark.
  The report gives each mark as pass or fail, with its figure.

## 4. Questions (each with my recommendation)

1. **Which Linux?** Recommended: Ubuntu 24.04 LTS, proven in CI. The unit is also written to work on RHEL 9 (without
   `RestartSteps=`), but RHEL is not proven until a customer needs it.
2. **What form does the Linux package take?** Recommended: the package as it is now (a tarball) plus the install script,
   as on Windows. `.deb` and `.rpm` later.
3. **Where does the database password go?** Recommended: `/etc/lexavault/application.properties`, 0640 root:lexavault, the
   same as on Windows. systemd credentials (`LoadCredential=` with Spring's `configtree:`) can come later; they keep the
   password out of the process's environment too.
4. **Restart policy?** Recommended: `Restart=always`, because a server that ends by itself may exit with 0 on Linux. Every
   60 s, no limit.
5. **The key service sealed at the start.** *Decided: yes, check it in L6 first.* It has not been checked whether LexaVault then starts and waits, or does not
   start (and is restarted every 60 s). Recommended: check it in the L6 step first, then write it into the guide. No change
   unless it fails closed in a bad way.
6. **The erase log on the storage's file system.** Recommended: the install script refuses it, and the unit has
   `RequiresMountsFor=`. The database's disk can't be checked, so the guide says it.
7. **Online backup?** Recommended: not in the first Linux release. Rehearse "the database first, then the storage" in the
   Linux restore rehearsal first, then offer it.
8. **Ship the erase-log backup timer?** Recommended: as an example, switched off. The customer's backup tool should own it.
9. **Run the restore rehearsal on Linux in CI?** Recommended: yes, every month with the install proof.
10. **Reference customer for L4 and L5?** Recommended: 20,000 pages a day, peaks 3 times the hourly average. The owner
    knows the first customers' volumes; this figure is a placeholder until then.
11. **A rented GPU machine for L2 to L6?** That is spending, so it is the owner's decision. Recommended: one machine with one
    data-centre GPU, about one day, after L1 passes.
12. **The reading service on Linux?** Recommended: ship its unit with the others, with its proof after the LexaVault
    service's.
13. **The replay script's default jar** is the development build's path (`backend/securedoc-api/target/...`).
    Recommended: the one-shot unit sets `LEXAVAULT_JAR`. Changing the script's default to the package's `lexavault.jar`
    is a small code item later.

## 5. Order of work, once decided

1. The Linux service: the unit, the install and remove scripts, and the install proof step (1.7).
2. The restore rehearsal on Linux (2.4), and the Linux lines in `backup-and-restore.md`.
3. L1 with the load mix and the answer lists. Its proof runs without a GPU.
4. L2 to L6 on the rented machine, if question 11 is approved. The sizing guide gets server rows.

Platform-core 1.4.1, held for D-053. Nothing here depends on it.

**Decisions (design chat 21 Dec 05:00).** Q1 to Q9, Q12 and Q13 are as recommended. Q5: check it in L6 first. Q10 (the
reference volume) and Q11 (a rented GPU machine, money) go to the owner in the brief.

**Built in step 1, different from the draft unit in 1.4:** the working directory is `/var/lib/lexavault`, not
`/opt/lexavault/current`. The delivery folder, the telemetry file and the debug trace default to relative paths, and
`/opt` is read-only under `ProtectSystem=strict`. The unit also sets the log folder, the telemetry file, setup's file and
the AI settings file to the installation's own places.

**Built in step 2:** the replay unit `lexavault-erase-replay.service` (2.3 step 7). The draft's `Conflicts=` in 1.4 is
replaced by a check in both units that refuses a start while the other runs (`refuse-while-active.sh`).
