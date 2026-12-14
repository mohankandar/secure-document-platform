# Report 0266: image clean-up before reading (behind an internal switch, off by default)

Date: 2026-12-06/07
Branch: `feature/0266-image-cleanup`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: the owner 6 Dec 19:14 (approved image clean-up before reading), 19:17 (every new technique behind an internal switch, the old path kept, the default from measurements), 23:19 ('yes to all': OpenCV pin yes, build tonight, proof round with the switch on and off).

## What changed
1. **The clean-up** (`reading-service/image_cleanup.py`, OpenCV and numpy). Five steps, in this order, each only where the page needs it:
   - **perspective:** a photographed page (a four-cornered page shape covering 30 to 95 % of the photo) is flattened. Only when the photo outside the page shape is plain (almost no edges there); otherwise the page is left as it is, so no ink outside the page can be cut off.
   - **deskew:** a page turned 0.3 to 8 degrees is straightened. The angle is the one at which the rows of ink are sharpest (projection profile on a copy at most 1000 pixels wide). The canvas grows so nothing is cut off.
   - **contrast:** a faded page (its darkest and lightest ink less than 160 apart) is stretched to black and white.
   - **watermark:** pale ink (lighter than 200) away from the letters is made white; the soft edge of every letter (within 2 pixels of dark ink) is kept.
   - **despeckle:** when one- and two-pixel dark specks are at least half of the page's dark shapes (a fax), they are made white; strokes, dots and full stops are larger and stay.
