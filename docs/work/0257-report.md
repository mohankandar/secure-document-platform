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
- **A qualified label** (Traded-In, Trade-In, Previous, Prior, Old, Former, Original, Co-; at a word's start, on the label's line) counts only when the document has **no** own place under the plain label. So the person is shown the plain label's value, and a traded-in number alone still holds, as before (design chat Q2, A's fail-closed reading, pending confirmation).
- **Not changed, waiting for the design chat (Q1):** how a Close is treated (D19's confirmation, versus "never auto-accepted"), and Close found anywhere 1–2 off. The existing tests stay as they are.

## Tests (both ways)
`Task0257FieldCheckValueFirstTest` (domain, 9):
- **Red on the old code, green now (3):**
  - the F1 page as read (colon) gives Matches;
  - every separator (en dash, underscore, colon, comma, em dash, middle dot, semicolon) gives Matches;
  - the plain label's value is shown, not the traded-in one ("Traded-In" and "Previous").
- **Green both ways (6):** the old separators; entered with dashes against printed whole; a traded-in number alone still holds; no join across a word or into a longer number; a different own place holds beside a Close one, in either order; "Household" is no qualifier.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`: `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- `MODS=securedoc-domain TESTS=Task0257*,CaseFieldDocumentCheck*,CaseFieldTextCheck*`: 63 run, 0 failed (the existing 30 + 24 unchanged).
- Old main code (`CaseFieldDocumentCheck`, `LooseValues` from `7d788ffa`), `TESTS=Task0257*`: 9 run, **3 failed** (the red cases); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 185, application 1061, infrastructure 395 (109 DB skipped), API 1272 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0257`: 7056 references, 0 broken.

**Maps:** `08-casefields-admin.md` (the field check's matching and own place); REGISTER **LV-317**.

No other product's name or behaviour in code.
