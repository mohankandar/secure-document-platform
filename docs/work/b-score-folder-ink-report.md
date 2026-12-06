# score-folder: a must-not value is covered only when a cover hides its ink

Date: 2026-12-06. Queue B. Not from a task file: A's diagnosis (queue A 13:53) of the v7x over-redaction that B's scoring of the owner's 10:00 run reported (design chat 13:46).
Outcome: **done** on `fix/b-score-folder-originals`, not merged. Test tooling only; no product code.

## The problem

`score-folder.mjs` called a must-not value wrongly covered when the copy was black over a tenth more of the value's place than the original. The place is the value's OCR word box, which is taller than the ink.

On the owner's v7x credit authorisation (page 1, a tilted photo page), the box for the SSN's last four on the line above is a straight rectangle on a tilted line. It reaches below its own ink into the empty top rows of the loan number's word box. The loan number itself was fully readable (A measured 0 of its 144 ink pixels under black), but the scorer reported it as wrongly covered.

## What changed

- **`CoverShare.java`** now takes the original and the copy. For each place it counts:
  - the value's ink, meaning the pixels inside the place that are dark on the original;
  - the ink pixels hidden on each page. A pixel is hidden when the whole small square around it is black (radius about 3 pixels at 150 dpi, scaled with the page). A cover is a solid black area, while printed ink has light paper beside it.
- **New `ink-cover.mjs`:** a value is wrongly covered when the copy hides at least **5 %** more of its ink than the original does. That is a cover over one character of a value of up to 20 characters. When there is no ink in the place, the value is unknown, never kept.
- **The reading test** for values that cannot be placed is unchanged.

## Proof

- `node --test test-tools/owner-run/*.test.mjs test-tools/leak-traps/*.test.mjs`: 74 pass, 0 fail. This includes `ink-cover.test.mjs`, which runs the real `CoverShare.java` on generated pages. Its 6 tests:
  - no cover: kept;
  - a cover that reaches only the empty top of the word box: kept (the old rule's box share was 0.35);
  - a cover over one character of ten: wrongly covered (10 % of the ink hidden);
  - a cover over the whole value: wrongly covered, also on a copy rendered at twice the size;
  - a black bar the original already has is not counted again;
  - no ink in the place: unknown.
- **Live, the owner's 10:00 exports** (readings from the earlier scores' cache):

  | Set | Over-covered before | Over-covered after | Other changes |
  |---|---|---|---|
  | v7x (no vision) | 1 of 13 | 0 of 13 | unknown 0 |
  | v7 (no vision) | 0 of 29 | 0 of 29 | unknown 0 |
  | v6e (with vision) | 2 of 449 | 2 of 449 | 0 of 449 states changed |

  The 2 v6e VINs were found by reading, not by place, so the new rule does not apply to them.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps

`docs/architecture/maps/14-build-ci-tools.md`: the `score-folder.mjs` row.

No other product's name or behaviour in code.
