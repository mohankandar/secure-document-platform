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

## Change, part 1 (label data; covers more)
- Part 1: `KindLabels`: DATE_OF_BIRTH `date off birth`; DRIVERS_LICENSE_NUMBER `dli` (as "pl" / "d1" for "DL" and "cwv" for "CVV").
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

Part 1 pushed as `cb7c55d9`.

## Part 2: generic, not one spelling (design chat 02:36)
- `OwnLabelRule.ownLabelOneLetterOff`, from `nearMiss`: a value with a valid or strong shape and no own label is covered when its own label place reads as one of its kind's own phrases with **exactly one** letter stray, missing, doubled or changed. The words' letters are joined; only phrases of 8 letters or more. The places: before the value on its row, in brackets right after it, or the cell directly above (where the value starts its own cell).
- Not taken: SSN and ITIN (0236's narrower rule, strong shape only); a label of another kind on the value's own row, or right before it (fillers trimmed); words that are exactly another kind's label; shorter phrases (only an exact entry counts, as "dli").
- `SensitiveCandidatePlausibilityPolicy.withBirthLabelsOneLetterOff`: one to three words that read as "date of birth" or "birth date" with exactly one letter off are a birth label for the AI's date (read as "dob", the length kept).
- Part 1's one spelling is removed: `date off birth` (label list) and `date off? birth` (birth context); the generic rule covers them. "dli" stays (a short code: exact entry).
- **Covers more** (a one-letter miss plus a valid shape is covered instead of dropped or sent to a person). 0229's "never covered on a near miss alone" stands: this is a near miss plus a valid shape, as 0236.
- Tests:
  - New `OneLetterOffLabel0244Test` (11). Covered: a doubled letter before the date; in brackets after it; a missing letter in the caption above; a missing letter in "Passport Number"; a stray letter in "Driver's License". As before: "Date of booking", "Date of bill", two letters off ("Birht", a swap), a date that is no birth date (future), a short code one letter off ("DLM"), another kind's label right before the value ("Account No.").
  - `DateOffBirthContext0244Test` +2 (5): any one-letter misreading ("Date of Bith", "Birth Dat") is a birth label; "Date of booking" / "Date of bill" are not.
  - Red run on part 1's code (its three main files put back from `cb7c55d9`, run, the new files copied back): 4 red (the caption above, passport, licence; "Birth Dat" for the AI); the "Date off Birth" cases were green there by part 1's spelling.
  - `LabelAfterInBrackets0244Test` (5) and `SensitiveCandidatePlausibilityPolicyTest` (25) unchanged and green.
  - First full module run: **4 failed** in infrastructure. (1) `OptInPatternDetectorTest$Task0047` (2): my first matcher compared letters across word edges, so "Business license number" (exact "license number" plus the "s" before) read as one letter off, and "License number" spaced matched the glued entry "license-number" (task 0047: spaced, no licence label). Fixed: whole words only, as many as the phrase has, and words that are exactly one of the kind's own phrases are skipped. (2) `Task0236MrzDateAgreesTest` (2, A's): "Date ofl birth" plus a valid date is now covered under its caption, as the design chat asked; the test pinned the old outcome.
  - **Changed test (A's `Task0236MrzDateAgreesTest`):** three assertions. `theMrzDateCoversThePrintedDateUnderAMisreadCaption`: the label is "Date ofl birth" (was "MRZ"), still covered. `noAgreementNoChange`: the printed date a day off, and the one under a failing MRZ check digit, are now covered under the caption (were dropped). Both cover more; the MRZ's own CHARACTERS_UNSURE item is unchanged.
  - Full module run after the fix, `mvn -o -B -Pdev-build test -pl securedoc-api -am` (below-normal priority): domain 176, application 998, infrastructure 387 (107 skipped: database tests without a Postgres), API 1263 (168 skipped), 0 failed.
  - Replay with part 2 (live Qwen, docTR, one page, after A's turn): the date of birth covered under "(Date off Birth" by the generic rule, the licence number under "DLI"; 4 covered, 0 for a person; final check: 0 pages to check.
- Two test cases of mine were wrong at first and changed before the commit: "Birht" (a swap, two edits) was meant as one letter off; "Passport No." as another kind's label for a licence (one family, 0235). Now "Bith" and "Account No.".

**Maps:** `01-detection/01-rules.md` (label phrases: 0244, part 2), `01-detection/02-ai-reader.md` (DOB plausibility: 0244, generic). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
