# A value inside a longer text word: first look (F7)

Written by C for A (design chat 2026-12-10 05:08). Read-only, with no product change. It is based on `next` `e44dea55`
and the 9 Dec Lambda night's LV-RED-005 lines (`C:\dev\lexavault\lambda-results\mig1-night-lambda1-20261209\red005-lines.txt`).

## Summary

- **The cover never trims the text layer by value or by word.** Any page with a cover is drawn as a picture, and
  none of its original text is kept. With searchable pages on, its text layer is OCR of that already-covered picture.
  So "remove the whole word from the text layer, leave the visible cover as it is" is not a choice the engine has.
  It would also hide the symptom: if OCR reads the value from the covered picture, the value is **visible on the
  delivered page**, so it is a real leak that LV-RED-005 caught.
- **All 45 values of the night were found on the same page they were covered on** (33 as a run of words, 12 inside
  a longer word), always in that page's text (`in=PAGE_TEXT`). Each one is a **second occurrence on the page that
  got no cover of its own**, not text left over from under a box.
- A proposal follows: "a value covered once on a page is covered everywhere on that page", including inside a
  longer word, plus one self-correcting round driven by the final check.

## Where things are decided (code)

| Step | Where | What it does |
|---|---|---|
| Cover | `PdfBoxBurnFlatRedactionAdapter.redact` | A page with targets is rendered (150 DPI), black boxes drawn, added as an image. Searchable on: `addInvisibleText(recognize(image))`, the OCR of the covered image. A page with no target is copied with its own text. |
| Value check (LV-RED-005) | `PdfBoxRedactionVerificationAdapter.redactedValueInText` with `RedactedValues.find` | Each output page's text (plus turned text, task 0300) is compared with every covered value, letters and digits only and lower case, at least 4 characters. **WORD_RUN** means consecutive words that join to exactly the value. **INSIDE_WORD** means one word that contains a value of 8 characters or more. The first match stops the document. |
| Pattern check on the finished file (FINAL_CHECK, to Review) | `secondcheck/FinalPatternCheck` | Reads the finished file as a reader would (OCR where a page is a picture) and runs the pattern rules again. It holds a page with a kind that is on. |
| Where a finding is placed | `FindingLocationMapper` (word boxes from the reader's spans; MRZ share-of-word boxes, `resolveMrzWordBox`, `mrzDateInWholeLineWord`) and the pattern matcher in `SensitiveDataDetectionService` | Pattern matches need a word boundary on both sides (the `before && after` test near line 1375), so **an occurrence inside a longer word never becomes a finding.** Some placements take a value only when it occurs once (`uniqueIndexOf`, and the M1 rule in `resolveMrzWordBox`). |

## What the night shows

From `red005-lines.txt` (45 documents; codes only):

| Form | Documents | Covered page = found page |
|---|---|---|
| WORD_RUN (SSN 22, card 9, DOB 2) | 33 | 33 |
| INSIDE_WORD (national ID 12) | 12 | 12 |

Scanned documents stopped far more often than digital ones (28 of 132 vs 3 of 34, report 0299 F7).

Likely causes, to confirm on one bundle each before building:
1. **INSIDE_WORD (12):** the number also stands inside the ID card's machine-readable line (A's finding), one long
   word with `<` fillers. The visual-zone number is covered and the MRZ copy is not, because no pattern matches
   inside a word.
2. **WORD_RUN on scans:** the second copy was read differently at detection than by the output OCR, for example one
   digit misread at detection. The detector didn't match it, but the output OCR (a different image: 150 DPI ×2,
   already covered) reads it correctly. This fits the scanned/digital gap.
3. **WORD_RUN on digital documents (3):** a second occurrence that a placement step dropped, for example a value
   placed only when it occurs once on the page.

## Proposal (general; for A to judge and size)

**P1: cover every occurrence of a covered value on its page.** At cover planning time, using the page's reader words
(the same text detection used), search each value that will be covered, compared as the final check compares it.
Every occurrence not already under a cover gets one:
- a run of words: the words' boxes, as for any finding;
- inside a longer word: the value's share of the word, with the character pitch taken from the word's box, as
  `resolveMrzWordBox` already does for MRZ lines, padded by one character on each side. Use the whole word when it
  is short (for example 2× the value plus 4 characters or less).

The visible cover then grows, and the text layer follows by itself because it is OCR of the picture. This only
ever covers more, and only exact repeats of a value already decided to be covered. A person's keep-visible choice
for that place stays honoured, as the final check does today.

**P2: one self-correcting round from the final check (covers cause 2).** When LV-RED-005 finds a value on a covered
page, the output OCR words that matched have boxes, because `addInvisibleText` places them. Add covers there,
redraw that page once and check again. If it is still found, LV-RED-005 stops the document as now. At most one
round per document, and logged (codes only). This handles copies the detection reading missed.

**Limits for very long words.**
- MRZ lines are monospace (OCR-B, 44 characters), so share-of-word is exact enough: the existing 0179/0224 code
  shows the approach.
- In proportional fonts, share-of-word is approximate, so pad by one character. If the value is over half the
  word, cover the whole word.
- Never cover a whole MRZ line for one value: it would hide the name and dates the owner wants kept, against the
  0188 "no over-redaction" line. With the MRZ switches off, only the value's share is covered.
- Values under 8 characters inside a word stay out, as in the final check, to avoid chance matches.

**Open point to check (not yet confirmed):** with searchable pages **off**, a covered page has no text, so LV-RED-005
can't see a second copy there. `FinalPatternCheck` still OCRs the picture, but its pattern rules also need word
boundaries, so **a number inside an MRZ line on a covered page may pass both checks with searchable off**. P1
closes this either way. A Postgres-free unit test on one made-up ID-card page would settle it.

## Tests a build would need

- A made-up ID card page: number in the visual zone and inside the MRZ line. Both covered (P1), the MRZ name and
  dates still readable, final check clean, with searchable on and off.
- The same SSN twice on a page, once read with one wrong digit at detection: P2 covers it in one round. A value
  still found after the round: LV-RED-005 as now.
- A value occurring once: output unchanged byte for byte (no new covers).
- The v6d/v6/v6e proof (0 leaks, traps held), and the mig1 night's stopped count, expected well below 45.
