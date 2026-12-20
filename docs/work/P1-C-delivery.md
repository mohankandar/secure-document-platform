# P1-C: enterprise sweep of delivery (read-only)

Phase 1, session C, after the integration inventory (design chat, 20 Dec 02:31; C's areas in the execution order:
intake, delivery, access, support). Read-only: nothing was changed, built or run. Base: next `f36583b3`. Second look:
A or B. Fixes come in rounds, only after the design chat's yes.

**Checklist** (BUILD-PLAN "Enterprise sweep"): crash, retry, timeout, full disk, wrong setting, malicious input, two at
once, expired credential; fails closed; IT can see why.

**Method.** Two reviewers read the code side by side: one the main delivery (export jobs, the export folder, the
document store over HTTPS, the delivery key, the hold gate), the other the splits and the connection set-up (split file
share and HTTPS, split copies to the store, saving and testing a connection, the address rule, client certificates).
C then checked every must, and the shoulds marked (checked), against the code at the lines named. A **must** can
deliver wrongly, twice, to the wrong place, lose a file without anyone told, or undo an IT decision; a **should** is a
gap to close in Phase 1; a **note** is a fact with no action yet.

Paths: `app/`, `inf/`, `api/` are the application, infrastructure and API source roots
(`backend/securedoc-*/src/main/java/com/securedoc/platform/<module>/`).

This report changes no code, so there is no other product's name or behaviour in code.

**Not provable in this repo.** The main document store's calls (connect and read timeouts, response size limit,
redirects, TLS and host name checks, token caching) run in platform-core's call engine. This repo only states those
rules (`api/identity/OutboundRulesConfig.java:22-29`); the sweep did not check the library.

## Summary

| Area | State | Musts |
|---|---|---|
| Main export jobs: claims, retries, pause per destination, Send again | built, with gaps | 0 |
| Connection record during a delivery | gap | 1 |
| Export folder (staging, one rename, never replaces) | built | 0 |
| Document store over HTTPS (profiles, sign-in kinds, same ids on every try) | built | 0 |
| Hold gate | built | 0 |
| Split creation and its job | gap | 1 |
| Split over HTTPS | built, with gaps | 1 |
| Split file share | built, with gaps | 0 |
| Split copies to the document store | gap | 1 |
| Saving and testing a connection, address rule | built, with gaps | 0 |
| Client certificates | built | 0 |
| Notices to IT | built (map 06 out of date) | 0 |

## Musts

1. **A delivery writes back the connection as it read it, undoing IT's change.** The document store adapter reads the
   connection once (`inf/delivery/ProfileDestinationDeliveryAdapter.java:122`) and saves the whole record after the
   send, on success (:129) and on failure (:145). The save writes every column: `enabled`, `endpoint`, `allowedHosts`,
   `secretReference`, the destination settings (`inf/persistence/adapter/JpaIntegrationConnectionRepositoryAdapter.java:81-121`).
   `IntegrationConnectionEntity` has no `@Version`. If IT disables a destination or changes its address or secret while
   a case is sending (a send can last up to the connection's read timeout per call, and many calls), the old values
   come back when the send ends, and the next case goes to the old place. *Two at once, wrong setting; does not fail
   closed.* Fix: save only the health columns (one `UPDATE … SET health_status, last_* WHERE id = ?`), and add a
   version to the connection so any other stale save is refused. The split path saves the connection the same way
   (`app/.../routing/service/DerivedDeliveryService.java:154,165,169,176`): same fix. A's look (20 Dec 03:16) found the same stale save on intake: a polling run saves the source it read at
   its start (`app/intake/polling/PollingIntakeService.java:167,174,246,251,265` through
   `IntegrationConnectionService.java:256-266`). The fix belongs in the repository's save, so it closes every path.
2. **A non-Latin-1 file name or marker sends nothing to an HTTP split destination, and the split can then never be
   sent.** The split's file name keeps the original name as it came (`app/routing/service/DerivedRoutingService.java:252`,
   only the destination label is cleaned). It goes into `X-Original-File-Name`, and the marker into `X-Routing-Marker`,
   through `safeHeader`, which replaces only CR and LF (`inf/routing/DerivedDestinationDeliveryAdapter.java:55,59,231`).
   The JDK refuses a header value with a character above 255 (inferred from the JDK, no test in the repo uses one). The
   attempt row is already saved (`DerivedDeliveryService.java:144-145`), so the IllegalArgumentException lands in the
   "unexpected failure" catch and the split becomes UNCONFIRMED (:172-179): LV-DLV-017, "may have arrived". It went
   nowhere, but no automatic path sends an UNCONFIRMED split again; IT can only mark it "the destination has it" or
   "sent by hand". A Cyrillic, Greek, Chinese or Arabic file name is enough. *Malicious input (or just a customer's
   file name); fails closed, but the split is lost.* Fix: encode header values (RFC 5987 `filename*`, or ASCII with a
   percent-encoded copy), and build the request before `startAttempt`, so a failure to build it is a clear "not sent".
