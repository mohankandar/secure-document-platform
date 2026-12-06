# score-folder: a document's original is found in its renamed folder, or the score stops

Date: 2026-12-06. Queue B. Not from a task file: found while scoring the owner's 10:00 test (design chat 11:37).
Outcome: **done** on `fix/b-score-folder-originals`, not merged.

## The problem

`score-folder.mjs` looked for each original at `<originals>\<folder>\<file>`, with the folder as the expected file names it. owner-run's drops rename the folder on disk with "-2" once per drop (`v6e-01-...-2-2-2-2`, `v7-01-...-2`).

When the original was missing, the page reader returned no pages. Every must-not value of that document was then skipped silently: they were neither counted nor scored.

On the owner's v7 exports the report read "must-not 0" when the set has 29.

## What changed

Test tooling only; no product code.

- **New `originals.mjs`:** the original is the file under the folder of exactly the expected name. Otherwise it is the file under the one folder that has that name plus "-2" one or more times.
- **No original, or more than one:**
  - nothing of that document is scored;
  - its values and must-not values are counted as not scored;
  - the report names the file;
  - the run ends with exit code 1.

  This fails closed: without the original, a picture page cannot be told apart and a must-not value cannot be placed.
- **A page of the copy that the original lacks:** its must-not values are counted as not scored, where they used to be dropped.
- **Report:** the documents line and the console line both count "original not found".

## Proof

- `node --test test-tools/owner-run/*.test.mjs test-tools/leak-traps/*.test.mjs`: 68 pass, 0 fail, including `originals.test.mjs`. Its 5 cases:
  - the exact folder wins;
  - a "-2-2-2" folder is found;
  - a similar case name is not taken;
  - two renamed folders give no original;
  - a missing file gives no original.
- **Live, on the owner's v7 exports with no vision, against `C:\dev\lexavault\test-pdfs\watched-drops-v7`** (renamed folders): must-not 29, wrongly covered 0, original not found 0, exit 0. This is the same as the manual copy with the expected names; it was 0 must-not before the change.
- **Live, against a folder that does not exist:** original not found 20, STOPPED, exit 1.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps

`docs/architecture/maps/14-build-ci-tools.md`: the `score-folder.mjs` row.

No other product's name or behaviour in code.

## Follow-up, 6 Dec 18:20: the owner's own drops rename with the next free number

The owner's 17:12 run renamed the drop folders with "-3" (`v6e-01-...-2-2-2-2-3`, `v7-01-...-2-3`), so the "-2"-only rule found no original and the run stopped (exit 1), as designed. The rule now takes one or more `-<number>` endings; two matching folders still give none. `originals.test.mjs`: a new test for "-2-2-3"; the "similar name" test now uses `v7-01-ab-2` (it used `v7-01-a-3`, which is now a rename on purpose). Tool tests 75 pass, 0 fail.
