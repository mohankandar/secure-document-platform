# P1-A S8: the sweep of files without a record covers every kind

Branch `p1/A-S8-sweep-every-kind`, from next `f36583b3`. Finding S8 (medium) in `docs/work/P1-A-storage.md`.

## What was wrong

The hourly sweep of files without a record looked only at text and redacted kinds. Originals, released values and Find parts and results were never looked at, so a crash between writing one of them and committing its record left it in storage for ever. The original of an upload whose transaction never committed was also kept, because the sweep needed the document's row (map 04, S8).

## What changed

- `UnrecordedFileSweepAdapter`: every folder named for an artifact kind under `<entity>/<case>/<document>/` is swept, originals included. The list comes from `ArtifactType`, so a new kind is covered without a change here.
- A document folder with no document row (no document has that id anywhere) is swept when its case is in this database, in the folder's entity: an upload that never committed. A folder shared with another installation still loses nothing: its cases are not in this database.
- The rest is unchanged: no artifact record that is not DELETED has the file's key or id, the file is older than the delay (24 h), every removal goes through the erase log, links are never followed.
- The audit line adds `originals=N` only when originals were removed, so existing lines read as before.

Two expectations in `removesOnlyWhatNoRecordPointsTo` changed on purpose: an unrecorded original is now removed (it was "never looked at"), and so is a document folder without a row inside a case of this entity (it was kept as "another installation's"; that case is now a case not in this database). New test `everyKindOfFileUnderADocumentIsSwept`.

## Case instructions (second commit, design chat 08:32: yes)

Case instructions are free text that can hold personal data, at `<entity>/<case>/CASE_INSTRUCTIONS/<file>`, with no document. A replaced instructions file whose delete failed, or one left by a crash before its record was saved, was never swept.

- New erase kind `unrecorded-instructions`, record id `<case>/<file>` (`EraseRecord.InstructionsFileId`; `ERASE_LOG.md`).
- Its handler (`LexaVaultEraseHandlers.unrecordedInstructionsEraseHandler`) refuses while the case's instructions record points to the file (a record made meanwhile keeps it). It deletes the file in every storage folder with its protection record, writes one audit record, and verifies that the file is gone and no record points to it.
- The sweep looks at a case's `CASE_INSTRUCTIONS` folder only for a case of this database, in that entity, and leaves the file the record points to. The same delay applies. Counted as text in the audit line.
- New test `caseInstructionsNoRecordPointsToAreSwept`: written before the code. It could not compile before (the handler did not exist), so it has no failing run against the old code.

## Proof

- PostgreSQL tests on a throwaway container (`postgres:16-alpine`, port 55433, CI-only test credentials, stopped after).
- Before the fix (the new test file against next's adapter, in another worktree, put back after): `everyKindOfFileUnderADocumentIsSwept` expected 13 removed, was 5; `removesOnlyWhatNoRecordPointsTo` expected 8, was 6.
- After the fix: `mvn -o -Pdev-build -pl securedoc-infrastructure -am test -Dtest=UnrecordedFileSweepPostgresTest`: 3 tests, 0 failures.
- `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS; domain 257, application 1763, infrastructure 745 (135 skipped: the new PostgreSQL test among them), api 1824 (237 skipped), 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

Case instructions (second commit):
- `UnrecordedFileSweepPostgresTest` on a fresh throwaway container: 4 tests, 0 failures (the three above and `caseInstructionsNoRecordPointsToAreSwept`).
- The same clean test of all suites: BUILD SUCCESS; domain 257, application 1763, infrastructure 746 (136 skipped), api 1824 (237 skipped), 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
