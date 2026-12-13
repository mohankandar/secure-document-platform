# ts1w in six fixed batches (owner 13 Dec 13:42-13:44)

**What changed**
- `test-tools/owner-run/sets/ts1w-batches.json`: ts1w's 60 contracts in 6 fixed batches of 10.
- `test-tools/owner-run/set-batches.mjs`: each batch is a set of its own (`ts1w-b1` ... `ts1w-b6`): ts1w's folder, answer key, kinds and settings, limited to the batch's folders, with only its own field-check traps.
- `owner-run.mjs`: `--set ts1w-b1` (also in `--sets`) drops only that batch. Each batch runs on its own; all 60 is still `--set ts1w`.
- Map 14: one row.

**How the batches were picked.** Each batch has 3 or 4 contracts of each era, 6 scanned with mixed and digital, US and foreign IDs, and state disclosures in all 10. The ID-and-payment pages, the stopped cases and the Review load of round 20261213-152618 are spread over them. The traps fall in b1 (02), b2 (28) and b3 (15). Lists: QUEUE-B 13 Dec.

**Run.** `node --test` in `test-tools/owner-run` 112 of 112 (set-batches 5 of them); `node --test test-tools/owner-run/trace/trace.test.mjs` 10 of 10; `node --check owner-run.mjs` OK; check-refs 7,510 references, 0 broken. Each batch finds its 10 folders in `test-pdfs\watched-drops-ts1w`.

No other product's name or behaviour in code.

## Follow-up 13 Dec 14:30: throwaway databases go with their data (owner 14:21, STANDING-RULES §6)

**What changed.** owner-run's `--fresh-db` and 14 other test tools and scripts removed their own throwaway container with `docker rm -f`. That leaves the Postgres image's anonymous data volume behind, which is where the many unattached volumes came from. All of them now use `docker rm -f -v`. Each still removes only the container it started; no protected container is named anywhere.

**Run.**
- `node --test` in `test-tools/owner-run`: 113 of 113 pass.
- `node --check` on the 4 changed .mjs files: OK.
- PowerShell parser on the 9 changed .ps1 files: no errors. `bash -n` on the 2 .sh files: OK.
- Live check on a throwaway `postgres:16-alpine` container (`lv-b-vtest-pg`): `docker rm -f -v` removed its anonymous volume.
- The scripts themselves were not run end to end: they need a built backend jar.

## Follow-up 13 Dec 15:40: never-again cases for the four ts1w-b1 leaks (NOW 15:27, B item 2)

**What changed.** `test-tools/never-again/cases/NA-0030` to `NA-0033` (expect HELD, python reading, the ts1w kinds) hold the four leaks of round 20261213-192415, as found in A's as-proposed scorecard:
- the WV disclosure's sideways margin card (ts1w-48);
- the SC disclosure's card on a striped dot-matrix scan (ts1w-05);
- the foreign passport's spaced date of birth (ts1w-01);
- the co-applicant's licence number before its label on the typed credit application (ts1w-33). A's first read said ts1w-09; the scorecard names ts1w-33.

**Where the boxes come from.** The NA-0032 and NA-0033 boxes come from the key. The NA-0030 and NA-0031 boxes were drawn from the page pictures and checked on crops, because the key has no place for a sideways line or a card wrapped on a striped scan. `never-again.test.mjs` now checks the 29 seeded cases against the trap lists and the 4 new cases on their own. `README.md` and map 14 say so.

**Run.**
- `node --test` in `test-tools/never-again`: 4 of 4 pass.
- Each case's page exists in `test-pdfs`.
- The cases were not replayed yet: the GPU is in use. They are expected to fail until the fixes land; they are those fixes' bar.

## Follow-up 13 Dec 15:43: the fast scoring pass (design chat 15:42, B's proposal)

