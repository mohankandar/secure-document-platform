# Report 0244: v6e-12's bank application, two labels as the reading service read them

Date: 2026-12-06
Branch: `feature/0244-labels-after`, stacked on `feature/0238-licence-box` (`11b41f62`). Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight). Number 0244, so as not to clash with A's 0240-0243.
Source: B's check of `0feac40e` (QUEUE-B 02:10, report `benchmark-20261206-071024.md`): v6e-12 to Review by LEFT_READABLE alone (2 final-check items).

## Cause (no values)
- Not a regression of 0237: the same two final-check items were there on `ad824512`. The cheque items that also sent v6e-12 to Review are gone, so these two now send it alone.
- The bank application p1 shows each label in brackets **after** its value: "<date> (Date of Birth (mm/dd/yyyy))", "<number> (DL No.)". The own-label rule takes labels in brackets after a value (task 0169) and covers both as printed.
- The reading service (Find) read the labels as **"Date off Birth"** and **"DLI No."** (replay, docTR, AI off and live).
  - The AI proposed the date of birth; it was rejected before the rule (`DOB_CONTEXT_NOT_BIRTH`): "Date off Birth" is no birth label, and the bare "Date" counted as another date's label.
  - The AI proposed the licence number; the own-label rule found no licence label at its place and dropped it (`OTHER_LABEL`).
- The final check reads the page the standard way, reads the labels as printed, and found both: LEFT_READABLE.

## Change (label data; covers more)
- `KindLabels`: DATE_OF_BIRTH `date off birth`; DRIVERS_LICENSE_NUMBER `dli` (as "pl" / "d1" for "DL" and "cwv" for "CVV").
- `SensitiveCandidatePlausibilityPolicy.BIRTH_CONTEXT`: `date off? birth`.
- Neither holds or covers less.

## Tests
- New `LabelAfterInBrackets0244Test` (5): "Date off Birth" and "DLI No." in brackets after the value are covered (**red** on the old code); as printed both were already covered; "Date off" without "Birth" names no birth date; "DLI No." is no passport label (guards, green both ways).
- New `DateOffBirthContext0244Test` (3): "Date off Birth" is a birth label for the AI's date (**red** on the old code); "First Payment Date" right before the value still rejects; "Date off" alone stays no birth label.
- Red run: the tests run before the change (written first).
- `SensitiveCandidatePlausibilityPolicyTest` (25) unchanged and green.
- `mvn -o -B -Pdev-build test -pl securedoc-api -am` (below-normal priority): domain 176, application 985, infrastructure 387 (107 skipped: database tests without a Postgres), API 1263 (168 skipped), 0 failed.

## Replays (docTR, one page each, beside B's round with B's yes)
- AI off, 0238's code: Find covered SSN and EIN only; final check found DOB and ID (2 pages-to-check).
- Live AI, 0238's code: the AI proposed DOB (rejected, DOB_CONTEXT_NOT_BIRTH) and the licence (dropped, `OTHER_LABEL`).
- Live AI, with 0244: Find covered SSN, EIN, the date of birth (label "Date off Birth") and the licence number (label "DLI"): 4 covered, 0 for a person; final check: 0 pages to check.

## Next (design chat 02:36)
Shipped as is (covers more). The generic version follows: a label within one stray, missing or doubled letter of the kind's own label (words joined, 8 letters or more; short codes only by exact entry, as "dli"), plus a valid value shape, before or after the value.

**Maps:** `01-detection/01-rules.md` (label phrases: 0244), `01-detection/02-ai-reader.md` (DOB plausibility: 0244). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
