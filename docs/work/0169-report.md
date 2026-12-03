# Report 0169: printed copies of a value that were never boxed (v7x's three stops)

Date: 2026-12-02
Branch: `feature/0169-mrz-lastfour-copies`, from `origin/next` at `8b34090a` (round 7c, after 0164)
Outcome: **DONE.** The cause was in detection, not the text layer (design chat 12:06: agreed, no text-layer change). Fixed with the design chat's two points. On v7x and v6b no case stops any more and no leak was added. Merge under the slot: see "Merge".

## Plan check (QUEUE-C 08:50 and 11:31)
The task said the value stayed in the redacted copy's **text layer** because the redaction removes text by whole words. That does not happen: a page with a box is turned into a picture, the boxes are painted on it, and its text layer is OCR of that already-blacked-out picture (`PdfBoxBurnFlatRedactionAdapter`; map `01-detection/05-redaction.md`, "Searchable layer from OCR of the already-redacted image"). Text under a box cannot reach the layer.

B's v7x round (`20261202-102129`, app log, codes only):

| Document | Findings (all boxed) | Values printed on the page | LV-RED-005 found |
|---|---|---|---|
| paystub | 2 SSN last fours | 3 labelled last fours | `SSN@p1 form=WORD_RUN in=PAGE_TEXT` |
| passport, valid MRZ (scan) | 1 passport number, 1 date of birth | 4 (number and date of birth in the visual zone and again in the MRZ line) | `PASSPORT_NUMBER@p1 form=INSIDE_WORD in=PAGE_TEXT` |
| passport, bad MRZ check digit (scan) | the same | 4 | the same |

So each stop was a **second printed copy that detection never found**, left visible on the picture and read back by OCR. Nothing leaked, and removing text from the layer would only hide a value still visible.

## Cause (re-read with the product's own reading)
1. **Passports.** Tesseract read MRZ line 2 as `A725561213USA6907020F3101012<<<<<<ese<<<<<02`: the "<" filler came out as "ese". 0162's MRZ pattern wanted exactly 44 characters of `[A-Z0-9<]` on the line, so neither the MRZ number nor the MRZ date of birth was found. OCR can also put spaces into the line (seen in this task's scan test), and on the second passport it read the number's first letter wrongly ("B" for "E").
2. **Paystub.** Lines: `SSN XXX-XX-2022`, `SSN (last four only): 2022`, `Verified by phone: 2022 (last four of SSN)`. The third was dropped: "phone:" before it is a label of something else, and the own-label rule only looked after the value when nothing stood before it.

## What was done
1. **MRZ (`OwnLabelRuleReader.mrz`, `mrzLine`, `MRZ_LINE`).**
   - Each line is matched with its spaces taken out, and offsets are mapped back to the page text.
   - The first 28 characters (number, check digit, nationality, date of birth, check digit, sex, expiry, check digit) must be read as printed; the rest (optional data, the last check digits, mostly filler) may be OCR-damaged.
   - Check digits decide as before: a failed one goes to a person (`SHAPE_NOT_VALID`).
   - MRZ values carry the detector `own-label-rule-mrz` (`SensitiveDataDetectionPort.MRZ_DETECTOR`).
2. **MRZ box (design chat 12:06): the value's share of the line, not the OCR word** (`FindingLocationMapper.resolveMrzBox`, used by detection and the final check).
   - The line is fixed-width, so each of its 44 characters is 1/44 of the width from the line's first text place to its last, with the usual 0.002 pad. The height is that of the text places under the value.
   - The expiry, nationality and sex stay readable, and so does the number when passport is off.
   - A line OCR read with more or fewer than 44 characters goes to a person (`CHARACTERS_UNSURE`) with the OCR word's box; it is never covered whole automatically.
   - A first version had a quarter-character margin; it clipped the "A" of "USA" on the redacted page, so it is the usual pad now.
3. **Own label (`OwnLabelRule.evidence`, `fitsLabel`; design chat 12:06).** When the label before the value is another kind's or a label of something else, a label in brackets right after it that names the value's kind decides **only when the value cannot be what the label before names**:
   - a phone label takes 7 or more digits;
   - a zip label takes 5 or 9;
   - a date label takes a date or a year;
   - a kind's label, or any other label of something else: it could be, so both labels stand and a person decides (`TWO_LABELS_CLAIM`).
4. **LV-RED-005 is unchanged.** It still stops any document with a value left.

Task item 2:
- **Typed pages:** only the value's characters.
- **Scans:** the value's share of the MRZ line; other values keep their OCR word's box.
- **Last four:** only the four digits; "XXX-XX-" is a mask and stays readable.

