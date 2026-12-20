# P1-A: enterprise sweep of storage and encryption (read-only)

Phase 1, first item for A (design chat, 20 Dec 02:31). This is a read-only sweep of next `f36583b3`, so nothing in code is changed yet; fixes come after the design chat's yes. C gives a second look.

Paths: `inf/` = `backend/securedoc-infrastructure/src/main/java/com/securedoc/platform/infrastructure/`, `app/` = `backend/securedoc-application/src/main/java/com/securedoc/platform/application/`, `api/` = `backend/securedoc-api/src/main/java/com/securedoc/platform/api/`. PC = platform-core 1.3.0 (`backend/pom.xml:30`).

## Summary

The core is sound and fails closed:
- every stored file is encrypted, checked against its record before use, and refused if it differs;
- the key service, its outages and expired logins have clear codes;
- erasure is logged and replayed after a restore;
- the backup guide is complete.

The gaps are around the core: plain copies outside the work folder, no database TLS, plain file names in the database, a missing file that waits forever, one key for all entities, and no rewrap. There are 3 high, 11 medium and 12 low, listed in the findings tables (S24 is in section 8, S25 and S26 in section 9).

## 1. Keys

- **How files are encrypted:** AES-256-GCM in 64 KiB chunks, with a new data key per file from Vault Transit. The data key is wrapped by the customer's Transit key `customer-<hex>`.
  - Each chunk has a tag over format, customer, record, index and lengths, and a final record catches a cut file (PC `StreamCipher.java:24-27,75-77,104-109,187-209`).
  - The wrapped key, key version, size and SHA-256 are kept in `stored_files` (`inf/storage/StoredFileRecords.java:37-66`).
- **Where the keys are held:** the customer's own Vault, which the app reaches by AppRole (or a token file).
  - Plain http to Vault is refused except to localhost (PC `CryptoConfig.java:53`).
  - The settings come from `PLATFORM_CRYPTO_VAULT_*` (`docs/install/KEY_SERVICE.md:16-22`).
  - The app never sees the wrapping key.
- **One key per installation:** the customer id is `platform.licensing.tenant-id` (PC `CryptoAutoConfiguration.java:46`). Entities share it, and `retrieve` never compares a record's entity (`inf/storage/LocalFileStorageAdapter.java:91-102`).
- **Rotation:** the wrapping key can rotate and old files still open (`KEY_SERVICE.md:56-59`). The library offers `rewrap` (PC `StreamCipher.java:219-227`), but LexaVault never calls it. The policy is "keep old key versions as long as documents are kept".
- **Customer-held key:** the keys already sit in the customer's own Vault, and exit destroys the key (`docs/install/OFFBOARDING.md`). There is no cloud KMS or HSM option and no key per entity.

## 2. Work and scratch files

- **Stored files** (`LocalFileStorageAdapter.java:123-143`) are never plain outside a LOCAL development build. In that build the log says `DEVELOPMENT_ONLY_PLAIN_FILES` (`api/protection/FileProtectionConfig.java:39-46`); a production build refuses to start without the key service.
- **Upload, scanner and polling copies** are sealed by `SealedWorkFile`: AES-CTR with the key in memory only, wiped and deleted on close (`inf/pdf/SealedWorkFile.java:41-94`).
- **Plain work copies:**
  - PDFBox scratch (`PdfBoxTempFileSupport.java:22-59`);
  - decrypted password PDFs (`PdfBoxDecryptionAdapter.java:37-44`);
  - OCR page images and output (`TesseractOcrAdapter.java:219-339`, deleted in `finally`);
  - Tomcat upload parts.
  - All of these sit in the work folder: owner-only, emptied at start, and swept every 15 min of anything older than 12 h (`inf/pdf/WorkFolder.java:149-157`, `api/config/WorkFolderConfig.java:59-100`).
- **Outside the work folder:** `inf/redaction/TesseractTurnedLines.java:57,87` uses `Files.createTempDirectory` in the OS temp folder. It writes a plain page image and the page's OCR text there, and its cleanup ignores every error (`:181-189`). It runs by default: turned-text reading is on (`DetectionSettings.TURNED_TEXT_DEFAULT = "true"`).
- **Debug trace** (page text, values): it can only run with the `local` profile, and any other profile refuses to start (`api/debug/DebugTraceSetup.java:50-54`).

## 3. Crash mid-write, retry, full disk, two at once

