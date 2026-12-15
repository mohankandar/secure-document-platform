# Washington driver's licence: report

Queue A, 14 Dec 2026, 10:00 ORDER (working 10, check 1 alone, 0 leaks). Branch `fix/washington-licence`, from main `e67ef5f6`.

## The leak

Working-10 run 2 (round 20261214-143134), ts1w-33's credit application, page 1: the driver's licence was delivered readable as proposed. It is printed twice, "Driver's License No.: …" and "… (Driver License #)".

- The value is a Washington licence in its old form: five letters of the last name, two initials, 3 digits and 2 check characters (12 characters).
- The AI found both copies. `SensitiveCandidatePlausibilityPolicy` threw them away (`DRIVERS_LICENSE_NUMBER_SHAPE`) because a licence needed 4 digits or more.
- The rules never saw a candidate: their licence pattern allows at most 3 letters before the first digit, and `plausibleLicense` needs 4 digits. `REDACTION_CATALOG.md` listed Washington as not covered.

## The fix

One pattern, `ValueShapes.WASHINGTON_LICENCE`, for Washington's two forms: the old one (short last names padded with `*`) and the 2018 one (`WDL` and 9 letters or digits). It is used by:

- `ValueShapes.of`: a VALID licence (a passport of the same text stays DAMAGED);
- `SensitiveCandidatePlausibilityPolicy.evaluateShape`: the AI's licence finding is kept;
- `OptInPatternDetector.plausibleLicense` and `DRIVERS_LICENSE_VALUE`, and `OwnLabelRuleReader.LICENCE`: the rules find it.

As for every licence, it is covered only under a licence label. No switch: a format added to the catalogue, as task 0130 added Indiana's.

## Replay on earlier cases (bar: 0 true values lost, 0 new wrong covers)

- **Keys:** 5 true licences in all keys have a Washington shape (id1w 2, ts1w 3). No other key value (expected or must-not, any kind) has it.
- **Page text of every trace on this machine:** 14 rounds, 2929 pages (9 Lambda rounds of 14 Dec and 5 local). 11 tokens have the shape: 10 on a line with a licence label, 1 on a US licence page (a field code row). None is anything else, so no new cover can come from them.
- Nothing is lost: the change only adds a format; every other licence check is unchanged (`WashingtonLicenceTest.otherFormatsUnchanged`, and the existing licence tests).

## Tests

- New `WashingtonLicenceTest` (infrastructure, 6): the credit application's line; a padded name and the 2018 form; no label, no licence; near shapes are not Washington's; the shape check; the other formats as before.
- `SensitiveCandidatePlausibilityPolicyTest.aWashingtonLicenceHasOnlyThreeDigitsAndIsStillALicence` (application).
- The new tests were not run red against main; on main the 3-digit value fails every check named above.

Commands: `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend): domain 238, application 1364, infrastructure 579 (132 skipped), api 1682 (229 skipped), 0 failures, 0 errors.

## Docs

Map `docs/architecture/maps/01-detection/01-rules.md` (Washington line), `docs/operations/REDACTION_CATALOG.md` (licence formats).

No other product's name or behaviour in code.
