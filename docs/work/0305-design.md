# 0305 design: learning from Review (R8)

Date: 2026-12-09. **Design only, no code.**
Asked by: the design chat, 08:33 (owner 08:28), from plan §7's six rules.
Revised: 09:36 (owner 09:32: templates change every week). A learned item is keyed on the **field**, never on the page layout (sections 3 and 4).
Branch: `feature/0305-learning-from-review`, from `next` `89c941ce`.
Switch: `securedoc.review.learning.enabled`, default **off**, named on STARTUP_SETTINGS.

Builds on:
- A's 0295, page regions and context (`feature/0295-context-layer-design`);
- C's 0294, the redaction record (`feature/0294-redaction-record`).

It needs a schema change (section 5), which the owner must approve before any code.

## 1. What it is for
The same fields come back at every customer: the reference number in a lender's statement table, the card number on an authorisation slip, the member number on a timeshare contract. Today a person who decides a Review item decides it again on the next case with the same field.

The pages around those fields do not stay the same. A timeshare company keeps about 3,000-6,000 document templates and changes them every week for federal, state, county and title rule changes: paragraphs move, pages break in new places, layouts drift. New templates reuse the old field names.

R8 asks two things:
- remember each decision by **the field: its label and its immediate neighbourhood**, so the same question does not come back, on this template, on next week's version of it, and on a new template that reuses the field;
- show **where** each Review came from (which step, which rule).

Measure: run a set twice. The second pass needs fewer Reviews and has 0 leaks. Then change paragraphs and page breaks in a copy of the set and run that: the learned covers still apply, and leaks stay 0.

## 2. The six rules (plan §7) and how this design keeps each

| Rule | How |
|---|---|
| 1. Safe direction | A learned **cover** applies after one decision. A learned **keep** applies only after N agreeing decisions (default 3, from at least 2 people) and no conflicting one. It never overrides proof of the kind. The second check, burn check and final check still run after it. |
| 2. Private | Items are stored per entity (`tenant_id`). An entity never reads another's items. Nothing about a value is stored: no value, no hash of a value. Support sees counts and reason codes only, with the customer's consent. |
| 3. Versioned, roll back | Every change makes a new version of the entity's learning. Items are never updated in place. Roll back makes a new version equal to an earlier one, in one click. |
| 4. Visible | Admin › Learning lists every item: its label words and neighbourhood, kind, decision, who, when, how many times, and when it last matched. The admin can remove any one. |
| 5. Traceable | The 0294 record says "decided by learning from Review", with the item, its version, and who first decided it and when. |
| 6. Kept across upgrades | Learning lives in its own tables, separate from our built-in knowledge, and no release migration deletes from them. A changed key method keeps old items matched or shows them as "needs re-learning", never dropped silently. Items that stop matching expire (section 6), shown first, never deleted without a trace in the versions. |

## 3. Recognising the field again (the field key)
**No page fingerprint.** A whole-page layout key would break every week: one moved paragraph or new page break changes it, and a new template that reuses a field would never match. So nothing in the key depends on the page as a whole: not the page type, not the region order, not the place on the page.

The key is built from the value's **immediate neighbourhood** only, from 0295's context and the reader's words. It never uses the value.

| Part | From |
|---|---|
| own label | the label words 0295 links to the value: the form field label, or the table's column header and row label |
| beside | the words of the cell or line next to the value (left and right, or above for a column), up to 6 words each side |
| holder | the kind of the small region that holds it: table cell, form field, line of text, zone (MRZ, cheque line) |
| shape | the value's shape class, not the value: digit count, groups and separators (`ddd-dd-dddd`, `16 digits in 4s`, `9 digits`) |

Normalisation:
- Words are lower-cased, punctuation is stripped, and **every word holding a digit is dropped**. So a misread value or a date can never enter the key.
- Common filler words (the, of, and, a, to, for) are dropped, so a reworded sentence around a field still matches.

Stored as the normal-form words (no digits, so no values), with the key's method version (`fk1`).

**Matching.**
- The **own label** must match: the same words after normalisation, or 85 % or more of them (Jaccard) for a label of 3 words or more. With no own label, the **beside** words must match at 85 % or more instead, and there must be at least 3 of them.
- The **holder** and **shape** must be the same.
- Nothing else counts: the page, the page number, the place on the page, the paragraphs around it.
- Below that, there is no match and nothing learned applies: the normal checks run, as today. So a template change can make learning apply less, never wrongly.
- Every match is logged with its score, so a near miss can be tuned on our made-up sets, never on customer pages.

**Every era (R10).** On faint or handwritten pages, fewer words are read beside a value, so fewer keys match. That is the safe side: nothing learned applies, and the value goes to Review as today.

## 4. What one learned item stands for
A learned item is keyed by:

| Part | From |
|---|---|
| entity | `tenant_id` |
| field | the field key (section 3): own label, beside words, holder, shape |
| kind | the catalog kind (SSN, CREDIT_CARD_NUMBER, …) |
| Review reason | the reason code the item was raised with (STRONG_SHAPE_NO_LABEL, OTHER_LABEL_CLAIMS, …) |

So "a 9-digit number in a table cell under 'Reference', kind SSN, reason STRONG_SHAPE_NO_LABEL" is one item. It applies on any page of any template where that field appears, and on no other field.

## 5. What is stored (needs the owner's yes: schema change)
Two tables, insert-only, comments in their changelog as task 0118 asks.

**`review_learning_items`**: one row per item per version range.

