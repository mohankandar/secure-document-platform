# Report 0274: each entity's own watched folder (R11-4)

Date: 2026-12-07
Branch: `feature/0274-watched-folder-per-entity`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: design chat 01:03 (owner 01:02); plan posted by A at 01:07 and approved 01:12: (a) wire the path field and a per-row status in `studio/admin`, same look and structure; (b) Tenant IT (IT Admin) edits the path; no migration, the installed folder keeps running alongside; switch default off, tested both ways.

## What changed
- **Switch `securedoc.intake.watched-folder.per-entity`** (default **off**). Off: only the folder set at installation is read, exactly as before (same lease, key, references and screens). Named on STARTUP_SETTINGS as `watchedFolderPerEntity=on|off`.
- **Each entity's own folder.** The entity's IT admin (TENANT_INTEGRATION_MANAGE) sets a folder on its WATCHED_FOLDER connection in Admin › Integrations. The field already existed on the connection (`fileShareRoot`); the screen now sends it for this method.
- **Read once in a cluster.** With the switch on, `EntityWatchedFolderScheduler` reads every enabled folder connection that has a folder:
  - each folder has **its own actor**, a name-based id from the entity and the connection, the same on every server, the way polling does it;
  - each has **its own lease**, `watched-folder-intake:<connectionId>`, in the existing `watched_folder_leases` table. The cluster reads each folder once; different servers may read different folders; a server that stops is taken over with a newer token;
  - licence, safety stop, slowdown and the source switch apply per folder, as for the installed folder.
- **Same engine, its own folder.** The intake service is copied per folder (`forFolder`): its files, its key `connection:<id>`, its level. Every other setting is the same (a reflection test checks that every field is copied). Drop references are `connection:<id>/<hash>`, never the drop folder's name. Priority, bulk and the source switch use the connection id, like every other connection.
- **Path rule (fail closed)**, checked when saved (LV-CFG-003; the reason, never the path) and again before every scan (not read; status `REFUSED`; `WATCHED_FOLDER_ENTITY_REFUSED connectionId=` once):
  - it must be inside a base set at install (`securedoc.intake.watched-folder.allowed-roots`), and never a base itself; with no base, no entity may set a folder;
  - no link or junction below the base; no `..`;
  - it may not overlap the installed folder (while that one is read) or another entity's folder.
  Without the rule wired in, every path is refused.
