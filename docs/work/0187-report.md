# Report 0187: an SSN read with a digit missing is never dropped before the own-label rule

Date: 2026-12-03
Branch: `feature/0187-ai-shape-not-dropped`, from `next` `059b70e3`.
Outcome: **DONE.**

## Why (shared benchmark, v6d leak 1; design chat 14:12)
v6d-06 `735283929103-01-ts-purchase.pdf` p1: OCR read the co-owner's SSN with a digit missing ("71-56-6392", word confidence 0.28). The AI proposed it under "Soc. Sec, #". Nothing covered it and no person saw it: a leak when every proposal is accepted as it stands. The design chat's answer: a proposal under its own SSN label must never be dropped before the own-label rule.

## Plan check (§12.2)
The 14:0x note named the plausibility check (`SSN_VALUE_NOT_NINE_DIGITS`). The live page replay showed the value dropped one step earlier, with no trace: the AI path's mention guard (`isExposedSsnValue`) lets an SSN through only with 9 digits, or 4 as a last four. That guard exists to skip a mention such as "Social Security number". Both steps had to change.

## Change (`SensitiveDataDetectionService`)
1. **Mention guard:** 8 to 10 digits count as a value, not a mention (`isExposedSsnValue`). A mention with no value, and short numbers that are no last four, are still skipped.
2. **Plausibility drop:** an SSN rejected only for not having nine digits (`passedOnForAPerson`: `SSN_VALUE_NOT_NINE_DIGITS`) is no longer dropped there. It goes through the own-label rule at its place (`heldForAPerson`, through `byRule`) and is never covered:
   - under its own label: a person, `SHAPE_NOT_VALID`, with the label words (the rule's reason for its own label with a shape that isn't valid; the design chat wrote `CHARACTERS_UNSURE`, the rule names the shape first);
   - with no label of its own, read unsurely: a person, `CHARACTERS_UNSURE`;
   - read clearly with no label of its own, or under the label of something else: dropped, as D1 says.

   At most 0.75; the version says `plausibility=HOLD`. Logged as `AI_FINDING_FOR_A_PERSON type= page= reason=` (codes only).
3. Every other reject still drops: EIN shape, invalid structure, the last-four setting off, and other kinds.

Map: `01-detection/02-ai-reader.md`, step 7.

## Tests
- `Task0187SsnDigitMissingTest` (7):
  - the real plausibility check rejects "71-56-6392" for its digits only, and that reject is passed on;
  - every other reject is not passed on;
  - 8, 10 and 9 digits pass the mention guard; a mention, a short number and 11 digits don't;
  - under its own label, read unsurely or clearly: a person (`SHAPE_NOT_VALID`, label "SSN", at most 0.75, `plausibility=HOLD`);
  - no label: read unsurely, a person (`CHARACTERS_UNSURE`); read clearly, dropped;
  - under another kind's label: dropped.
- The first run had one failure in my own new test: I expected the label words "SSN:", but the rule gives "SSN". I fixed the test's expectation.
- Application module 689 tests, 0 failed (`mvn -o -Pdev-build install -pl securedoc-application -am`). check-refs: 0 broken.
- **Page replay, v6d-06 p1, live AI** (0181's tool, run through its Maven command):
  - Before (`b0187-v6d06`): the AI proposed "71-56-6392" and no finding resulted.
  - After (`b0187b-v6d06`): `ai.rejected SSN_VALUE_NOT_NINE_DIGITS` → `ownLabel.proposal` PERSON `SHAPE_NOT_VALID`, label "Soc. Sec,". The finding is SSN, DETECTED, at the value's place.
  - The owner's SSN on the same page is still covered. The page's second date of birth still goes to a person as `SHAPE_NOT_VALID`, which 0187 doesn't touch.
- Pre-merge (on `d01f96b9` = the branch on `next` `059b70e3`, which had not moved): backend `mvn -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-b-0187m-pg`, removed): BUILD SUCCESS. Domain 176, application 689, scan bridge 149, infrastructure 354 (2 skipped), API 1219 (8 skipped), 0 failed. No frontend or schema change, so the frontend was not run.

No other product's name or behaviour in code.
