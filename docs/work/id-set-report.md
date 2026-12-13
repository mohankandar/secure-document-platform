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
