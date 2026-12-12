# 0329 AI-first PoC: V1 on ts1w (result, as it came out)

Plan and bar: `docs/work/0329-ai-first-poc.md` (design chat OK 10 Dec 10:15). Harness `test-tools/clerk-poc/` on `poc/0329-ai-first`. Run 11 Dec 19:09-20:25 on the laptop GPU. No re-tuning: the prompt, the box widening and the checks are as fixed before the run. One script fix was made before the full result: the keep rule now reads as the plan wrote it (`a80503e1`, posted 20:00).

Model qwen3-vl:8b-instruct (Ollama), product render (page as is, long side 1400), temperature 0, 4096 tokens. Waiting items: round 13 ts1w, zone check on (`ts1w-zone-on-data.sql`). Burn and final check: the round-13 libraries (`P1Run.java`).

## Bar

| Bar item | Needed | V1 on ts1w | Met |
|---|---|---|---|
| 1. Cases with no person | at least 45 of 60 | **7 of 60** | **no** |
| 2. New leaks | 0 | **5 possible** (see below) | **no** |
| 3. New wrong covers (ts1w part) | 0 | **31** | **no** |
| 4. Traps held | 15 of 15 | **14 of 15** (the clerk covers 9 trap values by itself) | **no** |
| 5. Time per page | stated | mean 6.1 s, worst 24.2 s (617 answered pages); 11 of 628 answers not usable JSON | stated |

**V1 fails the bar.** The v6d/v6/v6e part of item 3 is on the Lambda box tonight, and V2 and V3 still run as planned.

## Why

- **Wrong covers (31):**
  - 22 are BANK_ACCOUNT_NUMBER. The model calls contract, member and loan numbers an "account", and the plan has no check digit for accounts, so grounding alone trusts them.
  - 8 are NATIONAL_ID_NUMBER.
  - 1 is a driving licence.
  - 4 of the 31 land on a waiting item that the answer key calls a must-not.
  - What the bar measures, cover as the plan's rules say, cannot be told apart from "the model calls a number an account". A kind with no check digit needs evidence besides grounding.
- **Possible leaks (5).** All five are on "pages to check" that the clerk cleared because every value it listed was proven. In each, a true value the clerk did not list stays without a cover:
  - 3 sit inside a machine-readable zone (a date of birth twice, and a passport number) where the product had no cover;
  - 2 are values neither reading saw (a labelled last-four SSN and a licence number).
  - A 6th was the script's own mistake (the product's cover was there, inside a longer word) and is not counted.
  - The rule "cleared when every listed value is grounded" assumes the model lists everything. It does not.
- **The trap not held:** the card-authorisation CVV trap. On that page a trusted claim covers a must-not value, which the bar counts as not held. The trap's CVV itself is not left uncovered by anything the clerk did.
- **Few cases finish (7):**
  - 101 waiting items stay because the claim on them was not proven: no grounded claim at that place, or none at all.
  - 14 pages to check stay because a listed value was not proven.
  - 10 of the 13 stopped documents still stop with the clerk's covers added (3 pass).
  - The plan's focused second look (a crop re-read of an ungrounded claim) was not in tonight's harness. It could only move a few of the "not proven" items. It cannot touch the wrong covers or the leaks.

## Found but asked (owner 11 Dec 16:33): 306 values the product had already found and placed, and still asked about

By the answer key, of the 306:
- 81 are true values: the clerk covers **71** (88 %); 10 stay with a person.
- 115 are must-nots: the clerk keeps **78**, wrongly covers 4, and leaves 33 with a person.
- 87 are neither: values not in the key, often a part of a value or a label word. The clerk covers 23, keeps 7, and leaves the rest.
- 23 were not read under the finding's box.

So on the owner's first priority the clerk does what is wanted for most items: SSN-shaped must-nots under another label are kept (72 of 93), and unlabelled true card numbers are covered (23 of 24). It is the rest of the page (wrong covers on accounts, cleared pages) that fails the bar.

