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


**Narrowed after B's Lambda round 20261213-233456 (stop rule: 4 wrong covers as proposed, all final check).**
- v6d's ITIN, with its kind off, was held as a driving licence and accepted as proposed. Now nine digits starting with 9, proposed as any kind but ITIN, are not held (`VisionFindings.holdsUnrecognised`). Test `anItinShapedNumberIsNoHoldAsAnotherKind` fails without the fix.
- I tried a second exemption, "a date of birth with no birth label is no hold", for the issue date (v6d) and the signing date (v6e) and did not keep it: it breaks `Task0168ProposalsTest.aVisionDateOfBirthOnAnIdCardWhoseLabelOcrDidNotReadGoesToAPerson` (an ID card's DOB whose label OCR did not read must still go to a person). Those two stay held. The design chat decides (C 17:04: the photo-area rule, not a switch).
- **C's second look (20:23), for the record:** the exemption lets go again a real value of another kind with no label that is nine digits starting with 9 (an account, a licence), as before 0365. With ITIN on, the final check's wide net holds such a number only **near an ITIN or SSN word** (`WideNet.find`, `:77-87`; `Task0180WideNetTest.task0188ANineHundredValueIsHeldAsAnItinOnlyWithItinOn`), not on its own. NA-0034's account number has 14 digits starting with 7, so the trap is outside the exemption and stays held.
- v6e's passport MRZ number as a licence was on the round-18 laptop too, with no 0365 (the v6e-06/0366 class): not 0365's.
- `mvn -o -q -Pdev-build -pl securedoc-application -am test`: domain 238, application 1361, 0 failures.


**Narrowed again: option (a) (0386 q6; design chat 20:58; owner's bank spec BANK-ADR-003).**
- Before this, 0365 held any final-check vision proposal of a valid shape with no known label, even with no label words at all (an account: any 5-17 digits on a page with bank words; ID kinds anywhere). The spec allows no Review from unlabelled numeric evidence.
- Now (`VisionFindings.holdsUnrecognised(type, box, page, labelWords)`), a number is held only with label-like words before it on its row, or a check on the page ("VOID", "pay to the order", "check no.", "cheque", MICR symbols). A date of birth stays held (0168).
- Tests:
  - `aLoneNumberWithNoLabelWordsOnABankPageIsNoHold` fails without it (checked by turning the condition off);
  - `theSameLoneNumberOnAVoidedCheckIsHeld` is NA-0034's page with no label words.
- `mvn -o -q -Pdev-build -pl securedoc-application -am test`: domain 238, application 1363, 0 failures.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=<the 17 API test classes that use SecondCheck, FinalPatternCheck, decideModelBox or VisionFindings>"`: 200 tests, 0 failures.


**C's second look on (a) (21:14):** "void" matched case-blind anywhere ("null and void", "void where prohibited" on contracts), so every lone number on such a page went back to Review. Now "VOID" counts only in capitals as its own word. Test `aContractSayingNullAndVoidIsNoCheck` fails with the old pattern (checked). Application 1364, the 17 API classes 200: 0 failures.

**Left, as C noted (21:33):** a disclosure printed all in capitals ("NULL AND VOID", "VOID WHERE PROHIBITED") still counts as a check, so a lone number on that page goes to Review. That costs Review, never a leak; no change now.

**Option (a) after B's bar (v6 part FAILED, rounds 024009 and 073134; design chat to choose (a)/(b)).** v6d-05's licence: the final check's vision put a birth-date box one row off, on the issue date. OCR read that row as "4a <date>" ("ISS" missed), so the rules saw no label (`LABEL_NOT_RECOGNISED`), and 0365 held every such date of birth. The issue date was then covered as proposed. Round 055812 (0390's bar, without 0365) has the same model output and no hold. Now a date of birth with no known label is let go when the last field number left of it on its row is an issue or expiry field's ("4a", "4b": `OcrLabelBinding.otherDateFieldCodeLeftOf`). A date with no label and no field number stays held (0168). Tests:
- `bar0365v6dAnIssueDateBesideItsFieldNumberIsNoBirthDate`, which fails without the fix (`expected: <null> but was: <Decision[reason=LABEL_NOT_RECOGNISED…]>`);
- `aBirthDateWithNoLabelAndNoFieldNumberIsStillHeld` (also field number 15: held).
- Run: `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=com/securedoc/platform/application/secondcheck/**/*Test,com/securedoc/platform/application/detection/**/*Test"`: 109 classes, 755 tests, 0 failures. No full build (design chat 02:58: none on the laptop until "GPU released"); GitHub CI verifies it.

**Map.** `01-detection/04-ocr-vision.md`, the final-check sentence of item "The rule decides each box".

No other product's name or behaviour in code.
