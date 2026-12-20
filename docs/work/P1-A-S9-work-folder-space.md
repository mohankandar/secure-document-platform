# P1-A S9: the work folder's disk space is measured

Branch `p1/A-S9-work-folder-space`, from next `f36583b3`. Finding S9 (medium) in `docs/work/P1-A-storage.md`, with C's note (count a folder intake batch too).

## What was wrong

Intake's safety stop (stop below 10 % free, resume above 15 %) and the Support page measured only the document storage folders. Every working copy (uploads, polling copies, folder batches, page images, PDF scratch files) goes to the work folder, which can be on another disk. That disk could fill with no stop and nothing on the Support page.

## What changed

- `IntakeGateConfig.spaceFolders`: the gate measures the storage in use and this server's work folder. A folder batch asks the gate before each file (`WatchedFolderIntakeService`), so the batch stops as soon as either disk is too full.
- `WorkFolderConfig.workFolderSpaceCheck`: a Support page check, shown as "Folder: work" (the page's existing folder label, no screen change). Missing or not writable is down; over 90 % full has problems. It is not needed to start: a full work folder is fixed by freeing space with the app running.
- The OS temp folder needs no measure: since S1 no main code writes there (guarded by `WorkCopiesStayInTheWorkFolderTest`).
- Maps: `02-intake.md` (gate settings), `16-cross-cutting.md` (work folder).

## Proof

- New `WorkFolderSpaceTest` 2/2: the gate measures the work folder next to the storage folders, and the Support page check shows the work folder as a folder of its own. The first suite run did not compile (a checked exception in the test); fixed in the test with `throws Exception`.
- `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: domain 257, application 1763, infrastructure 744 (134 skipped), api 1826 (237 skipped), 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- The OS temp folder guard (`WorkCopiesStayInTheWorkFolderTest`) is on S1's branch; the two meet in the merge batch.

No other product's name or behaviour in code.
