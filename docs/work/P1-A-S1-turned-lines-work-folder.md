# P1-A S1: turned-text reading keeps its page copies in the work folder

Branch `p1/A-S1-turned-lines-work-folder`, from next `f36583b3`. Finding S1 (high) in `docs/work/P1-A-storage.md`.

## What was wrong

Reading turned (sideways) text lines, on by default, wrote the page image and Tesseract's output (page content, in plain form) to the operating system's temp folder through `Files.createTempDirectory(prefix)`. Every other work copy goes to LexaVault's owner-only work folder, which is swept at start and by age. A copy left behind after a crash stayed in the shared temp folder, readable by other accounts, and no sweep removed it.

## What changed

- `TesseractTurnedLines` makes both of its folders with `WorkFolder.newDirectory(...)` (owner-only, swept) and deletes them with `TempFileCleanup.deleteTreeQuietly`, which logs `TEMP_FILE_DELETE_FAILED` for IT when a folder can't be deleted (it was silent before).
- New guard test `WorkCopiesStayInTheWorkFolderTest` (infrastructure) scans the main code of every backend module:
  - no temporary file or folder is made without naming its folder (`Files.createTempDirectory` with 1 argument, `Files.createTempFile` with 2, `File.createTempFile` with fewer than 3);
  - only `WorkFolder` reads `java.io.tmpdir`;
  - a third test checks the argument counter on known calls, so the guard can't pass by counting wrong.
- Map `16-cross-cutting.md` (X-1): the fix and the guard.

## Proof

- Test first: the guard run before the fix, 3 tests, 1 failure, naming `TesseractTurnedLines.java:57` and `:87` (the two calls); the other 2 passed.
- After the fix: `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS in 6 min 16 s; domain 257, application 1763, infrastructure 747 (134 skipped), api 1824 (237 skipped), 0 failures (the skips are PostgreSQL tests, which need the test database, and 13 classes that need a local tool or an opt-in setting).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