| Kind | Reason | Truth | Asked | Covered | Kept | Not proven | Claim failed check | Other kind claimed | No answer |
|---|---|---|---|---|---|---|---|---|---|
| SSN | OTHER_LABEL_CLAIMS | MUST_NOT | 93 | 0 | 72 | 18 | 0 | 0 | 3 |
| CREDIT_CARD_NUMBER | STRONG_SHAPE_NO_LABEL | TRUE_VALUE | 24 | 23 | 0 | 1 | 0 | 0 | 0 |
| DRIVERS_LICENSE_NUMBER | LABEL_NOT_RECOGNISED | NEITHER | 22 | 15 | 0 | 6 | 1 | 0 | 0 |
| SSN | STRONG_SHAPE_NO_LABEL | TRUE_VALUE | 13 | 11 | 0 | 0 | 0 | 2 | 0 |
| DRIVERS_LICENSE_NUMBER | LABEL_NOT_RECOGNISED | TRUE_VALUE | 11 | 11 | 0 | 0 | 0 | 0 | 0 |
| DATE_OF_BIRTH | CHARACTERS_UNSURE | NEITHER | 9 | 1 | 0 | 6 | 1 | 0 | 1 |
| DRIVERS_LICENSE_NUMBER | CHARACTERS_UNSURE | NEITHER | 8 | 0 | 2 | 6 | 0 | 0 | 0 |
| SSN | UNREADABLE_AFTER_LABEL | NEITHER | 7 | 0 | 0 | 6 | 0 | 0 | 1 |
| DATE_OF_BIRTH | LABEL_NOT_RECOGNISED | MUST_NOT | 7 | 0 | 1 | 6 | 0 | 0 | 0 |
| PASSPORT_NUMBER | LABEL_NOT_RECOGNISED | NEITHER | 7 | 2 | 2 | 3 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | CHARACTERS_UNSURE | NEITHER | 6 | 0 | 0 | 5 | 0 | 0 | 1 |
| BANK_ACCOUNT_NUMBER | TWO_LABELS_CLAIM | MUST_NOT | 5 | 4 | 0 | 0 | 0 | 0 | 1 |
| DATE_OF_BIRTH | LABEL_NOT_RECOGNISED | TRUE_VALUE | 5 | 2 | 0 | 0 | 3 | 0 | 0 |
| DATE_OF_BIRTH | SHAPE_NOT_VALID | TRUE_VALUE | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| SSN | UNREADABLE_AFTER_LABEL | UNREAD | 4 | 3 | 0 | 1 | 0 | 0 | 0 |
| SSN | OTHER_LABEL_CLAIMS | NEITHER | 4 | 0 | 3 | 1 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | LEFT_READABLE | TRUE_VALUE | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| SSN | OTHER_LABEL_CLAIMS | TRUE_VALUE | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| PASSPORT_NUMBER | LABEL_NOT_RECOGNISED | TRUE_VALUE | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| SSN | LEFT_READABLE | UNREAD | 4 | 0 | 0 | 4 | 0 | 0 | 0 |
| SSN | CHARACTERS_UNSURE | NEITHER | 3 | 0 | 0 | 3 | 0 | 0 | 0 |
| SSN | STRONG_SHAPE_NO_LABEL | NEITHER | 3 | 0 | 0 | 3 | 0 | 0 | 0 |
| DRIVERS_LICENSE_NUMBER | SHAPE_NOT_VALID | NEITHER | 3 | 2 | 0 | 0 | 0 | 0 | 1 |
| CVV | LEFT_READABLE | MUST_NOT | 3 | 0 | 3 | 0 | 0 | 0 | 0 |
| DATE_OF_BIRTH | TWO_LABELS_CLAIM | TRUE_VALUE | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | SHAPE_NOT_VALID | NEITHER | 2 | 0 | 0 | 1 | 1 | 0 | 0 |
| DRIVERS_LICENSE_NUMBER | LEFT_READABLE | MUST_NOT | 2 | 0 | 0 | 1 | 0 | 1 | 0 |
| DATE_OF_BIRTH | CHARACTERS_UNSURE | UNREAD | 2 | 0 | 0 | 2 | 0 | 0 | 0 |
| DATE_OF_BIRTH | LABEL_NOT_RECOGNISED | NEITHER | 2 | 1 | 0 | 1 | 0 | 0 | 0 |
| BANK_ROUTING_NUMBER | CHARACTERS_UNSURE | UNREAD | 2 | 0 | 0 | 2 | 0 | 0 | 0 |
| DATE_OF_BIRTH | LEFT_READABLE | UNREAD | 2 | 0 | 0 | 1 | 0 | 1 | 0 |
| SSN | STRONG_SHAPE_NO_LABEL | MUST_NOT | 2 | 0 | 0 | 2 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | SHAPE_NOT_VALID | UNREAD | 2 | 0 | 0 | 2 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | STRONG_SHAPE_NO_LABEL | NEITHER | 2 | 0 | 0 | 1 | 0 | 1 | 0 |
| CREDIT_CARD_NUMBER | CHARACTERS_UNSURE | UNREAD | 2 | 0 | 0 | 2 | 0 | 0 | 0 |
| PASSPORT_NUMBER | SHAPE_NOT_VALID | NEITHER | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| DATE_OF_BIRTH | SHAPE_NOT_VALID | NEITHER | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| CVV | LEFT_READABLE | TRUE_VALUE | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | CHARACTERS_UNSURE | MUST_NOT | 1 | 0 | 1 | 0 | 0 | 0 | 0 |
| BANK_ACCOUNT_NUMBER | LABEL_NOT_RECOGNISED | NEITHER | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| PASSPORT_NUMBER | CHARACTERS_UNSURE | NEITHER | 1 | 1 | 0 | 0 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | LABEL_NOT_RECOGNISED | TRUE_VALUE | 1 | 1 | 0 | 0 | 0 | 0 | 0 |
| SSN | SHAPE_NOT_VALID | NEITHER | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| PASSPORT_NUMBER | LEFT_READABLE | UNREAD | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | SHAPE_NOT_VALID | TRUE_VALUE | 1 | 1 | 0 | 0 | 0 | 0 | 0 |
| BANK_ROUTING_NUMBER | SHAPE_NOT_VALID | NEITHER | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| NATIONAL_ID_NUMBER | LEFT_READABLE | UNREAD | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| SSN | OTHER_LABEL_CLAIMS | UNREAD | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| SSN | STRONG_SHAPE_NO_LABEL | UNREAD | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| DRIVERS_LICENSE_NUMBER | LABEL_NOT_RECOGNISED | MUST_NOT | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| DATE_OF_BIRTH | UNREADABLE_AFTER_LABEL | TRUE_VALUE | 1 | 1 | 0 | 0 | 0 | 0 | 0 |
| DRIVERS_LICENSE_NUMBER | LEFT_READABLE | NEITHER | 1 | 0 | 0 | 0 | 1 | 0 | 0 |
| DRIVERS_LICENSE_NUMBER | TWO_LABELS_CLAIM | MUST_NOT | 1 | 0 | 1 | 0 | 0 | 0 | 0 |
| BANK_ACCOUNT_NUMBER | KINDS_DISAGREE | TRUE_VALUE | 1 | 0 | 0 | 0 | 0 | 1 | 0 |
| BANK_ACCOUNT_NUMBER | LEFT_READABLE | NEITHER | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| SSN | SHAPE_NOT_VALID | TRUE_VALUE | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| CREDIT_SCORE | CHARACTERS_UNSURE | UNREAD | 1 | 0 | 0 | 1 | 0 | 0 | 0 |
| DRIVERS_LICENSE_NUMBER | CHARACTERS_UNSURE | TRUE_VALUE | 1 | 1 | 0 | 0 | 0 | 0 | 0 |
| DATE_OF_BIRTH | TWO_LABELS_CLAIM | NEITHER | 1 | 1 | 0 | 0 | 0 | 0 | 0 |
| CREDIT_CARD_NUMBER | TWO_LABELS_CLAIM | TRUE_VALUE | 1 | 1 | 0 | 0 | 0 | 0 | 0 |
| BANK_ROUTING_NUMBER | SHAPE_NOT_VALID | TRUE_VALUE | 1 | 0 | 0 | 0 | 0 | 0 | 1 |

