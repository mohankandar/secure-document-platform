# Report 0238: a licence number's cover margin over the date above (v6e-12)

Date: 2026-12-06
Branch: `feature/0238-licence-box`, stacked on `feature/0237-cheque-lines` (`b5a5a4ed`). Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight).
Source: A's 02:15 split of the over-redaction target (QUEUE-A, "for C: next cause"): B's round on `ad824512` (report `benchmark-20261206-060429.md`), v6e, as proposed: "signing date" covered as DRIVERS_LICENSE_NUMBER (`ai:qwen3.5:9b+own-label-rule`). Number is C's; the design chat may renumber.

## Cause (no values)
- The case is v6e-12's auto contract, p1. The page shows the contract date in the row right above "Driver's License No." and the licence number; the scorer judges the must-not date there.
- B's round log: the AI's licence proposal and the own-label rule met (`merged`), and the vision model read the same value (`VISION_AGREES`). The merged finding's box was **x 0.673-0.892, y 0.1875-0.2119**.
- Replays (one page each, B agreed; docTR reading; AI off, then live): the reader's words of the licence number are at top 0.1915; the model's cell box at top 0.183. 0235's band clip **did** apply: the cover's top is the words' top less `MARGIN` (0.004) = 0.1875.
- The date above ends at 0.1901 (the scorer's reading of the original). The margin alone lay over 0.0026 of its 0.0166 height: **15%**; the scorer counts a must-not value covered from 10%.
- First guess (the AI's proposal placed by matched words, not the reader's words, so no clip) was wrong; not kept.

## Change
- `VisionFindings.inReaderWordsBand` gets the page's words (`merge(text, others, pages)`; `SensitiveDataDetectionService` passes the pages it already has). The margin above and below the reader's words stops **halfway** to a word of another row that lies across the cover. Here: top 0.1903 instead of 0.1875; the date above is no longer touched.
- The reader's words are always covered. A word whose centre is within their height (the value's own row, its label) stops nothing. A row further than the margin stops nothing. Without the page's words: as 0235.
- **Covers less** (by up to the margin, only toward another row's word). So it counts only after the full proof: v6d + v6 + v6e python, 0 leaks, 14/14 traps.

## Tests
- New `Task0238CoverMarginTest` (7): the margin stops halfway to the date above, and the date's covered share is under 10%; the margin below stops halfway to the row below (both **red** with the page's words switched off, i.e. 0235's behaviour; green now). Guards, green both ways: the reader's words always covered and the width the union's; the value's own row stops nothing; a row far above stops nothing; a word of another column stops nothing; without the page's words as 0235.
- Red run: the new `merge` call passed no page (one line edited in place, run, file copied back; no stash).
- `Task0235CoverRowBandTest` (3) unchanged and green.
- `mvn -o -B -Pdev-build test -pl securedoc-api -am` (below-normal priority): domain 176, application 977, infrastructure 387 (107 skipped: database tests without a Postgres), API 1263 (168 skipped), 0 failed.

## Replays (docTR, one page each, beside B's round with B's yes)
- AI off (01:3x): docTR's words for the page (licence number top 0.193; the contract date above, bottom 0.189).
- Live AI, 0237's code (01:3x): the licence finding's words box top 0.1915, the model's cell top 0.183; the same merge as the round.
- Live AI, with 0238 (01:42): covered 2 (the licence number and the date of birth), 0 for a person; final check: 1 page checked, 0 to check, held 0. The merged box itself is not written to the trace; its top is shown by the tests with the replay's boxes.
- The replay's Maven command did not exit after the trace was written (01:43); I stopped it (task stop) at 01:57.

**Maps:** `01-detection/04-ocr-vision.md` (0235 line's code reference; new 0238 line). No REGISTER row yet (one can be added at merge). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
