# Report 0170: the owner's validation set v6c

Date: 2026-12-02
Branch: `feature/0170-v6c`, from `next` `eb47885a` (worktree `lv-b-0170`). Test tools and test data only.
Outcome: **DONE.** v6c is built and checked as files. **It has not been run through the app**: it stays unseen until the owner's run.

## Plan check
- The task (`queue\0170-task.md`) said two different things about EIN, ITIN and passport.
  - Point 1: "same kinds as v6/v6b". There, these kinds are on and their values are to cover.
  - Point 2: these kinds are off, so their values are must-not.
- **The owner decided (2 Dec): off, as point 2.** The expected file and `--set v6c` follow that.

## What changed
1. **v6c built** with the committed generator `test-tools/v6b/v6bgen.py`: `SETNAME=v6c LAST_FOUR=on`, **seed 198172148** (new, random).
   - **Where it was built:** the generator needs Pillow, reportlab, poppler and the Linux font paths. It ran in a throwaway `python:3.13-slim` container with Debian's Liberation, Carlito, Caladea and DejaVu fonts. Crimson Text and Comic Relief came from the public Google Fonts repository. The container was removed afterwards, and nothing was installed on the machine.
   - **What came out:** 30 cases and 104 documents (120 pages). The families, modes, document types and trap positions are the same as v6b's. No file name is shared with v6b.
2. **`test-tools/v6b/kinds_off.py`** (new, tested by `kinds_off_test.py`):
   - moves the values of kinds that are off from `expected` to `must_not`, labelled "… (kind off)";
   - keeps `hard_for_ocr` to values still to cover;
   - writes `settings.kinds_off`.
   - Run on v6c with `EIN ITIN PASSPORT_NUMBER`: 27 values moved (EIN 17, ITIN 4, passport 3, passport MRZ line 3).
3. **`hard_for_ocr`:** `sets/check_v6.py --annotate`, with Tesseract 5.5 in the same kind of throwaway container.
4. **owner-run:**
   - **`--set v6c`:** the kinds on are routing, account, licence and credit score; the traps are v6c-02, v6c-15 and v6c-28.
   - **`switchKindsOn`:** now also switches off the kinds the expected file names in `settings.kinds_off`. It stops in two cases: if a set switches on a kind its file needs off, or if one is still on after saving.
5. **Where the files are:**
   - **PDFs:** `C:\dev\lexavault\test-pdfs\watched-drops-v6c`, with `watched-drops-v6c.zip` beside it (166 entries, 104 PDFs, the same layout as v6b's zip).
   - **The expected file** is in three places, identical: the folder's `_index.json`, `queue\test-sets\watched-drops-v6c-expected.json` and `test-tools/owner-run/sets/`. Its `note` records the seed and the steps.
6. **README** (a v6c section: how to run it and how it was built) and **map 14**: the owner-run row, the `v6bgen.py` row, and a new `kinds_off.py` row.

## The set (counts only)
| | v6c | v6b |
|---|---|---|
| To cover | **209** | 227 |
| Must-not | **452** | 418 |
| Hard for OCR | **40** | 35 |

- **To cover, by kind:**
  - bank account 33, routing 17;
  - CVV 5, credit card 5, credit score 7;
  - date of birth 60, and date of birth in the MRZ 3;
  - driver's licence 25;
  - SSN 41, and labelled last four 13 (covered, as the "Treat labeled last-four SSNs as sensitive" setting is on).
- **The generator's own output, before the kinds were turned off:** 236 to cover and 425 must-not. Turning the kinds off moved 27 values.
- **Renderings:** typed 50, photo copy 15, skewed scan 10, noisy scan 8, scanned photo 8, clean scan 5, fax 4, image and scanned 4.
- **Traps:** v6c-02 timeshare **hold**; v6c-15 bank and v6c-28 mortgage **pass**. These are the same as v6b's.

## Tests and checks (files only, no app)
- `pdfinfo` on every PDF: **104 of 104 open**, each with the page count its index gives.
- `check_v6.py`: typed documents with a value not in their text: **0**. Values on image pages that OCR can't read: 46 in 23 documents. 40 of them are values still to cover; the other 6 belong to kinds that are now off.
- Every label to cover is one owner-run already scores from v6b, and no value of a kind that is off is still to cover.
- `python -m unittest test-tools/v6b/kinds_off_test.py`: **4 pass**.
- `node --check test-tools/owner-run/owner-run.mjs`: clean. `node --test` on measures, v7add and ai-settings: **18 pass, 0 fail**.
- `check-refs`: **0 broken**.
- **Not tested:** the new kinds-off part of `switchKindsOn` needs the app. It runs for the first time in the owner's v6c round, where it stops the round, rather than scoring it wrongly, if a kind stays on.

No other product's name or behaviour in code.
