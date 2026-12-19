# D-037: a scan with ink and no words read goes to a person

## Why
C's note on the doubtful-reading fix, made an item by the design chat on 19 Dec at 06:03: a page OCR reads nothing on could go out unchecked.

**Where the gap is (code read):**
- A page with no words read and not "visually blank" is routed to vision (NOT_READABLE). There it gets a page check either way: the vision step's TEXT_NOT_READABLE, or VISION_OFF when vision is off for the entity.
- A scan counts as **visually blank** when at most 0.15% of its pixels are dark (`blank-page-dark-pixel-ratio`). OCR reading nothing there fails nothing, and the page is readable for the router. So it is not routed to vision and gets **no page check**.
- A short handwritten number, a faint stamp or a small printed line can sit under that share, so such a page went out unread.
- Where no vision step is wired, no page gets a vision page check at all.

## Rule (switch `securedoc.detection.ink-without-words-to-person.enabled`, default off)
A page is held whole for a person when all of these hold:
- it was read by OCR;
- no words were read;
- the reader's ink check (`FieldInk`, the same one the page routing uses: form lines and table rules apart) found ink there, **or never ran** (fail closed).

A truly blank page (ink checked, none found) passes.

- **Cause:** `TEXT_NOT_READABLE`, "the text on the page could not be read" (existing words, no screen change). Detector `ink-without-words-check`.
- It never covers anything.
- It skips a page that already has a page check.
- After the vision step, it gives way to any other page check on its page. That step now lives in `PageCheckNets.oneCheckPerPage`, shared with the doubtful-reading net.

## Tests (made-up pages)
`InkWithoutWordsTest`:
- ink and no words → held whole;
- truly blank → passes;
- ink never checked → held;
- words read → not this net;
- a text layer → not this net;
- an earlier page check → no second;
- gives way to the vision step's check on its page and stays on its own;
- off → nothing.

No other product's name or behaviour in code.

## Proof
- `mvn -o -Pdev-build -pl securedoc-application test`: 1656/0 (`InkWithoutWordsTest` 8, `DoubtfulReadingsTest` 7).
- api `StartupSettingsLineTest` 2/0.
- `VisionDetectionTest`: 10/0 off, and 10/0 with the switch flipped on locally (reverted). The vision step's own checks stay one per page.
- Maps 0 broken.
