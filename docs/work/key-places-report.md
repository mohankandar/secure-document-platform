# Answer key: printed labels and places; key block and per-worker scorer for the worker trace

Design chat 13 Dec 10:47 item 2 (owner 10:27-10:56). Branch `feature/b-key-places` (on top of `feature/b-key-card-dates`). Test tools and keys only; no product code.

## What changed

**Labels and places in the key.** Each document of a made set gains `places` beside `expected` and `must_not`. Those two lists and every other field stay exactly as they were. One entry per value: `{list, i, label, value_box, label_box}`. Boxes are `[x0, y0, w, h]` as parts of the page, the same convention as the leak traps and A's trace.

- **Where the value ends up on the page written**, not where it was drawn:
  - Typed pages: from their own text layer.
  - Scanned pages: start from the clean page's words and follow the scan (turn, shrink, fax header).
  - Picture pages: from every PIL `draw.text`, followed through convert, rotate, resize, crop, paste, blend and merge. A licence card drawn apart, turned and pasted lands where it was pasted.
  - A value inside a machine-readable line gets its part of the word.
- **Label:** the label the generator drew with the value. This covers grid cells and the varied layouts: beside, above, column header, "label: value". A value in running text has no label.
- **Never guessed:** a value not found once in its place gets no place.
- **No random draws change.** Each set rebuilt with its seed matches its key document by document: ts1w 547, ts1h 277, fs1w 332, fs1h 169 documents, 0 differences.
- **Checked by eye:** boxes drawn on a page of every scan kind (typed, scanned clean/noisy/skew/fax/photo/carbon/faded/microfilm/dot-matrix, picture photo copy and scanned).

| Set | Values placed | Values to cover placed | With a label |
|---|---|---|---|
| ts1w | 3,229 of 3,519 | 1,049 of 1,207 | 1,568 |
| ts1h | 1,556 of 1,770 | 448 of 546 | 717 |
| fs1w | 2,638 of 2,783 | 676 of 738 | 1,057 |
| fs1h | 1,331 of 1,417 | 335 of 372 | 534 |

Not placed yet:
- Card numbers in running text that wrap onto the next line (54 on the ts1w state disclosures); a place is one box today.
- Embossed card imprint slips (24).
- Typed pages with pictures pasted in (ID and payment verification).

The scorer lists these as "values without a place" and does not count them either way.

**v6 sets.** `v6bgen.py`'s own build writes places the same way. The v6 keys were changed after their build (kinds_off, hand corrections), so places go into them by content with `key_places_merge.py`, never by position. v6 has no recorded seed and cannot be rebuilt exactly. v6d (seed 989196506) and v6e (110907586) are next.

**Key block and scorer** (`test-tools/owner-run/trace/`), using A's line format (MERGE-SLOT 13 Dec 10:51):
- Puts the page's `KEY` lines at the top of each trace file; writing twice leaves one block.
- Scores per worker: found, missed, false hits (a proposal on a must-not), other.
- Takes the page's leaks and wrong covers from `FINAL`.
- Lists the Review cases, with the first five marked for the design chat's loop.
- `keyAndScore()` does a whole traced run and writes `worker-score.txt`. It is hooked into A's owner-run `--trace` once 0350 is in the round.

## Commands and results

- In `python:3.13-slim` with the build fonts: `key_places_test.py` 16 OK, `tsgen_test.py` 31 OK, `fsgen_test.py` 16 OK, `kinds_off_test.py` 4 OK.
- `node --test test-tools/owner-run/trace/trace.test.mjs`: 10 pass.
- `python -B key_places_merge_test.py`: 5 OK; `unlisted_dates_test.py`: 7 OK.
- Rebuilds of ts1w/ts1h/fs1w/fs1h with their seeds in a throwaway container: 0 documents differ from the keys in use (apart from this morning's `card deposit date` must-nots, not yet in the ts1w key).

No other product's name or behaviour in code.

## Hooked into the worker trace (A's 0350)

Branch `feature/b-trace-key`, from A's `feature/0350-worker-trace` `12f49ac1` with `feature/b-key-places` merged in.

- After a traced run, owner-run `--trace` writes the answer-key block into every page file and `worker-score.txt` into the run folder (`traceKeyAndScore`, called in `traceIndex` before `writeIndex`). `index.html` links the score.
- The Review list is the run's own: cases whose status is Review, in index order, with the first five marked for the design chat's loop.
- Sets without a v6-format key are skipped and say so.
- Checked end to end on a page of the fs1w key: its key lines were written (with places) and the score file was written.
- `node --test test-tools/owner-run/*.test.mjs test-tools/owner-run/trace/*.test.mjs test-tools/qualify/*.test.mjs test-tools/never-again/*.test.mjs`: 117 pass, 0 fail. `node --check owner-run.mjs`: OK.

## Follow-up 13 Dec 14:20: pages without a key block (design chat)

**Cause.** In fs1w run 20261213-175145, 142 of 332 page files had no KEY block. owner-run keyed the trace as soon as every case had its final status (13:25:28). For some documents the app still wrote the page file again 7-8 s later (13:25:35-36), and that rewrite dropped the block. It was timing only: every page is in the key, and the score file counted all 332 as keyed.

**Fix (`feature/b-ts1w-batches`).**
- `trace-run.mjs`: `waitQuiet` waits until no page file has been written for 20 s (at most 5 min) before keying. `unkeyedPages` lists pages without a block, and the run says how many lost their key after the keying.
- `owner-run.mjs`: the trace is keyed again in `finally`, after the app is stopped, so nothing writes the pages afterwards.
- `owner-run.mjs --rekey-trace <run id>`: keys a finished traced run again from its own score files.

**Run.**
- `node --test` in `test-tools/owner-run`: 113 of 113 pass (1 new trace test, run 8 times: no failure).
- `node --check owner-run.mjs`: OK.
- On a copy of run 20261213-175145's trace: `--rekey-trace` keyed 332 of 332 pages, 0 left without a block. The copy was removed afterwards.
