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
- **The Close rule, switchable (design chat 12:27, Q1, until the owner decides):** `CaseFieldDocumentCheck.CloseRule`, set by the internal platform setting `securedoc.case-field-check.close-rule`. An unknown value refuses to start.
  - `CONFIRMED_BY_ANOTHER_FIELD` (default): D19's rule, as today. A Close passes when another field confirms it, or when it is not the Primary or only checked field.
  - `ALWAYS_A_PERSON`: every Close holds for a person.
  - The existing tests are unchanged.
- **Q2 (design chat 12:27): yes**, the fail-closed reading above.

## Tests (both ways)
`Task0257FieldCheckValueFirstTest` (domain, 15):
- **Red on the old code, green now (3):**
  - the F1 page as read (colon) gives Matches;
  - every separator (en dash, underscore, colon, comma, em dash, middle dot, semicolon) gives Matches;
  - the plain label's value is shown, not the traded-in one ("Traded-In" and "Previous").
- **Red without Close anywhere, green now (2):** one off anywhere gives Close and holds the Primary (under both rules); two off from eight characters gives Close.
- **New rule, both settings (2):** D19 passes a confirmed Close and is the default; `ALWAYS_A_PERSON` holds it (a typed match beside a scan one off; the owner number confirming).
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

**Maps:** `08-casefields-admin.md` (the field check's matching and own place); REGISTER **LV-317**.

No other product's name or behaviour in code.
