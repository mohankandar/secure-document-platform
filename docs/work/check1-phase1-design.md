# Check 1, phase 1: label grammar and one misread table (design, no code)

By A, 15 Dec 2026. Orders: the design chat 08:05 and 08:20 (C's 08:04 musts), the design note `docs/check1-field-understanding.md` §4.2 and §5. It goes into `docs/work/check1-phase1-design.md` on the phase-1 branch when the build starts. **No code until C's good and the design chat's word.**

Base: `fix/check1-label-causes` (4242be98, a20). It already has the final-check scope (`OwnLabelRule.withCovers`), which §4 uses.

## 1. What changes, in one paragraph

Today `OwnLabelRule` finds label *phrases* one at a time. The nearest phrase before the value wins (`sameRowBefore` → `phraseEndingAt`), and phrases on the caption line above all count (`above` → `choose`). Two phrases that are really one label ("Account Ref.") either compete (a person, `TWO_LABELS_CLAIM`) or win by position. Phase 1 reads a **run** of label words as **one label named by its head**. A short label the scanner misread ("SSNE", "LICH", "DDB") is recognised from **one table** in the language pack, only right before a value. Both are behind their own switches, off by default. Both act **only inside an explicit find-step scope** set around detection's own call; anywhere else, including the final check, today's reading applies. The decider (`decide`) does not change.

## 2. Label grammar

### 2.1 Words of a label zone

The zone is the words `sameRowBefore` walks left of the value, the words `afterOnRow` reads right of it, or the caption line words `above` gathers. **After the value** (B's phase 0, ts1w-57 -07: "Invoice # / Account Ref.", the invoice number took "Account" after it and was covered), the run is read rightwards to its end, so "Account Ref." after a value has the head "Ref". Each word or word group is one of:

| Class | What | Source |
|---|---|---|
| **pack phrase** | a whole phrase from `kind.*.words-for` or `other-label`, **longest first, matched as one unit**, as today (`KindLabels.ALL`). "date of birth", "social security number", "last four of ssn" and "card verification value" are each one unit, so "of" or "number" inside them is never parsed. | as today |
| **qualifier** | words that say how the value is written, never what it is: no, number, num, nr, #, is, ending in, on file, last four, last 4, only, the, a bracketed group **right after the head** ("(mm/dd/yyyy)", "(last four only)"), a format hint (mm/dd/yyyy, mm/dd/yy, mmddyyyy, also as misread: "mm/ddlyyyy") | new pack key `label-qualifier` (today's `FILLER` set moves here, plus C's list) |
| **joiner** | `/`, `or`, `&`, `and` | new pack key `label-alternative` |
| **of** | "of" between two words not already inside a pack phrase | new pack key `label-of` |
| anything else | a word that is none of the above | ends the run |

A bracketed group that is itself a pack phrase ("(Card Verification Value)" before its value, ts1w-51) is a pack phrase, never a qualifier; a bracketed group anywhere other than right after the head ends the run.

The grammar only ever groups **pack phrases** (C's must (d)). A name such as "… Federal Savings Bank" starts no run unless "savings" alone is a pack phrase (it is not, and the build adds a test that it stays so).

### 2.2 A run and its head

- A **run** is the longest sequence, reading left from the value, of pack phrases and qualifiers, with each gap between neighbouring words at **word spacing**. Word spacing means the box gap is not a cell gap (`cellGap` false) and not far-right (`farRight` false). On a page known only as text (no boxes), there is no run of more than one phrase, which keeps today's behaviour.
- The **head** is the run's last pack phrase. Trailing qualifiers are skipped first, so "Date of Birth (mm/dd/yyyy)" has head "date of birth" (C's must (a)).
- The phrases before the head are **modifiers**.
- **"of":** "X of Y" where Y is a pack phrase: Y is the head ("Last four of SSN" when not already a whole pack phrase). When Y is not a pack phrase ("Place of Birth", "birth" alone is no pack word), the run ends at "of" and today's reading stands.
- **Joiner ("/", "or", "and"): alternatives, never head and modifier.** A joiner splits the zone into alternatives; each alternative gets its own head. Then:
  - all alternatives rule-out ("Invoice # / Account Ref.") → other only;
  - an own alternative next to a rule-out ("Account / Contract", "Contract / Account") → **both** stand, today's two-labels person (C's slash must; a17 kept both on a slash);
  - a joiner never frees an own alternative by itself. Tested both ways.
- **Two fields on one row** (C's must (c), "Date of Birth Phone", "Account number Member number"). The head decides only when all three hold:
  1. the whole run is at word spacing;
  2. the **value follows the head itself**: on its row, only qualifiers between the head and the value; on the caption line, the head stands over the value's span (today's `choose` overlap). In "Date of Birth Phone" over a DOB column, "Phone" is not over the DOB, so today's reading stands;
  3. **the modifier is not a label on its own:** one word, with no qualifier after it. "Account Ref" and "Card Exp" pass. "Account number Member number" does not: "account number" ends in a qualifier, so it is a complete label of its own and makes two fields. A multi-word pack phrase as modifier ("Date of Birth Phone") is the same.

  When any of the three fails, today's evidence stands (two labels → a person), never a drop.

### 2.3 What the head does (the only decisions that change)

The run gives `evidence` **one** label: the head's, with the modifiers kept only as the log's words. Three cases, a17's guards kept (C's must, 4.2):