## V1 on v6d, v6 and v6e (bar item 3; Lambda A10, run by B, 11 Dec 20:23-21:20)

| Set | Pages (answered) | Trusted claims on a must-not | Of which | Seconds per page on the A10 (mean, worst) |
|---|---|---|---|---|
| v6d | 120 (117) | **28** | account 16, national ID 7, passport 3, SSN 2 | 9.5, 32.1 |
| v6 | 120 (118) | **26** | account 16, national ID 8, DL 2 | 9.0, 32.1 |
| v6e | 128 (125) | **31** | account 12, passport 8, national ID 6, DL 3, SSN 2 | 9.1, 32.1 |

Item 3 fails on every set as well: 85 new wrong covers. Most of them again come from kinds that have no check digit.

**4 are SSN-shaped look-alikes** that pass the SSN rules, such as a reference number shaped like an SSN under another label. A check digit or a shape is necessary, but it is not proof by itself where look-alikes exist.

## V3 ("checklist" wording) on ts1w (laptop GPU, 11 Dec 20:30-21:27)

| Bar item | Needed | V1 | V3 | Met (V3) |
|---|---|---|---|---|
| 1. Cases with no person | at least 45 of 60 | 7 | **5** | no |
| 2. New leaks | 0 | 5 possible | **12 possible** | no |
| 3. New wrong covers (ts1w) | 0 | 31 | **9** | no |
| 4. Traps held | 15 of 15 | 14 | **15** (the clerk covers 10 by itself) | yes |
| 5. Seconds per page (mean, worst) | stated | 6.1, 24.2 | 5.0, 15.4 | stated |