- **Per entity only.** `GET /platform-admin/watched-folders` gives the caller's entity's folders and how each was last read (this server's part, last check, counts, the refusal reason). `POST …/{id}/scan` checks one now. `GET/PUT …/{id}/settings` sets its level. Another entity's connection is **not found** (404, as for every connection endpoint; my plan said 403).
- **Screen** (`studio/admin`, owner's yes): the Folder form has "This entity's own folder". A folder connection with its own folder is no longer shown as the installed one. Its row shows its own status ("Not read" with the reason when the switch is off or the path is refused; "read by another server" on standby), Check now, and its own level. Same look and structure; no new component or style.
- **B's 0273** turns coordination on by default and gives every server a node id. This code uses those settings as they stand (`watched-folder-coordination-enabled`, `watched-folder-node-id`); with 0273 merged no extra setting is needed.
- **No schema change, no new dependency. No migration:** the installed folder runs alongside, unchanged.

## Tests
| Test | What it shows |
|---|---|
| `Task0274EntityWatchedFolderTest` (API, 7) | Two entities, two folders, two servers sharing one lease store: each folder read once by the first server, the second on standby; one lease per folder; drops recorded under their own entity and key, never by folder name; after the leases run out the second server takes each folder over (token 2). Own actor per folder, the same on every server. **Switch off:** nothing taken, nothing recorded, manual scan refused. A person scans only their own entity's folder (another's is not found, and not listed). A refused path is not read and its status gives the reason. Saving checks the path (the error has no path), another entity's folder is refused, an empty path saves as before. Without the rule every path is refused. |
| `Task0274WatchedFolderPathsTest` (infrastructure, 7) | Inside a base: yes; the base itself, outside, `..`, blank: no. No base set: no. Overlaps (inside, holding, the installed one while it is read): no. **A junction** (made with `mklink /J`): refused. A symbolic link: refused (**skipped here**: the machine does not let a test make one). The engine reads an entity's folder while the installed one is off. The install guide's environment names reach the settings. |
| `WatchedFolderIntakeServiceRecoveryTest.task0274_*` (application, 2) | The copy reads its own files under its own key and leaves the installed folder's untouched; every setting is copied (reflection); a bad key is refused; priority source per folder. |
| `OperationsLogLinesTest.task0274_*` (API, 1) | `watchedFolderPerEntity=off` by default, `on` when set. |
| `integrationRules.test.ts` (frontend, task 0274) | The row's status line: working with counts; not read (switch off; path refused, with the reason); switched off; standby; problems. |

## Commands run
- From the scratchpad, below-normal priority (`lowtest.cmd`, `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=…`):
  - `TESTS=WatchedFolder*,LocalWatchedFolder*,IntegrationConnection*,OperationsLogLinesTest,JpaIntegration*` (compile check of the new code): 0 failed.
  - `TESTS=Task0274*,OperationsLogLinesTest,WatchedFolder*,LocalWatchedFolder*,IntegrationConnection*,CasePriority*,DraftConnection*,SecretReferences*,PollingIntakeServiceBehaviorTest`: 15 classes, **0 failed** (3 skipped in LocalWatchedFolderSourceAdapterTest as before; 1 in the new paths test).
  - `TESTS=Task0274*` after the binding test: 7 run, 0 failed, 1 skipped.
- Frontend (`frontend/securedoc-ui`, after `npm ci` in this worktree):
  - `node node_modules/typescript/lib/tsc.js --noEmit`: 0 errors;
  - `npm run test:auth` 10, `test:vocabulary` 302, `test:ui-framework` 8: 0 failed;
  - `test:tablet` 110 passed, `test:a11y` 488 passed (0 failed); `test:oidc-signin` 257 passed (0 failed).
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0274`: 7182 references, 0 broken. The line references that moved in `client.ts`, `IntegrationsArea.tsx` and `integrationRules.ts` were remapped with a line diff (184 references in the maps).
- **Full backend build:** `cd backend; mvn -o -B -Pdev-build clean verify`. I used `verify`, not the script's `install`, because the sessions share `~/.m2`.
  - **First run:** 1 failed. `ProtectionRulesTest.everyScheduledTaskIsGatedButTheSignsOfLife` counts the app's scheduled tasks and asks each new one to be decided. The new `EntityWatchedFolderScheduler.scheduledScan` takes in documents, so it is **gated** like the installed folder's scan. The test now expects 15, with a comment saying why (**a test changed on purpose**). Rerun: 7 run, 0 failed.
  - **Second full run:** BUILD SUCCESS. Domain 193, application 1090, scan bridge 149, infrastructure 406 (108 database tests skipped), API 1294 (171 skipped), **0 failed**. The new repository query (`findEnabledWatchedFolders`) is the same Spring Data method polling uses, with other arguments; it is exercised against a database only by the full build's context start, not by a test of its own.

**Maps:**
- `02-intake.md`: the new bullet and the endpoint row;
- `09-platform-setup.md`: the endpoints and the scheduled scan;
- `13b-frontend-admin.md`: the screen.

**Install guide:** `docs/install/INSTALL.md` 5.1.

No other product's name or behaviour in code.

## B's 0273 merged in (B's offer, 7 Dec 02:40)
- **Merged:** `feature/0273-cluster-small-fixes` (`225aade9`), as merge commit `06caa25c`. With it the node id is never empty and watched-folder coordination is on by default, so each folder's lease has a real owner with no extra setting.
- **One conflict:** the STARTUP_SETTINGS line, which both branches extended. B's fields (`nodeId`, `watchedFolderCoordination`, `runOnce`) come first, then `watchedFolderPerEntity`. B's `onOff` helper is kept; mine, the same signature, is dropped.
- **B's two line tests adjusted:** they checked that the line *ends* with `runOnce=…`, and now check that it *contains* it.
- **Tests:** `TESTS=Task0274*,OperationsLogLinesTest,WatchedFolder*,NodeIdentity*,RunOnce*,Task0273*,ProtectionRulesTest,LocalWatchedFolder*`: 16 classes, **0 failed** (skipped: RunOncePostgresTest 2, with no database set; the link test 1; LocalWatchedFolderSourceAdapterTest 3, as before).
- **check-refs:** 7199 references, 0 broken.
