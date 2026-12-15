# 0379 report: barcodes and machine-readable zones left readable are held (stopgap)

Branch `feature/0379-barcode-mrz-stopgap`, from `merge/round18` `b56bd7e7`.

## Why

The 0374 audit (`queue/docs/0374-audit-redaction-verification.md`) found two gaps:

- **ADR-001:** no step covers an ID's barcode. A PDF417 on a licence holds the date of birth, name, address and licence number, and it is delivered decodable unless a cover happens to fall on it.
- **MRZ:** a passport's machine-readable zone was checked by text only.

These are live leaks. The design chat chose option (a) at 19:50: hold now, as a stopgap, until 0375 and 0376 cover the whole barcode.

## Change

The final check has a new step (c) after (a) and (b). It runs at both moments (before review and before keeping), in `FinalPatternCheck.idCodesLeft`.

1. **Machine-readable zone.** Every page's stored text, and the text read again in step (b), is searched for a zone's second row whose date of birth still parses (`MrzDates`):
   - passports and visas (TD3, TD2): places 14-19;
   - ID cards (TD1): places 1-6.
   Spaces that OCR puts in a row are ignored, and the date must be a real calendar day. Such a page is held as a page check, kind `DOB`, reason `MRZ_DATE_READABLE`.
2. **Barcodes on ID pages.** The pages with an ID kind finding (licence, passport or national ID, any status) are drawn at about 300 dpi and decoded with ZXing. The finding lookup is `withIdPages`, wired in `ManagerConfig` from `FindingRepository`. The decoding runs `PageImagePort.decodingBarcodes`, then `PdfPageImageAdapter`, then `BarcodeFormats`: the routing marker's reader, every format, TRY_HARDER. No new dependency.
   - If any code decodes, the page is held: kind `ID`, reason `BARCODE_DECODES`.
   - In these cases the page is held with `BARCODE_NOT_CHECKED` (fail closed):
     - a page that can't be drawn or decoded;
     - an adapter that can't read barcodes (the port's default throws);
     - ID pages that can't be looked up (then every page is decoded).
   - A barcode on a page with no ID finding stays as it is.
   - Only the formats are logged (`FINAL_CHECK_BARCODE_DECODES document= page= formats=`), never the decoded text.

**Expected effect:** every ID whose barcode is still whole goes to Review, until 0376 removes the barcode. There is **no switch**: this is a live-leak fix, and the design chat asked for it at once.

**Map:** `docs/architecture/maps/01-detection/05-redaction.md`, a new bullet "(c) Barcodes and machine-readable zones left readable".

## Proof

All commands were run from `backend/`, in the worktree `lv-c-0379`. Per the design chat's 22:42 list (no full Maven during the overnight run), only single test classes were run on the laptop.

| Command | Result |
|---|---|
| `mvn -o -B -q -T1 -Pdev-build -pl securedoc-application -am test -Dtest='Task0379BarcodeMrzStopgapTest,FinalCheckFormat0131Test'` | 7/7 and 2/2 pass |
| The same, with the call to step (c) commented out | **4 of 7 fail** (the 4 holds); the other 3 check that something is not held. Code restored |
| `… -pl securedoc-application -am test -Dtest='com.securedoc.platform.application.secondcheck.*Test'` | 196 run, 0 failures |
| `… -pl securedoc-infrastructure -am test -Dtest='BarcodeFormatsTest'` | 2/2: a PDF417 and a QR (made with ZXing) decode, a blank page has none; the real adapter finds the PDF417 on a drawn PDF page |
| `… -pl securedoc-api -am test -Dtest='FinalCheck0165Test'` (compiles the API module and its wiring) | 12/12 pass |
| `python docs/architecture/maps/check-refs.py .` | 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

**After A's look (13 Dec 23:11), two leak-side gaps in `MrzDates`, closed:**
- A row OCR gave in short pieces on separate lines (B's 0390 trace) was never read. Runs of consecutive zone-like lines are now joined (the last 200 characters are kept) and read as well as each line alone.
- OCR's digit look-alikes (O, I, L, Z, S, B) in the birth date or the expiry hid a date a person still reads. They are now read as digits.
- Both changes only ever find more.

| Command | Result |
|---|---|
| `… -pl securedoc-application -am test -Dtest='Task0379BarcodeMrzStopgapTest'` | 9/9 pass |
| The same, on the old `MrzDates` | **2 of 9 fail** (`aZoneRowInPiecesOnSeparateLinesIsStillRead`, `digitLookAlikesStillReadAsADate`). Code restored |
| `… -Dtest='com.securedoc.platform.application.secondcheck.**'` | 198 run, 0 failures |

**Not yet run:** the full verify. It runs after the overnight run (about 02:30), or on GitHub's CI.

New tests:
- `Task0379BarcodeMrzStopgapTest` (9; 2 added after A's look: a row in pieces, digit look-alikes): ID page decodes → held; nothing decodes → not held; a page with no ID finding is not decoded; decoding fails → held; ID pages unknown → every page decoded; MRZ rows (TD3, TD1, OCR with spaces) held; a covered birth date, a month 13 or no zone → not held; 29 February.
- `BarcodeFormatsTest` (2).

## Open points

- **Bar for B:** a made-up licence with a PDF417 and a passport page with a readable MRZ are both held; on b1/v6, new holds appear only on ID pages.
- **Known, from A's look:**
  - A licence where detection found no ID-kind value at all never has its barcode checked. Widening later: also decode a page with a DOB or address finding and a card-shaped picture.
  - A page stamp or routing QR on an ID page holds that page every time: a known wrong hold, fail closed.
  - When the ID pages can't be read, every page re-stages the whole PDF. That is O(pages²) I/O; stage once per document if it shows.
- **0383 (a)** extends this: a code holding a card number, on any page.
- **0375 and 0376 (A, C)** remain the real fix, removing the barcode itself.

No other product's name or behaviour in code.

## Bar follow-up (14 Dec, B's id1w round 20261214-111348)

**What the bar found:** B's bar held 3 of the 4 licence barcode pages. The fourth, id1w-22 (`733613047400-01-front-back.pdf` p1), went out readable as proposed: the final check found no barcode on it, but the scorer decodes it at 150 dpi.

**Proof of concept (throwaway, scratch only, on the round's 52 delivered pages):**

| Reading of the page | id1w-22's PDF417 |
|---|---|
| ~300 dpi, hybrid binarizer (the check's own reading) | does not decode |
| 2x, either binarizer | does not decode |
| 150 dpi | decodes |
| half of the 300 dpi drawing | decodes |

- **The four licence barcodes** (id1w-01, -08, -15, -22) all decode with "300 dpi, else half size".
- **Short 1D codes at lower sizes:** text-only pages also "decode" as EAN-13 or UPC-E, so the half-size reading takes PDF417 only. With that, none of the other 48 pages decodes anything.
- **A "PDF417 pattern found but not decoded" hold was tried and dropped:** on two redacted two-ids pages, the black cover boxes look like start and stop patterns. Their originals have no barcode, so it would hold 2 pages wrongly.

**Change:** `BarcodeFormats.decoding`: when nothing decodes, the image is read once more at half size (bilinear, grey), for PDF417 only. Map 05-redaction (c) is updated.

**Test:** `BarcodeFormatsTest.aGrainyPdf417ThatOnlyDecodesAtHalfSizeIsFound` uses a made-up PDF417 on a page with 10% seeded speckle. It fails on the code before the change and passes with it. BarcodeFormatsTest: 3 of 3.

No schema change, no dependency. No other product's name or behaviour in code.
