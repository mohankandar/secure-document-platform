# Report 0171: cut the benchmark's time around the app, without changing what it measures

Date: 2026-12-02
Branch: `feature/0171-scorer-cache`, from `next` `8b34090a` (worktree `lv-b-0171`). Test tools only; no app code, no database.
Outcome: **Steps 1–3 done; steps 4–5 open.** The proof switch runs on v6 and v7x after the 7c PR (design chat 11:30). Until it shows every measure equal, the default stays the old way, and the 7c benchmark runs that way.

## Steps 1–2: measured, proposed (QUEUE-B 11:55; design chat 11:30: go for 1 and 2)
- **Not the app:** database, install and app start take about 45 s a set.
- **The scorer takes the time:** 63 % of a v6 set (934 of 1482 s) and 81 % of real-v3 (1414 of 1750 s).
  - Every round read the set's original PDFs again.
  - It started a JVM, and compiled `PdfPages.java`, for each PDF.
  - The as-proposed pass read the unchanged delivered files again.
- **The reads were already byte-identical** across rounds and passes, so keeping them can't change a score: page text, page image, OCR.
- **The vision answers are left out.** On one occasion the model answered differently for a byte-identical image.
- **Dropped:**
  - keeping the app up across sets (at most 45 s a set, and a data reset to prove);
  - scoring while the next set runs (it competes with the app);
  - shorter polling (the waiting already matches processing).

## Step 3: what changed
1. **`owner-run/scorer-cache.mjs`** (new):
   - **Page reads:** a PDF's `pages.json` and `page-N.png` are kept under a key. The key is the PDF's bytes plus `PdfPages.java`'s bytes, the PDFBox version and `java -version`.
   - **OCR:** a page image's OCR text is kept under the image's bytes plus Tesseract's version, its `eng.traineddata`, its arguments, `TESSDATA_PREFIX` and `OMP_THREAD_LIMIT`. This includes the design chat's note: the language data and settings are in the key.
   - **Behaviour:**
     - a failed OCR is not kept;
     - entries are written beside the cache and renamed into place, so a half-written one is never taken;
     - reads are copied into the run folder exactly where they were always read.
   - **Location:** `%TEMP%\lexavault-0106\scorer-cache`, outside every repository. It holds test-set pages only.
2. **`PdfPages.java`:** a `--batch list.txt` mode reads many PDFs in one JVM, with the same `read` method as a single file. The single-file call is unchanged. owner-run compiles it once into the cache and gives it all the PDFs of a pass at once.
3. **`owner-run/scorer-proof.mjs`** (new):
   - `diffScores`: every path where two scored passes differ. Only `at` and `scoringVisionRetries` may differ.
   - `compareReads`: the two read folders, file by file, by hash.
   - `proofMarkdown`: the verdict.
4. **owner-run's switches:**
   - **None (default):** the old way, as before.
   - **`--scorer-cache`:** the new way.
   - **`--prove-scorer-cache`:** each pass is scored twice on the same live database.
     - **The old way first.** Its result makes the scorecard, as without the switch.
     - **Then the new way,** into `read-new\`. It takes the old way's vision answer for a byte-identical page image, so the model's own variation can't create a difference.
     - **Output:** `results\<round>-<pass>-scorer-proof.md` (EQUAL, or the fields that differ as paths only, plus the reads compared and both times) and `score-<pass>.new-way.json`.
5. **README** (a "scorer's new way and its proof" section, the tool tests line) and **map 14** (the owner-run row). `check-refs`: 0 broken.

## Tests and checks (no app, no database)
- **`scorer-cache.test.mjs`, 7 new:**
  - keys keep their parts apart;
  - one read call for every PDF not kept, then byte-for-byte copies from the cache, and OCR and vision files are not copied;
  - another tool version or other PDF bytes are read fresh, and a folder already read is left alone;
  - a read that wrote nothing stops, with nothing kept;
  - OCR is kept by image and settings, and a failure is not kept;
  - the proof names each differing field at any depth, and time may differ;
  - the read folders are compared by kind.
- **All tool tests:** `node --test test-tools/owner-run/measures.test.mjs test-tools/owner-run/scorer-cache.test.mjs test-tools/v7-additions/v7add.test.mjs test-tools/lib/ai-settings.test.mjs`: **25 pass, 0 fail**. `python -m unittest test-tools/v6b/kinds_off_test.py`: 4 pass. `node --check` clean.
- **Offline check on real rounds:**
  - **How:** a scratch script reads every PDF that the old scorer read in three finished rounds again, the new way (cache, one JVM, Tesseract through the cache), and compares each file with the one that round's scorer wrote.
  - **Results:**

    | Round | PDFs | Page images same | OCR texts same | Page texts same | Different | New-way render (one JVM) |
    |---|---|---|---|---|---|---|
    | v6 `082546` (C) | 195 | 226 / 226 | 226 / 226 | 195 / 195 | **0** | 27 s (old way ~500 s) |
    | real-v3 `091459` (C) | 249 | 804 / 804 | 789 / 789 | 249 / 249 | **0** | 59 s (old way ~510 s) |
    | v7x `102129` (B) | 27 | 27 / 27 | 25 / 25 | 27 / 27 | **0** | 3 s |

  - The OCR cache served the repeated images within a round: 268 on real-v3.
- **The old single-file call of the changed `PdfPages.java`:** 18 of 18 files identical to v6 round `082546`'s reads.
- **What this does not prove:** the full scoring both ways on a live round. That is step 4, `--prove-scorer-cache` on v6 and v7x after the 7c PR.

## Open
- **Step 4:** `--prove-scorer-cache` on v6 and v7x after the 7c PR. Every field must be EQUAL, or I find why.
- **Step 5:** time per set before and after, from the proof's two times and a `--scorer-cache` round.
- **Making the new way the default:** a later change, only after step 4 (owner, from round 8).

No other product's name or behaviour in code.
