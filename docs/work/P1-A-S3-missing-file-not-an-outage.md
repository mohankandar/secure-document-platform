# P1-A S3: a stored file that is gone is refused, not waited for

Branch `p1/A-S3-missing-file-not-an-outage`, from next `f36583b3`. Finding S3 (high) in `docs/work/P1-A-storage.md`.

## What was wrong

Reading a stored file that was gone from a storage folder that is there failed as a retryable storage error. The pipeline treats a retryable storage error as an outage: the job waits (WAITING_FOR_STORAGE) and no staged job is taken until a probe finds the storage usable. The probe found it usable, the job ran again, and the file was still gone: the work waited for ever and held every other case behind the outage. Storage with no room to write also counted as usable, so a full disk passed the probe.

## What changed

- `LocalFileStorageAdapter.retrieve`: a file that is not there (`Files.notExists`: an unreadable answer is not "not there") while its first folder under the storage folder (its entity's, or the split copies') is there is refused as `STORED_FILE_REFUSED` (not retryable, LV-SYS-012), so the document takes the normal failure path. A storage folder that is gone, or empty because a share dropped and left its mount point, is still a retryable outage the work waits for (C's look, 07:50: the first version refused in that case).
- `LocalFileStorageAdapter.ready`: also needs at least `MINIMUM_FREE_BYTES` (256 MiB) free in the storage folder.
- LV-SYS-012's description (code, `docs/work/lv-error-codes.md`, `docs/api/error-codes.md`, the generated frontend list) and the IT taxonomy text now also say "or it is missing". IT's steps were already right (restore the file from a backup of the same database, or ask the source again).
- Maps: `03-pipeline.md` (storage outage), `07-retention.md` (retrieve flow, file integrity); adapter line refs shifted once from the base.

## Decision for the design chat

The 256 MiB floor is a constant, not a setting. It covers one large document's work copies with room to spare; a setting can come later if a customer needs another value.

## Proof

- Before the fix (a copy of the new tests against the old adapter, less the free-space test, which needs the new constructor; the copy was deleted after): `aStoredFileThatIsGoneIsRefusedNotWaitedFor` failed, "nothing brings a lost file back ==> expected: <false> but was: <true>"; the folder-gone test passed, as it should (that behaviour stays).
- Frontend code list written again: `mvn -o -Pdev-build -pl securedoc-application -am test -Dtest=LvErrorCodeFrontendFileTest -Dlv.codes.write=true` (only the LV-SYS-012 description changed).
- After the fix: `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS; domain 257, application 1763, infrastructure 744 (134 skipped), api 1827 (237 skipped), 0 failures. The skips are PostgreSQL tests (they need the test database) and classes that need a local tool or an opt-in setting.
- After C's look (must: an empty mount point; should: `Files.notExists`), 2 more tests (`aShareThatDroppedLeavesAnEmptyMountPointAndTheWorkWaits`, `aFileWhoseFoldersAreGoneWhileItsEntityFolderIsThereIsLost`): `mvn -o -Pdev-build -pl securedoc-api -am test`: BUILD SUCCESS; domain 257, application 1763, infrastructure 744 (134 skipped), api 1829 (237 skipped), 0 failures. The share test was written after the change, not run against the first version.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.

## CI fix: the app could not start (CI 50628813708)

- **What broke:** `LocalFileStorageAdapter` got a second constructor (the free-space seam) without `@Autowired`. Spring could not choose a constructor ("No default constructor found"), so every test that starts the whole app failed in CI, and web-scan too. The module suites passed, so neither the tests nor the look saw it.
- **Fix:** `@Autowired` on the public constructor.
- **General cause (§4c):** new guard `BeansCanBeMadeTest` (api). Every `com.securedoc` component needs one constructor, or exactly one marked `@Autowired` (map 16, X-17).
- **Proof**, on a throwaway PostgreSQL 16 (removed):
  - The guard **without the fix** fails and names exactly `LocalFileStorageAdapter`. With the fix it passes.
  - FreshDatabaseStart 6/6, NotificationsApp 18/18, EraseReplayDrill, EntitySeparationApp and DeliveryLeftoverDrill 1/1 each (these failed in CI). StoredFileGoneOrStorageFullTest 5/5.
  - `mvn -o -Pdev-build -pl securedoc-api -am clean test`: green.
  - CaseFieldsAppPostgresTest fails on this machine ("Credit score can't be a case field while Credit score is redacted"). The same failure happens here on `next` for C too, while CI passes it, so it comes from this machine, not from this change. CI runs it.
- **Stricter guard (C's re-look note):** a component with more than one constructor now needs exactly one marked `@Autowired`. A constructor without parameters no longer passes, because Spring would take it silently and skip the one the app needs. `BeansCanBeMadeTest` 1/1: no component of the app has such a pair today.
