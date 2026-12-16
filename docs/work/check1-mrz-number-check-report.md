# Check 1: a passport's zone known by its number's check digit (the design chat's review of run 232219, #82/#83)

## Cause
On fs1w-02's striped passport, the zone's second line was read at its full 44 characters, and the number's check digit passes. The stripes cost a digit of the birth date, and the nationality's "D" was read as "0", so the birth date's check digit and the final one fail. No zone was confirmed, so the zone line (passport number, DOB) was left readable as proposed. The ID page was held for a person.

## What changed
- New switch `securedoc.detection.mrz-number-check.enabled`, default **off**. In the OCR-tolerant reading, when no zone is confirmed, `MrzZone.passportByNumber` still makes a TD3 zone when:
  - the first line is a passport's ("P", then only letters and fillers);
  - the second line is 44 characters, all letters, digits or fillers;
  - the number keeps its check digit.
- The birth date's look-alike letters are read as digits with the zone's table (`lookAlikeDigit`). A birth date that is still not six digits gives no zone. (The first build missed this: on 2 replay readings, a letter in the birth date reached the reader's date parse and threw an exception. Fixed and tested.)
- ID cards (TD1) and TD2 are not read by their number alone.
- Plumbing: `DetectionSettings.MRZ_NUMBER_CHECK`, set at startup by `MrzZoneRepairConfig` beside the repair, and the STARTUP_SETTINGS entry `mrzNumberCheck=`.
- Map: `01-detection/01-rules.md` has a new entry. References were moved through the diff; `check-refs.py`: 0 broken.

## Tests
- `Task0398ZoneRepairTest`: 3 new tests.
  - A passport with a misread birth digit is a zone only with the switch on, and never in the strict reading.
  - A number that fails its check digit is no zone, and an ID card's zone is not read by its number alone.
  - A letter in the birth date is read as its look-alike digit; a letter that is no look-alike gives no zone.
- Stated test change: `TaskC3DetectionSettingsTest`, setting count 40 → 41; its log-line lists gain `mrzNumberCheck`.
- Command: `mvn -o -q -Pdev-build test -pl securedoc-infrastructure,securedoc-api -am -Dmaven.install.skip=true '-Dtest=Task0398ZoneRepairTest,*Mrz*Test,TaskC3DetectionSettingsTest,Task0379*Test' -Dsurefire.failIfNoSpecifiedTests=false`: 0 failures.

## Pointers (not proof; the design chat's marks by eye are the result)
- Measure (`queue/docs/check1-map/zone_partial_check_measure.py`, every recorded reading): 24 TD3 second lines under a "P" line keep the number's check digit but fail another. All 24 are passports' zones: 13 with the number a key value, 11 in sets where the passport kind is off (the key lists the number as must-stay, and the kind filter keeps it). Today's reader already finds the zone in 23 of them, from another reading of the page; the striped passport is the one it misses.
- Replay (rules reader, all recorded pages, 5,976 readings, 0 errors; old: next 749a8f2a; new: this branch with the switch on): 1 change. The striped passport's zone DOB goes from missed to covered; H1 0, H2 0. A hand replay of round 232219 shows the zone's passport number and DOB both covered (own-label-rule-mrz-zone, 0.95).

No other product's name or behaviour in code.
