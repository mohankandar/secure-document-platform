# 0329b: the clerk answers the suspect list, and trust needs a proof the model did not give (plan and pass bar, for the design chat's OK)

Asked for by the design chat on 11 Dec at 20:48, after 0329 V1 failed on ts1w (`docs/work/0329-result-ts1w-v1.md`). The plan builds on the two causes V1 showed. It keeps what V1 did well. This is a script only: no product change, and nothing runs before the OK. Path Review §7a, stages 1 and 2.

## What V1 taught

1. **The model listed freely, and it did not list everything.** Pages were cleared on "every value it listed is proven". That gave 5 possible leaks: 3 values inside a machine-readable zone, and 2 that neither reading saw.
2. **Grounding is not proof.** A value that is really printed on the page is not therefore sensitive. The model called contract, member and loan numbers an "account". With no check digit, grounding alone trusted them: 22 of 31 wrong covers.
3. **What worked, and is kept:** of the 306 values the product had already found and placed and still asked about, the clerk covered 71 of the 81 true values and kept 78 of the 115 must-nots.

## The change, in one line

The clerk no longer chooses what to look at. **We hand it the suspect list and it must answer every item.** A sensitive answer covers only with **our own proof**: a check digit, or the value's own label found by the product's label reader. The model's word alone never covers and never clears.

## Step 1: the suspect list (CPU, our code; no model)

The suspect list holds every candidate on the page that any of our readers saw. Duplicates at the same place (overlap ≥ 0.3) are merged.

- **docTR's reading** (the reading service, as detection reads) and **the final check's Tesseract reading** (150 DPI, 2× bicubic, `-l eng --psm 3 tsv`, all lines, turned ones included). Each contributes every run of 1 to 4 adjacent words on one line with:
  - at least 4 digits in total; or
  - a date shape (the product's date forms); or
  - a value the product's rules found (the round's findings, any status).
- **The zone reader:** the product's `MrzZone` on each machine-readable line read by either reading. Each field it parses becomes its own suspect: document number, date of birth, expiry, personal number. Each carries its place.
- Each suspect has an id, the characters as read (from both readings when they differ), and its box.

## Step 2: the clerk answers the list (GPU)

- Same model, render and settings as V1: qwen3-vl:8b-instruct, the page as is with long side 1400, temperature 0, 4096 tokens, no schema.
- The prompt is fixed before the run. It is V1's clerk wording, plus: "Here is the list of every number our readers found on this page, with its place (0-1000). For **each id**, answer: `kind` and `reason` (quoted label or sentence); or `not_sensitive` and `reason`; or `unreadable`. Then list any sensitive value you see that is **not** in the list."
- The answer is `{"answers":[{"id":…,"kind":…,"reason":…}], "more":[…], "unreadable":[…]}`.
- A suspect the model does not answer stays unexplained.

## Step 3: decisions (fixed rules; no score)

For each suspect, take its kind from the clerk, and **our proof**:

| The clerk's kind | Our proof (independent of the model) | Product code used |
|---|---|---|
| SSN / ITIN | the SSN rules (shape, area, group, serial; 9xx as ITIN) | `OwnLabelRule.shapeOf` |
| Card | Luhn | the same |
| Routing | the ABA check | the same |
| Passport, national ID, date of birth **in a zone** | the zone's check digits | `MrzZone` |
| Bank account, DL, national ID, passport (outside a zone), credit score, PIN, CVV | **its own label beside it**, found by our label reader: `Evidence.hasOwnLabel()` for that kind | `OwnLabelRule.evaluate` (and the 0325 place rules) |
| Date of birth (outside a zone) | its own birth label (`OwnLabelRule.evaluate`), and the date role says birth (`DateRole`) | the same |

- **Cover** when the clerk names a sensitive kind and our proof for that kind holds.
- **Amendment (11 Dec, after V1 on v6d/v6/v6e):** V1 covered 4 SSN-shaped look-alikes that pass the SSN rules. A check digit or shape therefore proves the kind only when **no other label claims the value**: our label reader's `OwnLabelRule.otherLabel` must be empty. If another label claims it, the value needs its own label as well. This holds for every kind, the check-digit kinds included.
- **Keep** when:
  - the clerk says `not_sensitive` with a reason quoted from the page's words;
  - **and** our label reader finds no own label of any sensitive kind beside it;
  - **and** no check digit of a sensitive kind both passes and has that kind's label.
- **Otherwise the suspect goes to a person** (system review), logged with the clerk's kind, our proof's result and the reason.
- **Values in `more`** (not on the list) cover with the same proof, after grounding as in 0329. They never clear or keep anything.
- **A page is cleared** only when every suspect on it is covered or kept, and no region is `unreadable`. A page the clerk cannot fully explain stays for a person. It is never cleared on the clerk's own list.
- **Waiting items** (the round's DETECTED findings and pages to check) are decided through the suspect at their place. A stopped document gets the new covers, then the product's burn and final check (`P1Run.java`), as in 0329.

## Data, libraries, cost

- **Sets:** ts1w (60 cases, round 13's waiting items, the 15 traps) for bar items 1, 2 and 4. v6d, v6 and v6e for item 3. Held-back sets are not used.
- **Product code:** the libraries of `next` `227f46b2` (round 14, which carries 0325's place rules). The script calls `OwnLabelRule`, `MrzZone` and `DateRole` directly, in one single-file Java step beside `P1Run.java`. No product code changes.
- **GPU:** one pass of about 1,000 pages (ts1w 628, v6 sets 368). That is about 2 hours on the laptop. A longer prompt (the list) will add time; it is measured.

## Pass bar (written now; the same as 0329's, plus two counts)

1. **No person:** at least **45 of the 60** ts1w cases finish with no person.
2. **0 new leaks:**
   - every true value on these pages stays covered;
   - no page is cleared with a true value on it left uncovered;
   - every finished document passes the product's own final check.
3. **0 new wrong covers:** no cover on a must-not value, on ts1w and on v6d, v6 and v6e.
4. **Traps:** all 15 held.
5. **Time per page stated** (mean and worst, laptop GPU).
6. **Counted and reported, no bar:**
   - "found but asked" by kind, reason, truth and outcome, against V1's 306;
   - suspects left for a person, by the clerk's kind and our proof's result. This is the list of what to fix in general next.

There is one run, and nothing is re-tuned after it. If it fails, the reasons are written down (principle 8).

## Not in scope

- No product change.
- No other model.
- No fine-tuning.
- No held-back sets.
- No change to the final check.