- **Write:**
  - Stored files are written straight to their final name, with no temp-and-rename and no fsync (`inf/storage/FileEncryption.java:51-69`).
  - A failure deletes the partial file, but a killed process leaves it.
  - The record is saved after the file; if the record fails, the file is deleted (`LocalFileStorageAdapter.java:133-138`).
  - A file cut by a crash is refused on read by size and SHA-256 (`FileEncryption.java:80-82`).
- **Staged steps:**
  - Results are saved only under the job's claim token (`JdbcPipelineJobRepository.java:35-37,209,233`).
  - Files of a result that was not saved are deleted (`StagedProcessingService.java:700-729,1077-1085`).
  - Orphaned work is dispatched again, at most 3 attempts, then marked exhausted (`PackageProcessingRecoveryService.java:85-95`).
- **Files without a record** are erased after 24 h by `UnrecordedFileSweepAdapter`, but only for the kinds at `:46-48`. Originals, case instructions, released values and Find parts and results are never swept.
- **Records without a file:** nothing looks for them. A read throws a retryable `STORAGE_IO` (`LocalFileStorageAdapter.java:99-100`), which starts a server-wide storage outage. The outage probe `ready()` only checks that the folder exists and is writable (`:174-183`), so the job waits without using an attempt, again and again.
- **Full disk:**
  - Intake stops below 10 % free (`IntakeSpaceGate.java:73-77`, `LV-INT-027`).
  - Health warns at 90 % used and fails at 95 % (`ProcessingStorageCheck.java:57`).
  - Both measure only the storage roots (`IntakeGateConfig.java:35-41`). The work folder and the OS temp folder are not measured.
- **Two at once:**
  - Local storage is refused with more than one node (`LocalFileStorageAdapter.java:185-198`).
  - Each node has its own work folder.
  - Storage keys carry a new UUID.
  - Case state uses `@Version`, conditional updates, fencing tokens and advisory locks for run-once jobs (`api/platform/RunOnce.java:26-27`).
  - `@Scheduled` notices run on every node; that they are sent only once is not proven in code.
- **Database timeouts:** there is no `statement_timeout`, socket timeout or `idle_in_transaction_session_timeout`. Hikari is left at its defaults (`backend/securedoc-api/src/main/resources/application.yml:31-34`).

## 4. Erase and proof