## Tests
- `Task0169CopiesTest` (infrastructure, the rule reader on the texts the product read on v7x), 10 tests:
  - DET-09: the paystub's three last fours; a bracket after only wins for its own kind; a value that fits both labels goes to a person.
  - DET-10: the damaged-filler MRZ; spaces in the line; a line of the wrong length goes to a person; a misread number or a bad check digit goes to a person; a broken fixed part is no MRZ; the MRZ share box (and the whole word for any other detector, and no share when the line is not 44 characters).
  - DET-27: "Acct 000123456789" whole.
- `Task0169PrintedCopiesTest` (api, the whole chain: read, rule reader, a box per value the product's way, burn-in with the OCR text layer, then LV-RED-005), 6 tests:
  - DET-09: the paystub, typed: 3 boxes, safe, no "2022" in the output text, the pay date kept.
  - DET-10: a passport scan (300 dpi), passport on: number and date of birth boxed in both places, safe. Passport off: both dates of birth, no number box, safe. The MRZ exactly as OCR read v7x, typed: 4 boxes, safe. In all three, no box over the MRZ's nationality, sex or expiry characters. A line read with 46 characters: the two MRZ values go to a person.
  - DET-27: "Acct 000123456789" covered whole, no part of it in the output text.
- **On the old code** (`next` `8b34090a`, the same tests copied in, the new mapper call replaced by the old one):
  - Rule tests: 7 of 9 fail. The share-box test cannot run there (new API). The 2 that pass, "a broken fixed part is no MRZ" and "Acct" whole, are guards that already held.
  - End-to-end: 5 of 6 fail; "Acct" passes there too.
- Tests changed: none. `Task0162OwnLabelRulesTest` passes unchanged.

## Benchmark (`fc377f3c` on `next` `8b34090a`)
**v7x** `20261202-171632`, against B's `20261202-102129` (before 0169):

| | B before 0169 | 0169 |
|---|---|---|
| Cases stopped | 3 | **0** |
| Leaks before review | 0 | 0 |
| Leaks as proposed | 3 | **0** |
| Values covered as proposed | 14 of 28 (11 not delivered) | **28 of 28** |
| Must-not wrongly covered, as proposed | 1 | 0 |
| Exported as proposed | 11 of 14 | 14 of 14 |

**v6b** `20261202-172045`, against A's round on the same `next` without 0169 (`20261202-164821`):
- **Leaks:** value for value the same, 4 before review and 10 as proposed. These are A's photo-ID dates of birth (0168 part 3, design chat 12:28), not 0169's.
- **The 3 passport cases were stopped there by LV-RED-005, the v7x shape, and are now delivered:** stopped 3 → 0, exported as proposed 27 → 30.
- **Detection changed only on the 3 passports** (2 → 4 findings each).
- **Extra words** rose 35 → 43 before review and 55 → 70 as proposed, and masked account 3 → 4. All of it is on the 12 files of those 3 cases, scored now because they are delivered; their findings did not change.
- Vision pages 54 and 54.

**MRZ on the delivered pages** (rendered, design chat 12:06):
- Both v7x passports and 2 of the 3 v6b photo copies: only the number and date of birth are covered; the check digits, "USA", sex and expiry are readable.
- The third v6b copy (`583603256865-05`): its MRZ line was not read as 44 characters, so its MRZ values went to a person (CHARACTERS_UNSURE) and the case waited for Review. The stand-in reviewer accepted the proposed box (the OCR word), which covered the whole line 2. The visual-zone expiry stays readable, and no must-not was covered.

**For the design chat (not 0169's code):** before review, v7x's paystub now goes to Review; in B's round 2 of its last fours were covered automatically.
- The text model proposed `XXX-XX-2022` and line 2's `2022` as SSNs. Judged as full SSNs they fail the shape check.
- 0163's merge rule (owner D1: a reader that sends a value to a person wins, `SensitiveDataDetectionService.java:1223-1224`) then overrides the rules' cover of the same place.
- The rules alone cover all three (checked on the real file). It is safe, but the case loses its automatic delivery.
- Possible fix, the design chat's call: judge an AI SSN proposal as a last four on a place the rules read as a labelled last four.

## Maps
- `01-detection/01-rules.md`:
  - MRZ (E7): matching, the share box, the person fallback.
  - Own label by position: the bracket rule and `fitsLabel`.
  - `OwnLabelRule` and `OwnLabelRuleReader` citations re-pointed.
- `01-detection/05-redaction.md`: Verification (0165 paragraph) and suspect bug 6; citations into the final check re-pointed.
- `REGISTER.md`: LV-267 (claimed in the queues at 11:30), counts.
- `check-refs.py`: 0 broken.

## Merge
Slot taken at 12:52 (MERGE-SLOT). `origin/next` was still `8b34090a`, this branch's base, so the pre-merge tree is the branch tip `a16faa10` with no merge needed in between.

Pre-merge test on `a16faa10`:
- **Backend**, `mvn -Pdev-build clean verify` in `backend/` (whole reactor), with the PostgreSQL tests against a throwaway container `lv-c-0169m-pg` (removed after): **BUILD SUCCESS**, 0 failed.

  | Module | Tests | Skipped |
  |---|---|---|
  | domain | 176 | 0 |
  | application | 590 | 0 |
  | scan bridge | 149 | 0 |
  | infrastructure | 332 | 2 |
  | API | 1196 | 8 |

- **Frontend**, `npm run test:standalone` in `frontend/securedoc-ui` with `LV_E2E_PORT_BASE=15375`: 0 failed.

  | Suite | Passed |
  |---|---|
  | auth | 10 |
  | vocabulary | 294 |
  | ui-framework | 8 |
  | oidc-signin | 237 |
  | tablet | 110 |
  | a11y | 456 |

- `python docs/architecture/maps/check-refs.py .`: 0 broken.

Merged into `next` with `--no-ff` and pushed.

## Follow-up: an AI SSN on a labelled last four (design chat 12:58)
Branch `fix/0169-ai-last-four`, from `next` `6c6433c5` (after the 0169 merge).

**Cause.** On v7x's paystub the text model proposed `XXX-XX-2022` and line 2's `2022` as SSNs, each with an SSN word in its context.
- As last-four proposals, their four digits are placed at every place they stand. `byRule` then judges each place as a full SSN: own label, shape not valid, so `SHAPE_NOT_VALID`.
- The readers' merge (0163, D1: a reader that sends the value to a person wins) let that override the rules' labelled last four, which covers the same place.
- Result: 2 of the 3 last fours went to a person, and the case waited for Review.

**Fix** (`SensitiveDataDetectionService.mergeEvidence`, `coveringLastFour`). Where the rules' labelled last four covers and the other reading goes to a person only for `SHAPE_NOT_VALID`, the last four decides, covered.
- Any other reason still sends the value to a person.
- With the last-four switch off, the rules' last fours are no findings, so the AI's reading stands as before.
- A reading of another kind is never merged with it.

**Tests** (`DetectionScoring0130Test`, through the product's detection service with the real rules):
- `anAiSsnOnALabelledLastFourIsThatLastFourAndCovered`: all three covered. On the old merge it gives DETECTED, DETECTED, CONFIRMED, as on v7x.
- `withoutTheRulesLastFourTheAisShapeStillSendsItToAPerson`.
- `aFullSsnTheAiReadsWhereTheRulesSeeALastFourStillGoesToAPersonForAnyOtherReason`.
- 16 of 16 pass.

Note on running a single test: the editor's Java tooling also writes class files into `target`, so a non-clean Maven test run can use stale classes. The old-code checks were redone with `clean`, and every full build here is `clean verify`.

**Build.** `mvn -Pdev-build clean verify`: BUILD SUCCESS, 0 failed.

| Module | Tests | Skipped (PostgreSQL) |
|---|---|---|
| domain | 176 | 0 |
| application | 590 | 0 |
| scan bridge | 149 | 0 |
| infrastructure | 332 | 107 |
| API | 1195 | 160 |

**v7x** (`20261202-185943`, `1c6eeebd`):
- The paystub is delivered automatically: its 3 last fours are covered, none to a person (0169's round: 2 to a person).
- Leaks: 0 before review and as proposed.
- Values: 28 of 28 covered as proposed; must-not wrongly covered 0 of 13.
- Cases: 0 stopped; to Review 7 → 6 of 14; extra words unchanged (6).

Map: `01-detection/03-orchestration.md` (agreement merge). No other product's name or behaviour in code.

**Merge.** Slot taken after A's 0168 parts 3/3a and E6 (`next` `c73999b7`).
- origin/next `c73999b7` merged into the branch (`f4f347e9`). The Java code merged without a conflict. `03-orchestration.md` conflicted on the same bullet: A's text and citations kept, the follow-up added with citations into the merged code.
- Pre-merge on `f4f347e9`, `mvn -Pdev-build clean verify` with the PostgreSQL tests against a throwaway `lv-c-0169f-pg` (removed): BUILD SUCCESS, 0 failed.

  | Module | Tests | Skipped |
  |---|---|---|
  | domain | 176 | 0 |
  | application | 601 | 0 |
  | scan bridge | 149 | 0 |
  | infrastructure | 332 | 2 |
  | API | 1208 | 8 |

- Frontend: no file under `frontend/` changed since its last full pass (0169's pre-merge, `ce3b68b7`).
- check-refs: 0 broken.
- Merged into `next` with `--no-ff` and pushed.

No other product's name or behaviour in code.

## Follow-up: PR #78 CI, an MRZ line read too long (3 Dec, LV-269)
Branch `fix/0169-mrz-unread-line`, from `next` `7125a65c`. B's note: QUEUE-C, 3 Dec 02:35. Design chat: 02:40 ("a possible product fault on Ubuntu installs, not a test to adjust").

**What happened.** On PR #78's CI (attempt 2), `Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson` found nothing to hold: the held list was empty.
- My 01:40 container run (Ubuntu 24.04, apt Tesseract 5.3.4) passed this test, so it reproduced the Tesseract version but not everything else.
- The runner's log shows PDFBox finding 53 system fonts. My container had only the DejaVu core fonts, and PDFBox drew the page's Helvetica and Courier with its built-in LiberationSans fallback.
- With the runner's kind of fonts installed (Liberation, DejaVu, Noto; Courier → Liberation Mono), the container failed exactly as CI did.

**Cause, in the product.** Tesseract 5.3.4 read the test's 46-character MRZ line 2 as 47 characters: `A725561213USA6907020F3101012<<<<<cc<cC<Cc<c<<02`.
- The MRZ pattern allowed 14 to 18 characters after the fixed 28 (`\S{14,18}`), and here there were 19.
- So the line was no MRZ at all: its passport number and date of birth were neither covered nor held.
- That is the leak path the design chat named. The rule "a line not read as 44 characters goes to a person" only worked for lines of 42 to 46 characters.

**Fix.** `MRZ_LINE` lets the part after the fixed 28 characters have any length.
- The fixed 28 (number, check digit, nationality, date of birth, check digit, sex, expiry, check digit) still decide whether a line is an MRZ.
- Any length other than 44, longer or shorter, still goes to a person (`CHARACTERS_UNSURE`); that code is unchanged.
- The test's expectations are unchanged.

**Test.** `Task0169CopiesTest.anMrzLineReadTooLongGoesToAPerson` gives the rules the page's exact words and places as Tesseract 5.3.4 read them with the runner's fonts (taken from the container run). It expects:
- the labelled copies covered;
- both MRZ copies held as `CHARACTERS_UNSURE`;
- the same for lines of 54, 32 and 28 characters.

It fails on the old pattern (no MRZ value found) and passes with the fix, on any machine. `Task0169PrintedCopiesTest` passes 6 of 6 in the container with the runner's fonts.

**Maps.** `01-detection/01-rules.md` (MRZ item; the reader citations after line 99 re-pointed by 3) and REGISTER (LV-269; LV-267's citations re-pointed).

No other product's name or behaviour in code.

### CI follow-up (LV-269): commands run
- **Linux, as CI runs it, with the runner's kind of fonts.** Throwaway container `maven:3.9-eclipse-temurin-21` (Ubuntu 24.04) with apt `tesseract-ocr` 5.3.4 (eng 4.1.0) and `fonts-liberation`, `fonts-liberation2`, `fonts-dejavu`, `fonts-noto-color-emoji` (39 fonts; Courier → Liberation Mono). A copy of the branch's tree, run as `mvn -o -B verify` against my own throwaway PostgreSQL 16.
  - Before the fix: `Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson` failed as on CI (held list empty).
  - With the fix: **BUILD SUCCESS**, 0 failed. Domain 176, application 609, scan bridge 149, infrastructure 337 (2 skipped), API 1208 (3 skipped).
- **Windows (Tesseract 5.4.0).** `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0169ci-pg`): **BUILD SUCCESS**, 0 failed. Same counts, API 1208 (8 skipped).
- Both runs were on `next` `7125a65c` + this change. `next` had not moved, so this is also the pre-merge test (§14). No frontend file changed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- **Throwaways removed:** `lv-c-ci-pg`, `lv-c-ci-net`, `lv-c-0169ci-pg`. Nothing protected was touched, and no `lexavault-0106-pg` or AI server was used. No dependency changed.
