# 0377 report: an unreadable date of birth under a clear label is covered at its box (pkg/DOB-1)

**Task.** Spec DOB-ADR-003; PoC `queue/docs/0377-poc/result.md` (20:24 13 Dec). Design chat 21:25 and 21:43: built behind a switch as the second commit of `pkg/DOB-1` (after 0378), **not handed to a round before Wednesday**.

**Before.** The OCR field guard (`OcrSensitiveFieldSafetyPolicy`) turns a sensitive field it could not settle into an item for a person, placed by `FindingPlacements.ofUnsureField`:
- `UNREADABLE_AFTER_LABEL`: boxed at the value's own words, or at the ink of a blank-read field;
- `LABEL_WITHOUT_VALUE`: boxed at a guessed field area beside the label;
- `NO_PLACE`: no box.
The PoC measured the first kind for a date of birth on 2 cases (ts1w 733840384057-04, fs1w 619646548193-06): both boxes hold the true value whole, and 0 touch a must-not value.

**Fix, behind `securedoc.detection.unreadable-date-of-birth.enabled` (default off).**
- In `SensitiveDataDetectionService.createOcrSafetyReviewFindings`, a DATE_OF_BIRTH item placed with reason `UNREADABLE_AFTER_LABEL` and a box gets an automatic placement at the same box (same reader, method and how). The confidence policy then covers it without a person. It is logged `OCR_FIELD_COVERED type=DATE_OF_BIRTH page= reason=UNREADABLE_AFTER_LABEL`.
- Unchanged: the guessed field area (unmeasured, no case on our sets), no place, and every other kind (SSN's guard holds are another question).
- Wired like the other detection switches: `DetectionSettings.UNREADABLE_DATE_OF_BIRTH`, `AssistantConfig` → `withUnreadableDateOfBirth`, STARTUP_SETTINGS `unreadableDateOfBirth`.

**Tests.** `Task0377UnreadableDateOfBirthTest` (3), real placements from `FindingPlacements.ofUnsureField` on a made-up page:
- `theValueBoxedAtItsOwnWordsIsCoveredThere`: off the reason stays; on no reason, same how and reader; a date of birth is not an always-reviewed kind (so the policy may confirm it). Red without the rule.
- `theInkOfABlankReadFieldIsCoveredThere`: covered on. Red without the rule.
- `aGuessedFieldAreaNoPlaceAndOtherKindsStayWithAPerson`.
- **C's review 22:24, through the service:** `Task0377UnreadableDateOfBirthDetectionTest` (2, API module, the product's detection service with the real connector against a stub server, OCR page "Date of Birth: 0?/1?/19?5"). Switch on: the guard's finding (confidence 0.50, below the 0.80 threshold) has its box and no reason and is **CONFIRMED** under the default policy. `autoConfirms` checks review mode, kind, box and reason, never the score. Switch off: UNREADABLE_AFTER_LABEL, DETECTED (a person). So B's bar will see the effect.
- C's small point: `OCR_FIELD_COVERED` is now logged only where 0377 changed the placement (`placed` had a reason, the finding has none).
- `TaskC3DetectionSettingsTest`: 16 settings, `unreadableDateOfBirth=off` on the startup line.

**Commands** (single classes only: the design chat asked for no full Maven runs on the laptop during the overnight 60).
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0377*,TaskC3DetectionSettingsTest,*FindingPlacements*,*OcrSensitiveField*,Task0378*"`: Task0377 3, OcrSensitiveFieldSafetyPolicyTest 19, Task0377UnreadableDateOfBirthDetectionTest 2 (22:41), TaskC3 2, Task0378 2: 0 failures.
- With the rule turned off by hand (`true ||`): 2 of the 3 tests fail; then restored.
- **Full backend build: not run yet** (laptop busy tonight). Due with 0378's clean full run after the overnight.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (PoC, written before the build):**
1. ts1w 733840384057-04 and fs1w 619646548193-06: covered automatically, the whole true box.
2. dob1 702469645911-01: covered, or held with its reason; never delivered readable.
3. b1 + v6/v6d/v6e: 0 new leaks, 0 new wrong covers; Review drops by the guard items it covers, each listed.
4. A test that fails without it (met).

**Map.** `01-detection/04-ocr-vision.md` (the Find step, 0377 sub-item). `REGISTER.md` LV-330. `queue/docs/trial-switches.md` one row.

No other product's name or behaviour in code.