2. **Boxes on the original page.** The two moving steps are one 3x3 matrix from the page sent to the cleaned page. Each word read on the cleaned page goes back through the inverse matrix, corner by corner, as the smallest upright box around its four corners, rounded outwards and kept inside the page. The answer's `width` and `height` stay those of the page sent. Redaction, the final check and the burn check work on the original page as before.
3. **The service** (`reading_service.py`): a request with `cleanup=on` is cleaned first; `cleanup=off` (the default) reads the page as sent, as before. The answer adds `cleanup` and `cleanupSteps`. A failing clean-up reads the page as sent and answers `cleanup: failed` (its type only is logged). `--clean-up-steps` (`READING_CLEAN_UP_STEPS`) chooses the steps (default all five). Contract 1 is kept: an older service ignores the query.
4. **The switch** (owner 19:17): `securedoc.reading.python.clean-up`, default **false**. `ReadingServiceClient` sends `cleanup=on` only when it is true; `TesseractOcrAdapter` passes it from `ReadingServiceProperties`. Named in `STARTUP_SETTINGS` as `readingCleanUp=on|off`.
5. **OpenCV** pinned in `reading-service/requirements-doctr.txt` as `opencv-python==5.1.0.95`, the version python-doctr already installs (Apache-2.0, already in `docs/release/THIRD-PARTY-LICENCES.md` from 0231; owner 23:19 yes). No new package.
6. **Test tools:** owner-run `--reading-clean-up on|off` (sets the switch; the scorecard's reading names it); PageReplayTool `REPLAY_CLEAN_UP=on|off` (the leak traps under `REPLAY_READING=python`).

## Tests
- `reading-service/test_image_cleanup.py` (14):
  - clean-up (needs OpenCV, skipped without it): a straight clean page is left as it is; a page turned +4, -4, +1.5 and -6.5 degrees is straightened and a value read on the cleaned page lands on the value of the page sent (both ways); the way back is the exact inverse of the way there; nothing is cut off when a page is straightened; a photographed page is flattened and its value lands on the photo; a photo with ink outside the page is not flattened; a faded page is stretched and a pale watermark faded with the letters kept; a fax loses its specks and keeps its strokes; each step runs only when asked.
  - the switch (standard library only): off reads the page as sent and says nothing; on reads the cleaned page and answers boxes on the page sent; a failing clean-up reads the page as sent and says `failed`; another value is 400; the real cleaner is used when none is given.
- `Task0266ReadingCleanUpSwitchTest` (infrastructure, 3): off is the default and asks for the page as before (page and sparse); on asks `cleanup=on` and reads the answer (with its extra fields) as any other; the adapter takes the switch from its properties in both positions.
- `OperationsLogLinesTest.theReadingCleanUpSwitchIsNamedInBothPositions` (API).
- **Tests adjusted (said here):**
  - `OperationsLogLinesTest.theSettingsLineNamesTheHostButNeverAPathAUserOrAKey`: the expected start of the line now has `readingCleanUp=off` before `workFolder=` (the new field).
  - `test_doctr_engine.py` command-line defaults test: its stand-in for `Service` takes the new `cleanup_steps` argument, and the test now also checks that `--clean-up-steps` is passed and that the default is all steps.

## Commands run
- `python -m unittest` in `reading-service` with the venv that has docTR and OpenCV (`READING_DOCTR_MODELS` set): 43 run, 0 failed, 1 skipped. With plain Python (no OpenCV): 43 run, 0 failed, 13 skipped (the clean-up tests; the switch tests ran).
- Targeted Java: `-Dtest=Task0266*,OperationsLogLinesTest,ReadingRetry0245Test,Task0263*,Task0218ReadingServiceTest`: 0 failed (Task0266 3, OperationsLogLines 5, ReadingRetry0245 3, Task0263 14, Task0218 11).
- Full: `cd backend; mvn -B -q -o -Pdev-build clean install`: BUILD SUCCESS. Domain 193, application 1088, scan bridge 149, infrastructure 402 (107 DB skipped), API 1287 (171 DB skipped), 0 failed.
- CPU time of the clean-up on the 128 v6e page images (as the scorer renders them): 0.11 s per page on average, 0.27 s at most. Steps taken there: none 44 (all typed), watermark on nearly every scan (scan grey counts as pale ink), despeckle on every fax, deskew on the skewed scans and photos, perspective on 8 photo pages, contrast on 8 typed pages and some scans.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Measurements (switch on against off)
Proof round, 6/7 Dec 23:39-01:52, on the GPU slot: v6d, v6 and v6e (90 cases) through owner-run `--reading python
--fresh-db --scorer-cache`, B's own docTR service (CPU, `--max-reads 16`), the same jar `03f3c1bc`, once with
`--reading-clean-up on` (STARTUP_SETTINGS `readingCleanUp=on`) and once with `off` (`readingCleanUp=off`); after each,
the 14 leak traps with `REPLAY_CLEAN_UP` the same. Script `queue/docs/check-0266.sh`, run folder
`queue/docs/check-0266-20261206-2339`, reports `test-tools/owner-run/results/benchmark-20261207-054634.md` (on) and
`benchmark-20261207-065238.md` (off).

| | Clean-up **on** | Clean-up **off** |
|---|---|---|
| Leaks, before review / as proposed | 0 / 0 | 0 / 0 |
| Over-redaction, before review / as proposed | 0 / **1** | 0 / 0 |
| Cases to Review (field-check hold traps not counted) | **7 of 90** (v6d 1, v6 2, v6e 4) | **3 of 90** (v6d 1, v6 0, v6e 2) |
| Targets (0 / 0 / at most 10 to Review) | not met (the over-redaction) | met |
| Time, first job to last (v6d / v6 / v6e) | 1381 / 1400 / 1361 s, 4142 s in all | 1302 / 1320 / 1264 s, 3886 s in all |
| Leak traps | 14 of 14 held, 10.6 min | 14 of 14 held, 11.0 min |

- **Over-redaction with clean-up on:** one phone number on a v6e bank application, page 1, would be covered as proposed
  by a final-check DATE_OF_BIRTH item (Review would have to keep it). Not there with clean-up off.
- **Review causes with clean-up on** (before review): CHARACTERS_UNSURE 3 cases (2 alone), READ_IN_PART 1 alone,
  SHAPE_NOT_VALID 1 alone, plus AI label causes. Off: CHARACTERS_UNSURE 1 alone, SHAPE_NOT_VALID 1 alone. The cleaned page
  makes the final check less sure of the characters more often: the watermark and despeckle steps change scan pages that
  read well already (on v6e nearly every scan got the watermark step, scan grey counting as pale ink).
- **Time:** clean-up on was 6.6 % slower in all (about 0.11 s of CPU per page for the clean-up itself, plus the slower
  reading of the cleaned page). The off traps overlapped with A's CPU tests (A 01:35); the rounds themselves did not.
- **Reading:** values covered before review were not better with clean-up on (v6d 191 vs 193, v6 189 vs 204, v6e 163 vs
  183; the rest of each set waits in Review, none missed either way).

**Default: off** (as built). On these sets the clean-up makes things worse on every measure; it stays in the code behind
the switch for photographed and skewed pages, to be measured again on a set that has more of them.

## Maps
`01-detection/04-ocr-vision.md` (0266), `14-build-ci-tools.md` (reading-service row). Contract `docs/architecture/READING-SERVICE-CONTRACT.md` (`cleanup`), install `docs/install/READING-SERVICE.md` (`--clean-up-steps`), `reading-service/README.md`.

## Switches
- `securedoc.reading.python.clean-up` (default false), `STARTUP_SETTINGS readingCleanUp=`; tested in both positions (above) and measured in both (the proof round). The measurements say off.

No other product's name or behaviour in code.
