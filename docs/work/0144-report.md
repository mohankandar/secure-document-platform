# Report 0144: customer data in temp files, protected and swept after a crash (REGISTER LV-002)

Date: 2026-11-30
Branch: `feature/0144-temp-files`, from `next` at `dc898688` (round 6, after 0143)
Outcome: **DONE** (one part waits for an owner answer: ATTENTION_REQUIRED scans, see below)

## Plan check (also in QUEUE-C.md)
The task's list matched the code at `dc898688`. Two more places wrote to the OS temp folder: PDFBox's own scratch files (`IOUtils.createTempFileOnlyStreamCache()`, used by every PDF step and the compliance report) and the polling staging folder. Storage roots are set in the database (Processing storage), so the work folder is a setting of its own, by default inside the local storage root.

## What changed
1. **One work folder** (`WorkFolder`, infrastructure): setting `securedoc.work-folder.path` (`SECUREDOC_WORK_FOLDER`, default `<securedoc.storage.local.root-path>/.work`). It is made readable by the app's own account only: POSIX `rwx------`, or on Windows an ACL with one entry, the owner. Each server works in its own subfolder (`<node-id>-<host>-<port>`), so a server's start never touches another server's work.
2. **Every working copy goes there:** PDF staging and PDFBox scratch files (`PdfBoxTempFileSupport`, `WorkFolder.pdfScratch()`), the decrypted copies of password PDFs, the OCR page folder, the compliance report's scratch, the upload copies (New case, push API, scanner) and the polling copy. Tomcat's upload parts go to `<work>/<server>/uploads` (`WorkFolderConfig.multipartConfigElement`), not to Tomcat's own temp folder.
3. **Swept:** at start the server empties its own subfolder (nothing of it is in use yet, so whatever is there was left by a crash). Every 15 minutes (`sweep-interval-ms`) anything older than 12 hours (`max-age-hours`) is deleted in every server's subfolder, so a server that is gone for good leaves nothing for long. Counts are logged, never a path or a name.
4. **Encrypted where possible:** the upload and polling copies are `SealedWorkFile`s, AES-256-CTR with a new key per file that lives only in memory. They can be read back as often as needed while the step runs; after a crash nobody can read them. PDFBox and Tesseract need plain files: those exist only while their step runs (deleted on close, as before) and the sweep removes any a crash leaves.
5. **Upload leak fixed:** `MultipartUploadContent.from` deletes its copy when the copy fails. The wrong comment in `FileEncryption` was already corrected by 0143.
6. **Scan Bridge:** `ScanSessionService.sweepFolders` runs at start and every 15 minutes (on the existing purge tick). It deletes work-folder entries that no known session owns once older than 12 hours (`work-sweep-max-age-hours`), and the simulator's rejected files in the problem folder after 7 days (`problem-retention-days`, the owner's 7-day rule). A session's own folder and the instance lock are never touched.
7. **Docs:** `application.yml` (the three settings), `docs/install/INSTALL.md` (where to put the folder, what it holds, no backup needed).

## Tests
- `WorkFolderTest` (5): a crash's leftovers are removed at start, another server's subfolder is not; copies, PDF staging and scratch land in the work folder; the folder is owner-only (checked through the ACL on this Windows machine); the sweep deletes only what is older than the limit; a sealed copy is unreadable on disk, readable twice in memory and gone on close.
- `RequestBodyUploadContentTest` (+4): the scanner and upload copies are sealed in the work folder and removed on close; a refused scanner body and an upload whose copy fails leave nothing behind.
- `WorkFolderConfigTest`: the timer sweep covers every server's subfolder and Tomcat's parts and keeps the upload folder.
- `ScanBridgeFolderSweepTest`: orphans and old problem files go; sessions, the lock and young files stay.
- Existing tests of every changed adapter pass unchanged (PDFBox adapters, decryption, OCR clean-up, polling).

## Proof
- `mvn -o -Pdev-build verify` in `backend/` (reactor only; PostgreSQL tests on a throwaway `lv-c-0144-pg`, removed): **BUILD SUCCESS**. Domain 139, application 483, scan bridge 145, infrastructure 272 (2 skipped), API 1084 (8 skipped): 0 failures.
- The first run failed one guard test, `ProtectionRulesTest.everyScheduledTaskIsGatedButTheSignsOfLife`: a new scheduled task must be either gated or named in `ScheduledWorkGate.ALWAYS`. The sweep is named there (it only deletes old working copies, wanted most while work is stopped); the test's expected count went 12 -> 13 with that reason. Map 10 says so.
- `check-refs.py`: 0 broken.
- `next` moved twice before the merge (0139, then 0140 and a CLAUDE.md change); both merged in (map conflicts only: their text kept, this task's marks and shifts re-applied). Final proof on the branch merged with `next` at `8b4da725`: `mvn -o -Pdev-build verify` **BUILD SUCCESS**: domain 139, application 486, scan bridge 145, infrastructure 272 (2 skipped), API 1104 (8 skipped), 0 failures. No frontend file changed.

## Owner decision
- **ATTENTION_REQUIRED scans** (REGISTER LV-030, map 16 X-2): never deleted automatically, they wait for IT like every undelivered case (owner, 30 Nov 13:48). 0144 does not touch them; listing them in IT's daily summary is round 7. (Recorded after the merge, with 0145.)

## TO-TEST entry (for B, at round end)
`## 2026-11-30 · 0144 · Working copies protected and cleaned up after a crash`
- What changed: every working copy of a document (while a step runs) is now in one folder inside the storage area, readable by LexaVault's own account only, emptied when the server starts and cleaned every 15 minutes. Upload copies there are encrypted.
- How to test: 1) Start the app and drop a few PDFs (one password-protected) into the watched folder. 2) While a long PDF is processing, stop the backend (`Stop-LexaVault-Local.ps1`). 3) Look in `securedoc-storage\.work\<server>`: some files may be left. 4) Start the app again.
- What you should see: after the restart the server's folder under `securedoc-storage\.work` is empty; cases finish as before; nothing new under the Windows temp folder named `lexavault-*` or `securedoc-*`.
- What would be a failure: files left in the work folder after a restart; new `lexavault-*`/`securedoc-*` files in the Windows temp folder; any upload or processing failing.

No other product's name or behaviour in code.