3. **A crash after a split is recorded but before its job is queued leaves it waiting for ever.** The split row is
   saved (`DerivedRoutingService.java:196`) and its job queued later (:203), with no transaction around both. A rerun
   skips every split that already has a row (:180), so the job is never queued. Only the daily report counts it, as
   "retrying"; no notice is raised and the stuck count does not see it. *Crash; a file is not delivered and nobody is
   told.* Fix: at :180, when the existing row is PENDING or RETRY_PENDING, queue its job again (the queue already
   ignores a second request, `ExportJobQueue.java:72`).
4. **The purge can delete a split's stored copy while its send to the document store is still open.** The purge guard
   for split copies waits only for open `SPLIT_EXPORT` jobs (`inf/pipeline/JdbcExportRetentionRepository.java:55-58`),
   not for `SPLIT_STORE_EXPORT`. The keep time can be as short as 1 hour, while the store's retries run for about 17
   hours. Once the copy is gone, the store export throws NotFound for it (`app/export/service/SplitStoreExportService.java:122-123`),
   and because a case's splits go to the store in one batch, one missing copy blocks all the others. *Retry; splits
   stop failing one by one, and the store never gets them.* Fix: add the open `SPLIT_STORE_EXPORT` job of the same case
   and cycle to the guard, and leave a split whose copy is missing out of the batch with its own code.

## Shoulds

**Main delivery**
- (checked) **Send again runs without renewing its claim.** `resend` claims the job with the 120 s lease and sends in
  the request thread (`app/pipeline/ExportJobService.java:385-395`); only the workers renew (`api/processing/ExportJobWorkers.java:130-146`).
  A send longer than the lease lets the claim sweep put the job back to READY, and a worker sends it while the person's
  send still runs. The fixed ids keep the store from keeping it twice if it honours them. *Two at once.* Fix: let Send
  again queue the job, as Resend all does.
- **A worker that loses its claim keeps sending.** A failed renewal is only logged (`ExportJobWorkers.java:134-139`),
  and `run` checks the claim once, before sending (`ExportJobService.java:193`). Stale results are thrown away (:942),
  but the documents still go out. *Two at once.* Fix: check the claim before each document and stop when it is lost.
- (checked) **"Wait and ask again" has no limit and never reaches IT.** A rate-limited answer uses no attempt
  (`ExportJobService.java:965-973`), and the store's "accepted, check later" is treated the same
  (`ProfileDestinationDeliveryAdapter.java:335-340`). The stuck count sees only NEEDS_IT jobs
  (`api/notifications/StoredNotices.java:157-160`). A destination that answers that way for ever keeps the case for
  ever, untold. *Retry; IT can see why.* Fix: a cap on the total wait, then NEEDS_IT with its own code.
