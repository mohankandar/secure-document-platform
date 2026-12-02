# Report 0165: the final check runs the same rule

Date: 2026-12-01
Branch: `feature/0165-final-check-same-rule`, from `feature/0163-rule-not-number` `ddac2523` (0163 on B's 0162).
Outcome: **DONE, benchmark to come.** Items 2 to 6 built and tested; merged into `next` after 0163, under the merge slot. Item 7 (v6 and v6b benchmark) is for B or an owner-run.

## Plan check (QUEUE-A, 21:53)
Places checked: `FinalPatternCheck.search`, `SecondCheck.readImage` and `readText`, `DocumentRedactionService` (before review, before keeping, LV-RED-005), `FocusedReviewService` (page checks). Two questions were written, and the work went on as planned:
- **Q1. What carries the box.** A page check (`UNREAD_PAGE`) can't carry one: everywhere downstream, a located `UNREAD_PAGE` means "a box a person drew". As built, each held value with a place becomes a waiting finding of its own kind, with its box, the reason and the label words. DET-22 asks for this: "page held, value boxed and named".
- **Q2. A manual path after LV-RED-005.** Answered by the code: task 0151 lets a person continue any FAILED case by hand when its original is intact. LV-RED-005 fails the document, so that path is there.

## What changed
### Item 2 (E5, D9): the final check runs 0162's rule
- **The reader decides.** The final check takes the rule reader's own decision. B's `OwnLabelRuleReader` returns a COVER with no reason, or a PERSON with its reason and label words. A DROP never comes back.
- **The second shape gate is gone** (`ValueShapes.validOrUnchecked`). It threw away written-out dates, MRZ dates and "XXX-XX-####" last fours (0160 F6 to F8): the cause of the 14 v6b leaks.
- **What the reader gets now:**
  - the entity's last-four switch: a last four counts only where the entity treats it as sensitive, as in detection;
  - the page's word places, so a label above the value or a column header counts as it does on the original (D4).
- **Each value still readable is held as itself** (DET-22):
  - a waiting finding of its kind, with its box and no text span (LV-RED-005 never reads a value for it);
  - detector `final-check`, with the kind code as the version;
  - a placement for a person, with the reason and the label words. The reason is `LEFT_READABLE` (new) where the rule would cover the value, else the rule's own code.
  - Confirmed, it is covered on the next redaction. Dismissed, it is kept, like any value a person keeps (same kind, same place).
- **Still an unlocated page check:**
  - a value with no word places;
  - a page the vision model could not read (`UNREAD`).
- **Vision reading of a picture page:** each box is decided by the same rule (`VisionFindings.decideModelBox`). It replaces `holdsNoValue`, and the old score function is gone. No value there is no hit. A kind standing in for one the entity turned off goes to a person (`KIND_UNSURE`), as in detection.
- **No duplicates:**
  - a value two readers found at one place is held once;
  - before review, a held value at the place of a waiting finding of its kind is that finding;
  - `DocumentRedactionService` adds a held value once per page, kind and box.
- ITIN joined the case's-own-value kinds, as in detection since 0163.

### Item 3: each alarm names its reader
- `FINAL_CHECK_HELD document= moment= page= kind= reason= reader=RULES|OCR_RULES|VISION place=BOX|PAGE`, one line per held item. Codes only.
- `FINAL_CHECK_COMPLETED` counts the held items per reader.

### Item 4 (F46)
- The second check's text path drops an ID-like item (account, routing, licence, passport, SSN, ITIN) over the case's own value, as its vision path does.
- It uses the same function as the final check (`SecondCheck.withOwnCaseValues`).
- A kind the entity turned off was already skipped on that path.

### Item 5 (LV-RED-005)
- The verification now says what it found and where, in codes only:
  - which covered value: its kind and the page it was covered on, e.g. `SSN@p1`;
  - how it matched: `WORD_RUN` (whole words) or `INSIDE_WORD` (inside a longer word, values of 8 or more characters);
  - where: the output page, and `PAGE_TEXT` or `FILE`.
- It is on `DOCUMENT_REDACTION_VERIFICATION_FAILED ... found=` and in the failure message.
- The stop stays: a covered value printed elsewhere is a leak. The case can be continued by hand (0151).
- **The cause of the three v6 stops** (v6-08, -14, -24): the old logs have only the code. The next v6 run names it on that line. *To come with the benchmark.*

### REGISTER
- LV-074 is FIXED (0165).
- New: LV-262 (the v6b leaks through the final check), LV-263 (LV-RED-005 named nothing), LV-264 (F46).

## Tests
New:
- `FinalCheck0165Test` (12): the real rule reader on a finished page with word places.
  - **v6b leak shapes, each held with box, kind and reason (DET-22):**
    - "born December 9, 1989" with "ending in ####";
    - "XXX-XX-####" after its SSN label, in a sentence and in a pay-stub row. With the last-four switch off: nothing.
    - a passport's printed date under its label, and the MRZ line's date.
  - The reason: `LEFT_READABLE` for a labelled valid value; `STRONG_SHAPE_NO_LABEL` for a bare 3-2-4.
  - The held value: DETECTED, a box, no text span, detector `final-check`.
  - Without word places: a page check, as before.
  - **v6 false-alarm shapes raise nothing:**
    - unlabelled dates, an advice number, a form number, an amount;
    - labels of something else: Confirmation, Trace, Loan #.
  - An expiry date and a masked card raise nothing. A labelled routing number that fails its checksum goes to a person (`SHAPE_NOT_VALID`).
  - **DET-23:** labels with no value raise nothing.
  - **DET-27:** a value whose text is still under a painted box is held.
  - A kind turned off and the case's own number raise nothing.
  - Before review, a value at the place of a waiting finding of its kind raises nothing.
- `SecondCheckRedactionTest.theCasesOwnNumberIsNoHitOnTheTextPath` (F46).
- `SearchableRedactedPagesTest`:
  - `aValueFoundInTheOutputIsNamedByItsKindItsPageHowItMatchedAndWhere`;
  - `aMatchSaysWhichValueAndWhetherItWasWholeWordsOrInsideALongerWord`.

**Old tests changed (said here, as the rules ask):**
- `FinalCheckFormat0131Test`: the test "an expiry date, a masked card and a routing number failing its checksum are no value left behind" was removed. It fed fake hits past the gate this task removes. The case now runs with the real reader in `FinalCheck0165Test`. There, the labelled routing number goes to a person, as in detection (D1: its own label, not a valid shape).
- `FinalPatternCheckVisionTest.aDateOfBirthOcrMisreadOnAPicturePageHoldsTheFile`: the hold is now a DOB with the model's box and `CHARACTERS_UNSURE` (no word places on that page), not a page check.
- `LockedItemsNeverDeliveredTest`: `aMissedCardHoldsTheFileForAPersonWithTheKindOnly` became `...WithItsKindAndBox`. The card is held as a card finding with its box.
- `ReviewedPageStaysTest`: three tests read the final check's held item (a value of page 3 with its kind) instead of a page check. The test where the model can't be asked still expects the `UNREAD` page check, unchanged.
- `ScannedPages0131Test`: the two `holdsNoValue` lines use `decideModelBox`. Both boxes still hold no value; the unsure date under a routing box was kept before, and is dropped since 0163 bug 7.

## Proof
On the branch (`868002fb`):
- `cd backend; mvn -o -Pdev-build clean test`: BUILD SUCCESS. 2376 run, 0 failed, 267 skipped (the PostgreSQL tests, no database in this run). By module: domain 176, application 574, scan bridge 149, infrastructure 295 (107 skipped), API 1182 (160 skipped).
- **Old code:** `FinalCheck0165Test` copied alone onto `ddac2523` (a throwaway worktree, since removed) fails 8 of 12. Every v6b leak shape fails (written-out date with "ending in", "XXX-XX-####", passport and MRZ dates), as do DET-27, the held value's box, the reasons and the before-review case. The four "raise nothing" tests pass there too.
- `python docs/architecture/maps/check-refs.py .`: 6720 references, 0 broken.

Pre-merge (§14), same merge slot as 0163. The branch is `origin/next` `7d2f2892` (0162 and 0163 merged) + 0165 (`c63c7a79`):
- `cd backend; mvn -o -Pdev-build clean verify` with a throwaway PostgreSQL (`lv-a-0163-pg`, removed afterwards): BUILD SUCCESS, 0 failed. Domain 176, application 579, scan bridge 149, infrastructure 295 (2 skipped), API 1186 (8 skipped).
- Frontend: no file under `frontend/` differs from the tree that passed `npm run test:standalone` for 0163 at 23:3x (auth 10, vocabulary 294, ui-framework 8, oidc-signin 237, tablet 110, a11y 456; 0 failed), so it was not run again.
- No migration in 0165; the data dictionary is unchanged (its test passes in the run above).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Not in this task
- Item 7 (benchmark v6 and v6b: 0 leaks as delivered, 0 false page checks): B or an owner-run, after the merge.
- DET-21's "nothing for a truly blank field" (0163 Q2): after 0164's ink evidence.
- The Review screen's sentence from `reasonCode` and `labelWords`: round 8.

No other product's name or behaviour in code.
