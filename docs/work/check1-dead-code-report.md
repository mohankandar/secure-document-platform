# Check 1, §8.1: dead code deleted (report)

Orders: owner decisions 11:30-11:36 (the map with its §8 additions; "no dead code", §4a); design chat 11:37 and 12:02. Map: queue `docs/check1-map.md` §8.1. Branch `feature/check1-dead-code`, from `feature/check1-box2` 1f51b926 (box 2's behaviour step).

## What changed

No behaviour changes. Code that nothing in `src/main` reaches is deleted, not moved.

- **`LockedItemDetector`** (the old CVV and PIN finder, replaced by the own-label rule in task 0162) and its test.
- **`LocalRuleBasedDetectionAdapter`**: 58 members of the old rule generation (about 700 lines). These are the SSN, DOB, card and score rules (`detectSsns`, `detectSsnsByShape`, `detectDatesOfBirth`, `detectDatesByShape`, `detectCreditCards`, `detectCardsByShape`, `detectCreditScores`, `detectScoresByLabel`), their patterns and their helpers. `detectInPage` calls only email, phone, the cheque line and the own-label reader. 1260 → 554 lines.
- **`OptInPatternDetector`**: `detect` with its label binding and its 32 helpers (about 320 lines). The cheque line and the shape helpers the own-label reader calls stay. 889 → 546 lines.
- **C's four small finds:**
  - `OwnLabelRule.otherLabelWords` is deleted. The comment of `otherLabel` now stands on its own.
  - `PageWord.overlapsHorizontally` is deleted.
  - `ValueShapes.validOrUnchecked` is deleted (test only). Its one test case now asserts `ValueShapes.of`.
  - `SensitiveDataDetectionService.namedKindReleased` is deleted (a test-only wrapper). Its tests call `namedKindOutcome(...).kept()`, and its comment moved onto `namedKindOutcome`.
- A second pass of the finder over both readers: 0 dead. Two imports left unused by the deletes are removed.
- **Maps:**
  - `01-detection/01-rules.md`: the section header says what was deleted, and each entry for deleted code is marked "Deleted (dead code, check 1 §8.1)" and kept as the record. That section's line numbers were already those of commit 336cdc2.
  - History refs in `REGISTER.md`, `CLEANUP.md` and one historical item in `05-redaction.md` now point at the code before the delete (`File.java@1f51b926:N`).
  - check-refs: 7556 references, **0 broken**.

## Tests moved before a dead test went (map §8.1's rule)

- **`LockedItemDetectorTest` → `CvvAndPinLabelsTest`** (infrastructure), through the live reader (`LocalRuleBasedDetectionAdapter.detect`). Every case was first read on the live reader (a throwaway probe, deleted after):
  - The same on the live reader: all 8 CVV cases, all 5 PIN cases and 15 of the 16 look-alikes.
  - **Different, stated:**
    - "Alarm security code 4821": the live reader covers it as a CVV, where the dead finder left it alone. That is an over-cover, not a leak. It is pinned as today's outcome in `CvvAndPinLabelsTest.anAlarmSecurityCodeIsCoveredAsACardCodeAKnownOverCover` (C's should), so a later change to it shows as a test change.
    - "Card number  Exp  CVV" over a card row, text only: the live reader takes two card groups as the CVV. On a page with word places and the columns aligned, which is the real shape, it covers the CVV. The moved test uses that layout.
- **`LockedCardDetectionTest.issuerPrefixes`** now tests the live `OwnLabelRule.issuerPrefix`. The same 7 cases pass.
  - The `ocrDigits` assertion goes. The live reader's look-alike reading is tested by `r2TheCardAsOcrReadsIt` ("l" and "O"); a "|" case is added there.
- `OptInPatternDetectorTest` already reads through the adapter (the live path), so no case is lost.

## Found on the way (not caused by this step; same on 1f51b926)

A card under a "Card number" column header in a header row with other headers ("Card number  Exp  CVV") gets no card finding from the rules reader. This happens at three word spacings and text only, while the same card on one line is covered. It is posted to the design chat as a FINDING with a QUESTION: measure it on the replay first, or make it a box-2 case.

## Proof

- `mvn -o -Pdev-build test -Dmaven.install.skip=true -fae` (backend): domain 238, application 1534, scan bridge 149, infrastructure 647 (132 skipped; −3 `LockedItemDetectorTest`, +4 `CvvAndPinLabelsTest`), API 1718 (229 skipped). **0 failures, BUILD SUCCESS.**
- **Replay** (`queue/docs/check1-map/replay_compare.sh`), old = box 2 (`feature/check1-box2`, same main code as 1f51b926), new = this branch, the same 10 setters on both sides:
  - find step: 3267 pages, 4325 readings, 0 errors: **0 changes, H1 0, H2 0** (sanity 376 same, 10 different);
  - outside the find step (`RC_STEP=outside`): 3353 pages, 4411 readings (a new trace landed between the runs), 0 errors: **0 changes, H1 0, H2 0** (sanity 378 same, 8 different).
- `python docs/architecture/maps/check-refs.py .`: 7556 references, 0 broken.

No other product's name or behaviour in code.
