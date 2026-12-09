# 0295 design: the page-type and context layer (R3, R10)

Date: 2026-12-08. Design only, no code. Asked by: design chat 22:12 (plan §7, week 2).
Branch: `feature/0295-context-layer-design`, from `next` `89c941ce`.
Switch: `securedoc.detection.context-layer.enabled`, default **off**. It is turned on per set only by measurement (principle 3).

## 1. What it is for

Today a value is decided by:
1. the own-label rule (its label is next to it, and it has the kind's shape);
2. the text AI and the vision AI;
3. then the second check and the final check.

When these disagree or lack a label, the value goes to Review. The recurring Review reasons (plan §6.3) come from one missing piece: **the page's own structure**. A taxpayer SSN is named by its sentence, a card number by its slip's table header, a DOB by the form box it sits in. Each fix so far added a rule for one layout.

The layer adds one general step: every candidate value gets its **context** from the page's structure. Then a value with proof from two separate sources is decided without a person. Anything else goes to Review, as today.

It never removes a cover. It only turns a Review into a decision when two separate sources agree (fail closed, as today).

## 2. Where it sits

```
reader words (docTR / Tesseract)
  -> regions         page type and regions: sentence text, table, form, picture, zone
  -> context         per candidate: sentence before/after | table header (+ row label) | form label | zone
  -> checks          proof by the value alone: shape, check digits (ICAO 9303 zone 0291, Luhn, ABA, later BSN 11-test, IBAN mod-97)
  -> one AI question only for candidates still open: "is word #17 the holder's SSN?" -> answer = word numbers (grounded)
  -> confirm step    two separate sources agree -> decide; else Review (today)
  -> (week 3) learning from Review: keyed by page layout + region + label (R8)
```

It runs inside detection, after the reader and before the own-label decision is final. The rules, burn check, second check and final check are unchanged and run after it.

## 3. Regions (step 1)

**Source A: Docling layout + TableFormer** (0290 trial; MIT, CPU). Regions are:
- text (paragraph);
- table (with cells, header rows and header-to-cell links);
- form (key-value);
- figure;
- page header and footer.

**0290 result (9 Dec, `docs/work/0290-report.md` on `feature/0290-docling-trial`):**
- No form or key-value regions came out: our forms come out as **tables of label and value cells**. 85 % of typed-page values sit in a table cell, 75 % beside a label naming their kind, only 35 % under a real header. So the context step reads **the neighbour cell** (left, then above), not only headers.
- Scans: Docling finds the tables, but its own OCR is off (PaddleOCR-derived models are excluded), so the cells are empty. The product puts **our reader's words into Docling's cell boxes**; Docling never reads again.
- Free text (letters, statements, e-signed agreements; v7, v7x) has **no tables**. Five of the seven holds (section 8) are such pages, so Source B is **required**, not a fallback.
- CPU: 2.0 s a page median (layout + TableFormer, 4 threads).

**Source B: our reader's lines** (required for free text, and the fallback where Docling is unsure or too slow):
- runs of lines with sentence punctuation are text;
- aligned columns of word boxes (x-overlap over at least 3 rows) are a table, with the first row above the columns as its header;
- "Label: value" or a label over a box is a form field;
- the 0291 zone is its own region.

This needs no new model and is already half there (`OcrLabelBinding` column labels, the 0235 caption-above rule).

**Page type:**
- One of: contract, application form, statement, card slip or imprint, ID document, cheque, letter or correspondence, tax form, other.
- Read from the regions' mix and a small word list per type (owned by us, shipped in releases: principle 1).
- Page type only chooses **which context counts first**:
  - a cheque: the MICR line;
  - an ID document: the zone and its field codes;
  - a tax form: its box numbers.
- It never decides a value on its own.

**Every era (R10):**
- 1970s typewriter, carbon, dot-matrix, imprint slips (raised digits, often partly missing), fax and microfilm-like scans, handwriting.
- For each of these, regions come from line geometry, not from fonts.
- Where the layout model's confidence is low (a faint carbon), the page falls back to Source B. If both are unsure, the page keeps today's path.
- B's 0289 set has every era; the measurement is per era.

## 4. Context (step 2)

Each candidate value (from the rules, the AI or the vision model) gets one context record:

| Region | Context |
|---|---|
| text | the sentence it is in, and the one before (Presidio-style window: the words naming whose number it is, e.g. "the taxpayer's", "the co-borrower's", "employer's") |
| table | its column header (TableFormer's header link, or Source B's column label) and its row label |
| form | its field label (the own-label rule's label, now with its region) |
| zone | the zone's field (0291: document number, date of birth, optional data) |
| figure | none (the vision path decides, as today) |

Context is **words with their numbers on the page**, never free text. So any later step can only point to real words.

**Both sides of a value (design chat 01:50, 9 Dec).** Context is read **before and after** the value: the label may follow it. v6e-16's card number (a fax-scanned card form) was missed by Find because its label came after the number on the same line ("<number> (Credit Card #)"); only the final check's vision re-read caught it, every round since 6 Dec (0296). The text window takes the words after the value up to the line's end and the next line's start; a form field takes the label to its left, above, **and** to its right. A label after the value counts as an own label only when nothing else lies between them.

## 5. Checks with proof (step 3)

Proof from the value alone:
- shape;
- SSN issuable ranges;
- ITIN 9xx;
- Luhn (card numbers);
- ABA 3-7-1 (routing numbers);
- ICAO 9303 check digits (0291);
- later BSN 11-test and IBAN mod-97 (Europe).

A check that passes is proof of kind. A check that fails is proof it is **not** that kind: it stays readable unless another kind claims it, as today.

## 6. One focused AI question (step 4)

Only for a candidate still open after steps 2-3:
- One question per candidate, batched per page.
- It names the candidate by its word numbers and gives its context words, e.g. "Words 41-43 are under the column header 'Card No.' on a card imprint slip. Is it the cardholder's card number? Answer: kind and word numbers."
- The answer must quote word numbers that exist and hold the value; anything else counts as no answer.
- This is the same grounding as 0287 word-pick for vision; the text path gets it first, as it needs no new model.

## 7. Confirm step (step 5)

**Decide automatically** only when two **separate** sources agree on kind and place. The sources:

| Source | Example |
|---|---|
| context label | sentence, header or field label naming the kind |
| value check | Luhn, ABA, ICAO, SSN range |
| grounded AI answer | the AI quotes the value's word numbers |
| zone | 0291 |
| second reader | the same characters read by the other OCR engine |
| learned layout (week 3) | R8 |

- **Separate** means not derived from each other. The AI answer and a label the AI was shown count as one source unless the value check also passes.
- One source, or a conflict: Review, as today, with the reason and **where** it came from (step and region; R8's "show where the problem was").
- Never: a single source deciding "not sensitive" against a value check that passes.

### True review and system review (owner 01:19, 9 Dec; design chat 01:22)
Every Review reason the product gives says which of two kinds it is:
- **True review:** the page itself cannot be read. Both readers and vision find no readable value where the label says one should be, or the image is too poor. The reviewer sees "Unreadable on the scan: check the paper original if needed".
- **System review:** the value is readable, but our checks could not decide. The reviewer sees "LexaVault could not confirm: please decide".
- The confirm step sets the kind with the reason: **true** only when every source that could read the place (reader 1, reader 2, vision) found no readable value there, or the page's image quality is below the floor. Anything else is **system**. When unsure, **system** (it is the one we must fix, so it must never be hidden as "true").
- R8's "top recurring Review reasons" view counts the two apart; the system share is our gap.
- **Target (owner 01:22): system review 1-3 % of cases**; true review is not counted. Example: 6 of 100 cases in Review, 3 of them true review: system review 3 %, within target. This layer is judged on system review %.
- **Measured, never assumed:** before this goes live, the product's true/system split is compared with B's `humanReadable` answer key per held value (sets v6d/v6/v6e/v7/v7x and ts1w). Report both errors: a value a person can read shown as "unreadable" (the worse error: it hides our gap and may send a person to the paper for nothing), and an unreadable value shown as "could not confirm".

## 8. The 7 detection holds in the owner's 8 Dec run (58 cases, Review 13 = 6 field checks + 7 detection)

Pages from B's list (22:24; case, file and page, no values):

| # | Case, file, page | Today's reason | What the layer adds | Expected |
|---|---|---|---|---|
| 1 | v7x-09 docusign contract, purchase agreement p1 | STRONG_SHAPE_NO_LABEL:SSN (nine digits in the contract's text, no label beside it) | Region **text**: the sentence (or the one before) names whose number it is. With the SSN range check that is two sources, so covered. A sentence naming another kind (account, order, loan) is a conflict, so Review. | decided, if the sentence names it |
| 2 | v7x-07 passport page p1 | SHAPE_NOT_VALID:DATE_OF_BIRTH (the zone's check digit is wrong **on purpose**) | Region **zone**: 0291 does not confirm a zone whose digit fails, so there is no second source. | **stays in Review** (right: a planted bad digit must reach a person) |
| 3 | v7x-10 credit application p1 | UNREADABLE_AFTER_LABEL:SSN (marks in the SSN field no reader reads) | Region **form** names the field, but nothing can be read, so no check can pass. Covered at the field with Review, as today. | **stays in Review** (nothing to prove) |
| 4 | v7x-13 autopay enrollment p1 | CHARACTERS_UNSURE:BANK_ROUTING_NUMBER (the value split over two lines) | Region **form**: both pieces sit in the "Routing" field's region, and the joined value passes ABA 3-7-1. Two sources, so covered. The check fails: Review. | decided when the check passes |
| 5 | v7x-14 bank statement p1 | OTHER_LABEL_CLAIMS:SSN (another label nearer than the SSN label) | Region **form/table**: the value's own field or column has the SSN label; the nearer label belongs to the next field. With the SSN range check: covered. | decided |
| 6 | v6e-09 card-auth form p1 | OTHER_LABEL_CLAIMS + UNREADABLE_AFTER_LABEL on CREDIT_CARD_NUMBER ("Credit Card # Exp." read as one line, "Exp." taken as the value; the page also has a CVV) | Region **form**: "Card #" and "Exp." are separate fields, each with its own value box. The card number's box passes Luhn, and "Exp." is no value. | decided (covered) |
| 7 | v6e-16 card-auth form p1 | FINAL_CHECK:CARD (detection did not ask; the final check found a card number uncovered) | Region **form**: the card field's value with Luhn is covered at detection, so the final check finds nothing. Why detection missed it is looked at on the page before code (a missed value, not a hold reason of the rules). | decided if the region holds the value |

Expected: 5 of the 7 decided without a person (1, 4, 5, 6, 7). 2 and 3 stay in Review by design. So Review goes from 13 to about 8 of 58; the 6 field checks are not touched by this layer. Each row is a hypothesis until measured: proof is v6d/v6/v6e/v7/v7x and ts1w with the switch on vs off, and the 14 + 15 traps.

## 9. Speed and volume (R4, R11)

- The layout model and TableFormer run on CPU: **2.0 s a page median, 90 % under 5.1 s** (0290, 4 threads). Above the ≤ 1 s budget first set here, but small beside the product's ~83 s a page on CPU (0292) and ~7-12 s a page on GPU. TableFormer runs only on pages with a table region; free-text pages can skip Docling once the page type is known.
- The AI question runs only for open candidates (today about 1 in 10 pages has any).
- Overnight batches: regions are computed once per page and kept with the page's reading (no new table; in memory for the run). Restarting a stopped batch recomputes them.

## 10. Switch, tests and rollout

- `securedoc.detection.context-layer.enabled` (default off), named on STARTUP_SETTINGS. Sub-switches for the region source (`docling` / `reader-lines`) and the AI question.
- Tests:
  - unit tests per region kind and per confirm rule, both switch positions;
  - "never fewer covers" is a property test: with the switch on, every value covered with it off is still covered.
- Proof:
  - sets v6d/v6/v6e/v7/v7x and B's ts1w, per era;
  - traps 14 + 15;
  - the CPU-speed run (C's 0292 method).
  - Held-back ts1h is only for the final score (R3).
- Licences: Docling code MIT; layout weights (Heron) Apache-2.0; TableFormer weights CDLA-Permissive-2.0 (0290, from the model cards). Docling's OCR (rapidocr, PaddleOCR-derived models) is never used or shipped. No other new model.

## 11. Order of work (proposed)

1. **Done (0290, 9 Dec):** Docling for forms and tables (neighbour cell; our words in its cells on scans); Source B for free text; 2 s a page on CPU.
2. Regions + context records, with the switch, no decisions changed: a debug trace shows region and context per candidate. Measure how often the context names the kind correctly.
3. The confirm step for value checks + context labels (holds 1, 4, 5, 6, 7).
4. The second-reader source (a value read differently by the two readers; none of the 7 needs it).
5. The grounded AI question.
6. Week 3: learning from Review keyed by layout + region + label (R8).

No other product's name or behaviour in this design.