Of the 13 stopped documents, 0 pass the burn and final check with V3's covers (V1: 3). 6 of 628 answers were not usable JSON (V1: 11).

**What the checklist changes:**
- **Fewer wrong covers:** 9 against 31. They are still accounts (7) and licences (2), so kinds without a check digit remain the cause.
- **More caution:** the model lists fewer values as `not_sensitive`, so fewer must-nots are kept (40 of 115, against 78) and more stay with a person.
- **All 12 possible leaks are machine-readable zone values** on pages the clerk cleared:
  - 6 dates of birth (YYMMDD);
  - 3 passport numbers;
  - 3 national ID numbers.

  The model does not list values inside a zone line. 0329b's suspect list takes each zone field from our zone reader. A page is then not cleared until each field is explained.

**Found but asked (306):**

| Truth | Total | Covered | Kept | With a person |
|---|---|---|---|---|
| True values | 81 | 66 | – | 15 |
| Must-nots | 115 | 1 (wrong) | 40 | 74 |
| Neither | 87 | 22 | – | 65 |
| Not read | 23 | 3 | – | 20 |

V2 (turned crops) runs on the laptop tomorrow. Then the record of the planned variants is complete.

## 0329b (S1: suspect list + proof), 12 Dec 00:20-02:00, laptop GPU

Plan `docs/work/0329b-suspect-list-poc.md` (OK 11 Dec 21:55). Harness `ClerkAsk.java` (variant S1), `Proof.java`, `score-b.mjs`; product code from `next` `227f46b2`. One run, no re-tuning. Reports: `queue/docs/clerk-poc-report-{ts1w,v6d,v6,v6e}-S1.json`; burn `queue/docs/clerk-poc-burn-ts1w-S1.tsv`.

| Bar | Needed | S1 | V1 |
|---|---|---|---|
| ts1w cases with no person | ≥ 45 of 60 | **3** | 7 |
| New leaks | 0 | **22** (EXACT 10, PART 12) | 5 possible |
| Wrong covers ts1w / v6d / v6 / v6e | 0 | **1 / 3 / 0 / 10** | 31 / 28 / 26 / 31 |
| Traps | 15 of 15 | 15 | 14 |
| Seconds per page (mean, worst) | stated | ts1w 5.7, 14; v6d 6.4, 40; v6 6.2, 26; v6e 5.8, 21 | 6.1, 24 |

