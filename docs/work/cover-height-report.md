# Cover height: a cover reaches the font's full height (report)

Orders: the design chat's marks 15 Dec 15:26 (#12, 59, 60, 62, 65, 66: "the bar is shorter than the characters and the digit tops show"; cover height is a defect); cause and proof of concept in the queue (`docs/check1-map/cover-side-causes.md` §A, `docs/check1-map/cover-height-poc/RESULT.md`). Branch `fix/cover-height-font-box`, from `next` `749a8f2a`.

## The cause

On a page that carries its own text, each character's box comes from PDFBox's `getHeightDir`, which takes its height from the font's stated cap height. The typed forms' fonts state less than their digits' printed height.
- `FindingLocationMapper` adds a fixed 0.002 of the page (1.6 pt), and the burn fills exactly that box.
- So the digits' tops showed: 123 of 817 keyed values on such pages, in 57 files, measured on 300-dpi renders of the originals.

## What changed

- `TextSpan` carries the font's full height at the character's size (`glyphTop`, `glyphBottom`). NaN where it is unknown: OCR readings (whose box is already the ink), Type 3 fonts, fonts with no usable box.
  - `coverTop` and `coverBottom` give the extent a cover must reach.
  - `shifted` keeps both heights where a page's text is joined (`HiddenNativeText`, turned lines).
- `PdfBoxTextExtractionAdapter.glyphExtent`: the font's bounding box × the font size, from the baseline.
- `FindingLocationMapper.resolveBoundingBox`: the cover reaches the full height, plus 0.3 pt (`GLYPH_MARGIN_POINTS`) up and down, where it is known. Across, and on OCR pages, the 0.002 pad is as before.
- **Every rule still measures in today's box** (rows, label places, value heights), so no detection decision changes.
- No switch: this is a cover defect, and fail closed.
- Map: `01-detection/04-ocr-vision.md`, step 2a.

## Proof of concept (before the build; owner's 9 Dec rule)

| Bar, written first | Result |
|---|---|
| all named values covered top to bottom | met: 817 of 817 with the font box + 0.3 pt (today 694) |
| 0 covers reaching another line's ink | met: 0 of 817 (closest 1.6 pt) |
| rows and labels unchanged | met by design: the rules' box is unchanged |

The font's stated ascent and descent were measured too, and are worse than today (567 out).

## Tests

- `CoverReachesTheFontsFullHeightTest` (application, 3): the full height + 0.3 pt; a reading without it, as before; a full height inside the box never shrinks the cover.
- `CoverHoldsEveryPrintedCharacterTest` (infrastructure, 2): a page with an embedded TrueType font whose description states a short cap height, as on the typed forms, rendered at 300 dpi. **No ink pixel of the value lies outside its cover**, at 9 and 10 pt. On the old cover it fails (272 pixels at 9 pt). The rules' box is unchanged.
- No existing test changed.

## Proof

- Targeted: `CoverReachesTheFontsFullHeightTest`, `Task0394CoverMarginTrimTest`, `CoverHoldsEveryPrintedCharacterTest`, `PageRouting0164Test`, `PdfBoxValueBoxesAdapterTest`, the `HiddenNativeText` tests: 23, 0 failures.
- Full backend (`mvn -o -q -Pdev-build clean test`): domain 238, application 1537, scan bridge 149, infrastructure 656, API 1718, 0 failures.
- check-refs: 0 broken.
- A recorded replay reads spans from traces, which hold no full heights, so it shows today's covers. The proof is the design chat's marks on #12, 27, 34, 59, 60, 62, 65 and 66 in a 5-contract run.

No other product's name or behaviour in code.
