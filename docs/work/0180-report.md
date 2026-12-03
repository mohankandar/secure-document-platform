# Report 0180: the final check's wide net for SSNs and card numbers

Date: 2026-12-03
Branch: `feature/0180-final-check-wide`, stacked on 0178. `next` is merged in through 0178.
Outcome: **DONE.** It goes into `next` under the slot, after 0178; the slot line gives the pre-merge test.

## Plan check
The full plan check is in QUEUE-A, at the line stamped 11:30, which was written before 10:22. The final check reuses detection's rule reader, both on the stored text (a) and on the OCR re-read (b), so it shares that reader's blind spots. v6d-26 is the example: a labelled last four that detection missed was missed again, and leaked.

## Change
- **`WideNet`** (new, application `secondcheck`): it runs after the rules, on every page the final check reads. It holds:
  - a readable **SSN shape**: issuable 3-2-4, dashed or spaced; or `XXX-XX-dddd` / `***-**-dddd` (a missing dash is fine) when the entity covers labelled last fours;
  - a readable **card number**: issuer prefix and Luhn check, as 4-4-4-x or 4-6-5.

  Either one is held only when **the same row or the row above** has an SSN word (SSN, Soc, Social, Security, TIN) or a card word (Card, Visa, Mastercard, Amex, Discover, "Acct ending").
  - **Near spellings:** a word one character off counts, as do OCR's digits read as letters. A three-letter word counts only with one changed character, or with a table's ruling line read as "I" or "l" just in front of it ("ISSN").
  - **Character words:** a re-read of one word per character is joined into words first.
  - **Not held:**
    - a value a rule-out or other-kind label claims ("Loan #");
    - the case's own numbers;
    - values a person kept or dismissed;
    - masked cards;
    - kinds turned off.
- **`FinalPatternCheck`:** a hold has reason `SHAPE_NEAR_KIND_WORD` (new in `FindingPlacement`) and is logged with reader `final-check-wide`. The holds are counted as `heldByWide` in `FINAL_CHECK_COMPLETED`, so their Review cost is measured separately. A value the rules also hold is held only once.
- **Maps:** 05-redaction (c), and the DETECTION-MAP overview (0178 and 0180 lines).

## Proof
- **Tests:**
  - `Task0180WideNetTest` (12):
    - v6d-26 last four held, and the real v6d-26 re-read held: one word per character, "ISSN | XXX-XX5130";
    - "S S N" apart is no word;
    - last four off, a covered SSN, "Loan #" under an SSN word, a word two rows up, a masked card, a bad check digit, and a kind turned off: none held;
    - the rules plus the wide net on one value: held once;
    - near-spelling cases.
  - The two new checks fail without the fix, and the "Loan #" test fails without the rule-out guard.
  - Pre-merge, on `0029aeca` + `07939553` (`next` `b3b1bf19` merged in): `mvn -o -Pdev-build clean verify` with a throwaway PostgreSQL (`lv-a-0178-pg`, removed): BUILD SUCCESS. Domain 176, application 662, scan bridge 149, infrastructure 349 (2 skipped), API 1215 (8 skipped); 0 failed.
- **Page replay** (0181 tool, recorded answers; see the 0178 report): the v6d-26 URLA, paystub, W-2 and credit authorisation, and the v6d-14 bank application.
  - **The replay found a gap, now fixed** (`cf928f26`): on v6d-26's finished paystub, the OCR re-read gives one word per character, reads the ruling line as "I" ("ISSN"), and loses the second dash ("XXX-XX5130"). The first version held nothing. **Now: held**, SSN, `SHAPE_NEAR_KIND_WORD`, box on the value.
  - URLA, W-2 and the bank application: nothing new held; their SSNs are covered in detection.
  - Credit authorisation: nothing held by the wide net.
    - Its final-check vision hold (`BOX_WORDS_NOT_KIND`, over unreadable text in a covered box) is not in the recorded run. In recorded mode the tool gives the final check detection's vision answer, not the final check's own; I've noted this in QUEUE-C.
    - Not caused by this change, and not a leak: the SSN is covered in both runs.

## With 0176 (merged in under the slot)
The pre-merge build first failed one of B's tests: `Task0176FinalCheckLastFourTest.aReadableLabelledLastFourOnAPicturePageIsHeldAsItself` expected `LEFT_READABLE` but got `SHAPE_NEAR_KIND_WORD`. 0176's vision reading and my wide net both held the same last four. `once` kept whichever came first, which was the wide net.

Fixed in `07939553`: the wide net now comes last in `once`, so a value another reader holds is held as that reader found it. B's test now guards that order. The full build then passed.

## Questions
The design chat answered at 11:50: "SSN" and "Soc" may be one character off in any way; "TIN" only by substitution. That is a follow-up (`fix/0180-edit-distance`), merged under a later slot turn; this merge counts only a change, or a ruling line in front.

No other product's name or behaviour in code.

## Follow-up (design chat 11:50), branch `fix/0180-edit-distance`
- **`WideNet.near`:** "SSN" and "Soc" count one character off in any way: a letter changed, added or lost ("SN", "Sc", "S5N", "ISSN"). "TIN" counts only with a changed letter (`SUBSTITUTION_ONLY`), because "IN", "TN" and "TI" are common words. "ITIN" is not "TIN".
- **Tests:** `Task0180WideNetTest` (14). "SN" and "Sc" beside an SSN shape are held; "in" is not. The two new tests fail without the change.
- **A side effect:** "so" is also one character off "Soc". The net still needs an issuable SSN shape on the same row or the row above, so this adds Review cost only, never a cover.

