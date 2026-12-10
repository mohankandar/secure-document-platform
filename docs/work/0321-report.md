# 0321 report: the general-business financial test set (fs1)

Task: design chat 2026-12-09 16:15 (owner 16:11, new detection foundation); plan B 2026-12-10 08:56, OK by the design chat at 09:12. The 09:12 correction applies: nothing is ever calibrated on a held-back part.

## What changed

- `test-tools/finset/` (new, test tools only):
  - `pagekit.py`: the `@page` registry and the shared parts. These are people, companies, dates in ten orders, look-alikes, and `done`.
  - `fsgen.py`: the core.
  - `pages/financial/`: 19 files with 25 page types.
  - `fsgen_test.py`: 16 tests.
  - `build-fs1.sh` and `README.md`.
- **Page types are plug-ins.** The core imports every file in `pages/<pack>/` and names no page type. A new pack is a new folder; a test proves it with a made-up "health" pack.
- **What the core reuses:** ts1's generator `test-tools/timeshare/tsgen.py` (task 0289), merged into this branch. It supplies the eras, archive scans, damaged values and the customer manifests. `v6b/v6bgen.py` is reused too.
- **owner-run:** gains `fs1w` and `fs1h`. `fs1h` is held back, as `ts1h` is. A new test in `held-back.test.mjs` checks that only `ts1h` and `fs1h` are held back.
- Map 14 has the new row.

## The set

| Part | Cases | Documents | To cover | Must stay |
|---|---|---|---|---|
| fs1w (working, seed 20261210) | 60 | 332 | 738 | 2,045 |
| fs1h (held back, seed 20261224) | 30 | 169 | 372 | 1,045 |

- **Eras:** a third each, as ts1.
- **Date orders:** US, day-first (most foreign customers), ISO, written out, and two-digit years.
- **What stays visible:**
  - business references, some of them shaped like an SSN or nine digits;
  - phone numbers;
  - a routing number printed alone;
  - masked cards (2006 on), and 16-digit numbers that fail the card check;
  - every date that is not a birth date.

**Bar** (at least 30 per kind covered and per must-not class, in fs1w):
- Every kind and class meets it except **National ID number, 9** (and its MRZ line, 9). Only foreign customers carry one, at 35% of cases. ts1 holds more national IDs.
- The first build missed the bar on six counts. Weights and page content were changed and two page types were added; no value was edited by hand.

**Generator check:** typed documents with a value not on its page: **0** in both parts. Values OCR cannot read on hard pages: 172 in fs1w and 98 in fs1h. That is the point of the archive pages.

**Files:**
- Built into `C:\dev\lexavault\test-pdfs\watched-drops-fs1w` and `\watched-drops-fs1h`.
- Expected files are in `queue/test-sets/watched-drops-fs1w-expected.json` and `queue/test-sets/held-back/watched-drops-fs1h-expected.json`.
- Every label in them is one the scorer knows (`labels.mjs`).

## Commands run

- `docker run --rm -e TESTS_ONLY=1 ... python:3.13-slim sh /tools/finset/build-fs1.sh`:
  - 16 tests, OK.
  - Two earlier runs failed: `unittest` read the generator's arguments, which was fixed; then the deed recorded a loan number it did not print, which was fixed.
- `docker run --rm --name lexavault-0321-gen ... sh /tools/finset/build-fs1.sh`: built both parts; counts as above.
- `node --test test-tools/owner-run/held-back.test.mjs`: 6 of 6 pass.
- `node --check test-tools/owner-run/owner-run.mjs`: OK.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No app run yet. Scoring fs1w comes with A's pieces, on the laptop GPU when it is free.

No other product's name or behaviour in code.