**What changed.** `owner-run.mjs --fast-score` (and `fast-score.mjs`) makes a scoring pass's reads sooner, with the same files:
- every PDF of the pass is rendered in one JVM, where the old way started one JVM per file and compiled `PdfPages.java` from source each time;
- every page's OCR is made up front, half the cores' worth of Tesseract processes at a time, into the cache file the old way writes;
- the vision reads go through one queue, one at a time as before, in the scoring loop's order, and start while the OCR runs.

**Proving it.** `--prove-fast-score` scores each pass the old way and the fast way and compares every field, as `--prove-scorer-cache` does.

**Run.**
- `node --test` in `test-tools/owner-run`: 118 of 118 pass (5 new: the queue's order and errors, the pool's limit, the pages to read, the OCR cache files).
- On 20 delivered PDFs of round 20261213-192415:
  - rendering took 36.0 s with one JVM per file and 4.3 s with one JVM for all, all 41 files byte-identical;
  - OCR of 21 pages took 11.7 s one at a time and 2.4 s six at a time, all 21 texts identical.

**Not yet measured.** The whole pass on a live round: the bar is the same counts and at least 2x faster on ts1w-b1. The vision overlap needs the GPU, so the first b1 rerun with `--prove-fast-score` measures it.

### 15:46: where a scoring pass's time goes

**What changed.** Every scoring pass now records the time each read step takes, as my 15:33 proposal asked:
- it writes `score-<pass>.steps.json` to the run folder and prints a "Scoring time" line;
- for each step (render, OCR, OCR words, vision, render ahead, OCR ahead) the record shows the number of calls and the seconds the scoring loop waited on it;
- the rest of the pass (matching, the database, writing) is shown as "other";
- it records counts and seconds only, never a value. It goes in its own file so that the scorecard and `--prove-fast-score` compare nothing that changes from run to run.

**Run.** `node --test` in `test-tools/owner-run`: 119 of 119 pass (new test: the step clock).

## Follow-up 13 Dec 16:10: the morning summary (BACKLOG B 4)

**What changed.** `test-tools/owner-run/morning-summary.mjs` writes the overnight run's summary for the 7:30 brief. It contains:
- the standard result block;
- each measure set against the last comparable night (same set, same number of cases, same manager vision);
- the cases whose outcome changed;
- the leaks and wrong covers that are new or gone, given by case, file, page and kind, never a value.

It reads only the score files and writes `C:\dev\lexavault\overnight\morning-<date>.md`. The overnight script (`overnight\overnight-r18.sh`, outside the repo) runs it after the full 60 and posts the file name in MERGE-SLOT.

**Run.**
- `node --test` in `test-tools/owner-run`: all pass (3 new tests).
- I compared round 20261213-093146 with 20261213-035923, both ts1w 60 with the manager ON. Every measure matches the scorecards. Since the earlier night there is 1 new leak (as proposed) and 5 wrong covers are gone.

## Follow-up 13 Dec 16:14: the trace key check (BACKLOG B 8)

**What changed.**
- **The run checks its own trace.** After its final keying, every traced owner-run writes `key-check.txt` in the trace folder and prints `KEY CHECK PASS` or `KEY CHECK FAIL`. On FAIL it names every page that has no KEY block.
- **A command for any trace folder.** `node test-tools/owner-run/trace/check-keys.mjs <trace folder>` does the same check and exits 1 on FAIL.
- **CI.** It cannot see local runs, so it now runs the trace tests in a new job, `trace-key`. `ci-passed` requires that job, so a change that breaks the keying fails CI. The map's line references to `ci.yml` are updated in maps 10 and 14.

**Run.**
- `node --test` in `test-tools/owner-run`: 123 of 123 pass. The new test covers PASS, FAIL, an empty folder, and the command's exit codes.
- The CI command, `node --test test-tools/owner-run/trace/trace.test.mjs`: 12 of 12 pass.
- `check-keys.mjs` on today's real ts1w-b1 trace (`20261213-192415`): PASS, 106 of 106 pages keyed.
- `scripts/ci/check-product-names.sh` and check-refs: clean. I could not parse the CI file with a YAML library on this machine (none installed), so I checked its indentation by eye against the neighbouring jobs.