- **One transaction** with the erase-log position marks the artifacts deleted and deletes the `stored_files` rows, which are the wrapped keys (`StoredFileErasure.java:103-138,413-435`). For a case, it also erases the instructions, the findings' value fingerprints and the page readings (`:92-193`).
- **Proof:** one `FILES_ERASED` audit row per erasure, with the erase-log sequence and safe to repeat (`:222-248`). A restore is detected (`ERASE_REPLAY_REQUIRED`) and replayed with `scripts/Invoke-LexaVault-EraseReplay.*`.
- **Delete, not overwrite:** deleting the wrapped key makes the file's data key unrecoverable from LexaVault. But database backups still hold the wrapped keys while the master key lives, so a file truly goes once its backups expire.
- **Not logged as erasure:** deletes through `StoragePort.delete` (staged steps, page batches, case instructions) leave no audit row and are not replayed after a restore (map 07 #8).

## 5. Backup and restore

`docs/install/backup-and-restore.md` covers the database, storage, erase log, a Vault snapshot with its unseal keys kept apart, config and licence. It has exact commands, a database-to-file check, and failure cases. A restore rehearsal exists (`test-tools/restore-rehearsal/`). Its limits:
- **Offline only:** a backup while running is "not rehearsed" (`:31`).
- **Storage-only restore:** "LexaVault notices nothing" (`:114`); the database-to-file check is a manual psql step.
- **Backups not protected:** they are not required to be encrypted. A `pg_dump` holds file names and audit.
- **Not in CI:** the rehearsal is not run in CI, and Linux and cross-release restores are not rehearsed.

## 6. Database encryption and secrets

- **No TLS to PostgreSQL** anywhere: no `sslmode` in yml, docs or scripts. The install example is a plain `jdbc:postgresql://dbhost:5432/lexavault` (`docs/install/INSTALL.md:76`).
- **Encryption at rest** of the database is left to IT and not stated as a requirement (`KEY_SERVICE.md:39`: "not covered").
- **Sensitive values are never plain:** case fields are sealed with an HMAC fingerprint, findings hold a keyed fingerprint only, and instructions live in an encrypted file. Secrets are references only (`env:` / `file:`, `AppSecretResolver.java:23-90`). The PDF password stays in memory and is wiped.
- **Plain columns that can carry personal data:** `documents.file_name`, `external_intake_documents.original_file_name`, the export and delivery `file_name`s, `document_packages.source_reference` and `metadata_json`, and the `display_value` of case fields not marked sensitive (`docs/data/DATA-DICTIONARY.md:638,709,768,876,1002`).
- **Database password** is plain in `config\application.properties`, protected by file rights only (`INSTALL.md:137-138`).

## 7. Wrong setting, expired credential, timeout: does IT see why?

- **Fails the start:** no key service in production (`FileProtectionConfig.java:23-33`), a bad Vault setting (PC `CryptoConfig.java:42-105`), database, storage, debug outside local. A refused start logs `LV_STARTUP_FAILED code=…` (`docs/install/MONITORING.md:5-15`).
- **Starts and waits** with a critical notice and health DOWN: the key service down at boot, or the erase log missing.
- **Key service:**
  - Down, TLS or sealed gives `KEY_SERVICE_UNAVAILABLE` (LV-SYS-010, retryable); refused gives LV-SYS-011; a changed file gives LV-SYS-012 (`FileEncryption.java:107-127`).
  - The notice is `system.key-service-down`.
  - An expired login is retried once, then refused (PC `VaultClient.java:174-187`).
- **Not seen at start:** a missing AI link or model falls back to "not configured" (`api/config/roles/AssistantConfig.java:280-281`), with warm-up off and the model check not required. It shows only on the first case.
- **Polling source:** a refused login (401/403) gets the same code as an outage (`HttpPollingSourceAdapter.java:100,117,313`), so IT can't tell them apart and it keeps retrying.
- **Rewrap or mount change:** a missing key (`CRYPTO_KEY_MISSING`) is reported as LV-SYS-011 "retryable", which points IT the wrong way.
- **Health detail:** the key service's raw message (PC `KeyServiceHealthIndicator.java:29`). Details are off by default (`application.yml:62`).

## 8. Secrets and certificates (the plan's "keys and secrets" row)

- **Secret store:** every secret the app sends anywhere (mail, proxy, link key, integration credentials, keystore passwords) is a reference, never a value.
  - The reference is `env:LEXAVAULT_SECRET_...` or `file:LEXAVAULT_SECRET_...` in `securedoc.secrets.directory`.
  - The name says whose it is: the installation's, or one entity's. An entity's IT Admin can name only that entity's secrets (`api/notifications/AppSecretResolver.java:23-90`).
  - It is read at each use, so a changed value needs no restart. A mounted file is followed to its current version.
  - There is no secret-store backend such as Vault KV, a cloud secret manager, or the Windows credential store. On a Windows service install, secrets are environment variables or plain files, protected only by OS rights.
- **Client certificates** (outbound HTTPS with a client certificate):
  - Kept as versions with valid-from and valid-to dates (`inf/certificates/JdbcClientCertificateStore.java:38,223`).
  - Warned before they expire (`ConnectionCertificates.expiring`, `inf/certificates/ConnectionCertificates.java:253`).
  - Refused once expired (`INT_CREDENTIAL_EXPIRED`, `:62,311`), and checked over TLS 1.3 (`:151`).
  - Delivery and intake use them, so C's delivery sweep looks at them in depth.
- **The app's own HTTPS certificate and trust store** are set by the install kit: a front proxy, and `-TrustStore` for a private authority (`docs/install/ONE-MACHINE.md:29,112-114`). This is B's install area.

| # | Sev | Finding | Evidence | Suggested fix |
|---|---|---|---|---|
| S24 | low | No secret-store backend: secrets are environment variables or files only, which is weak on a Windows service install. | `AppSecretResolver.java:23-90` | An optional `vault:` reference read from the same Vault the key service uses (KV v2), by the same rules of whose secret it is; S20's database password could use it too |

## 9. Failover and disaster recovery (the plan's "resilience" row, next to backup and restore)

- **Several API servers:**
  - They share one database and one shared file storage (`SHARED_FILESYSTEM`).
  - Local storage refuses more than one active server (`inf/storage/LocalFileStorageAdapter.java:185-198`).
  - Work is spread by database job claims and leases (`docs/install/CLUSTER.md:17-29`).
  - Rolling patches and rollbacks are documented (`CLUSTER.md` section 5).
  - So the app tier has no single server it depends on.
- **Database:** one PostgreSQL. Nothing in the install guides or settings covers a standby, replication, a failover address, or what LexaVault does during a failover:
  - no multi-host JDBC URL with `targetServerType=primary`;
  - no rehearsal of transactions or claims that are in flight when the primary changes.
  - The database is therefore a single point of failure.
- **Key service:** one Vault. The guides cover a raft snapshot for backup (`backup-and-restore.md:38,56`), but not Vault's own high availability. While Vault is down, nothing can be read or written: LV-SYS-010, health DOWN, work waits (section 7).
- **Disaster recovery:**
  - The backup guide restores onto a machine with the same layout.
  - There is no runbook for losing the site: rebuilding on new servers with a new database and Vault from the backups.
  - No recovery point or recovery time objective is stated.
  - The order of restoring Vault, the database, storage and the erase replay is written only for the same site.

| # | Sev | Finding | Evidence | Suggested fix |
|---|---|---|---|---|
| S25 | medium | The database is a single point of failure: no standby or failover guidance, and failover behaviour (in-flight transactions, claims and leases on a new primary) is not rehearsed. | No `targetServerType` or failover text in `docs/install`, `install` or settings; `CLUSTER.md:17` | Document a primary-and-standby setup with a multi-host URL (`targetServerType=primary`); rehearse a failover on throwaway containers (claims, leases, erase log); state what the app does meanwhile (work waits, codes) |
| S26 | medium | No disaster recovery runbook: no site-loss procedure, no RPO or RTO, and the key service's own HA is not covered. | `backup-and-restore.md` (same-site restore only); `KEY_SERVICE.md` (no HA) | A DR runbook: rebuild order (Vault from snapshot with unseal keys, database, storage, erase replay, checks), target RPO and RTO per backup schedule, a yearly rehearsal; point to Vault's own HA guide |

## Findings (severity, evidence, suggested fix)

| # | Sev | Finding | Evidence | Suggested fix |
|---|---|---|---|---|
| S1 | high | Turned-text reading writes a plain page image and its OCR text to the OS temp folder: outside the owner-only work folder and its sweeps, with errors ignored. On by default. | `TesseractTurnedLines.java:57,87,181-189`; `TURNED_TEXT_DEFAULT = "true"` | Use `WorkFolder.newDirectory(...)` like every other reader; log `TEMP_FILE_DELETE_FAILED` |
| S2 | high | No TLS to PostgreSQL: file names, case data and audit cross the network in clear when the database is remote. | No `sslmode` in repo; `INSTALL.md:76` | Install requires `sslmode=verify-full`; startup refuses a non-TLS remote database (IT can override for localhost). Needs the one-machine kit to accept `?sslmode=` (B's area) |
| S3 | high | A record whose file is missing (or a full disk) is a retryable storage outage that never ends: the job waits forever and staged work pauses over and over. | `LocalFileStorageAdapter.java:99-100,174-183`; `StagedProcessingService.java:1347-1363` | A missing file is `STORED_FILE_REFUSED` (not retryable, the case fails clearly); `ready()` also checks free space |
| S4 | medium | One wrapping key for all entities: entities can't be erased by key one at a time; a read never compares the record's entity. | `FileEncryption.java:30`; PC `CryptoAutoConfiguration.java:46`; `LocalFileStorageAdapter.java:91-102` | QUESTION below. At least: refuse a record whose entity differs from the case's |
| S5 | medium | No rewrap: after a key compromise, raising the minimum key version makes old files unreadable. | `KEY_SERVICE.md:58-59`; no caller of `StreamCipher.rewrap` | An IT-run rewrap job over `stored_files` (audit, resumable) |
| S6 | medium | Plain personal data in database columns (file names, source folder paths, non-sensitive field values), and database encryption at rest not required. | `DATA-DICTIONARY.md:638,709,768,876,1002` | QUESTION below. Seal file names (keyed hash for search), and state encryption at rest as an install requirement |
| S7 | medium | No statement or socket timeout: a hung query or network split holds a connection and a worker forever. | `application.yml:31-34` | `statement_timeout`, `idle_in_transaction_session_timeout`, socket timeout for the app role |
| S8 | medium | The sweep of files without a record skips originals, case instructions, released values and Find parts and results: a crash between write and commit leaves them forever. | `UnrecordedFileSweepAdapter.java:46-48` | Sweep every kind, checking the owning row's age |
| S9 | medium | Free space is measured only on storage roots; the work folder and OS temp are not. | `IntakeGateConfig.java:35-41` | Add the work folder to the intake gate and health check; count a folder intake batch (each file copied into the work folder) against it too |
| S10 | medium | A storage-only restore goes unnoticed; the database-to-file check is manual. | `backup-and-restore.md:93,114` | A Support check (and an optional startup check) comparing `stored_files` with the disk |
| S11 | medium | Backups are offline only, and not required to be encrypted. | `backup-and-restore.md:31,127` | Rehearse an online snapshot (database first, then storage, then replay); require encrypted backups |
| S12 | medium | A missing AI setting shows only on the first case. | `AssistantConfig.java:280-281`; `application.yml:216` | Production profile: model check required, or a CRITICAL startup line |
| S13 | low | A file damaged after the hash check (during streaming) surfaces as a plain IOException, not LV-SYS-012. | `DecryptingInputStream.java:107` | Map a `CryptoException` cause to `STORED_FILE_REFUSED` |
| S14 | low | `SealedWorkFile` is CTR with no tag; rewriting the file reuses the key and IV. | `SealedWorkFile.java:57-66,94` | A new IV on every `openOutput` (or GCM). Not exposed today: each sealed copy is written once |
| S15 | low | The envelope names `vault-transit` but not the mount or prefix; changing either reports a missing key as "retryable". | PC `StreamCipher.java:241`; `FileEncryption.java:120,125` | Missing key is not retryable, with its own code. Wider: `keyService()` marks every key-service failure retryable, so `KEY_SERVICE_REFUSED` (LV-SYS-011) is retryable too (`FileEncryption.java:126`); only an outage should be |
| S16 | low | Stored files are written in place, with no fsync or rename. | `FileEncryption.java:53` | Write `<key>.part`, fsync, atomic move |
| S17 | low | Deletes through `StoragePort.delete` leave no audit and are not replayed after a restore. | map 07 #8 | Route them through `ErasurePort` |
| S18 | low | Erasure deletes; wrapped keys and ciphertext live on in backups until they expire. | `StoredFileErasure.java:413-435` | State backup retention as part of erasure in the install guide |
| S19 | low | A polling login refusal gets the same code as an outage, and keeps retrying. | `HttpPollingSourceAdapter.java:100,117,313` | `POLL_AUTH_REFUSED` code and notice |
| S20 | low | Database password plain in `config\application.properties`. | `INSTALL.md:137-138` | Accept an `env:`/`file:` reference, as for the other secrets; document the file rights |
| S21 | low | The 12 h age sweep also clears other nodes' work folders, which a step longer than 12 h would lose. | `WorkFolderConfig.java:73-79` | Sweep another node's folder only when that node is gone |
| S22 | low | Scheduled notices run on every node; that each is sent only once is not proven in code. | `OperationalNotices` `@Scheduled` | A two-node test that each is sent once |
| S23 | low | No alert when a run-once job never runs, or deletions are overdue. | `RunOnce.java:58`; map 07 #3 | A staleness notice per run-once job |

## Questions for the design chat

1. **(S4) A key per entity?** Today an installation (one customer) has one wrapping key for all its entities. A key per entity would let one entity be erased, or leave, by key, and would keep each entity's files apart. It needs `CustomerId` per entity and one more Transit key per entity. My recommendation: yes, in Phase 1, with a check that a record's entity matches its case.
2. **(S6) Plain file names in the database:** seal them (a keyed hash for search, a sealed copy for display), or state database encryption at rest and TLS as an install requirement? My recommendation: both. The requirement now (docs and a startup check for TLS), and sealing as a fix item.
3. **Order of fixes after your yes.** My recommendation:
   - S1, S3 and S2 first;
   - then S7, S8, S9 and S10;
   - then S5 and S4;
   - the rest as small items.

## C's look (02:41)

No musts against the report. C checked S1, S2 and S3 and sampled S7, S8 and S15 in code: all right. C also grepped main code for other plain temp files outside the work folder and found none.
- **Should:** a folder intake now copies each file into the work folder, so S9 grows with it. The S9 fix should count the folder batch against the work folder too. Taken into S9.
- **Notes:**
  - S15 is wider than a missing key: every key-service refusal is marked retryable. Taken into S15.
  - S14 is not exposed today, because each sealed copy is written once. Taken into S14.
  - S2 needs B's one-machine kit to accept `?sslmode=`. Taken into S2.
- C agrees with the order S1, S3, S2.

## How this was checked

Read-only: code at `f36583b3`, the maps (07, 10, 11, 12, 16), the install docs and the data dictionary, and platform-core 1.3.0's crypto source. Each high and medium finding was checked in code by A. Nothing was built or run, and no database, container or Vault was touched.

No other product's name or behaviour in code.
