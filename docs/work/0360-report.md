# 0360 report: licence numbers of mostly letters (trial)

Branch `feature/0360-dl-letter-formats`, from `origin/merge/round18` `1bc97df2`. A's PROPOSAL, QUEUE-A 13 Dec 15:25. It is item (5) of the design chat's 15:00 list.

## The problem

The ts1w-33 credit application has two applicants' driver's licences, and both leaked. Each number is seven letters, three digits and two letters, an older state format. The text AI proposed both, but `SensitiveCandidatePlausibilityPolicy`'s shape check dropped them (`DRIVERS_LICENSE_NUMBER_SHAPE`), because it needs at least 4 digits.

## What changed

- **Trial switch `securedoc.detection.dl-letter-formats.enabled`, off by default.** The startup line shows `dlLetterFormats=`, and the switch is wired as `withDlLetterFormats` in `AssistantConfig`.
- **With the switch on,** a licence value (not a passport: C's second look 16:30, the trial case is a licence) is plausible with at least 3 digits and at least 8 letters and digits (letters, digits, spaces and '-' only, at most 20 characters, as before).
- **Unchanged:** the value still needs its own label to be covered, and with no label it goes to a person. Other kinds are not affected.

## Tests

Command (from `backend/`):

```
mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0360*,SensitiveCandidatePlausibilityPolicyTest,DateOffBirthContext0244Test,Task0187SsnDigitMissingTest,TaskC3DetectionSettingsTest,OperationsLogLinesTest" -Dsurefire.failIfNoSpecifiedTests=false
```

Result: exit 0, 68 tests, 0 failed. The classes ran were OperationsLogLinesTest 26, TaskC3DetectionSettingsTest 2 (count 14 → 15), DateOffBirthContext0244Test 5, SensitiveCandidatePlausibilityPolicyTest 25, Task0187SsnDigitMissingTest 7 and Task0360LicenceLetterFormatsTest 3 (new).

What the new tests check:

- **Switch off:** a letter-format licence is still dropped.
- **Switch on:** it is plausible, with or without dashes; an 8-character passport number with 3 digits is still dropped (`onPassportsStayAsBefore`).
- **Still refused with the switch on:** 2 digits, 7 characters, or a '.' in the value.
- **Unchanged with the switch on:** other kinds, and a 4-digit licence.

Map: `01-detection/02-ai-reader.md`. `check-refs.py`: 0 broken.

## Bar (as proposed 15:25)

- ts1w-33's two licences are covered on ts1w-b1.
- 0 new wrong covers: names, and words such as "ABCDEFG123" with no licence label, stay visible.
- Review is not up.

## Notes

- The settings count in TaskC3 is 15 here. 0356, 0358 and the 0336 port also take it to 15, so each one merged after the first adds one more.
- No other product's name or behaviour in code.

## C's second look (13 Dec 16:30)
- **(1) Scope:** the widening now applies to licences only. The trial case (ts1w-33) is a licence, so passport numbers keep the 4-digit shape as before. New test `onPassportsStayAsBefore`: with the switch on, an 8-character passport value with 3 digits is still dropped (`PASSPORT_NUMBER_SHAPE`). Before this change it was plausible, so the test fails without the fix. The map line is updated.
- **(2) The trial-switches row:** C's draft bar is confirmed, now for licences only: ts1w-b1 on vs off, ts1w-33's licence covered, 0 new wrong covers, 0 new leaks, Review not up.
- **Note:** today's b1 rerun jar (proof/b1-fixes) was built before this change and still widens passports. A passport covered there that this branch would not cover will be named in the rerun's notes.
- **Command:** `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0360*Test,SensitiveCandidatePlausibilityPolicy*Test,TaskC3DetectionSettingsTest,*Plausib*Test" -Dsurefire.failIfNoSpecifiedTests=false`. Exit 0: Task0360LicenceLetterFormatsTest 4, SensitiveCandidatePlausibilityPolicyTest 25, TaskC3DetectionSettingsTest 2; 0 failures.
