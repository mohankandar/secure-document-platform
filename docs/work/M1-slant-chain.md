# M1 slant net: the chain test replaces the per-box test

## Why

The slant net held 27 pages in the page-turn and slant gate. The design chat judged them by eye: nothing on 24 of them is slanted.
- Measured: 31 of the 33 boxes that fired held 1 to 4 characters, and only just passed the old thresholds: an italic or written letter, a letter touching a "/" or a rule, a tick, or a box over a photo's corner.
- A scripted proof of concept (`queue/review/m1-gates/slant/slant_chain.py`, with overlays and `chain-test-results.tsv`) tested a narrower trigger. The design chat accepted it at 17:53: build it in place of the per-box test, at 10°.

## What changed

- `SlantedText` looks at the OCR render in grey at 150 dpi.
  - Slanted text is a chain of 6 or more letter-sized ink pieces in a row along one angle. Each piece is within 1.8 letter sizes of the next, on one line, and the chain's own angle is 10° or more from the page's own lines and from upright.
  - The page's own lines: the median angle of the links near level, found from level and then centred on itself, when there are 20 links or more; else level. A page scanned about 3° askew gave a 6-letter chain at 10.5° inside a body word in the first corpus gate; measured from the page's lines it is about 7.5°.
  - The angle is taken through the letters' centres and through their feet (each letter's lowest row); both must be 10° or more. The second corpus gate held 734822312032-04: a 6-letter chain inside a level body word at 10.2° through its centres (tall letters after short ones) and 1.6° through its feet. On every real and own slanted case the two angles agree within 0.5° (Java probe on all 104 cases).
  - C's look (should and 2 notes, accepted by the design chat 18:58):
    - only the chain's own band is shown to the reading (one letter size each side of its line, the rest of its area white), so level body text the line crosses or runs beside never counts as reading it. The proof of concept read the whole padded box; its by-eye results rested on that;
    - the feet bar is 8° (`FEET_MIN_DEGREES`), the centres' bar stays 10°;
  - The fourth corpus gate held 731035984858-04 page 2: 6 letters of a level body word ending in descenders lean 10.2° through their centres and past 8° through their feet; the band read none of them. Its tops are level. So the line through the letters' tops must lean 8° or more as well: a slanted line leans through centres, feet and tops; a level word stays level through its feet or its tops.
    - Its cost (C's look): the feet and tops checks only ever drop chains, so their cost is misses, not holds. A truly slanted line of about 10–20° whose tall letters sit at its low end and short letters at its high end can have its tops lean under 8° and be dropped (the mirror of the descender case). A slanted line of digits or of capitals is not affected: its tops and feet lean with it. The Java probe on all 106 cases kept every real and own slanted chain; the fifth corpus gate (with this check) held the same 2 right pages, so it dropped nothing there.
    - `OcrPort.readBlock`'s default throws: a provider without a block reading counts as unread, and the chain is held.
  - A chain counts only when the straight reading misses it: fewer than 60% of its letters come back as words of confidence 0.70 or more. A reading that fails counts as unread (fail closed).
- `OcrPort.readBlock` is new. By default it throws (see above). The Tesseract adapter overrides it with one block read as the image lies (page mode 6), with no straightening and no turn, and never through the reading service.
  - `ResilientOcrAdapter` forwards it.
  - `ResilientOcrPort` calls the primary only: it is a check, not the page's reading.
- `HybridPdfTextExtractionAdapter.lettersRead` counts the confident letters and digits.
- The switch, its default (off) and the page check are unchanged.
- Known limit, logged as D-033: joined cursive script forms no chain.
- Map `01-detection/04-ocr-vision.md` is updated.

## Proof

- `SlantedTextTest` has 16 tests on drawn pages:
  - held: a line at 30° and at 12° the reading missed; a failed reading;
  - not held: under 10°; read in full; 4 letters only; level body text; a big heading; upright text;
  - a 300 dpi render is looked at the same way.
  - a page turned 4°: a line 8° from its lines is not held, one 30° from them is.
  - a level word ending in descenders (feet lean, tops level) is no chain (fails with the tops check taken out);
  - a slanted line the reading misses, beside level text in its area that the reading reads in full, is held; centres at 11° and feet at 9° is a chain (each test fails with its change taken out).
- `OcrPortBlockReadTest`: a provider without a block reading fails it.
  - a level word, short letters then tall ones on one base line, is no chain; a line of letters rising 18° is (this test fails with the feet check taken out).
- `TesseractReadBlockTest`: a level line is read as one block.
- `mvn -o -q -Pdev-build -pl securedoc-infrastructure -am test`: domain 251, application 1569, infrastructure 679, 0 failures (after the page-lines change: infrastructure 680, 0 failures; after the feet check: 682, 0 failures; after C's look: domain 251, application 1570, infrastructure 684, 0 failures; API subset 20/0; after the tops check: infrastructure 685, 0 failures).
- API tests `*Ocr*,*Hybrid*,*Slant*,*Resilien*,*Tesseract*,StartupSettingsLineTest`: 19 tests, 0 failures. The new block-read test: 1 / 0.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Corpus gates with the switch on (lv-a63 = d03ad0d9 + this branch; 691 files, 0 stopped each; covers unchanged against the turned gate every time):
  - `29421606`: 3 held (735499727947-08 wrong: a page askew);
  - `033c8b86`: 3 held (734822312032-04 wrong: a level word through its centres);
  - `ed923d15`: 2 held, both right (the design chat, 19:15);
  - `3e39e478`: 3 held (731035984858-04 page 2 wrong: a level word ending in descenders);
  - `5b510f4f`: 2 held, 736691810814-03 and 733980588747-02, the right pages.

No other product's name or behaviour in code.