- (checked) **The OAuth token address is not checked like the destination.** Only the endpoint goes through
  `OutboundAddressRule` (`inf/delivery/DestinationProfiles.java:209`); `tokenAddress` is only length-checked
  (`securedoc-domain/.../integration/DestinationSettings.java:55`) and used as given (`DestinationProfiles.java:313`),
  so the client secret can go to a host outside the connection's allowed list. *Malicious input, wrong setting.* Fix:
  check it with the same rule on save and at each send.
- **A full disk in the export folder reads as "destination unreachable".** Any IOException is DELIVERY_IO, LV-DLV-001
  (`inf/delivery/LocalFolderDeliveryAdapter.java:198-199`); the folder check writes 2 bytes (:82). *Full disk; IT can
  see why.* Fix: its own code for "no space", and a free-space check against the batch.
- **The export folder neither checks the SHA-256 of what it wrote nor forces it to disk before the rename**
  (`LocalFolderDeliveryAdapter.java:145-153`; the store path does refuse a copy with no SHA-256). After a power cut a
  renamed folder can hold a cut file (inferred). *Crash.* Fix: hash while copying, compare, force file and folder.

**Splits**
- **The address is resolved twice: once by the check, once by the connection.** (`DerivedDestinationDeliveryAdapter.java:198`,
  then the JDK client at :207; also the HEAD test and the presence check.) A name that changes in between (DNS
  rebinding) reaches an address the rule refused. Fix: connect to the checked address, or send through platform-core's
  call engine as the main path does.
- (checked) **Azure's WireServer address is refused only in the connection test.** `OutboundAddressGuard` lists
  168.63.129.16 (`app/integration/OutboundAddressGuard.java:29-30`); the delivery rule's `metadata` does not
  (`app/integration/OutboundAddressRule.java:108-119`). Fix: one shared list.
- **The split's HTTPS answer is read whole into memory with no deadline past the headers** (`BodyHandlers.ofString`,
  `DerivedDestinationDeliveryAdapter.java:71`). A slow or huge answer holds the worker past its claim. Fix: a size cap
  and an overall deadline.
- **The presence check ignores the client certificate** (it calls `client.send`, :104, not `clientFor(c)`): on a
  certificate-only connection every "maybe received" goes to IT. Fix: `clientFor(c)`.
- (checked) **IT can point a split file share at any folder the server can write.** The path rule covers watched
  folders only (`app/integration/IntegrationConnectionService.java:451-458`); the split share takes any path and
  creates it (`DerivedDestinationDeliveryAdapter.java:148,203`). On a server shared by entities that includes another
  entity's folders and the secret folder. *Wrong setting, malicious input.* Fix: the allowed-bases rule for FILE_SHARE
  too.
- **The split file share replaces a file of the same name, and leaves `derived-*.tmp` in the destination folder after
  a crash** (:149, :158-159), where a watcher may pick it up. Fix: a staging subfolder or hidden name; no
  REPLACE_EXISTING.
- **IT's technical retry of a split runs outside the job, and the split row has no version** (`api/routing/DerivedDeliveryController.java:44`).
  The unique attempt key stops most double sends; a narrow race remains (inferred). Fix: a version on
  `derived_deliveries`.

**Certificates**
- Nothing checks who can read a keystore file, only that it is inside the secret folder
  (`inf/certificates/ConnectionCertificates.java:281-284`).
- At 64 certificates the client cache closes every client, including one in use (:139-142); that call then fails as
  "unavailable" and is retried (inferred).

## Notes

- A failed health save after a finished delivery turns it into SYS-001 (`ProfileDestinationDeliveryAdapter.java:129`,
  caught in `PackageDocumentExportService.java:206-214`); the next try sends nothing and completes. Must 1's fix (save
  the health columns only) makes this smaller too.
- Send again claims straight from WAITING_FOR_YOU, bypassing a paused or slowed destination
  (`ExportJobService.java:385`).
- The certificate test checks the address at its caller only (`ClientCertificateService.java:90`), like the split
  path's double resolve.
