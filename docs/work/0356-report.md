# 0356: every proposal ends in a decision or a drop; a date written with spaces (report)

Design chat 13 Dec 15:00, batch 1 item 1 (ts1w-b1, round `20261213-192415`): ts1w-01's foreign passport, the picture AI's labelled date of birth "never reaches merge and has no DROP line". The number 0356 is A's; 0354 was given to C and withdrawn.

## What happened

- **No silent loss.** The code dropped the proposal with a record: `vision.dropped kind=DATE_OF_BIRTH dropReason=OTHER_LABEL`.
- **The trace hid that.** It numbered the drop apart from the proposal (PROPOSE keyed by the model's characters, DECIDE by the page words in the box), and its DROP line had no item number. The trace half is fixed on `feature/0350-worker-trace` `c7037264`:
  - each answered item keeps one number to its decision or drop;
  - a proposal with neither is written as `LOST`.
- **Why it was dropped:** the date reads "19 10 1949". `OwnLabelRule.date` reads numeric dates only with `/`, `.` or `-` between the parts, so the value had no date shape. Its own label "Date of birth", on the line above, then proves nothing, and the drop names a nearby other label. The text AI's proposal of the same value was dropped as `DOB_VALUE_NOT_DATE` for the same reason.

## The fix (behind a trial switch, off by default)

- `securedoc.detection.spaced-date.enabled` (`DetectionSettings.SPACED_DATE`, default `false`). Set at start through `AssistantConfig` → `SensitiveDataDetectionService.withSpacedDate` → `OwnLabelRule.spacedDates`, the same way as 0325's switch. STARTUP_SETTINGS says ` spacedDate=`.
- On, `OwnLabelRule.date` also reads a date of a one- or two-digit day and month and a four-digit year with single spaces between. It is read in the same order as the other numeric dates (month first, then day first).
- It never reads an SSN's 3-2-4 (the first group would have three digits) or a two-digit year.
- The rest is unchanged: the birth label must still be the value's own, a date of birth must be in the past 120 years, and other dates under other labels (expiry) stay visible.

**Settings count:** `TaskC3DetectionSettingsTest` counts 15 (14 before). The 0336 port (`feature/0336-clerk-r18`) also raises the count to 15 with the clerk switch, so whichever merges second makes it 16.

## Tests

`Task0356SpacedDateTest` (new, 4):
- off, it is no date and the birth date's own label does not cover it (as before);
- on, it reads either order;
- on, nothing else becomes a date (SSN 3-2-4, a two-digit year, impossible dates);
- on, the birth label covers its date and the expiry date under its own label stays visible.

`TaskC3DetectionSettingsTest`: count 15 and ` spacedDate=off`.

**Commands:** `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0356SpacedDateTest,TaskC3DetectionSettingsTest,OperationsLogLinesTest,OwnLabelRule*Test,Task0325*Test,Task0313*Test,*DateRole*Test,*Vision*Test,Task0344ChecksumRunTest"`: 30 classes, all green.

| Test class | Tests |
|---|---|
| `Task0356SpacedDateTest` | 4 |
| `OwnLabelRuleEvaluateTest` | 28 |
| `OwnLabelRuleDecideTest` | 11 |
| `Task0325DateOfBirthPlaceTest` | 19 |
| `Task0313*` | 47 |
| `OperationsLogLinesTest` | 26 |
| `TaskC3DetectionSettingsTest` | 2 |
| vision classes | 129 |

`python docs/architecture/maps/check-refs.py .`: 0 broken.

## Bar (not yet run; GPU after B's round 18 proof)

On ts1w-b1, switch on against off, manager off, the candidate profile:
- ts1w-01's passport DOB is covered;
- 0 new wrong covers;
- 0 new leaks;
- Review not up.

Then the full 60, and the v6 sets, before any merge.

No other product's name or behaviour in code.

## C's second look (13 Dec 15:47): the year is bounded

- **The problem:** with the switch on, "01 23 4567" was read as 23 Jan 4567. Such a 2-2-4 number then lost its own shape checks: an SSN missing a digit (`ssnOneDigitOff`), a national ID, a licence. That is the leak direction.
- **The fix:** the spaced form is a date only for years 1900 to this year + 20.
- **Tests:** `Task0356SpacedDateTest` gains three cases: "01 23 4567" and "12 05 1899" are no date, and "12 05 1900" is.
- **Command:** `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0356*,OwnLabelRule*,Task0187*,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`. Exit 0: 52 tests in 5 classes, 0 failed.
