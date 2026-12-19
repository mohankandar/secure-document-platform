# D-038: each reader's own doubtful line, and a stripe net for the standard reader

## Why
Batch 5's standard-reader gate held 130 pages (16.6%) as READING_DOUBTFUL. The python reader holds 11. The 0.90 line was set on the python reader (docTR). The standard reader (Tesseract) grades on its own scale: on the working corpus its median OCR page reads at 0.915.

Design chat, 19 Dec 08:04:
- (i) yes: the reader that actually read a page decides its line.
- Keep 0.90 for both readers for now.
- First build a stripe net for the standard reader (words read against the page's ink). The standard reader's line drops to 0.60 after that net is gated, in the same batch.

## Facts (counts only; made-up pages and the working corpus, never held back)
- **Made-up striped form (proof of concept, the app's reader and rendering):**
  - Light stripes read whole.
  - Two strengths keep some words (12 and 60) but lose every value. Their mean is 0.795 and 0.843, above a 0.60 line. Their unexplained-ink share is 0.98 and 0.67.
  - Five strengths read no words at all. They route NOT_READABLE, so the vision step's page check, or VISION_OFF, already holds them.
  - The made-up negatives (a form, with a logo, with a photo box, with a signature) keep their values. Their share is at most 0.32.
- **Working corpus:** a standard line of 0.60 holds 31 OCR pages, 26 of them the same as the python reader's 31 at 0.90.

## What changed
- **The page reading carries its reader:** `PageText.reader` and `OcrPageOutput.reader`.
  - The standard reader, or the reading service. Null for a text layer.
  - A reading from the service is credited to it (`TesseractOcrAdapter.readByService`).
  - Every rebuild of a page keeps the reader: hidden text layer, form fields, sideways text.
  - The old constructors stay and credit the standard reader.
- **Doubtful line per reader:** `DoubtfulReadings.lineFor`. Both 0.90 for now (`DOUBTFUL_BELOW_SERVICE`, `DOUBTFUL_BELOW_STANDARD`).
- **New net, switch `securedoc.detection.ink-over-words-to-person.enabled` (default off):** `InkOverWords`. A page held whole for a person when all of these hold:
  - it was read by the standard reader;
  - some words were read;
  - unread ink (FieldInk's unexplained-ink regions) is at least half of that ink plus the read words' boxes;
  - or, when the ink was never checked (FieldInk failed, or found over 256 regions), the words read below 0.90 mean confidence (fail closed). A clean page whose ink check failed is not held (C's note, 08:20).
  - The trace records each weighed page's share (`inkOverWords.share`), so the gate shows the working corpus's spread (C's note, 08:20).
  - Cause `READING_DOUBTFUL` (the doubtful net's words, no screen change). Detector `ink-over-words-check`.
  - It gives way to any other page check on its page (`PageCheckNets`).
- **The three nets share one step:** `SensitiveDataDetectionService.netForAPerson` (doubtful reading, ink without words, ink over words).
- **Fixed on the way:** a comment D-037 had left above the wrong method (`pageForAPerson`) is back in place. Its task number was replaced by the rule.

## Tests
- `InkOverWordsTest` 8:
  - unread ink over the words → held whole;
  - the line is half the ink;
  - a signature beside a read form passes;
  - ink never checked → held when its words read poorly, not when they read cleanly;
  - only the standard reader's pages;
  - no words read → not this net;
  - gives way to another check on its page;
  - off → nothing.
- `DoubtfulReadingsTest` +1: each page is judged by its reader's line.
- `Task0218ReadingServiceTest`: changed. Its whole-record comparison now credits the service's reading to the service (same words and spans as the command's rows), and it asserts each reading's reader.

No other product's name or behaviour in code.

## Proof
- Clean build. `mvn -o -Pdev-build -pl securedoc-application test`: 1665/0.
- `-pl securedoc-infrastructure,securedoc-api test`: build success, API 1816/0 (237 skipped).
- `VisionDetectionTest`: 10/0 with the new switch on (flipped by sed and back) and 10/0 off. `StartupSettingsLineTest` 2/0. `Task0218ReadingServiceTest` 12/0.
- Maps 0 broken.

## Second part: the share counts letter ink only

### Why
The first gate (`d90314e2`, switch on, 781 pages, standard reader) held 58 pages, 38 of them new checks. Skewed scans led the list: 33 were skewed, 23 image scans, plus 1 photo copy and 1 fax. On a skewed scan the table rules are slanted. The ink check removes only straight runs, so slanted rules stayed as unexplained ink, joined with nearby specks into large boxes, and the box-area share went over 0.5 on pages whose words all read.

Design chat, 19 Dec:
- 09:41: the filter lives inside the stripe net's share only. D-037 and the field-safety check keep exactly what they see today.
- 10:22: carrier (b), a nullable `PageText.unreadLetterShare`.

### Facts (proof of concept; made-up pages, plus the 58 held pages for shares only)
A throwaway probe used the app's ink check and Tesseract on the command line.

| Page | box area (first gate) | box area of regions marked as writing | letter ink (now) |
|---|---|---|---|
| Made-up clean form, signed form | 0, 0 | 0, 0 | 0, 0 |
| Made-up striped: light, dense, heavy | 0.79, 1.00, 0.99 | 0.79, 1.00, 0.99 | 0.74, 1.00, 0.93 |
| Made-up form with rules clear of the words, 0° / 1° / 2° (all 74 words read) | 0 / 0.03 / 0.93 | 0 / 0 / 0.91 | 0 / 0 / 0 |
| The 58 held pages: count at ≥ 0.5 | 51 | 40 | 0 (max 0.48) |

- A yes/no "writing" mark per region does not separate the pages: a region with two letter-shaped marks counts its whole box.
- Made-up pages where the reader loses its words (a full grid tilted 1.5° or 3°; underlines that cut the text) score high on every measure. That is right: their words are lost.

### What changed
- **`PageText.unreadLetterShare`** (nullable, 0 to 1). Null when the ink was not checked; always null on a text-layer page; a NaN is taken as null. The old constructors give null. Every rebuild of a page keeps the value: hidden text layer, form fields, sideways text.
- **`FieldInk.check`** (was `regions`) returns the regions as before and the share beside them (`FieldInk.Check`).
  - The share: the ink of the letter-shaped marks in the unexplained regions, against that ink plus the ink inside the read words' boxes.
  - Both sides are counted with form lines and rules taken out: a scanner streak through a read word is not that word's ink.
  - The share still counts on a page with over 256 regions, where the field guard's regions are dropped: a heavily streaked page is the one it is for.
- **`PageRouter.inkWithoutLines`**: the line removal, taken out of `inkRegions` unchanged so that both use it.
- **`InkOverWords.share`** reads `PageText.unreadLetterShare`. The line stays 0.5. With no share, the page is held only below a 0.90 mean, as before.
- D-037 (ink without words) and the field-safety check read the same regions as before.

### Known limits
**The two sides are measured differently (C's look), and the difference leans toward not holding a page:**
- The unread side counts only the letter pixels of regions big enough to be one (`REGION_MIN_INK`, height and width), so small unread letter clusters are not counted.
- The read side counts every ink pixel, lines taken out, inside the read word boxes, so a streak passing through a read word counts as read.
- The gate pages show whether it matters. On the letter-share gate, no striped page fell under the cut because of it.

Letters chopped finer than a letter mark, under 5 px high at the check's 100 dpi (e.g. a white line every 4 px), leave no letter-shaped marks, so this share does not count them; the box-area share did. Such a page normally loses its words, and then the ink-without-words net or NOT_READABLE routing holds it. The gate shows whether any page falls through.

### Tests
- `FieldInkLetterShareTest` 6:
  - a fully read page has no unread letter ink;
  - slanted rules on a read page are not unread letter ink;
  - letters the reader missed under scanner streaks are;
  - a page with no letter ink has no share;
  - the check gives its regions as before and the share beside them;
  - no check, no share.
- `InkOverWordsTest` 9:
  - changed to give the page's share rather than region areas: the line is half the letter ink;
  - new: a skewed form whose slanted rules leave large unexplained boxes but no unread letters passes.
- `PageRouterTest` 5, unchanged.

No other product's name or behaviour in code.

### Proof
- Clean build (`mvn -o -q -Pdev-build -pl securedoc-api -am clean install -DskipTests`), then `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api test`: application 1666/0, infrastructure 750/0 (134 skipped), API 1816/0 (237 skipped).
- My own test fault on the first run: a made-up box 2.5 page-widths wide, refused by `VisualRegion`. Fixed in the test's data (area 0.1, half a page wide).
- Maps: `04-ocr-vision` (FieldInk's check and the letter share) and `03-orchestration` item 16. Refs shifted once from the base; `check-refs.py` 0 broken.

## Third part: a floor for faint pages

### Why
The letter-share gate (`11b7671d`, switch on, standard reader, 781 pages, 0 stopped) held 6 pages, against 58 on the box-area gate. Skewed scans: 61 below 0.1, none above 0.2. All 6 held pages were faint:
- 4 carbon state-disclosure pages: no share (the ink check counted no letter ink at all), held by the 0.90-mean fallback (0.86–0.89);
- 1 microfilm page: share 0.90 on about 3 pixels of read-word ink (a probe count), a few letter-shaped grain specks deciding it;
- 1 driver's licence: held by the fallback, giving way to its ID-page check.

Thin grey type at the ink check's 100 dpi barely reaches the ink level, so the share means nothing there. Design chat, 19 Dec 11:08: (a) too little letter ink to weigh is not weighable, so the 0.90-mean fallback (fail closed); show the floor's spread at the gate.

### What changed
- `FieldInk.MIN_LETTER_INK` 300 px at 100 dpi (read and unread together, about two lines of type). Below it the page has no share, so the stripe net uses its 0.90-mean fallback.
- `FieldInk.LetterInk` (unread, read) replaces the bare share; `Check` also carries the page's letter ink.
- Each OCR page's letter ink is traced (`inkCheck.letterInk`: pixels, and whether it was weighed), so a replay shows the floor's spread.

### Tests
- `FieldInkLetterShareTest` +1 (7): a faint page with too little letter ink to weigh has no share, whatever a few specks say.
- Run in the reactor (`mvn -o -Pdev-build -pl securedoc-infrastructure -am test -Dtest='FieldInk*,PageRouterTest'`): 12/0.
- Full proof in this worktree (reactor, no install, while the python pair ran in the other tree): `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: application 1666/0, infrastructure 751/0 (134 skipped), API 1816/0 (237 skipped). Maps 0 broken; the map's older FieldInk ref on the adapter's step list is corrected on the way (it named `regions` at the wrong lines).

No other product's name or behaviour in code.

## Fourth part: one line removal per page
C's look: the line removal (a full pass over the page at the ink check's 100 dpi) ran twice on every OCR page, once for the regions and once for the letter share.

### What changed
- `FieldInk.check` now takes the line-free ink once and passes it to both: `PageRouter.inkRegions(lineFree, …)` and `FieldInk.letterInk(lineFree, …)`.
- `inkRegions` clears the read words from its own copy, so the shared array is left as it was.
- The old signatures stay (one line each) for the routing check and the tests.
- No behaviour changes: the same regions and the same share.

### Tests
- `FieldInkLetterShareTest` +1 (8): one line removal serves the regions and the share alike. The shared ink is unchanged after the regions are taken, and the count and share equal the two separate passes.
- `PageRouterTest` 5/0.

### Proof
- `cd backend; mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test` (reactor, no install): BUILD SUCCESS.
  - domain 257/0;
  - application 1666/0;
  - infrastructure 752/0 (134 skipped);
  - API 1816/0 (237 skipped).
- Maps 0 broken.

No other product's name or behaviour in code.
