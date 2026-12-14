# Report 0257: the case-field check, value first (F1)

Date: 2026-12-06
Branch: `feature/0257-field-check-value-first`, from `next` `7d788ffa`. Not merged (the owner merges).
Asked by: the owner's test (6 Dec 10:00), design chat 11:30 (F1), 11:33 (value first), 11:37 (round 10 order).

## Cause (F1)
- The owner's v6e-02 upgrade page is a scan. It prints the case's contract number in groups of four under "New Contract No.", and a traded-in contract's number under "Traded-In Contract No.".
- A's one-page reading (AI off, docTR on A's CPU service, B's go 11:36): OCR read **every digit right**, but one reading put a **colon** after the second group.
- The value-first match joined a value's pieces only across spaces, dashes, dots and slashes, so the colon broke it.
- The check then read the field's own place. The first own place found was the traded-in number, and the first differing own place decided at once: DIFFERENT, so the case was held.

## What changed
- **Any separator joins a value** in the case-field check: `LooseValues.placesAcrossAnySeparator`, which adds colon, semicolon, comma, underscore, the long dashes and the middle dot. Detection's case-value cover keeps its separators (unchanged).
- **Every own place is read before deciding.** A different value in the field's own place wins (fail closed), then a match, then a Close.
- **A qualified label** (Traded-In, Trade-In, Previous, Prior, Old, Former, Original, Co-; at a word's start, on the label's line) counts only when the document has **no** own place under the plain label. So the person is shown the plain label's value, and a traded-in number alone still holds, as before (Q2, confirmed by the design chat 12:27).
- **Close anywhere (owner 11:33, step 2):** when no own place decides, a value of the same length one character off (from 6 characters) or two off (from 8) anywhere in the document is Close. A shorter value 2 off is not (too many chance hits). An own place that differs still decides first, so nothing that held before passes.
- **The Close rule (owner 13:45, Q1 = A; design chat 13:46 and 14:38): fixed, no setting.** The switch of part 2 (the setting `securedoc.case-field-check.close-rule`) is removed again. A Close of **any** field passes only when confirmed: another checked field Matches on the same document, or a typed document of the case Matches that field (kept, design chat 14:38 (a)). Otherwise the case holds for a person.
  - **Changed (design chat 14:38 (b) dropped):** before, a Close of a field other than the Primary or the only checked one passed with no confirmation. Now it holds. Changed test: `CaseFieldDocumentCheckTest.aMemberNumberCloseOnItsOwnPassesTheSafeguardIsForTheContractNumber` is now `aMemberNumberCloseWithNothingToConfirmItHolds` (it held, the test expected a pass); new `aMemberNumberCloseConfirmedByTheContractNumberOnTheSameScanPasses`.
- **Q2 (design chat 12:27): yes**, the fail-closed reading above.

## Tests (both ways)
`Task0257FieldCheckValueFirstTest` (domain, 16):
- **Red on the old code, green now (3):**
  - the F1 page as read (colon) gives Matches;
  - every separator (en dash, underscore, colon, comma, em dash, middle dot, semicolon) gives Matches;
  - the plain label's value is shown, not the traded-in one ("Traded-In" and "Previous").
- **Red without Close anywhere, green now (2):** one off anywhere gives Close and holds the Primary (under both rules); two off from eight characters gives Close.
- **D19, fixed (3):** an unconfirmed Close of the Primary holds; another field matching on the same document confirms it, on another document it does not; a typed document matching the Primary confirms a scan one off. (These replace part 2's two tests of the two settings.)
- **Green both ways (8):** three off is not close; two off a seven-digit value is not close; an own place that differs holds beside a Close elsewhere; a match is never a Close; the old separators; entered with dashes against printed whole; a traded-in number alone still holds; no join across a word or into a longer number; a different own place holds beside a Close one, in either order; "Household" is no qualifier.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`: `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- **Part 1:** `MODS=securedoc-domain TESTS=Task0257*,CaseFieldDocumentCheck*,CaseFieldTextCheck*`: 63 run, 0 failed (the existing 30 + 24 unchanged).
- Old main code (`CaseFieldDocumentCheck`, `LooseValues` from `7d788ffa`), `TESTS=Task0257*`: 9 run, **3 failed** (the red cases); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 185, application 1061, infrastructure 395 (109 DB skipped), API 1272 (171 DB skipped), 0 failed, BUILD SUCCESS.
- **Part 2 (Close anywhere, the Close rule):**
  - `MODS=securedoc-domain TESTS=Task0257*,CaseFieldDocumentCheck*,CaseFieldTextCheck*`: 69 run, 0 failed (the existing 30 + 24 unchanged).
  - Without Close anywhere (its length limits set out of reach for the run), `TESTS=Task0257*`: 15 run, **2 failed** (the red cases); restored afterwards.
  - `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 191, application 1061, infrastructure 395 (109 DB skipped), API 1272 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0257`: 7060 references, 0 broken.

- **D19 fixed (owner 13:45):**
  - `MODS=securedoc-domain TESTS=Task0257*,CaseFieldDocumentCheck*,CaseFieldTextCheck*`: 70 run, 0 failed (the existing 30 + 24 unchanged).
  - `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 192, application 1061, infrastructure 395 (109 DB skipped), API 1272 (171 DB skipped), 0 failed, BUILD SUCCESS.
  - `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0257`: 7060 references, 0 broken (map 08's line numbers for `CaseFieldDocumentCheck` corrected).

- **Every Close needs a confirmation (design chat 14:38), after merging `next` `3cb4531b`:**
  - `MODS=securedoc-domain TESTS=Task0257*,CaseFieldDocumentCheck*,CaseFieldTextCheck*`: first 70 run, **1 failed**: `aMemberNumberCloseOnItsOwnPassesTheSafeguardIsForTheContractNumber` (it expected (b), an unconfirmed pass); changed as above, then 71 run, 0 failed.
  - `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 193, application 1061, infrastructure 395 (109 DB skipped), API 1272 (171 DB skipped), 0 failed, BUILD SUCCESS.
  - `check-refs.py`: 7055 references, 0 broken.

**Maps:** `08-casefields-admin.md` (the field check's matching and own place); REGISTER **LV-317**.

No other product's name or behaviour in code.