- Map 06 still lists "IT gets a notification when a destination pauses" as to build, but `DESTINATION_PAUSED` and
  `CERTIFICATE_EXPIRING` exist (`api/notifications/LexaVaultEvents.java:30,48`). The map is out of date there.
- RECONCILED and UNCONFIRMED split copies are not purged by the per-destination keep time (that query takes DELIVERED
  only, `JdbcExportRetentionRepository.java:51`); they stay until the case is purged (inferred).
- There is no test for `RoutingRuleService` or `DerivedConnectionTestService`.

## Built and proven (kept as is)

- **Hold gate:** checked before each batch and again as each document is opened; a hold that can't be read refuses the
  send; in the export folder a refusal deletes the staging (`app/lifecycle/hold/HeldSendGate.java:43-58,131-149`).
  Tests: `HeldSendGateTest`, `EverySendPassesTheHoldGateTest`, `DeliveryHoldExportTest`.
- **Same ids on every try:** fixed per entity, case and cycle, with unique keys; documents in a fixed order, progress
  saved after each call; progress from another connection, address or profile stops with LV-DLV-016
  (`securedoc-domain/.../delivery/DeliverySubmission.java:78-87`). Tests: `ProfileDestinationDeliveryTest`, including
  `aLostAnswerIsRepeatedWithTheSameIdsAndStoredOnce`.
- **Export folder:** staging and one rename that never replaces; links and junctions refused; a server that loses the
  race keeps the folder only if it is byte for byte equal. Tests: `LocalFolderDeliveryRepeatTest`
  (`theLoserOfARaceNeverReplacesWhatAppeared`).
- **Claims and results:** results saved only under the current claim; a server stop uses no attempt (up to 6, then
  LV-PRC-008). Tests: `ExportJobServiceTest`, `JdbcExportFollowupsPostgresTest`, `ExportFollowupsTest`.
- **Splits never sent twice:** "maybe received" is LV-DLV-017; an interrupted attempt counts as a maybe; the presence
  check is asked once; unexpected errors end UNCONFIRMED. Tests: `DerivedDeliveryNeverTwiceTest`,
  `SplitNeverTwiceJobTest`, `DerivedDeliveryReceivedOrNotTest`.
- **Split file share writes:** fsync before the move, the target kept under its root with a cleaned name, the temp file
  removed on failure. Tests: `DerivedDestinationDeliveryAdapterTest`.
- **Split HTTPS:** no redirects; 401/403 give LV-DLV-005; 429 keeps its Retry-After; a 5xx after the body went out is a
  maybe.
- **Address rule:** user info refused; metadata addresses refused even for allowed hosts; https required unless IT
  wrote `http://host`. Test: `OutboundAddressRuleTest`.
- **Secrets:** only references named for that entity, read at each use, at most 64 KB, never returned
  (`api/notifications/AppSecretResolver.java:56-91`); incidents keep the exception's type, never its message.
- **Sign-in failures:** LV-DLV-005, the destination goes to Need IT; OAuth fetches a new token once; a refused or
  unusable client certificate gives LV-CFG-017 or LV-CFG-016. Tests: `DestinationClientCertificateTest`,
  `ConnectionCertificatesTest`.
- **Routing markers:** text markers are plain substring matches, so no pattern can be made costly.

## Proposed fix order (for the design chat's yes)

1. Musts 1-4 as one delivery round: health-only connection save plus a version; encoded split headers built before the
   attempt; re-queue a recorded split with no job; the purge waits for the store export.
2. The "never reaches IT" pair: a cap on rate-limited and "check later" waits, and Send again queued like Resend all.
3. Address and path rules: the token address, one metadata list, the split share's allowed bases, connect to the
   checked address.
4. The rest as small items: full-disk code, export folder hash and fsync, split body cap, presence check certificate,
   temp files, keystore rights, client cache, map 06's stale line.