| Modifier(s) | Head | Today | Phase 1 |
|---|---|---|---|
| own kind | rule-out (no kind: Ref, Reference, Contract, Exp…) | own + other, `TWO_LABELS_CLAIM` → a person, or own if nearest | **other only**, so the decider's other-label row applies: a weak shape is dropped, a strong shape goes to a person. Log `LABEL_PHRASE_HEAD_FREED kind= head=`. |
| rule-out | own kind ("Member Account", "Ref Account") | both → a person (caption line), or own if nearest | **own only**. Covers only with the kind's valid shape, as today's own-label row. |
| any | another **sensitive** kind ("Account Card number") | both → a person | **unchanged**: both stand, a person decides. |

**Guards, unchanged from a17's label-phrase-head:**
1. A card or routing value passing its own check (VALID or STRONG) is **never** freed by a head: row 1 does not apply, and today's evidence stands.
2. **SSN option B (30 Nov):** an issued-range SSN under a rule-out head lands in "other label only, strong shape", and `decide` sends that to a **person**, never a drop. The build adds a test for it on its own: an issued-range SSN under "Account Ref." goes to a person.
3. A run with a joiner, or not at word spacing, keeps today's evidence.
4. On a page without boxes: today's evidence.

**Row 2 is a new cover path** (C's should 1): in timeshare papers "Loan Account", "Contract Account" and "Member Account" often hold a must-not number. Its cases are listed apart in L1 with truth; **if any is a must-not or unkeyed, row 2 stays out of phase 1** (a person, as today) and only row 1 is built on.

So the only new **drop** path is row 1 with a weak shape, which is exactly a17's label-phrase-head, extended from the row-before place to the caption line above. The only new **cover** path is row 2 with the kind's valid shape. Both are listed in the replay bar (§5, list L1).

## 3. One misread table (short labels)

### 3.1 The table (language pack, configurable)

```
label-misread.short=ssn|dob|dl|dln|lic|ein|itin|tin
label-misread.hash=e|h|f|i            # "#" read as a letter, at the end of a short label: SSNE, LICH, SSNI
label-misread.swap=o:0|o:d|l:1|l:i|i:1|s:5|b:8   # one swap per word, either way
```

- The swaps O/0, D/0 (as O→D: "DDB" for DOB), l/1/I, S/5 and B/8 apply to a **short label word only** (the `short` list).
- **One change per word:** one swap **or** one hash letter, never both. "S5NE" and "D0BH" are not misreads (C's should 2; tested).
- Today's digit-for-letter reading (`lettersFor`: 0→o, 1→i/l, 5→s, 8→b) stays for every label word, as now.
- Labels of 5 letters or more keep **0229's near-miss rule and its 6-letter limit**, unchanged.
- `MISREAD_ONLY` ("pl", "d1") and `S_FOR_FIVE` stay as written. They are candidates for the table later, with no change in phase 1.

### 3.2 When a misread counts (C's musts, 2)

1. **Only on a word that is not an exact pack word.** An exact "SSN" or "DOB" is read as today, including from the line above ("Co-Owner SSNE" with its value off the row keeps today's handling, since "SSNE" with the value off its row is not a misread match).
2. **Only directly before a value on its row** (`SAME_ROW_BEFORE`, only qualifiers between). Never from a caption line, a column header, after the value, an ID field code or the page before.
3. **Never covers on its own:** it gives `evidence` an own label, and `decide` covers only with the kind's valid shape. Own label with an invalid shape goes to a person, as today. "SHELL DIL ####" and "Kenji 5S. …" are therefore over-cover risks only where the digits pass the kind's shape. Both are in the replay list L2.
4. **Log:** `LABEL_MISREAD kind= read= label=`, label words only, never a value.
5. Never in the final check (§4).

### 3.3 Language pack

- `en.properties`: the keys above, plus `label-qualifier`, `label-alternative` and `label-of`.
- `de`, `es` and `nl`: the same keys as stubs (de "nr|nummer|nr.", es "no|número|núm", nl "nr|nummer"; `label-of` de "der|des", es "de|del", nl "van"; `label-misread.short` empty).
- `label-of` holds very common words in de/es ("der", "de"). That is safe only because the word after it must be a whole pack phrase (§2.2); a test keeps it so.
- An empty list means that rule is off for that language. That is fail-safe: nothing more is read as a label.
- A pack test checks that every language file has every key.

## 4. The final check keeps today's reading (C's must 3, 4.4; C's 08:20 must: fail-closed scope)

- Both new switches act **only inside an explicit find-step scope**: `OwnLabelRule.inFindStep(Supplier)`, a thread-local set only around the detection service's own call of the rule reader (and restored in `finally`).
- With no scope set, today's reading applies. So the final check, the second check, any new caller and any other thread read labels exactly as on a20. A lost flag means today's behaviour: fail-closed.
- One grammar mistake therefore cannot remove both the find and the net.
- Tests:
  - the switches on and **no scope** (`FinalPatternCheck` called directly): the evidence equals switches-off;
  - the switches on, inside the scope, a value the grammar frees in detection: the final check, run as production runs it (`DocumentRedactionService` path, no find-step scope), still finds it.

## 5. a17's switches

| a17 switch | Phase 1 |
|---|---|
| `label-phrase-head` | **Replaced** by `label-grammar`. When `label-grammar` is on, `label-phrase-head` is ignored and its guards and log move into the grammar (§2.3). It covers the same row-before case plus the caption line, qualifiers, "of" and "/". The old switch and code are removed only after phase 1 passes, in a separate clean-up. |
| `label-hash-misread` | **Subsumed** by `label-misread-table`. When on, `hashSplit` is skipped. Differences, stated: the old rule took any vowel-less 3-4 capital pack word with a glued E/I/H/NO **anywhere**; the new one takes only the `short` list, only right before a value. The glued "NO" ("SSNNO") is not a misread: it stays as a word split in `PageWords`, kept under the new switch. |
| `spent-label-near` | **Not touched.** It is about which value spends a label across columns, a layout question for phase 3's field map. It stays as it is. |

New switches, default off, each in `DetectionSettings` with the operations log line:
- `securedoc.detection.label-grammar.enabled`
- `securedoc.detection.label-misread-table.enabled`

## 6. Bar, written before any run

### 6.1 CPU replay (no GPU)

- **Corpus:** every recorded page with a trace of work10, 10b and 10c (the a20 rounds and those B's phase-0 table counts), plus 10d's baseline when B's run is done. Also v6, v6d and v6e where the keys are kept (C's 313-PDF text-layer corpus).
- **Method:** the PoC pattern. Export the page words and the proposals from the traces (`export_pages.py`, page text deleted after the run). A Java runner calls the product's `OwnLabelRuleReader` and `OwnLabelRule.evidence/decide` from the phase-1 build's classes, once with the a20 profile (base) and once with each switch on alone, then both. Score against the keys (`p.load_keys()`).
- **Sanity:** the base run must reproduce the recorded detection decisions. With the grammar on, the replay must reproduce **each of a17's 7 `LABEL_PHRASE_HEAD_FREED` cases** (work10b/10c) and **each `label-hash-misread` rescue**, or name each difference and why (C's should 3). Every difference is listed and explained before the switch runs count. An unexplained difference stops the replay; it is a script fix, not a threshold.

**Hard limits (any one fails phase 1, and it stops: no re-tuning):**
- H1. **0 true values freed**: no key `expected` value that base covers or sends to a person becomes a drop.
- H2. **0 new covers of must-nots**: no `must_not` or unkeyed value newly covered.
- H3. **SSN option B:** every issued-range SSN under a rule-out head stays with a person (count stated).
- H4. **The final check unchanged:** its decisions on every page are identical to base, run through the production scope mechanism (no find-step scope), not a runner-only path (C's should 4).
- H5. **NA-0051, NA-0052 and NA-0053** unchanged or better.

**Gain:**
- G1. Fewer person items in the **"label" group** of B's phase-0 table (`docs/work10/causes-by-design-link.md`) than base, each named.
- If the gain is 0, phase 1 has not passed, even with H1-H5 clean.

**Listed with truth (C's list), each line with page, kind, label words, base → new, key truth:**
- L1. Every value whose label **changes kind** under the grammar: freed (row 1), and each one where a guard held. **Row 2 (set aside) listed apart**, each with its truth; any must-not or unkeyed takes row 2 out of phase 1.
- L2. Every misread label match, split into **before a value on its row** (counted) and **elsewhere** (refused). Includes "LICH/LICE", "SSNE", "DDB", "DIL", "5S.", "DI", "SSH", "Pl/PI" and "Tine".
- L0. **B's phase-0 (a)+(c) items, each named:** ts1w-57 -07 (expected: dropped as other), ts1w-35 -01 (not reached: wrapped label, phase 3), ts1w-47 SSN and DOB (not reached: o/u and "#"→"a" are not in the table), ts1w-50 (checked on the kept page text).
- L3. The corpus's **"/"** cases ("Account / Contract" in both orders) and **"of"** cases ("Date of Birth", "Last four of SSN", "Place of Birth"), with today's and the new reading.
- L4. Every "two fields on one row" case of C's (c): "Date of Birth Phone/Mobile" and "Account number Member number", with the gap measured.

### 6.2 Then on the GPU

Only after 6.1 passes and the design chat's word:
- one fresh set of 10, two runs, profile a20 + both switches;
- bar: 0 missed, wrong covers not above the 10d baseline's, person items in the label group not above base;
- the stop rule: a new leak or a new wrong cover takes the switch out the same day.

## 7. Tests the build adds (application module unless named)

- **Grammar:**
  - "Account Ref. 12345678" → other only, dropped;
  - "Ref Account" with a valid account → own, covered;
  - "Account Card number" → both, a person;
  - "Date of Birth (mm/dd/yyyy)" → DOB own;
  - "Social Security number ending in" → SSN own;
  - "Place of Birth" → no DOB label;
  - "Account / Contract" and "Contract / Account" → both, a person;
  - "Account number   Member number" at a column gap → today's;
  - "… Federal Savings Bank 12345678" → no run;
  - a Luhn-valid card under "Card Ref" → not freed;
  - an issued-range SSN under "SSN Ref" → a person;
  - a page without boxes → today's.
- **Misread:**
  - "SSNE 999-99-9999" before on the row → own;
  - "SSNE" on the line above → nothing;
  - exact "SSN" above → today's;
  - "DDB 99/99/9999" → own DOB;
  - "LICH" + an invalid licence shape → a person;
  - "DIL" + a non-licence shape → no cover;
  - "Kenji 5S." + an SSN shape → own, covered only if valid (stated in the test);
  - `LABEL_MISREAD` logged without the value.
- **Scope:** both switches on and no find-step scope (`FinalPatternCheck` direct): evidence equals switches-off; inside the scope they act.
- **Brackets:** "(Card Verification Value) 123" stays a CVV label (ts1w-51); "(mm/dd/yyyy)" after "Date of Birth" is skipped.
- **One change per word:** "S5NE" and "D0BH" are no labels.
- **Pack:** every language has the keys; an empty list turns its rule off.
- **Settings:** `TaskC3DetectionSettingsTest` count +2; the operations log line names both switches.

## 8. Not in phase 1

- Box-word cleaning (phase 2).
- The field map and layout (phase 3).
- ID pages (cause 8, folds into phase 3).
- Any change to `decide`, to SSN strictness, or to the final check's reading.

No other product's name or behaviour in code.

## Change log

- 08:19 written, to C.
- 08:3x after B's phase 0: the after-the-value place (ts1w-57), alternatives each with their head, L0.
- 08:27 C's 08:20 must (find-step scope, fail-closed) and shoulds 1-4 and minors folded in; the design chat's GO 08:24.
