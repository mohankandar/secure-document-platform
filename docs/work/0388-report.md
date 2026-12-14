# 0388 report: a caption in brackets after the value, its label words closing the bracket ("(Home Phone)")

**Task.** Design chat 13 Dec 21:20 (A's 19:32 proposal, accepted as proposed): number 0388, switch `bracket-caption-after`, off; built on 0387's line (same function).

**Case (wrong cover).** ts1w-13 sorensen, a credit application p1 (b1 round 20261213-192415). Each row is "value (Caption)": `H46925725 (DL #)`, `HI (DL State)`, `(597) 555-0100 (Home Phone)`. The own-label rule covered the phone's `555-0100` as a **driver's licence**, label "DL" (REGISTER LV-326).

**Cause.** `OwnLabelRule.afterOnRow` looks for a label phrase only *starting* at the first word after the value. In "(Home Phone)" the label word ("phone", an other-label word in the language pack) is the second word, so no label after is found. The rule then reads the row above, "(DL State)", as the value's caption.

**Fix, behind `securedoc.detection.bracket-caption-after.enabled` (default off; it changes covers).**
- In `afterOnRow`, when no label starts at the first word after the value and that word opens a bracket, a label phrase **ending** at the word that closes the bracket, within 5 words (`BRACKET_CAPTION_WORDS`), is the label after the value (`AFTER_IN_BRACKETS`).
- A misread-only phrase there is no label. 0368's far rule applies to it as to any label after.
- A value ending its row (no word after it) is untouched: the PoC's first patch read a missing word; the code checks it, and a test covers it.
- Wired like the other detection switches: `DetectionSettings.BRACKET_CAPTION_AFTER`, `AssistantConfig` → `SensitiveDataDetectionService.withBracketCaption`, STARTUP_SETTINGS `bracketCaption`.
- One rule for every path: the rules' reader, the AI and vision proposals, and the final check all use `OwnLabelRule`.

**Tests.** `Task0388BracketCaptionTest` (6):
- `aPhoneWhoseCaptionEndsInPhoneIsNoLicence`: off COVER (labelWords DL, as on ts1w-13), on DROP OTHER_LABEL. Red without the fix.
- `aCaptionOfTheValuesOwnKindEndingTheBracketCovers`: "123-45-6789 (Your SSN)": off DROP NO_LABEL, on COVER "SSN". Red without the fix.
- `theLicenceWithItsCaptionStartingTheBracketIsStillCovered` ("H46925725 (DL #)").
- `aBracketClosingTooFarAfterTheValueIsNoCaption` (more than 5 words): off and on the same.
- `aBracketWithNoLabelWordsAndAValueEndingItsRowChangeNothing`.

- `anSsnShapedValueWithAnotherKindsCaptionIsAPersonNeverDropped` (C's ask, 21:59): switch on, "412-56-7890 (Employer Phone)" is a person (OTHER_LABEL_CLAIMS), never dropped. It pins today's `decide` for the locked kinds; it passes before and after (`mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=Task0388*"`: 6 tests, 0 failures).
- C noted: the caption's leading words (up to 4) are not checked ("(not the Phone)"); accepted for a stopgap behind a switch.

`TaskC3DetectionSettingsTest`: 18 settings, `bracketCaption=off` on the startup line.

**PoC (written bar, before the build).** `queue/docs/bracket-poc/result.md`: the app's rule on the 644 own-label cases, 1 of 644 changed, the phone COVER → DROP (OTHER_LABEL); 0 of 615 true cases changed; 0 of 29 must-not or other cases newly covered.

**Commands.**
- `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=Task0388*"`: 5 tests, 0 failures. With the new code turned off by hand (`false &&`), the two tests above fail (COVER labelWords=DL; DROP NO_LABEL); then restored.
- `mvn -o -Pdev-build test` (whole backend): **BUILD SUCCESS**. Domain 238, application 1376, scan bridge 149, infrastructure 573 (132 skipped), API 1681 (229 skipped): 0 failures, 0 errors. (The first full run had one failure, `WindowsServiceTest.anAppThatEndsByItselfEndsTheProcessWithAFailureSoWindowsRestartsIt`, its 10 s join run out while my other Maven runs loaded the machine; as on 0387's run. Alone it passes, and the rerun above with nothing else of mine running passed whole.)
- Replay of the built classes (`RuleBracket`: 0325 (a), 0368, 0387's two switches on; 0388 off vs on) on the 644 own-label cases: **1 changed**, the phone `DRIVERS_LICENSE_NUMBER` truth other, COVER → DROP OTHER_LABEL; the same as the PoC.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (design chat 21:20), to run with the switch on:**
- (1) ts1w-13's phone no longer covered as a licence. ts1w-13 STOPS at the output check every round (0389: LV-RED-005, the margin card copy, fixed by 0380); the phone's decision is made before that and is in the round's trace.
- (2) every true value covered today still covered;
- (3) 0 must-not or other values newly covered;
- (4) the PoC's 644: 1 changed, the phone (met, and again on the built classes above).

**Map.** `01-detection/01-rules.md` ("Own label by position", the 0388 sentence; 0368's and 0387's line numbers moved). `REGISTER.md` LV-326. `queue/docs/trial-switches.md` one row.

No other product's name or behaviour in code.
