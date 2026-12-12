# 0337: three general ways to find a value's own label (plan, for the design chat's OK)

Written 12 Dec, nothing run. Follows the read-only look at 0329d's ts1w items with no own label (QUEUE-A 12 Dec 09:01), ordered by the design chat at 09:10. Proof of concept first, with the same bar as 0329d; the product change is a later task.

## Why

In 0329d the clerk named the right kind, but our proof found no own label beside:

| Kind | Items |
|---|---|
| Card | 31 |
| Driver's licence | 34 |
| Date of birth | 24 |
| SSN | 24 |
| Passport | 10 |

Most have a label, but not one the label reader takes:

- **Card slips.** The page title says what the number is ("SALES DRAFT - CARDHOLDER COPY": 19 of the 31 cards).
- **SSNs.** The caption above is misread by OCR ("SSNI No.", "SSNNO.", "S.S.N.", "Soc. Sec. #").
- **Licences and IDs.** The card's field codes carry the label ("4d DLN", "LIC#", "3 DOB").

## The three levers (each general, each its own switch)

### 1. Page title labels its values

- **Title.** The top lines of the page (the first two text rows, or the rows above the first table or field). A document-kind phrase from the language pack must be among them.
- **Language pack.** New lists in all five packs (en, es, pt, de, nl):
  - `title.CREDIT_CARD_NUMBER` (card slip, card authorization, sales draft, cardholder copy, ...), extending today's `card-title`;
  - `title.DRIVERS_LICENSE_NUMBER` (driver licence, driver's license, carteira nacional de habilitação, Führerschein, rijbewijs, permiso de conducir, ...);
  - `title.PASSPORT_NUMBER`;
  - `title.NATIONAL_ID_NUMBER`.
- **Rule.** On such a page, a value of that kind's **strong** shape (card: Luhn; licence: the state-format check `plausibleLicense`; passport and ID: the zone's check digits or the kind's shape) counts as having its own label, only when:
  - **no other label claims it** (`otherLabel` empty);
  - **it is the only value of that shape on the page**, so one slip with one card number qualifies and a statement listing several numbers does not.
- **Switch:** `securedoc.detection.own-label.title.enabled`.

### 2. A caption read through OCR's misreadings

- **Rule.** A caption (left on the row, or the caption directly above, as `OwnLabelRule` reads them today) matches a kind's label phrase when, with spaces and punctuation removed and lower case, it equals the phrase. Examples: "S.S.N." = "ssn"; "SSNNO." = "ssnno" = "SSN No.".
- **Edit distance.** One letter of difference is allowed only for phrases of 5+ characters ("ssnino" vs "ssnno"), two only for 10+. Never for shorter phrases: "SSN" alone must be exact.
- **Guard.** A misread caption counts only when it is **not also within that distance of another kind's label** or of a business-identifier phrase (`business-identifier` list), so "Acct No." never drifts into "SSN No.".
- **Switch:** `securedoc.detection.own-label.caption-misread.enabled`.

### 3. ID-card field codes as labels

- **Rule.** On a page whose title names a licence or ID card (lever 1's lists), the AAMVA-style field codes label the value right after them on the row:
  - `4d` / `DLN` / `LIC#` → licence number;
  - `3` / `DOB` → date of birth;
  - `4a` and `4b` are already date roles (0313).
- **Language pack.** New list `field-code.<KIND>` in each pack.
- **Guard.** Only on such a page: "3" or "4d" elsewhere is never a label.
- **Switch:** `securedoc.detection.own-label.field-codes.enabled`.

All three only **add** an own label. None removes one or changes another kind's decision. A value still needs its kind switched on, and every other rule (date role, other label, business number) runs as today.

## Proof of concept (CPU, no GPU)

The PoC changes only the **proof**, so it reuses 0329d's clerk answers (`queue/docs/clerk-poc-answers-d`, the C1 prompt unchanged) as fixed inputs. This is said now, before any run.

- **Script.** `Proof.java decide --rules d --levers title,caption,codes`. The levers are written in the script as a wrapper around `OwnLabelRule` (product code unchanged), reading the language packs from the `next` jar's resources plus the new lists in a PoC file.
- **Runs.** Each lever alone and all three, on ts1w, v6d, v6 and v6e.
- **Must-not check, the safety part.** Over **every suspect** of the four sets (not only the asked ones), count the values that gain an own label with the levers on and are must-nots or keyed with a switched-off kind. Each one is a would-be wrong cover. The bar needs 0.
- **Scorer.** `score-c.mjs` with the 09:10 fix, unchanged.

## Bar (fixed before the run)

| Item | Needed |
|---|---|
| New leaks | **0** |
| New wrong covers (ts1w, v6d, v6, v6e) | **0** |
| Must-nots newly given an own label (every suspect) | **0** |
| Traps (ts1w) | **15 of 15** |
| Found but asked settled | stated, from 0329d's 117 of 306, per lever |
| Time | stated (CPU) |

A lever that breaks the bar alone is reported and left out; the others are judged without it. No re-tuning of a lever after its run.

## Then

If the PoC passes:
- a product task adds the passing levers to `OwnLabelRule` / `OwnLabelRuleReader`, behind their switches, default off;
- the new lists go into the language packs, with tests per pack;
- the proof is `qualify.mjs`, as for 0336.

The levers also help detection without the clerk, since the rule readers use the same `OwnLabelRule`; that proof measures it too.

No other product's name or behaviour in code.
