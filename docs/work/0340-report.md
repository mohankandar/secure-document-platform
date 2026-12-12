# 0340: the test mark on the pages the final check held (report)

Asked by the design chat (QUEUE-C, 12 Dec 11:42), after B's trace (MERGE-SLOT 11:32): from round 15, the final check's vision model holds more pages (2 → 9 → 11). The one known change to the page it sees is 0326's change to the test mark. This task is read only: no fix, and A decides after.

## How it was compared

- **Rounds and their run folders** (owner-run, under `%TEMP%\lexavault-0106`):
  - round 14: `20261211-214232` (`merge/round14` `9a2d331b`);
  - round 15: `20261212-034123` (`2620a153`);
  - round 16: `20261212-143210` (round 16 content).
- **The held pages:** every `FINAL_CHECK_HELD … reader=VISION` line of each round's app log. That gives 13 pages over the three rounds; the same page counts once. Each held document is matched to its case through the run's `prepared` folder, by file name. File names are the same in every round.
- **The image:** each round's delivered file for that case (newest export cycle), rendered as the final check renders it for the model. That is PDFBox, RGB, long side 1,400 px (`PdfPageImageAdapter.render` with `VisionModelPort.IMAGE_LONG_SIDE`).
- **The comparison:** pixel by pixel. A pixel differs when a channel differs by more than 8 out of 255. A differing pixel is mark-like when it is red-tinted in either image (the mark is red at 30 %). The other differing pixels count as another change only when they lie more than 3 px from any mark-like change, so the mark's soft edge is not counted.
- **Caveat:** the delivered file is the as-proposed output. Its covers are the proposed ones, which are the covers the final check saw. Round 14 delivered no file for its 2 held cases, so those were compared in rounds 15 and 16 only.
- **Images:** side by side (round 14 | round 15 | round 16 | the differences; red = mark, black = other) in `C:\dev\lexavault\queue\0340-images\<page>-side.png`. Each difference is also in `<page>-diff-<rounds>.png`. The tools are in the same folder (`held.py`, `Render.java`); they are scratch, not product.

## What differs

**The mark, round 14 → round 15: on every page.** In rounds 15 and 16 the two ends of the diagonal are missing:
- "TEST –" at the bottom left;
- "ON USE" at the top right, with the "O" of PRODUCTION cut through, leaving a broken letter.

These are 0326's routing scan regions, clipped out of the mark. The rest of the diagonal is in the same place and drawn the same. That is 8,170 to 9,120 differing pixels a page, all on the mark.

**The mark, round 15 → round 16: the same on every page.** The few mark pixels that differ lie at the edge of a cover that moved, because the mark always keeps off covers.

## One line per page

Reasons are the held kind and reason. "r14 → r15" and "r15 → r16" compare the images.

| Page | Held (r14 / r15 / r16) | r14 → r15 | r15 → r16 |
|---|---|---|---|
| v6-06 `…871-01-ts-purchase` p1 | – / UNREAD ITEMS_NOT_PLACED / same | mark differs, plus a 15×37 px spot (521 px) | **same image**, apart from that spot (521 px) |
| v6-09 `…226-03-handwritten-profile` p1 | – / UNREAD READ_IN_PART / same | **mark differs only** | **same image** |
| v6-23 `…765-02-urla` p1 | ACCOUNT CHARACTERS_UNSURE (r14, not delivered) / same / same | – | other differs (837 px, a cover) |
| v6-26 `…643-01-urla` p1 | – / DOB CHARACTERS_UNSURE / – | mark differs; covers differ (4,375 px) | covers differ (4,390 px); held in r15 only |
| v6-26 `…643-04-credit-auth` p1 | – / DOB BOX_WORDS_NOT_KIND / same | mark differs; a cover at the top left (3,673 px) | nearly the same (59 px) |
| v6d-16 `…674-02-credit-auth` p1 | – / UNREAD READ_IN_PART / same | **mark differs only** | **same image** |
| v6d-23 `…519-03-credit-auth` p1 | – / SCORE CHARACTERS_UNSURE / same | mark differs; covers differ (1,921 px) | covers differ (1,028 px) |
| v6e-05 `…640-02-ts-upgrade` p1 | – / – / SSN CHARACTERS_UNSURE | **mark differs only** | other differs (7,625 px, one cover line) |
| v6e-06 `…228-05-photo-id` p1 | – / DOB CHARACTERS_UNSURE / same | mark differs; a cover (1,682 px) | nearly the same (68 px) |
| v6e-16 `…070-04-card-auth` p1 | CARD SHAPE_NOT_VALID (r14, not delivered) / same / same | – | **same image** |
| v6e-20 `…184-02-credit-auth` p1 | – / – / UNREAD READ_IN_PART | **mark differs only** | **same image, held in r16 only** |
| v6e-26 `…052-02-urla` p1 | – / – / DOB CHARACTERS_UNSURE | mark differs; covers differ (1,772 px) | covers differ (3,865 px) |

## What this shows (measured, no cause claimed)

1. **The mark changed between rounds 14 and 15 on every held page, and only there.** Round 15 → round 16 has the same mark. So the mark can explain a step from round 14 to round 15. It cannot explain the further rise from round 15 to round 16.
2. **On 4 pages the mark is the only change from round 14:** v6-09, v6d-16, v6e-05 and v6e-20. Three of them were held as READ_IN_PART (a page read only in part). Since round 15 the mark ends in a cut letter at a page corner ("ɔN USE"), and a cut-off ending is the kind of thing a "read only in part" answer could come from. **This is a lead for A, not a cause:** it would need the model's answer for the same page with and without the clip.
3. **The same image does not always get the same answer.** v6e-20's page image is pixel-identical in rounds 15 and 16, but it was held only in round 16. v6-09, v6d-16 and v6e-16 are identical too, and were held in both rounds. So at least part of the rise comes from the model's answer varying on an unchanged image. That fits B's `tokensOut=6` and `tokensOut=4096 finish=length` answers since round 15.
4. **On the other pages the covers differ as well** (v6-26, v6d-23, v6e-06, v6e-26, v6-23, v6-06). The proposals changed between rounds, so the image differs for more than the mark there.

## For A

The cheapest check of the lead in point 2: send one of the four mark-only pages (v6d-16 p1 or v6-09 p1) to the vision model several times, as round 14's image and as round 15's image, with the same prompt and settings, and count the held answers. The images are already rendered in `0340-images` (`<page>-r14.png`, `-r15.png`, `-r16.png`; `Render.java` makes them again). That says whether the clipped mark changes the answer, before anything is fixed.

## Proof

- `python held.py pages.json` lists the 13 held pages from the three app logs.
- `java -cp <pdfbox 3.0.8, pdfbox-io, fontbox, commons-logging from .m2> Render.java jobs.tsv out` renders and diffs every page available in each round.
- No Maven was run (B's quiet run), no app was started, and nothing in the run folders was changed.

No other product's name or behaviour in code (no code changed).
