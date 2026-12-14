# Report 0247: an address's state misread as "PL" is no licence label (P5)

Date: 2026-12-06
Branch: `feature/0246-placeholder-own-cover` (0246, then C's `feature/0244-labels-after` `bb046530` merged, then this). Not merged (overnight mandate: nothing into `next` tonight).
Asked by: A's proposal P5 (QUEUE-A 03:15), approved by the design chat 6 Dec 03:38.

## What changed
- **Cause**, from A's live replay of v6e-05's timeshare purchase p1 with licence numbers on (03:11):
  - OCR read the letterhead's "Destin, FL 32541" as "Destin, “PL 32541".
  - "pl" is a misread-only licence label (0178: OCR's reading of a card's small bold "DL"), allowed before a value on its row.
  - So the final check held the ZIP code as a licence number (`LEFT_READABLE`). In Find the same reading would cover the ZIP code: over-redaction.
  - B's rounds had licence numbers off for that case, so it didn't show there.
- **Fix**, `OwnLabelRule.addressState`, called in `sameRowBefore`: a misread-only label right after a word ending in a comma, before a ZIP-shaped value (5 digits, or 5-4), is an address's state, not a licence label.
- **Unchanged:** a card's "PL 123456789"; "City, PL" before a value that is no ZIP shape; a real "DL" before any value.
- **Not covered by this:** "City, D1 32541". "D1" reaches the licence label through another path (the outcome names "D1" as the label), not `sameRowBefore`. No state abbreviation plausibly reads as "D1", so it is left as it was.
- **It covers less**: it counts only after B's full round (0 leaks, 14 of 14 traps).

## Tests (both ways)
`Task0247AddressStateNoLicenceLabelTest` (2, application):
- **Red on the old code, green now:** "…Pkwy, Destin, “PL 32541" and "Destin, PL 32541-1234": no licence cover.
- **Green both ways:** "PL 123456789", "Destin, PL 123456789" and "DL 32541": covered as a licence.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- Old code, `MODS=securedoc-application TESTS=Task0247*`: 2 run, 1 failed (the address case).
- New code, `TESTS=Task0247*,OwnLabelRule*,Task0178*,Task0236*,Task0244*,Task0229*`: 74 run, 0 failed.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*` on the stacked tip (0246 + 0247 with C's 0244): domain 176, application 1020, infrastructure 392 (109 DB skipped), API 1266 (171 DB skipped) with **1 failure**: `SearchableRedactedPagesTest.theTextLayerHoldsTheOtherWordsButNoRedactedValue` ("raw PDF bytes holds part of a redacted value"). Alone it passed 3 of 3, and the whole API module again: 1266 run, 0 failed, BUILD SUCCESS. Likely cause, not shown: its raw-bytes check also reads the output's random document `/ID` (two 32-character hex strings), which can hold one of the values' last four digits by chance (about 3 in 1,000 runs); the test's own `withoutDocumentId` is not used there. Reported in QUEUE-A, test not changed.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0246`: 7051 references, 0 broken.

**Maps:** `01-detection/01-rules.md` (0178's misread-only labels); REGISTER **LV-306**.

No other product's name or behaviour in code.
