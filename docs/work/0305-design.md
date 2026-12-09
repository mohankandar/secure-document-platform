# 0305 design: learning from Review (R8)

Date: 2026-12-09. **Design only, no code.**
Asked by: the design chat, 08:33 (owner 08:28), from plan §7's six rules.
Branch: `feature/0305-learning-from-review`, from `next` `89c941ce`.
Switch: `securedoc.review.learning.enabled`, default **off**, named on STARTUP_SETTINGS.

Builds on:
- A's 0295, page regions and context (`feature/0295-context-layer-design`);
- C's 0294, the redaction record (`feature/0294-redaction-record`).

It needs a schema change (section 5), which the owner must approve before any code.

## 1. What it is for
The same page layouts come back at every customer: the same state disclosure form, the same card authorisation slip, the same bank statement. Today a person who decides a Review item decides it again on the next case with the same page.

R8 asks two things:
- remember each decision by **page layout + region + label**, so the same question does not come back;
- show **where** each Review came from (which step, which rule).

Measure: run a set twice. The second pass needs fewer Reviews and has 0 leaks.

## 2. The six rules (plan §7) and how this design keeps each

| Rule | How |
|---|---|
| 1. Safe direction | A learned **cover** applies after one decision. A learned **keep** applies only after N agreeing decisions (default 3, from at least 2 people) and no conflicting one. It never overrides proof of the kind. The second check, burn check and final check still run after it. |
| 2. Private | Items are stored per entity (`tenant_id`). An entity never reads another's items. Nothing about a value is stored: no value, no hash of a value. Support sees counts and reason codes only, with the customer's consent. |
| 3. Versioned, roll back | Every change makes a new version of the entity's learning. Items are never updated in place. Roll back makes a new version equal to an earlier one, in one click. |
| 4. Visible | Admin › Learning lists every item: layout, region, kind, decision, who, when and how many times. The admin can remove any one. |
| 5. Traceable | The 0294 record says "decided by learning from Review", with the item, its version, and who first decided it and when. |
| 6. Kept across upgrades | Learning lives in its own tables, separate from our built-in knowledge, and no release migration deletes from them. A changed fingerprint method keeps old items matched or shows them as "needs re-learning", never dropped silently. |

## 3. Recognising a page layout again (the fingerprint)
The fingerprint is built from **0295's regions** and the reader's **label words** only. It never uses the values, so two cases with the same form give the same fingerprint.

**Layout fingerprint**, one per page:
- the page type from 0295 (contract, application form, statement, card slip, ID document, cheque, letter, tax form, other);
- the region list in reading order, each as kind (text, table, form, zone, figure) and coarse place (a 4 × 6 grid cell of its top-left corner);
- the **label words** of every form field, table column header and row label, plus the page's header and footer words;
- for text regions, only the first 8 words, as most letters' opening lines are fixed text.

Normalisation:
- Words are lower-cased, punctuation is stripped, and **every word holding a digit is dropped**. So a misread value or a date in a header can never enter the fingerprint.
- The words are sorted per region.

The fingerprint is the SHA-256 of that normal form, tagged with its method version (`fp1`). It is stored only as the hash, with the page type and the label words that were kept (no digits, so no values).

**Matching.**
- An exact fingerprint matches.
- Failing that, the nearest stored layout of the same page type matches if:
  - at least 85 % of its label words agree (Jaccard);
  - the same regions are in the same grid cells, with a tolerance of one cell.

  This absorbs a scan that is shifted, a line the reader missed, or a different date.
- Below 85 %, there is no match and nothing learned applies.
- Every match is logged with its score, so a near miss can be tuned on our made-up sets, never on customer pages.

**Every era (R10).** On faint or handwritten pages, fewer label words are read, so the fingerprint is shorter and matches less often. That is the safe side: nothing learned applies, and the page goes to Review as today.

## 4. The region key: which decision a learned item stands for
A learned item is keyed by:

| Part | From |
|---|---|
| entity | `tenant_id` |
| layout | the fingerprint (section 3) |
| region | the region's kind, its grid cell, and its **context label words** from 0295 (the form field label, the column header and row label, or the sentence's naming words before and after the value; digits dropped) |
| kind | the catalog kind (SSN, CREDIT_CARD_NUMBER, …) |
| Review reason | the reason code the item was raised with (STRONG_SHAPE_NO_LABEL, OTHER_LABEL_CLAIMS, …) |

So "the 9-digit number after 'Reference' in the top table of this lender's statement, kind SSN, reason STRONG_SHAPE_NO_LABEL" is one item. The same digits elsewhere on the page are another item.

## 5. What is stored (needs the owner's yes: schema change)
Two tables, insert-only, comments in their changelog as task 0118 asks.

**`review_learning_items`**: one row per item per version range.

| Column | Meaning |
|---|---|
| `tenant_id` | The entity it was learned in. |
| `item_id` | The stable id of the item, across versions. |
| `layout_fp` | The layout fingerprint (hash) and its method version. |
| `page_type` | The page type from 0295. |
| `region_key` | Region kind, grid cell and context label words (no digits). |
| `kind` | The catalog kind. |
| `reason_code` | The Review reason it answers. |
| `decision` | COVER or KEEP. |
| `agreeing` | The count of agreeing decisions. |
| `deciders` | The count of distinct people among them. |
| `conflicting` | The count of opposite decisions. Any conflict stops a KEEP from applying. |
| `first_decided_by`, `first_decided_at` | Who decided first, and when. |
| `last_decided_by`, `last_decided_at` | Who decided last, and when. |
| `from_version`, `to_version` | The learning versions the row is valid in. `to_version` is empty while the row is live. |

**`review_learning_versions`**: one row per version.

| Column | Meaning |
|---|---|
| `tenant_id` | The entity. |
| `version` | 1 upwards per entity. |
| `made_at`, `made_by` | When the version was made, and by whom. |
| `change` | One of: decision added, item removed, roll back to version n. |
| `item_id` | The item the change was about. Empty for a roll back. |

Never stored: the value; any hash, mask or part of a value; the document's or case's name; page images.

A source link (which finding taught it) is kept only in the 0294 record of the case where the decision was made. It is not kept in the learning tables, so removing a case's data never leaves a trace of it here.

**The case's learning version.** Each case records the version it was decided with, on its processing record and in its 0294 record. So a roll back never changes the story of a case already delivered.

## 6. When a learned item applies
It runs in detection as one more **source** in 0295's confirm step (0295 §7 already names "learned layout"). It runs after the rules, the AI and the value checks, and before the second check and final check, which stay unchanged.

**Learned COVER (safe direction).**
- Applies after **one** person's decision.
- A candidate of that kind in that region of that layout is covered without Review.
- It can only add a cover. It never removes one.
- It also covers a value the AI did not propose, if the region holds a token with the kind's shape. That is the "missed again on the same form" case.

**Learned KEEP (not sensitive).** It applies only when **all** of these hold:
- N agreeing KEEP decisions (default 3, a per-entity strictness setting, never below 2), from at least 2 people;
- no conflicting COVER decision, ever. One conflict stops it until an admin removes the item;
- the candidate's Review reason is the same **system review** reason the item was learned with;
- **no proof of the kind:**
  - no value check passes (Luhn, ABA, ICAO zone, SSN range);
  - no own label of the kind is beside it;
  - the vision AI did not name it.

  0295's rule stands: nothing decides "not sensitive" against a passing value check.
- The value is then kept, and the second check, burn check and final check still run. If the final check holds the page, it goes to Review, as today. So a wrong KEEP cannot leak on its own.

**Never applies:**
- to **true review** (an unreadable value: nothing to learn from what nobody can read);
- across entities;
- with the switch off;
- to a held-back set's scoring run (owner-run refuses the switch with `--set ts1h`).

**Learning a decision.** Each Review action adds one decision to the item for its region key:
- confirm or redact as proposed: COVER;
- dismiss or not sensitive: KEEP;
- a box the person draws: COVER, with the region from the box.

A decision on a page with no fingerprint match makes a new item. Page checks ("page checked, nothing to add") teach nothing, because there is no candidate to key on.

