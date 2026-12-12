# 0313: a label of something else beats the SSN shape; a date's role decides its kind (design note)

Design chat 9 Dec 12:32 (R2, after the 0295 proof). It starts from the 0302 proof's must-not rows (`docs/work/0302-report.md`, round `20261209-151423`, ts1w as proposed, 55 of 1069 wrongly covered). This note names kinds, files and label words only, never values.

## Where the 55 come from

- **42 SSN-shaped look-alikes** (21 "service reference", 17 "reservation confirmation", 4 11-digit "account reference" covered as a bank account). Before review, all of them were held by the own-label rule as `OTHER_LABEL_CLAIMS`: 39 items in 22 cases, the largest Review cause on ts1w. As proposed, the stand-in reviewer accepts them. Today the rule never covers an SSN under another label: `OwnLabelRule.decide` holds a strong shape for a person (`OwnLabelRule.java:84`; for SSN always, owner 30 Nov, option B, `:94-108`).
- **The date rows (6):**
  - A **foreign driving licence** has three dates that carry only the card's field numbers `3`, `4a` and `4b`, and no words. The AI took all three as dates of birth.
  - A **national ID card**'s expiry date sits under "Válido hasta / Gültig bis / Geldig tot". The final check's vision reader covered it as DRIVERS_LICENSE_NUMBER.
  - A **passport**'s expiry date sits under "… expiration" (the OCR reads "Date of" badly). The own-label rule covered it as DATE_OF_BIRTH. 0291's scorecard has this row too.
  - A **card expiry** is printed on the card number's line ("16 digits, then MM/YY"). The card rule's cover took the expiry as well.
- The others (2 signing dates, 2 phones, a sale date, a masked card, a discriminator, an invoice number) are left out of 0313; they are listed for a later round.

## (a) A label of something else beats the SSN shape

The rule, in `OwnLabelRule.decide(kind, evidence)`, behind a switch: an SSN-shaped value whose only label is a **business-identifier phrase** is **no finding**. It is neither covered nor sent to a person. Each of the following conditions must hold:
1. The label is right beside the value: before it on its row, or the caption directly above it in its cell (`LabelPlace.SAME_ROW_BEFORE` / `LINE_ABOVE`, as `evidence` finds them today). It is not a page title and not a label further away.
2. No own SSN label at any place `evidence` looks: not two labels, not a near miss of "social security" (0229/0236), and no SSN label in brackets after the value.
3. **No proof elsewhere:** the same digits are not labelled as an SSN anywhere else in the document. If they are, the value stays as today. A real SSN copied into a "Reference" box is then still held.
4. The shape is SSN or ITIN only. Other kinds keep 0235's rule.

Anything unsure stays as today: a person decides. Examples are an unclear label, a near miss, or a value in a table cell where the column header is not read.

Today's rule-out list `KindLabels.OTHER` (`KindLabels.java:223-246`) is not used for this, because it holds "ref" and "exp" alone. The business phrases are a new list: whole phrases such as service reference, reservation number, confirmation number, account reference, order number, ticket number and booking reference, in English and Spanish. The same list replaces `BusinessIdentifierLabels.WORDS`, so the AI's plausibility check and the rule read one list. An 11-digit "account reference" covered as a bank account gets the same treatment, with the bank account kind.

**Language pack.** No per-language resource files exist today: label phrases are Java lists in `KindLabels` (`own()` `:113`, `other()` `:223`), English and Spanish mixed. 0313 adds its two lists (business identifiers, date roles) as **one new resource per language**: `detection/labels/en.properties`, `es.properties`. `KindLabels` reads them at start, and a test fails on an empty or unreadable list. The existing lists stay where they are. Moving them is a separate cleanup, not part of 0313. **Question 1:** is that the language pack the design chat means, or should 0313 move all of `KindLabels` into it now?

## (b) The date role check

Where a date has a role label, that role decides its kind. The role labels are expiry (exp, expires, expiry, expiration, valid to/thru/until, válido hasta, vencimiento), issue (iss, issued, issue date, fecha de expedición), valid from, and the ID-1 card field numbers `4a` (issue) and `4b` (expiry). The field numbers count only on a page whose title names a driving licence or ID card. A date with a role label is **never** DATE_OF_BIRTH, DRIVERS_LICENSE_NUMBER or a card number's part, in three places:
1. **Rules:**
   - `OwnLabelRule.evidence` lets a role label claim the date even when a birth label is farther away. The passport's expiry is under "expiration" on the line above, and the birth label is two lines higher.
   - `DATE_WORDS` (`:1081`) and the other date lists (`OTHER_DATE_LABELS`, `OcrLabelBinding.NOT_BIRTH`, the plausibility policy's `NON_BIRTH_DATE_CONTEXT`) read the new role list instead of their own copies.
   - **Card rule:** a card number's digit run ends before a date shape on its line (`MM/YY`, `MM/YYYY`). Today the run can take the month's digits and the box then covers the expiry.
2. **The AI's answer check:**
   - `SensitiveCandidatePlausibilityPolicy.evaluateDob` already refuses a DOB when an expiry word is nearer. It also reads the role list, including `4a`/`4b` on a licence or ID page.
   - A licence page whose three dates carry only `3`, `4a`, `4b` keeps a DOB only for the date at `3`. The AI's other two DOB answers there are refused.
3. **The final check:** `VisionFindings.dateNotOfThisKind` (`:513-529`, task 0200, today dates boxed as a card) also drops a date boxed as DRIVERS_LICENSE_NUMBER (a date is never a licence number, `OwnLabelRule.fitsKind`). `VisionFindings.decided` (`:1292`) refuses a DOB whose role label is expiry or issue, as the rules do.

A date with **both** a birth label and a role label at one place (`TWO_LABELS_CLAIM`) still goes to a person.

## Switches and proof

Two switches, both default off, each named on STARTUP_SETTINGS and tested in both positions:
- `securedoc.detection.other-label-beats-shape.enabled` → `otherLabelBeatsShape=on|off`: (a).
- `securedoc.detection.date-role.enabled` → `dateRole=on|off`: (b), with the card run's end.

The resource lists are read in both positions; only their use is switched.

**Tests:** `OwnLabelRule` (a) with each of the four conditions, plus the document proof. The date role in the rules, the plausibility policy, the vision drop and the card run. All with both switch positions.

**Proof:** the laptop GPU, after the 0295 proof, 0313 on top of 0289's ts1w, both switches on:
- ts1w as proposed: must-not down (the 42 look-alikes and the 6 dates are the target), leaks not up, and before-review Review items down.
- v6d/v6/v6e: leaks 0, must-not 0, Review unchanged; traps held.

**Question 2:** condition 3 ("no proof elsewhere") looks only in the same document. Should it look across the case's documents too? That is safer, but it needs the case's other documents' findings at detection time, which the rule does not have today.

No schema change, no new dependency. Maps `01-detection/01-rules.md`, `02-ai-reader.md`, `04-ocr-vision.md` and `11-operations.md` will be updated with the code.