| Column | Meaning |
|---|---|
| `tenant_id` | The entity it was learned in. |
| `item_id` | The stable id of the item, across versions. |
| `field_key` | Own label words, beside words, holder and shape class (no digits), and the key's method version. |
| `kind` | The catalog kind. |
| `reason_code` | The Review reason it answers. |
| `decision` | COVER or KEEP. |
| `agreeing` | The count of agreeing decisions. |
| `deciders` | The count of distinct people among them. |
| `conflicting` | The count of opposite decisions. Any conflict stops a KEEP from applying. |
| `first_decided_by`, `first_decided_at` | Who decided first, and when. |
| `last_decided_by`, `last_decided_at` | Who decided last, and when. |
| `last_matched_at` | When the item last matched a value. Expiry is counted from it (section 6). |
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
It runs in detection as one more **source** in 0295's confirm step (0295 §7 names "learned layout"; here it is a learned field). It runs after the rules, the AI and the value checks, and before the second check and final check, which stay unchanged.

**Learned COVER (safe direction).**
- Applies after **one** person's decision.
- A candidate of that kind whose field key matches is covered without Review.
- It can only add a cover. It never removes one.
- It also covers a value the AI did not propose, if a token with the item's shape sits in a matching field. That is the "missed again on the same field" case.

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

**Expiry.** An item that has not matched for a set time (default 90 days, a per-entity setting) stops applying. It is not deleted: it shows as "expired" in the admin list with its last-matched date, and one decision on a matching field makes it live again (a new version). Fields that left the templates thus stop counting, and the list stays short.

**Learning a decision.** Each Review action adds one decision to the item for its field key:
- confirm or redact as proposed: COVER;
- dismiss or not sensitive: KEEP;
- a box the person draws: COVER, with the field key read from the words around the box.

A decision on a field no item matches makes a new item. Page checks ("page checked, nothing to add") teach nothing, because there is no candidate to key on.

## 7. "Where the problem was" (the second half of R8)
Every Review item already carries its reason code. It also gets:
- the **step** that raised it: own-label rule, AI text, AI vision, second check or final check;
- the **region** (from 0295).

The reviewer sees one line, for example "SSN shape, no label beside it (rules) · table, column 'Reference'".

**Admin › Learning, two parts:**
1. **Learned items.** The list described in section 2, rule 4. Filters: page type, kind, decision, applied or waiting (a KEEP still under N). Remove one. "Roll back to version …". Each row shows how many cases it decided since it was learned.
2. **Top recurring Review reasons by field.** Counts per own label (and page type) and reason over the last 30 days, true review and system review apart. That shows the customer, and us through the consented counts, which form keeps coming back.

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
   - Learn on ts1w, then run the **held-back ts1h** in the same entity: same fields, different people and numbers.
   - This shows that learning generalises by field and does not remember values.
4. **Changed templates (owner 09:32).** A new generator option (`--reflow`, test tools only) makes a copy of ts1w with the same values in changed templates: paragraphs added, removed and moved, page breaks in new places, a table row moved, a field's surrounding sentence reworded. Learn on ts1w, then run the reflowed copy in the same entity.
   - Expected: the learned covers still apply (reported as the share of learned items that matched again, per era); leaks 0; must-not 0.
   - A field whose own label the copy renames on purpose must **not** match: it goes through the normal checks.
   - ts1h is still only scored, never tuned on: no threshold is changed after seeing it.
5. **Safety cases** (tests and one round each):
   - **Wrong keeps.** The stand-in marks KEEP on real values 3 times on one field. Then:
     - the next case's value must be held by its proof of kind; or
     - the final check stops it; or
     - it goes to Review.

     Leaks must stay 0. This is the "learning can never cause a leak on its own" proof.
   - **One conflict.** 3 KEEPs and 1 COVER: KEEP does not apply.
   - **Another entity.** Learn in entity A, run in entity B: nothing applies.
   - **Roll back.** Roll back to version 0, run again: the same Review count as the first pass.
   - **Expiry.** With the expiry set to 0 days, nothing learned applies: the same Review count as the first pass.
   - **The switch off.** Scores identical to `next`.
   - **No value is stored.** A test looks at every stored row after a ts1w pass, for any expected value, its last four, or its hash. None must be found.
6. **Leak traps** (14 + 15) with learning on, after a learning pass. All must hold.

## 10. Order of work (proposed)
Needs 0295 (a), its regions from the reader's lines, which A is coding now.

1. The field key only, logged per value, with nothing stored, and the generator's `--reflow` copy. Measure on ts1w and its reflowed copy how often the same field gives the same key (stability) and how often two different fields with the same kind collide. Both per era. Target: same field 95 % or more, also across the reflow; collisions 0.
2. **The owner's yes on the schema (section 5).** Then the tables, the learning of decisions, and learned COVER.
3. Learned KEEP with its conditions, the 0294 trace, and the admin list with roll back.
4. B's proof (section 9), then the "top recurring reasons" view.

**Open for the design chat:**
- Is N = 3 from 2 people right for January? A single-reviewer customer would then never get a learned KEEP. An alternative is N = 3 from one person, for a customer who sets strictness to "standard".
- Should a learned COVER also apply when the vision AI saw no value in the field? It is safe, since it only adds a cover, but it may over-cover a blank field.
- Is 90 days the right default expiry, with templates changing weekly? Shorter keeps the list to what is in use; longer keeps seasonal forms (year-end tax forms).

No other product's name or behaviour in this design.
