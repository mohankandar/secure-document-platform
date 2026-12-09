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

**Source B: our reader's lines** (fallback if 0290 shows Docling is too slow or misses tables on old scans):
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

## 8. The 7 detection holds in the owner's 8 Dec run (58 cases, Review 13 = 6 field checks + 7 detection)

| # | Set | Today's reason | What the layer adds | Expected |
|---|---|---|---|---|
| 1 | v6e | FINAL_CHECK:CARD (card-auth slip; the final check finds a card number uncovered) | Region **table** on the slip: the number sits under "Card No." (context label). Luhn passes (value check). Two sources, so it is covered at detection and the final check finds nothing. | decided (covered) |
| 2 | v6e | OTHER_LABEL_CLAIMS + UNREADABLE_AFTER_LABEL on CREDIT_CARD_NUMBER (same slip: "Credit Card # Exp." read as one line, "Exp." taken as the value) | Region **table**: "Exp." is its own column header. The card number's cell links to "Card #" and the expiry's to "Exp.". The two labels no longer compete; Luhn passes. | decided (covered) |
| 3 | v7x | STRONG_SHAPE_NO_LABEL:SSN (nine digits in a sentence, no label next to it) | Region **text**: the sentence before names whose number it is ("…the taxpayer's identification number…"). With the SSN range check, two sources: covered. A sentence naming another kind (an account or order number) gives a conflict, so Review. | decided, if the sentence names it |
| 4 | v7x | UNREADABLE_AFTER_LABEL:SSN (marks in the SSN box no reader read: scribble or handwriting) | No value can be read, so no check can pass. The layer still names the **region** (form field "SSN"). The proposed cover stays as today: covered at the field, with Review. | stays in Review (right: nothing to prove) |
| 5 | v7x | OTHER_LABEL_CLAIMS:SSN (another label nearer than the SSN label) | **Form** region: the value's own field box has the SSN label; the other label belongs to the next field. With the SSN range check: covered. | decided |
| 6 | v7x | SHAPE_NOT_VALID:DATE_OF_BIRTH (a DOB label over a value that is not a valid date as read) | Second reader (docTR vs Tesseract) reads the same box. If both read the same valid date, that is two sources: covered. If they disagree, Review. With a zone on the page (0291), a confirmed zone DOB equal to it proves it. | decided when a second read agrees |
| 7 | v7x | CHARACTERS_UNSURE:BANK_ROUTING_NUMBER (low-confidence characters) | ABA 3-7-1 check on the read characters, plus the **cheque/MICR** region or a "Routing" field label. Both pass: covered. Check fails: Review. | decided when the check passes |

Expected: 4 to 6 of the 7 are decided without a person. #4 stays in Review by design, and #6 depends on the second read. So Review goes from 13 to about 8-9 of 58; the 6 field checks are not touched by this layer. Each row is a hypothesis until measured: proof is v6d/v6/v6e/v7/v7x and ts1w with the switch on vs off, and the 14 + 15 traps.

**Open:** I wrote the slip and the v7x reasons from B's scorecards (reasons and documents, no values). Before code, B's per-case table gives the exact page for each; one look per page confirms the region type.

## 9. Speed and volume (R4, R11)

- The layout model and TableFormer run on CPU. 0290 measures seconds per page. Budget: ≤ 1 s a page for layout. TableFormer runs only on pages with a table region.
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
- Licences: Docling and TableFormer MIT (0290 reports the weights' licence). No other new model.

## 11. Order of work (proposed)

1. 0290 result: are Docling's regions good on our pages (and old scans) and fast enough on CPU? If not, Source B only.
2. Regions + context records, with the switch, no decisions changed: a debug trace shows region and context per candidate. Measure how often the context names the kind correctly.
3. The confirm step for value checks + context labels (holds 1, 2, 3, 5, 7).
4. The second-reader source (hold 6).
5. The grounded AI question.
6. Week 3: learning from Review keyed by layout + region + label (R8).

No other product's name or behaviour in this design.
