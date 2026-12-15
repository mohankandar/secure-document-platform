# 0378 report: a partial date of birth under its own label is covered (pkg/DOB-1)

**Task.** Spec DOB-ADR-002; PoC `queue/docs/0378-poc/result.md` (20:25 13 Dec). Design chat 20:40 (build after Wednesday), 21:25 and 21:43: built now behind a switch in package `pkg/DOB-1` (from `merge/round18` `b56bd7e7`), **not handed to a round before Wednesday**.

**Before.** The date-of-birth shape needs a whole calendar date. A partial value under its own label ("Date of birth: May 1985", "XX/XX/1985", "1985") was own label + shape not valid → a person, when something proposed it; the rules' reader proposes whole dates only, so mostly it was not read at all.

**Fix, behind `securedoc.detection.partial-date-of-birth.enabled` (default off).**
- `OwnLabelRule.partialDateUnderItsLabel`, called from `oneDigitOff` (as 0193 A1's SSN read one digit off). Under its own date-of-birth label, on a page read with word places, a partial date is covered as read.
- Shapes (`PARTIAL_DATE`): month name and year ("May 1985", "Sept. 1985"); mm/yyyy; masked xx/xx/yyyy (x, * or #); a year alone. The year must be within the last 120 years and not after today.
- The rules' reader proposes such runs when the page may hold a date-of-birth label, never inside a whole date (numeric, ISO or written), and applies the same check after its decision. With no label of its own it is dropped as before ("Member since 2004").
- One rule for every path: `evaluate` and `evaluateProposal` (the AI's and vision's values) go through `oneDigitOff` too; it now receives the caller's `today`.
- Not in this step: "born in 1985" in running text with no label (the PoC's second proof). It needs a new label phrase and dob1's pages to measure it.
- Wired like the other detection switches: `DetectionSettings.PARTIAL_DATE_OF_BIRTH`, `AssistantConfig` → `withPartialDateOfBirth`, STARTUP_SETTINGS `partialDateOfBirth`.

**Tests.** `Task0378PartialDateOfBirthTest` (2, through the rules' reader on a page with word places):
- `eachPartialShapeUnderItsOwnLabelIsCovered`: "Date of birth: May 1985", "Date of birth XX/XX/1985", "Date of birth 05/1985", "DOB 1985": switch on covered (0.95); off differs (not read). Red without the rule (a person, 0.7).
- `yearsWithNoBirthLabelAndWholeDatesAreAsBefore`: "Member since 2004", "Established in 1998. ...", "Invoice date 12/2025", three whole dates under the label, "DOB 1850", "DOB 2031": off and on the same.
  - This test found one fault in my first version: "DOB 2031" (a future year) was proposed and sent to a person. The reader now proposes only a run whose year can be a birth year.
- `TaskC3DetectionSettingsTest`: 15 settings, `partialDateOfBirth=off` on the startup line.

**Commands.**
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0378*,TaskC3DetectionSettingsTest,OwnLabelRule*,Task0162OwnLabelRulesTest,LockedCardDetectionTest,Task0193*,Task0313*"`: 19 classes; after the future-year fix, 0 failures. With the rule turned off by hand (`true ||`), `eachPartialShapeUnderItsOwnLabelIsCovered` fails; then restored.
- `mvn -o -Pdev-build test` (whole backend, during the overnight 60's load): domain 238, application 1356, scan bridge 149, infrastructure 575 (132 skipped): 0 failures. API 1681 (229 skipped): **1 failure**, `WindowsServiceTest.anAppThatEndsByItselfEndsTheProcessWithAFailureSoWindowsRestartsIt:99` (its 10 s join ran out). This is the third time that test failed under load on the laptop (twice with my own parallel builds, now with the overnight 60); it passes alone (`mvn -o -q -Pdev-build -pl securedoc-api test "-Dtest=WindowsServiceTest"`: 7 tests, 0 failures), and a full build with the laptop free passed whole (0388, 21:4x). **Not counted as a green full build:** a clean full run is due when the laptop is free (after the overnight).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (PoC, written before the build):**
1. dob1's 3 partial DOBs covered, its 3 keeps kept.
2. b1 + v6*: no change (the PoC counted 0 triggers).
3. A test per shape and per keep that fails without it.

**Map.** `01-detection/01-rules.md` (the 0378 item). `REGISTER.md` LV-329. `queue/docs/trial-switches.md` one row.


**Known effect (C's review 22:24).** A year alone under a DOB label is covered: right for "DOB: 1985". On a form row like "Date of birth / Year of graduation 2008", 2008 is covered if the label pairing picks DOB. That over-covers, which is safe; no change.

No other product's name or behaviour in code.
