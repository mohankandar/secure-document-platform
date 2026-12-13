# Report 0338: a test-only switch that keeps the vision model off the finished file

Date: 2026-12-12
Branch: `feature/0338-final-check-vision-off-for-tests`, from `next` `83e33d78` (round 16)
Asked by: the design chat, 12 Dec 11:28 (owner 11:25): "name the existing switch (or a test-only property) that turns off only the final check's vision re-read, keeping the burn check and the CPU text re-read; no product change if one exists, else a test-only switch behind dev-build."

## Answer: no existing switch does only this

- The finished file's vision model is asked in two places: `FinalPatternCheck` (picture pages) and `SecondCheck` (page images, when the entity's second check is on). Both ask only while the entity's vision switch is on.
- The entity's `finalCheckReread` also turns off the OCR re-read, and `vision.enabled` also turns off Find's vision. So neither fits.

## What changed

- **Property** `securedoc.test.final-check-vision.enabled`, default **true** (`ApplicationServiceConfig.FINAL_CHECK_VISION`).
- **Effective only under a licence for tests.** `finalCheckVisionOff(property, licence::testEnvironment)` is asked at each check. Under any other licence, the property is ignored.
- **With it false:**
  - `FinalPatternCheck` does not ask the vision model about picture pages. The OCR re-read, the platform's other reading and the pattern search stay.
  - `SecondCheck` does not read page images. Its text model stays.
  - The burn check, the Review stop rules and the redaction itself are unchanged.
- **Visible:** STARTUP_SETTINGS shows `finalCheckVision=on|off-for-tests`. At start, a false value logs `FINAL_CHECK_VISION_OFF_FOR_TESTS`.
- Map: `docs/architecture/maps/01-detection/05-redaction.md` (5b).

## Tests (12 Dec, from `backend/`)

- `mvn -o -Pdev-build -pl securedoc-api -am test -Dsurefire.failIfNoSpecifiedTests=false -Dtest='FinalPatternCheck*Test,Task0194*,Task0228*,Task0176*,Task0210*,SecondCheck*Test,ReviewedPageStaysTest,Task0316OneReviewStopTest,OperationsLogLinesTest,Task0338*'`: application 54, API 64 (1 skipped, `SecondCheckSamplesTest` as before), **BUILD SUCCESS**.
- New tests:
  - `Task0338FinalCheckVisionForTestsTest` (3): off only with the property false under a licence for tests; the licence is asked at each check.
  - `FinalPatternCheckVisionTest.task0338…`: the model is not asked, the picture page is still read again by OCR, and it is back on when the switch returns.
  - `SecondCheckRedactionTest.task0338…`: the model is not asked, and the text model still reads.
  - `OperationsLogLinesTest.task0338…`: the settings line.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- Full verify: to come before the PR.

## Use (test runs only)

Start the app with `-Dsecuredoc.test.final-check-vision.enabled=false` (or the same in the run's properties), under the dev-build demo licence. STARTUP_SETTINGS must show `finalCheckVision=off-for-tests`. Never set it on an owner's install.

No other product's name or behaviour in code. No schema change, no new dependency.
