# 0365 report: the final check holds an unlabelled value instead of letting it go (NA-0034)

**Problem.** In the round 18 proof, trap 14 (a voided check, `739991977873-03`) delivered an account number readable.

The final check's vision model read it, and the own-label rule decided: a person, `LABEL_NOT_RECOGNISED` (a valid account shape, no label the rules know). `VisionFindings.decideModelBox` has turned that decision into "no value" since task 0165, so the item was let go.

The debug trace shows the words in the box were the number with OCR's stray marks after it ("…||'"). In round 17 the same box read "…]", the decision was `CHARACTERS_UNSURE`, and the item was held. Run-to-run OCR variation exposed an existing leak path.

**Fix (design chat 16:50: fail closed, a safety net, no switch).** `decideModelBox` keeps `LABEL_NOT_RECOGNISED`, so the final check holds the page for a person, as detection does (0168 part 3).
- Only a value of a valid shape reaches that reason (`OwnLabelRule.evaluateProposal`). A box on words that are no value of the kind is still no hit.

**Why general.** The rule no longer depends on how OCR reads the characters around a value. Any readable value of a valid shape that the final check finds is either covered, held, or explained by a named rule (masked, a date of another kind, a zone line, a covered value). It is never let go for want of a label.

**My first hypothesis was wrong.** I thought the word normaliser kept a trailing apostrophe on the label. The trace shows the marks were on the value and the label was simply unknown, so no normaliser change was made.

**Tests.**
- New `Task0365FinalCheckHoldsUnlabelledTest` (3):
  - `naZero34TheValueWithStrayMarksAndNoKnownLabelIsHeldNotLetGo` and `aValueUnderALabelTheRulesDoNotKnowIsHeldForAPerson` **fail without the fix** (run with the old method: both `expected 1 but was 0`).
  - `wordsWithNoValueOfTheKindAreStillNoHold` passes both ways.
- **Changed test, said plainly:** `Task0168ProposalsTest` line 101 asserted the old behaviour (the final check's reading of an unlabelled ID-card DOB is "no value"). It now asserts the hold (`LABEL_NOT_RECOGNISED`). This is the intended change.

**Commands.**
- `mvn -o -q -Pdev-build -pl securedoc-application test`: exit 0, **1359 tests, 0 failures, 0 errors**.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=<the 17 API test classes that use SecondCheck, FinalPatternCheck, finalCheck, decideModelBox or VisionFindings>" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0, **200 tests, 0 failures**.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (design chat 16:50), still to run on the GPU:**
- NA-0034 held;
- traps 14 + 15 all held;
- v6 sets and b1: 0 new leaks, 0 new wrong covers;
- Review up by at most the items this now holds, each listed.

**Map.** `01-detection/04-ocr-vision.md`, the final-check sentence of item "The rule decides each box".

No other product's name or behaviour in code.
