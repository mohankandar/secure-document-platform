# Check 1: a stray mark after a birth date's month word (design chat's review of run 203446, #146)

## What changed
- New switch `securedoc.detection.date-stray-mark.enabled`, default **off**, awaiting the design chat.
- `SensitiveCandidatePlausibilityPolicy.parsePlausibleBirthDate`: with the switch on, one ":" or "." right after a leading month word is read away when no format reads the value as it is. The birth-label checks are unchanged.
- Cause (733840384057-06): OCR read "born July 27, 1964" with a stray colon after the month and "bom." for "born". The text AI named the date, but no format read "July: 27, 1964", so it was dropped as DOB_VALUE_NOT_DATE. With the switch on, the date reads, and with no birth label left it goes to a person (DOB_NO_BIRTH_LABEL).
- Not changed: the picture AI's item (dropped SHAPE_NOT_VALID, its box words were not the date) and the rules' word date (no label).
- Plumbing: `DetectionSettings.DATE_STRAY_MARK`, `SensitiveDataDetectionService.withDateStrayMark`, `AssistantConfig`, and the STARTUP_SETTINGS entry `dateStrayMark=`.
- Map: `01-detection/02-ai-reader.md`, a new entry. check-refs: 7562 references, 0 broken.

## Tests
- `SensitiveCandidatePlausibilityPolicyTest`, 2 new tests:
  - `aBirthDateWithAStrayColonAfterItsMonthIsADateWhenTheSwitchIsOn`: with the switch off the date is dropped (the miss); with it on it goes to a person; under "born", "Jul. 27, 1964" is a birth date.
  - `onlyOneMarkRightAfterAMonthWordIsReadAway`: two marks, a word that is no month, a mark after the day, a day first.
- Stated test change: `TaskC3DetectionSettingsTest` setting count 40 → 41, and its two log-line lists gain `dateStrayMark`. Other open branches change the same count (card rule 40 → 39, licence letter-dash 40 → 41); the merge sets the sum.
- Command: `mvn -o -q -Pdev-build test -pl securedoc-application,securedoc-api -am -Dmaven.install.skip=true -Dtest='SensitiveCandidatePlausibilityPolicyTest,SensitiveDataDetectionService*Test,TaskC3DetectionSettingsTest,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`. Result: 28 + 2 + 25, 0 failures. The full backend runs in CI, because B's GPU run was in progress.

## Pointers (not proof; the design chat's marks by eye are the result)
- Trace measure (`queue/docs/check1-map/dob_stray_mark_measure.py`, 5,569 pages): of 360 recorded DOB_VALUE_NOT_DATE items, 2 would now read as dates, both the true date of birth on 733840384057-06 (two runs).
- No rules-reader replay: the change is in the AI's plausibility check, which the replay does not run.

No other product's name or behaviour in code.