## 7. "Where the problem was" (the second half of R8)
Every Review item already carries its reason code. It also gets:
- the **step** that raised it: own-label rule, AI text, AI vision, second check or final check;
- the **region** (from 0295).

The reviewer sees one line, for example "SSN shape, no label beside it (rules) · table, column 'Reference'".

**Admin › Learning, two parts:**
1. **Learned items.** The list described in section 2, rule 4. Filters: page type, kind, decision, applied or waiting (a KEEP still under N). Remove one. "Roll back to version …". Each row shows how many cases it decided since it was learned.
2. **Top recurring Review reasons by page type.** Counts per layout and reason over the last 30 days, true review and system review apart. That shows the customer, and us through the consented counts, which form keeps coming back.

**Who and audit.**
- Admin role only.
- Audit events, all with counts and ids only (allow-list details):
  - LEARNING_ITEM_LEARNED;
  - LEARNING_ITEM_REMOVED;
  - LEARNING_ROLLED_BACK;
  - LEARNING_APPLIED (counted per case, not per item).

## 8. Traceable (0294)
When a learned item decides a value, the finding's `decided_by` is `LEARNED:<item_id>@v<version>`. The record reads:

> Decided by learning from Review (item 41, version 7; first decided on 9 Dec by J. Smith, 3 decisions by 2 people).

A learned KEEP that the final check then held reads as the final check's decision, with "learning said keep" beside it.

## 9. How B proves it
All on made-up sets, with the switch on vs off, fresh database, python reading.

1. **A key-driven stand-in reviewer** (owner-run, test tools only). It decides each Review item by the answer key:
   - a value to cover: COVER;
   - a must-not value: KEEP;
   - an unreadable value: COVER, as a person would.

   Today's stand-in accepts proposals; this one answers like a careful person.
2. **Twice on one set.** Run ts1w with learning on, and let the stand-in decide. Then run ts1w again in the same entity.
   - Expected: system review falls; leaks 0; must-not 0.
   - Reported: per era, per page type, and how many items applied.
3. **Learn on one part, score the other: the real test.**
   - Learn on ts1w, then run the **held-back ts1h** in the same entity: same layouts, different people and numbers.
   - This shows that learning generalises by layout and does not remember values.
   - ts1h is still only scored, never tuned on: no threshold is changed after seeing it.
4. **Safety cases** (tests and one round each):
   - **Wrong keeps.** The stand-in marks KEEP on real values 3 times on one layout. Then:
     - the next case's value must be held by its proof of kind; or
     - the final check stops it; or
     - it goes to Review.

     Leaks must stay 0. This is the "learning can never cause a leak on its own" proof.
   - **One conflict.** 3 KEEPs and 1 COVER: KEEP does not apply.
   - **Another entity.** Learn in entity A, run in entity B: nothing applies.
   - **Roll back.** Roll back to version 0, run again: the same Review count as the first pass.
   - **The switch off.** Scores identical to `next`.
   - **No value is stored.** A test looks at every stored row after a ts1w pass, for any expected value, its last four, or its hash. None must be found.
5. **Leak traps** (14 + 15) with learning on, after a learning pass. All must hold.

## 10. Order of work (proposed)
Needs 0295 (a), its regions from the reader's lines, which A is coding now.

1. Fingerprint and region key only, logged per page, with nothing stored. Measure on ts1w how often the same form gives the same fingerprint (stability) and how often two different forms collide. Both per era. Target: same form 95 % or more, collisions 0.
2. **The owner's yes on the schema (section 5).** Then the tables, the learning of decisions, and learned COVER.
3. Learned KEEP with its conditions, the 0294 trace, and the admin list with roll back.
4. B's proof (section 9), then the "top recurring reasons" view.

**Open for the design chat:**
- Is N = 3 from 2 people right for January? A single-reviewer customer would then never get a learned KEEP. An alternative is N = 3 from one person, for a customer who sets strictness to "standard".
- Should a learned COVER also apply when the vision AI saw no value in the region? It is safe, since it only adds a cover, but it may over-cover a blank field.

No other product's name or behaviour in this design.
