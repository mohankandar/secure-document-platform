# Turned margin copy: reading proof of concept (plan and pass bar, written before any run)

Design chat, 10 Dec 07:40, item 1. Script only, no product change. Run only after the design chat's OK.

## The problem (from the P1 PoC, `queue/docs/p1-poc/`)

The product as it stands (round 13 jar `89987d03`, zone check on) stops 53 documents with LV-RED-005: 13 on ts1w and 40 on mig1's night list. In 34 of them, the value the final check finds is a **turned copy in the page margin** (a sentence printed at 90°), and the 36 documents P1 could not clear include all 34.

- Every one of these pages is a **scan** (ts1w: 9 of 9 have no text of their own and are one picture). 0300/0324's TurnedText reads the PDF's own turned text, so it has nothing to read here.
- Detection reads the page with docTR (python reading), which gives at most stray letters for a turned line. Find never sees the copy: on ts1w's 9 stopped state disclosures there is no finding in the margin at all.
- The final check reads the covered picture with Tesseract, which reads turned lines, so it finds the copy.

## The question

Can a reading step give Find the turned line's words with their place on the page, generally (never fitted to where this generator prints its notes), at an acceptable time per page? And when those words reach the copy rule, does the stop go away without new wrong covers?

## Variants

All three variants work on the whole page. None of them looks at a fixed margin or position.

- **V1 docTR, turned regions.** From the page's docTR words, take the regions whose words are tall and narrow (height at least 2.5 × width, grouped when they touch). Pad each region by 1 % of the page, crop it, turn it 90° and 270°, and read both with docTR. Keep the turn with the higher mean confidence. Map the words' boxes back to the page.
- **V2 Tesseract orientation.** The same regions, but read with Tesseract: OSD (`--psm 0`) decides the turn, then the region is read upright.
- **V3 both.** Run V1 and V2, and keep the union of what they read.

If a page has no tall, narrow region, nothing is added and nothing extra is read, so the time cost falls only on pages with a turned line.

## How the words are used (two levels, both reported)

1. **Reading level.** Do the region's words give the value exactly (compared as the final check compares: letters and digits, word run), at the copy's place? This is measured on the 34 documents, against the place where the final check found the copy (the P1 diagnostic `WhereRun`).
2. **Cover level, the only level the bar counts.** This uses the copy rule from P1, applied only to the turned words: a turned run that equals a value the product already covered on that page gets a cover over its box. P1's full rule failed, and this is not that rule: nothing upright is copied. The page is then burned and checked with the product's own redaction engine and final check (`P1Run.java` on the round-13 jar's libraries), as in P1.

Find on the turned words, with 0324's label rule, is the product-shaped step. It is out of scope for a script. The reading level tells us whether that step would have the words to work with.

## Data

- The 53 stopped documents with the product's real covers: B's dumps in `lambda-results/p1/out/` (ts1w zone-on, mig1 stopped 45).
- Must-nots: ts1w's 547 documents (the same dump gives the covers). For v6d/v6/v6e there is no dump; before review they have 0 wrong covers and 0 leaks, so the covered values there are taken as the answer key's true values.
- The 15 ts1w traps (`proof/0295-on-ts1w:test-tools/leak-traps/traps-ts1w.json`). One of them, az-signed, is itself a turned SSN in the margin.

## Pass bar (fixed now)

The design chat's 07:40 points are kept. The base is the product as it stands, because P1 does not go in.

1. Of the **53 stopped documents**, **at least half (27)** are no longer stopped. As a sub-count, of the 34 with a turned margin copy, how many clear.
2. **0 new leaks.** Covers are only added, and this is checked with the product's own final check.
3. **0 new wrong covers**:
   - on ts1w's must-nots, using the product's real covers;
   - on v6d/v6/v6e, using the answer key: no turned run that equals a covered value lies on a must-not's place.
   - As information, not counted in the bar: on all four sets, how many turned runs equal a must-not value. That is the risk a later Find step would carry.
4. **Traps:** the 15 traps' covers stay in place, so the trap outcome is unchanged. The az-signed trap's turned SSN is read at reading level (exact value, at its place).
5. **Time per page is stated**: added reading time per page, mean and worst, and separately for pages with and without a turned region. CPU (the reading venv's torch has no CUDA). The design chat decides on time; there is no bar on it now.

Reported as it comes out, with no re-tuning. The 2.5 ratio and the 1 % padding are fixed here. If no variant meets the bar, it stops.

## Not in scope

- No product code.
- No change to the final check.
- No trimming of text.
- No 180° pages. These are pages turned upside down, not turned lines: a later step, unless V2's OSD gives them for free, which will be reported.
