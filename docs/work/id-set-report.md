# The made-up ID set id1w (design chat 13 Dec 13:38; NOW 15:27, B item 3)

**What changed**
- `test-tools/idset/idgen.py` builds `id1w`: 28 cases, seed 20261213, built in the throwaway container (`build-id1.sh`, the same setup as `timeshare/build-ts1.sh`). Every case has one ID page and one typed control page.
- The ID page is one of the zone cases our sets lacked:
  - front and back on one page. The back repeats the licence number. The PDF417 barcode's place is an empty box until the encoder (`pdf417gen`) has its yes.
  - two owners' licences on one page;
  - a licence page turned 90 degrees, and one turned 180 degrees;
  - a phone screenshot of a mobile licence;
  - a foreign passport turned 90 degrees;
  - the typed page with the licence and the card pasted in.
- Each zone case comes as a photo copy and as a scan, across the three eras.
- The key is in tsgen's form (`expected`, `must_not`, `places`, with places where the values end up on the pages written). It is at `queue/test-sets/watched-drops-id1w-expected.json`; the PDFs are in `test-pdfs\watched-drops-id1w`.
- `owner-run.mjs --set id1w`. Map 14: one row.

**Numbers.** 56 documents. 88 values to cover, 71 of them placed. 213 must-not values.

**Not placed (17).** Mostly licence numbers printed with spaces on a turned page, and one turned passport's number in the visual zone.

**Run**
- `idgen_test.py` in the container: 5 of 5 pass. They check that every zone case is present, every ID page has its number to cover, the back repeats the number, two IDs give two numbers, at least 80% of the values are placed, and turned pages are landscape.
- The key's boxes were drawn on 5 pages (both turns, the mobile screenshot, the turned passport, a scanned turn) and sit on their values.
- `node --check owner-run.mjs`: OK.

**Not done.** The PDF417 barcode waits for the yes on `pdf417gen`. No run on the app yet: the GPU is in use.

No other product's name or behaviour in code.

## Follow-up 13 Dec 16:31: the key's places on pasted pictures and turned pages (A, 16:22)

**Problem.** A found 17 expected values in the id1w key with no place. They were all 12 on the four pages with a pasted ID, plus the printed date of birth on the passports. There were two causes:
- **Pasted pictures.** A value drawn inside a picture that ReportLab then placed on a typed page (the ID copy, the card front) was never followed onto that page.
- **Turned pages.** On a page turned 90 or 180 degrees, a value of several words ("26 NOV 1955") no longer reads along one line, so the line match missed it.

**Fix (`test-tools/timeshare/key_places.py`, used by both `tsgen.py` and `idgen.py`).**
- `DrawLog` now records each picture's `drawImage` placement. `with_pictures` adds the picture's words to the typed page, at the place where the picture sits.
- Every drawn word carries its text call and its position in that call. When the line match finds nothing, `drawn_together` finds the value in the order it was drawn. A word that was logged twice counts once.

**Run.**
- Tests in the throwaway container: `key_places_test` 19 of 19 (3 new), `tsgen_test` 31 of 31, `idgen_test` 5 of 5.
- id1w rebuilt with the same seed: all 56 PDFs are identical apart from their creation dates and ids, so only the key changed.
- Expected values placed: 71 of 88 before, **88 of 88** now. Must-not values placed: 185 before, 211 now.
- I drew the new boxes on four pages (a typed page with a pasted ID, the same page faxed, a passport turned 90 degrees, a licence turned 180 degrees): every box sits on its value.
- The new key is installed in `test-pdfs/watched-drops-id1w/_index.json` and `queue/test-sets/watched-drops-id1w-expected.json`.

**The same gap in ts1w and fs1w.** Their pages with pasted IDs were built before this fix, so their keys lack these places. Rebuilding their keys from the same seeds needs no new pages (`sets/key_places_merge.py` puts places into a key in use). B proposes doing it as its own step, so that no run in progress has its key changed under it.

No other product's name or behaviour in code.

### 16:50: ts1w and fs1w keys get the same places (design chat 16:50)

**What changed.**
- `finset/fsgen.py`'s typed pages now run inside the same picture log as `tsgen.py` and `idgen.py`.
- ts1w and fs1w were rebuilt from their seeds (20261209 and 20261210, 60 each) in the throwaway container. Their pages match the sets in use, 547 of 547 and 332 of 332, apart from dates and ids.
- `sets/key_places_merge.py --write` put the new places into the keys in use, `queue/test-sets/watched-drops-{ts1w,fs1w}-expected.json`.
  - ts1w: 3292 to 3439 of 3582 values placed.
  - fs1w: 2638 to 2705 of 2783.
  - Every other field is unchanged; the change note gives the reason.
- The old keys are kept in B's scratch folder.

**Rescore.**
- **Scorecards:** `--rewrite` of rounds 20261213-192415 (ts1w-b1) and 20261213-175145 (fs1w) gives the same number in every place. The scorecard finds each value with OCR and does not use the key's places.
- **Worker scores:** `--rekey-trace` wrote both traces' KEY blocks again (KEY CHECK PASS, 106 of 106 and 332 of 332). Values without a place fell from 32 to 19 (b1) and from 62 to 27 (fs1w). The per-worker counts move with them (in QUEUE-B).
