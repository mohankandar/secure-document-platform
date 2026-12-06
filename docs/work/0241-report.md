# Report 0241: a printed date of birth in words agrees with a short MRZ line

Date: 2026-12-06
Branch: `feature/0241-mrz-month-words`, stacked on `feature/0238-final-check-own-cover` `3899d20f` (task 0242, numbered 0238 when committed). Not merged (overnight mandate: nothing into `next` tonight).
Asked by: the overnight mandate (Review ≤5%). It explains the v6-14 cause that report 0236 left open ("a test with the same layout agrees and covers").

## What changed
- **Cause**, from A's earlier replay trace of v6-14 (AI off, python reading; no new run):
  - OCR read the MRZ's second line as 43 characters, one filler `<` short. Its check digits for the number, date of birth and expiry pass, so the line is read rightly but is not 44 long.
  - A line not read as 44 characters sends its date of birth to a person, unless the printed date of birth agrees (0179; 0236 widened that to any printed date equal to it).
  - The printed date of birth, "DD OCT YYYY", was covered under its own label. Both checks read look-alikes as digits (O as 0, l as 1) over the whole date first, so "OCT" became "0CT", no date. The two never agreed, and the page went to Review.
  - The old test used "JUL" (no O, no lower-case l), so it agreed.
- **Fix**, `OwnLabelRuleReader.lookAlikeDigits`, used by `printedDates` (0236) and `printedDateOfBirth` (0179): look-alikes are read as digits only in a part of the date made of digits and look-alikes alone ("1O", "lI", "l969"). A month word always has other letters, so it stays a word.
- **It covers more**: the agreement only settles a date that two printed places give alike. Nothing that was covered becomes uncovered.

## Not settled by this: v6-14 stays in Review
- On the same 43-character line, the MRZ **passport number** is also held (`CHARACTERS_UNSURE`).
- 0179's agreement is for the date of birth only. Settling the number the same way (the printed "Passport No." value equals the MRZ number, its check digit passing) would extend an owner-approved rule to another kind with a computed box. A proposal for the design chat is in QUEUE-A; nothing of it is in this branch.

## Tests (both ways)
`Task0241MrzMonthWordsTest` (3, infrastructure):
- **Red on the old code, green now:**
  - "02 OCT 1969" and a 43-character line: both covered, the MRZ date by its word share;
  - "11 Jul 1969": the same.
- **Green both ways:**
  - "1O/O2/l969" (look-alikes in a numeric date) still agrees;
  - an October date a day off, or another month: the MRZ date still goes to a person;
  - the expiry date stays readable.

`Task0236MrzDateAgreesTest` (4) and the other MRZ tests still pass.

## Commands run
From the scratchpad, at below-normal priority (`cmd //c start //belownormal //b //wait lowtest.cmd <backend> <log>`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- Old code, `MODS=securedoc-infrastructure TESTS=Task0241*,Task0236MrzDateAgreesTest`: 7 run, 2 failed (the two red cases).
- New code, `TESTS=Task0241*,Task0236MrzDateAgreesTest,*Mrz*`: 17 run, 0 failed.
- `MODS=securedoc-infrastructure,securedoc-api TESTS=*` (with `-am`, so domain and application ran too): domain 176, application 981, infrastructure 392 (109 DB skipped), API 1266 (171 DB skipped), 0 failed; BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0241`: 7048 references, 0 broken.

**Maps:** `01-detection/01-rules.md` (MRZ (E7)); REGISTER **LV-303**.

No other product's name or behaviour in code.
