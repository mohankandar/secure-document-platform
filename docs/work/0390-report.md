# 0390 report: a passport zone's number with passport numbers off is no stand-in licence (lone fix, switch zone-row-guard)

**Task.** Design chat 13 Dec 22:37: build the 0390 fix now as a lone fix (it decides round 18's merge). Branch `fix/0390-zone-row-guard` from `merge/round18` (`b56bd7e7`).

**Problem.** v6e-06 `-01-passport` p1: on Lambda (rounds 20261213-233456, 20261214-010954) the final check covered the passport zone's number as a DRIVERS_LICENSE_NUMBER, accepted as proposed. 0366 decided by the digits under the vision box, so it was clean on the laptop and not on Lambda.

**Cause (from the code).** B's trace (13 Dec 16:59, run 215616): the vision item's characters were the second row's start (number, check digit, country). 0323's `SecondCheck.explainedByZone` explains an item whose characters are a run of the zone's known lines. But `MrzZone.knownLines` marked the number field `COVERED` always, also with passport numbers off when nothing covers it. So the item never matched and fell through to the box-dependent rules.

**Fix, behind `securedoc.redaction.zone-row-guard.enabled` (default off).**
- `MrzZone.knownLines(text, zone, numberCovered)`: the number is marked only when `numberCovered`.
- `DocumentRedactionService.zoneLines`: with the switch on, `numberCovered` is true only when a confirmed finding on the page reaches the number field. Off: always marked, as before.
- **Passports on (C's review 22:53, design chat 22:57): decided on the kind, not on the findings.** `DocumentRedactionService.numberCovered`: the number counts as covered when the policy's kind for it is on, whether or not a text finding reaches it (a box-only finding, another reading of the page, a miss). Only with the kind off and no finding on it is it the zone's own position. The kinds come from the tenant policy on both paths that build covers (before review, the redaction); unknown kinds: marked (fail closed).
- The date of birth and optional data holding a digit (a personal number) stay marked either way.
- Wiring: `DetectionSettings.ZONE_ROW_GUARD`, `ManagerConfig` → `withZoneRowGuard`, startup line `zoneRowGuard`.

**Limit.** The model's characters must still be the zone's run: one misread character, or none, falls back to the old path (0199; 0366 is not in round 18). That was not the v6e-06 case (B's trace: exact characters).

**Tests** (made-up TD3 passport):
- `Task0390ZoneNumberFieldTest` (2): off → marked; passports off, only the DOB covered → the number readable in the known line; passports on, the number covered → marked; **passports on, no text finding on the number → still marked** (C's case; red under the first version); kinds unknown → marked; a personal number with digits → marked.
- `Task0390ZoneRowGuardTest` (5), through `SecondCheck.readItems`, shaped like B's trace: 0.28-wide box, row 1's start misread "0USA…", row 2 in short pieces with the check digit unread:
  - guard off → held (the old stand-in licence);
  - guard on → `vision.mrzZoneExplains`, no hold (also with the model's spaces);
  - passports on → the number's cover kept, not explained; passports on with the number marked and readable → held;
  - a personal number → not explained;
  - away from the zone, one digit off, no characters → not explained.
- Red without the fix (number always marked): 2 of 6 fail, the two guard-on assertions.
- `TaskC3DetectionSettingsTest`: 15 settings, `zoneRowGuard=off` on the start line.

**Commands** (single test classes only, the overnight 60 runs; design chat 21:58 and 22:37):
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0390*,Task0323*,MrzZoneTest,TaskC3DetectionSettingsTest,OperationsLogLinesTest,Task0327bOneZoneDefaultTest,*DocumentRedactionService*,Task0366*" -Dsurefire.failIfNoSpecifiedTests=false`: Task0390ZoneNumberFieldTest 2, Task0390ZoneRowGuardTest 5 (after C's point, 23:01), Task0323ZoneExplainsTest 4, MrzZoneTest 18, TaskC3 2, OperationsLogLinesTest 26, Task0327b 2, DocumentRedactionServiceSafetyCodeTest 3: 0 failures.
- **Full backend build: not run** (laptop shared with the overnight; due after ~02:30 or on CI).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (design chat 22:37):** unit tests above (met); B's Lambda trace run on v6e-06 + v6e-11 with the switch on: no MRZ-as-licence, the passport DOB still covered; traps held.

**Map.** `01-detection/05-redaction.md` (0390 sub-item under 0323). REGISTER LV-331. `queue/docs/trial-switches.md` row.

No other product's name or behaviour in code.
