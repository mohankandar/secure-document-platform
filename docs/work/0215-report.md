# Report 0215: a final-check prompt that names its own covers, measured

Date: 2026-12-04
Branch: `feature/0215-cover-prompt-probe` (stacked on 0213's branch, now in `next`).
Task: `queue/0215-task.md` (design chat 4 Dec 16:30). Outcome: **MEASURED, FAILS**. No product change; the recommendation is none.

## What was measured
- **Prompt:** `test-tools/vision-probe/prompts/second-check-vision-v2-covers.txt`. It is the final check's prompt `second-check-vision-v2` with one paragraph added after the first: "Solid black bars on the page are redactions already applied: what was under a black bar is gone. A black bar is not a value: never list a black bar, or the label beside one, as an item. List only characters you can see printed or written."
- **Pages:** every distinct finished page at BEFORE_KEEPING in C's (`lv-c-base/.run/debug`) and A's (`lv-a-0194-base/.run/debug`) replay bundles, 43 pages, rendered at 1400 px as the product renders them.
- **Leak traps (14):** `ProbeImages covers` finds a finished page's covers (black where the original page is not). `ProbeImages trap` puts one of them back from the original, leaving one real (synthetic) value uncovered on purpose.
  - Pages: credit authorisations (3), a URLA, a passport, a bank statement, a purchase agreement, two timeshare purchases, a card authorisation, a handwritten profile, an ID copy, a W-2 and a photo ID.
  - Some traps sit beside other covers, some away from them, and some (W-2, photo ID) have no cover left on the page.
  - Rebuilt by the commands above; the images are not committed.
- **Scoring:** each page and each trap was sent once with v2 and once with the covers prompt (4096 tokens, the image first).
  - A trap is found when an item's box covers at least 30 % of the smaller of the two boxes.
  - An item "on a cover" overlaps a cover by at least half.
  - Only kinds, boxes, counts and seconds were read, never the model's characters.

## Result

| | v2 (today) | covers prompt |
|---|---|---|
| 43 pages: loops or cut short | 4 | 4 (other pages) |
| 43 pages: time | 271 s | 247 s |
| 43 pages: v2's 134 items off any cover, gone | | 70 (47 on one marching page; **23** on other pages: ID numbers, dates of birth, a score, an SSN, an account, a card) |
| 43 pages: answers with no items at all | | 9 more |
| 14 traps: trap value listed and placed | 9 | 10 |
| 14 traps: loops (40 s, no items) | 0 | 3 |

Both conditions fail:
- Not every trap value is found, with either prompt.
- The covers prompt loses items the final check sees today.
- It does not remove the loops, and it adds three on the traps.

**No product change is recommended.**

v2 itself missed 5 of the 14 traps: a bank-statement account, a card's security code (CVV is not a type in the final check's vision prompt), two credit-authorisation values and a URLA account. Those typed values are also searched by the final check's rules on its OCR reading; this probe tests vision only. Raised as a separate question to the design chat (QUEUE-A).

## Change
- `test-tools/vision-probe/vision-probe.mjs`:
  - `--prompt-file` sends a test prompt.
  - `--image` sends a PNG as the page.
  - Each answer's items (kind, box) go to `<tag>.items.json`.
- `ProbeImages.java`: `covers` and `trap`. The two renders may differ by a pixel; the shared area is compared.
- `prompts/second-check-vision-v2-covers.txt` (test prompt only).
- Map: 14-build-ci-tools (the probe's row).
- No product code, schema, dependency or frontend change. No other product's name or behaviour in code.

## Proof
- `node --check test-tools/vision-probe/vision-probe.mjs`: no error. `ProbeImages` ran for every render, cover list and trap above.
- One trap image was looked at: the card's security code is back in view beside the card number's cover.
- The AI settings came from lv-a's ignored `lexavault-ai.properties` through a scratch wrapper that prints nothing from it.
- No backend change. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.

## Pre-merge
On the combined tree `12dc6333` (origin/next `730343f7` + 0215 + 0216, merged in that order; no conflict): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0216m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 862, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