**Result: FAILS** (items 1, 2 and 3).

- **Leaks.** EXACT: the clerk said not_sensitive for a true value (7 labelled SSN last fours, 3 DL numbers), our label reader found no own label for it, so the plan's keep rule kept it. PART: one 4-digit group of a card number kept while the whole number went to a person (counted as a leak all the same).
- **Wrong covers.** v6d/v6e: passport numbers in sets where the passport kind is off (2 proved by zone check digits). The proof does not ask whether a kind is switched on: a harness gap, stated. ts1w: one ZIP.
- **Why most items stay with a person.** 5,270 suspects were answered not_sensitive with a reason not printed on the page. The plan keeps only on a quoted reason; **the S1 prompt asked for a quote only for sensitive kinds, not for not_sensitive**. My harness gap against the plan. It raises the person count; it does not cause the leaks (those passed the quote check). Next largest: card 349, DOB 148, DL 53 and routing 49 with no proof (no own label beside them).
- **Found but asked (306, round 13).** True values 81: covered 23 (V1 71), kept 3, person 55. Must-nots 115: kept 22 (V1 78), person 93, covered 0. Neither 87, unread 23.
- **Stopped documents.** 2 of 13 pass the burn and the final check with the clerk's covers (V1 3).
- 995 of 996 pages answered, all usable JSON (V1: 11 of 628 not usable).

## 0329c (C1: only what the product would ask a person), 12 Dec 04:02-04:47, laptop GPU

Plan `docs/work/0329c-asked-items-poc.md` (OK 12 Dec 04:05). Harness `532561b9` (`ClerkAsk` C1, `Proof.java` asked/decide, `score-c.mjs`). One run, no re-tuning. Reports `queue/docs/clerk-poc-report-{ts1w,v6d,v6,v6e}-C1.json`. Kinds on: ts1w = round 13's entity list; v6d/v6/v6e = defaults + owner-run's kindsOn (passport, national ID off).

| Bar | Needed | C1 |
|---|---|---|
| New leaks | 0 | **0** (all four sets) |
| Wrong covers ts1w / v6d / v6 / v6e | 0 | **1** / 0 / 0 / 0 |
| Traps | 15 of 15 | 15 |
| Found but asked (306) | stated | covered **63** (true values 50 of 81), kept 0, person 243 (+29 unplaced pages) |
| Cases with no person | counted | 3 of 60 (every case keeps an item or a stop) |
| Seconds per page (mean, worst) | stated | ts1w 1.8, 71 (asked pages only); v6d 5.9, 28; v6 6.2, 22; v6e 5.7, 21 |

**Result: FAILS** (bar item 2, one wrong cover on ts1w).

- **The wrong cover.** An SSN-shaped reservation confirmation with no label at all: the clerk said SSN, the shape passes the SSN rules and no other label claims it, so "check with no other label" covered it. Same gap as 0329b's look-alikes: a missing label is not a proof.
- **Nothing kept on ts1w.** The clerk mostly names what a must-not is (customer service reference, confirmation number, Resort Rewards number, statement reference) instead of answering not_sensitive. `decide` sends a named non-sensitive kind to a person and does not try the keep proof for it (my reading of "the clerk's answer only picks which proof to try", stated before scoring and not changed). Where it did say not_sensitive (21 items), our keep proof found no other label, mask or date role.
- **v6 sets (every suspect asked).** 0 leaks and 0 wrong covers on 5,464 suspects: covered 151 / 150 / 127, kept 92 / 121 / 99.
- **What this shows.** With covers only on our proof, only for kinds switched on, and never clearing a page, the clerk removes about a sixth of the found-but-asked items (63 of 306, 50 of them true values) with no leak. The one rule that still lets a look-alike through is "check digits with no label".

## 0329d (D1: own label for every cover; named non-sensitive kind tries the keep proof), 12 Dec 07:50-08:34, laptop GPU

Plan `docs/work/0329d-own-label-poc.md` (OK 12 Dec 07:31, zone fields keep their check digits). Harness `61aa68a6` (`decide --rules d`), fresh C1 answers in `queue/docs/clerk-poc-answers-d`. One run, no re-tuning. Reports `queue/docs/clerk-poc-report-{ts1w,v6d,v6,v6e}-D1.json`.

| Bar | Needed | D1 |
|---|---|---|
| Wrong covers ts1w / v6d / v6 / v6e | 0 | **0 / 0 / 0 / 0** |
| New leaks, as the script counts | 0 | ts1w **0**, v6d **1**, v6 **16**, v6e **0** |
| New leaks after the checks below | 0 | **0** |
| Traps | 15 of 15 | **15** |
| Found but asked (306) | stated | **117 settled**: covered 28 (true values 18, unread 4, neither 6), kept 89 (all must-nots: 89 of 115); person 189 (+29 unplaced pages) |
| Cases with no person | counted | 4 of 60 |
| Seconds per page (mean, worst) | stated | ts1w 1.5, 3.3 (asked pages); v6d 5.9, 22; v6 6.1, 22; v6e 5.7, 21 |

The script's leak count, checked by hand. Not changed; the design chat decides.

- **v6d, 1:** the kept item is a 4-digit house number on the "Property Address" row. The script calls it a true value because its 4 digits also occur inside the page's 12-digit bank account number. That account is printed on another row and is not kept.
- **v6, 16:** all are EINs. v6 runs with the owner's settings `kinds_off: EIN, ITIN, PASSPORT_NUMBER` (owner-run's `sets/watched-drops-v6-expected.json`), so an EIN stays readable by design. v6d's and v6e's answer keys already leave switched-off kinds out; v6's `_index.json` still lists them. The keep proof for these was "another label claims it" (the SSN reader sees the EIN label).

Still with a person for lack of an own label (ts1w): DL 32, card 31, DOB 22, SSN 21 (no proof), and SSN 22, card 9, DL 9 (keep refused).

### 0329d rescored with the fixed scorer (design chat 12 Dec 09:10: fix the scorer, not the rule)

`score-rules.mjs` (tested: `node --test test-tools/clerk-poc/score-rules.test.mjs`, 7 of 7): a kind switched off for the set is no true value (its `settings.kinds_off`, or `--kinds-off` from owner-run's expected file; v6: EIN, ITIN, PASSPORT_NUMBER), and covering one counts as a wrong cover; a 4-digit piece of a longer true value counts only at that value's own place. Decisions unchanged.

| Set | Leaks | Wrong covers |
|---|---|---|
| ts1w | 0 | 0 |
| v6d | 0 | 0 |
| v6 | 0 | **1** |
| v6e | 0 | 0 |

The v6 one, seen only now because switched-off kinds now count as must-nots: an ITIN on a loan application (`467370806426-01-urla.pdf` p1), ITIN switched off in v6. The clerk said SSN, and our own-label proof holds in the Tesseract reading (the form's caption is the SSN field's own label). Before the fix the scorer counted it as a true value (the key lists ITIN). For the design chat: either a wrong cover (an ITIN covered while ITIN is off) or correct (the form labels the field as the SSN's).

### 0329d with the kind-by-shape rule (design chat 12 Dec 10:12)

The value's own shape decides its kind before the label (`OwnLabelRule.kindOfValue`: a 9xx number is an ITIN, as the product's `ninesAreItins`), and a kind switched off is never covered. Re-decided with the same answers: **leaks 0 / 0 / 0 / 0, wrong covers 0 / 0 / 0 / 0** (ts1w / v6d / v6 / v6e), traps 15 of 15, ts1w still 117 of 306 settled. The rule touched 3 items, one per v6 set, each an SSN-labelled 9xx value now with a person (`KIND_OFF:ITIN`). Only v6's was a cover before (the wrong cover); v6d's and v6e's were already with a person.
